package com.paketinstaller.app

import android.app.Application
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.android.tools.build.bundletool.model.exceptions.IncompatibleDeviceException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale

data class IndexState(
    val files: List<PackageFile> = emptyList(),
    val loading: Boolean = true,
    val folderCount: Int = 0,
    val issue: String? = null,
    val folders: Set<String> = emptySet(),
    val progress: Float = 0f,
)

enum class InstallPhase { READY, WRITING, CONFIRMING, SUCCESS, ERROR }

sealed interface Details {
    data object Reading : Details
    data object ConvertAab : Details
    data class Password(val file: PackageFile, val rejected: Boolean) : Details
    data class Failed(val message: String, val chooseFile: Boolean = false) : Details
    data class Ready(
        val item: PreparedPackage,
        val phase: InstallPhase = InstallPhase.READY,
        val progress: Float = 0f,
        val detail: String? = null,
        val errorLog: String? = null,
        val upgrade: UpgradePreview? = null,
        val exporting: Boolean = false,
        val exportMessage: String? = null,
        val language: String? = null,
        val density: Int? = null,
    ) : Details {
        val busy get() = phase in listOf(InstallPhase.WRITING, InstallPhase.CONFIRMING) || exporting
    }
}

class InstallerViewModel(app: Application) : AndroidViewModel(app) {
    private val indexer = FileIndex(app)
    private val reader = PackageReader(app)
    private val installer = PackageInstall(app)
    private val systemInstaller = app.packageManager.packageInstaller
    private val sessionProgress = object : PackageInstaller.SessionCallback() {
        override fun onProgressChanged(sessionId: Int, progress: Float) {
            if (sessionId != activeSession) return
            changeDetails { it.copy(progress = maxOf(it.progress, progress.coerceIn(0f, .99f))) }
        }
        override fun onCreated(sessionId: Int) = Unit
        override fun onBadgingChanged(sessionId: Int) = Unit
        override fun onActiveChanged(sessionId: Int, active: Boolean) = Unit
        override fun onFinished(sessionId: Int, success: Boolean) = Unit
    }
    private val _index = MutableStateFlow(IndexState())
    val index = _index.asStateFlow()
    private val _details = MutableStateFlow<Details?>(null)
    val details = _details.asStateFlow()
    private val _installAllowed = MutableStateFlow(app.packageManager.canRequestPackageInstalls())
    val installAllowed = _installAllowed.asStateFlow()
    private val history = InstallHistory(app)
    private val preferenceStore = PreferenceStore(app)
    private val _preferences = MutableStateFlow(preferenceStore.load())
    internal val preferences = _preferences.asStateFlow()

    internal fun changePreferences(value: PaketPreferences) {
        _preferences.value = value
        preferenceStore.save(value)
    }
    private fun text(id: Int, vararg args: Any): String =
        _preferences.value.language.wrap(getApplication<Application>()).getString(id, *args)

    private val shortcuts = LauncherShortcuts(app)
    private val packageTools = PackageTools(app)
    private val _pinned = MutableStateFlow(history.pinnedFolders)
    internal val pinned = _pinned.asStateFlow()
    private val waiting = ArrayDeque<PackageFile>()
    private val _queued = MutableStateFlow(0)
    internal val queued = _queued.asStateFlow()
    private val _batch = MutableStateFlow<BatchProgress?>(null)
    internal val batch = _batch.asStateFlow()
    private var batchCard: String? = null
    private var batchCardFailed = false
    private var exporting: ExportPlan? = null
    private var installBytes = 0L
    private val _cards = MutableStateFlow<List<InstallCard>>(emptyList())
    internal val cards = _cards.asStateFlow()
    private val _onboarding = MutableStateFlow(!history.onboardingDone)
    internal val onboarding = _onboarding.asStateFlow()
    private val _storageAllowed = MutableStateFlow(app.canBrowseStorage())
    internal val storageAllowed = _storageAllowed.asStateFlow()
    private val _notice = MutableStateFlow<String?>(null)
    internal val notice = _notice.asStateFlow()
    private var selectedCard: String? = null
    private var successCounter = 0L
    private var historyLoaded = false
    private val historyWrites = kotlinx.coroutines.channels.Channel<List<InstallCard>>(kotlinx.coroutines.channels.Channel.CONFLATED)
    private var pendingUninstall: String? = null
    private val _confirmation = MutableStateFlow<Intent?>(null)
    val confirmation = _confirmation.asStateFlow()
    private var activeSession: Int? = null
    private var scan: Job? = null
    private var read: Job? = null
    private var pendingFiles = emptyList<PackageFile>()
    private val passwords = mutableMapOf<Uri, String>()

    init {
        systemInstaller.registerSessionCallback(sessionProgress, android.os.Handler(android.os.Looper.getMainLooper()))
        if (!_onboarding.value) refresh()
        viewModelScope.launch {
            val saved = withContext(Dispatchers.IO) { history.load() }
            _cards.update { current ->
                current + saved.filter { old ->
                    current.none { fresh ->
                        fresh.id == old.id || (fresh.phase == CardPhase.INSTALLED &&
                            old.phase == CardPhase.INSTALLED && fresh.packageName == old.packageName)
                    }
                }
            }
            historyLoaded = true
            enqueueHistory()
            for (snapshot in historyWrites) {
                if (!history.save(snapshot)) notice(text(R.string.history_error))
            }
        }
        viewModelScope.launch { reader.cleanupOldCopies() }
        viewModelScope.launch {
            InstallResults.updates.collect { result ->
                if (result == null || result.sessionId != activeSession) return@collect
                InstallResults.consume(result)
                if (result.status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    if (result.confirmation == null) {
                        finishInstall(PackageInstaller.STATUS_FAILURE)
                    } else {
                        changeDetails { it.copy(phase = InstallPhase.CONFIRMING) }
                        _confirmation.value = result.confirmation
                    }
                } else {
                    finishInstall(result.status, result.message)
                }
            }
        }
    }

    fun refresh() {
        scan?.cancel()
        scan = viewModelScope.launch {
            _index.update { it.copy(loading = true, issue = null, progress = 0f) }
            try {
                val result = indexer.rebuild { progress -> _index.update { it.copy(progress = progress) } }
                _index.value = IndexState(result.files, false, result.folderCount,
                    if (result.incomplete) text(R.string.partial_folders) else null, result.folders, 1f)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _index.update { it.copy(loading = false, issue = text(R.string.refresh_error)) }
            }
        }
    }

    fun addFolder(uri: Uri) {
        viewModelScope.launch {
            try {
                getApplication<Application>().contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                refresh()
            } catch (_: SecurityException) {
                _index.update { it.copy(issue = text(R.string.folder_access_error)) }
            }
        }
    }

    fun removeFolders() {
        val resolver = getApplication<Application>().contentResolver
        for (permission in resolver.persistedUriPermissions) {
            if (android.provider.DocumentsContract.isTreeUri(permission.uri) && permission.isReadPermission) {
                runCatching { resolver.releasePersistableUriPermission(permission.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            }
        }
        refresh()
    }

    fun open(file: PackageFile) = beginRead(file.name, file.format) { listOf(file) }

    fun openUris(uris: List<Uri>, keepAccess: Boolean = false) {
        if (keepAccess) {
            val resolver = getApplication<Application>().contentResolver
            uris.distinct().forEach { uri ->
                runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            }
        }
        if (uris.isNotEmpty()) beginRead { uris.distinct().map { indexer.describe(it) } }
    }

    private fun beginRead(title: String? = null, format: PackageFormat? = null, files: suspend () -> List<PackageFile>) {
        if ((_details.value as? Details.Ready)?.busy == true) return
        dismiss()
        if (title != null) createCard(title, format ?: PackageFormat.APK)
        readFiles(files = files)
    }

    fun unlock(password: String) {
        val state = _details.value as? Details.Password ?: return
        if (password.isEmpty()) return
        val files = pendingFiles
        passwords[state.file.uri] = password
        readFiles { files }
    }

    private fun readFiles(autoInstall: Boolean = false, files: suspend () -> List<PackageFile>) {
        _details.value = Details.Reading
        read = viewModelScope.launch {
            try {
                pendingFiles = files()
                if (selectedCard == null) pendingFiles.firstOrNull()?.let { createCard(it.name, it.format) }
                val sources = pendingFiles
                updateSelected { it.copy(sources = sources.map(PackageFile::uri), removableSources = sources) }
                val prepared = reader.prepare(sources, passwords.toMap())
                val upgrade = withContext(Dispatchers.IO) { packageTools.compare(prepared) }
                clearPending()
                _details.value = Details.Ready(prepared, upgrade = upgrade)
                updateSelected { it.copy(title = prepared.title, format = prepared.format, icon = prepared.icon,
                    packageName = prepared.base.packageName, phase = CardPhase.READY) }
                if (autoInstall) startInstall()
            } catch (e: ApkvPasswordRequired) {
                passwords.remove(e.file.uri)
                _details.value = Details.Password(e.file, e.rejected)
            } catch (_: AabConversionRequired) {
                clearPending()
                _details.value = Details.ConvertAab
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                clearPending()
                val message = errorText(e)
                if (autoInstall) {
                    updateSelected { it.copy(phase = CardPhase.ERROR, message = message,
                        errorLog = listOfNotNull(message, e.javaClass.simpleName, e.message?.take(4096)).joinToString("\n")) }
                    selectedCard = null
                    _details.value = null
                    enqueueHistory()
                    notice(text(R.string.source_error))
                } else {
                    recordBatchResult(failed = true)
                    _details.value = Details.Failed(message, e is java.io.FileNotFoundException || e is SecurityException)
                }
            }
        }
    }

    internal fun toggleFolderPin(folder: String) {
        val next = if (folder in _pinned.value) _pinned.value - folder else _pinned.value + folder
        _pinned.value = next
        history.pinnedFolders = next
    }

    internal fun queue(files: List<PackageFile>) {
        if ((_details.value as? Details.Ready)?.busy == true) {
            notice(text(R.string.wait_install))
            return
        }
        if (files.isEmpty()) return
        batchCard = null
        waiting.clear()
        waiting.addAll(files.distinctBy(PackageFile::uri))
        _batch.value = BatchProgress(waiting.size)
        advanceQueue()
    }

    internal fun advanceQueue() {
        if ((_details.value as? Details.Ready)?.busy == true) return
        if (batchCard != null && batchCard == selectedCard) recordBatchResult(skipped = true)
        val next = waiting.removeFirstOrNull()
        _queued.value = waiting.size
        if (next == null) {
            dismiss()
        } else {
            open(next)
            batchCard = selectedCard
            batchCardFailed = false
        }
    }

    internal fun clearQueue() {
        waiting.clear()
        _queued.value = 0
        _batch.value = null
        batchCard = null
    }

    private fun recordBatchResult(installed: Boolean = false, failed: Boolean = false, skipped: Boolean = false): Boolean {
        if (batchCard == null || batchCard != selectedCard) return false
        _batch.update { batch -> batch?.copy(
            installed = batch.installed + if (installed) 1 else 0,
            failed = batch.failed + when {
                installed && batchCardFailed -> -1
                failed && !batchCardFailed -> 1
                else -> 0
            },
            skipped = batch.skipped + if (skipped && !batchCardFailed) 1 else 0,
        ) }
        if (failed) batchCardFailed = true else batchCard = null
        return true
    }

    internal fun openVersion(entry: VersionEntry) {
        if (entry.sources.isNotEmpty()) openUris(entry.sources)
    }

    internal fun exportApp(card: InstallCard, launchPicker: (String) -> Unit) {
        val name = card.packageName ?: return
        viewModelScope.launch {
            try {
                exporting = packageTools.exportPlan(name)
                launchPicker(requireNotNull(exporting).filename)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                exporting = null
                notice(text(R.string.export_error))
            }
        }
    }

    internal fun finishExport(uri: Uri?) {
        val plan = exporting ?: return
        exporting = null
        if (uri == null) return
        viewModelScope.launch {
            try {
                packageTools.export(plan, uri)
                notice(text(R.string.export_saved, plan.filename))
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                notice(text(R.string.export_unfinished))
            }
        }
    }

    internal fun cleanInstallers(files: List<PackageFile>) {
        if (files.isEmpty()) return
        viewModelScope.launch {
            val removed = mutableSetOf<Uri>()
            for (file in files) {
                try {
                    if (packageTools.removeSource(file)) removed += file.uri
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                }
            }
            _cards.update { cards -> cards.map { card ->
                card.copy(removableSources = card.removableSources.filterNot { it.uri in removed },
                    versions = card.versions.map { entry -> entry.copy(sources = entry.sources.filterNot { it in removed }) })
            } }
            enqueueHistory()
            notice(if (removed.size == files.size) text(R.string.deleted_files) else text(R.string.partial_delete, removed.size, files.size))
            refresh()
        }
    }

    fun dismiss() {
        val ready = _details.value as? Details.Ready
        if (ready?.busy == true) return
        read?.cancel()
        val id = selectedCard
        if (id != null) {
            _cards.update { cards -> cards.filterNot { it.id == id && it.phase != CardPhase.INSTALLED && it.phase != CardPhase.ERROR } }
            selectedCard = null
        }
        clearPending()
        _details.value = null
        if (ready != null) viewModelScope.launch(Dispatchers.IO) { ready.item.root.deleteRecursively() }
    }

    private fun clearPending() {
        passwords.clear()
        pendingFiles = emptyList()
    }

    fun refreshInstallPermission() {
        _installAllowed.value = getApplication<Application>().packageManager.canRequestPackageInstalls()
    }

    fun installSettingsUnavailable() {
        notice(text(R.string.install_settings_error))
    }

    internal fun retry(card: InstallCard, chooseFile: () -> Unit, openSettings: () -> Unit) {
        if ((_details.value as? Details.Ready)?.busy == true) {
            notice(text(R.string.wait_install))
            return
        }
        refreshInstallPermission()
        if (!_installAllowed.value) {
            openSettings()
            return
        }
        val ready = _details.value as? Details.Ready
        if (selectedCard == card.id && ready?.phase == InstallPhase.ERROR) {
            startInstall()
            return
        }
        if (card.sources.isEmpty()) {
            chooseFile()
            return
        }
        dismiss()
        selectedCard = card.id
        _cards.update { cards ->
            cards.map { if (it.id == card.id) it.copy(phase = CardPhase.READING, progress = 0f, message = null) else it }
        }
        readFiles(autoInstall = true) { card.sources.map { indexer.describe(it) } }
    }

    internal fun dismissFailedCard(id: String) {
        if (_cards.value.none { it.id == id && it.phase == CardPhase.ERROR }) return
        if (batchCard == id) batchCard = null
        if (selectedCard == id) dismiss()
        _cards.update { cards -> cards.filterNot { it.id == id } }
        enqueueHistory()
        viewModelScope.launch(Dispatchers.IO) { history.forgetIcon(id) }
    }

    internal fun hideCard(id: String) {
        _cards.update { cards -> cards.map { if (it.id == id) it.copy(hidden = true) else it } }
        enqueueHistory()
    }

    fun startInstall() {
        val details = _details.value as? Details.Ready ?: return
        if (details.busy || details.phase == InstallPhase.SUCCESS) return
        refreshInstallPermission()
        if (!_installAllowed.value) return
        installBytes = details.item.size
        changeDetails { it.copy(phase = InstallPhase.WRITING, detail = null, errorLog = null, progress = 0f) }
        viewModelScope.launch {
            var sessionId: Int? = null
            try {
                sessionId = installer.newSession(details.item)
                activeSession = sessionId
                installer.submit(sessionId, details.item)
            } catch (error: Exception) {
                if (sessionId != null) withContext(NonCancellable) { installer.abandon(sessionId) }
                activeSession = null
                if (error is CancellationException) throw error
                refreshInstallPermission()
                val message = errorText(error)
                failInstall(message, listOf(error.javaClass.simpleName, error.message?.take(4096)).filterNotNull().joinToString("\n"))
            }
        }
    }

    fun confirmUsing(launch: (Intent) -> Unit) {
        val intent = _confirmation.value ?: return
        _confirmation.value = null
        try {
            launch(intent)
        } catch (_: RuntimeException) {
            val session = activeSession
            finishInstall(PackageInstaller.STATUS_FAILURE)
            if (session != null) viewModelScope.launch { installer.abandon(session) }
        }
    }

    private fun finishInstall(status: Int, systemMessage: String? = null) {
        if (status == PackageInstaller.STATUS_SUCCESS) {
            val batchNext = recordBatchResult(installed = true) && waiting.isNotEmpty()
            val payload = (_details.value as? Details.Ready)?.item
            val id = selectedCard
            val previous = _cards.value
            val installed = previous.firstOrNull { it.id == id }
            if (installed != null) {
                val duplicate = previous.firstOrNull {
                    it.id != id && it.packageName == installed.packageName && it.phase == CardPhase.INSTALLED
                }
                val updated = installed.copy(
                    id = duplicate?.id ?: installed.id,
                    phase = CardPhase.INSTALLED, progress = 1f, successEvent = ++successCounter,
                    customTitle = duplicate?.customTitle, customIcon = duplicate?.customIcon == true,
                    monochrome = duplicate?.monochrome == true,
                    hidden = false,
                    versions = (listOf(VersionEntry(payload?.base?.let { it.versionName ?: it.versionCode.toString() }
                        ?: installed.title, System.currentTimeMillis(), installed.sources)) + duplicate?.versions.orEmpty())
                        .take(40),
                    icon = if (duplicate?.customIcon == true) duplicate.icon else installed.icon,
                )
                _cards.value = previous.mapNotNull { item ->
                    when (item.id) {
                        id -> updated
                        duplicate?.id -> null
                        else -> item
                    }
                }
            }
            enqueueHistory()
            val ready = _details.value as? Details.Ready
            _details.value = null
            selectedCard = null
            if (ready != null) viewModelScope.launch(Dispatchers.IO) { ready.item.root.deleteRecursively() }
            if (batchNext && _preferences.value.autoAdvance) viewModelScope.launch {
                val batchAtSuccess = _batch.value
                kotlinx.coroutines.delay(950)
                if (_preferences.value.autoAdvance && _batch.value == batchAtSuccess && _details.value == null) advanceQueue()
            }
        }

        activeSession = null
        _confirmation.value = null
        if (status != PackageInstaller.STATUS_SUCCESS) {
            val message = if (status == PackageInstaller.STATUS_FAILURE_STORAGE) {
                val free = runCatching { android.os.StatFs(android.os.Environment.getDataDirectory().path).availableBytes }.getOrDefault(0)
                val missing = (installBytes - free).coerceAtLeast(0)
                if (missing > 0L) text(R.string.free_space, android.text.format.Formatter.formatShortFileSize(getApplication<Application>(), missing))
                else text(R.string.storage_retry)
            } else text(installMessage(status))
            failInstall(message, listOfNotNull("PackageInstaller status = $status", message,
                systemMessage?.takeIf { it.isNotBlank() }).joinToString("\n"))
        }
    }

    private fun failInstall(message: String, log: String) {
        recordBatchResult(failed = true)
        changeDetails { it.copy(phase = InstallPhase.ERROR, detail = message, errorLog = log) }
        enqueueHistory()
    }

    private fun enqueueHistory() {
        if (historyLoaded) historyWrites.trySend(_cards.value)
    }

    fun saveObb(uri: Uri) {
        val ready = _details.value as? Details.Ready ?: return
        if (ready.busy || ready.item.obb.isEmpty()) return
        changeDetails { it.copy(exporting = true, exportMessage = null) }
        viewModelScope.launch {
            try {
                reader.exportObb(ready.item, uri)
                changeDetails { it.copy(exporting = false, exportMessage = text(R.string.obb_saved)) }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                changeDetails { it.copy(exporting = false, exportMessage = errorText(error)) }
            }
        }
    }

    private fun changeDetails(change: (Details.Ready) -> Details.Ready) {
        _details.update { if (it is Details.Ready) change(it) else it }
        val ready = _details.value as? Details.Ready ?: return
        updateSelected { card ->
            card.copy(phase = when (ready.phase) {
                InstallPhase.READY -> CardPhase.READY
                InstallPhase.WRITING -> CardPhase.STAGING
                InstallPhase.CONFIRMING -> CardPhase.CONFIRMING
                InstallPhase.SUCCESS -> CardPhase.INSTALLED
                InstallPhase.ERROR -> CardPhase.ERROR
            }, progress = ready.progress, message = ready.detail, errorLog = ready.errorLog)
        }
    }

    internal fun finishWelcome() {
        history.onboardingDone = true
        _onboarding.value = false
        refresh()
    }

    internal fun refreshPermissions() {
        refreshInstallPermission()
        val allowed = getApplication<Application>().canBrowseStorage()
        if (_storageAllowed.value != allowed) {
            _storageAllowed.value = allowed
            if (!_onboarding.value) refresh()
        }
    }

    internal fun selectVariant(language: String?, density: Int?) {
        val ready = _details.value as? Details.Ready ?: return
        if (ready.busy) return
        val variants = ready.item.variants ?: return
        try {
            val parts = variants.select(language, density, android.os.Build.VERSION.SDK_INT)
            changeDetails { it.copy(item = it.item.copy(parts = parts), language = language, density = density, detail = null) }
        } catch (error: PackageInputException) {
            _notice.value = errorText(error)
        }
    }

    internal fun notice(message: String?) { _notice.value = message }

    internal val currentCardId get() = selectedCard

    internal fun consumeSuccess(id: String, event: Long) {
        _cards.update { cards ->
            cards.map { if (it.id == id && it.successEvent == event) it.copy(successEvent = 0) else it }
        }
    }

    internal fun updateCard(id: String, name: String, mono: Boolean, icon: android.graphics.Bitmap?) {
        viewModelScope.launch {
            try {
                if (icon != null) history.storeIcon(id, icon)
                _cards.update { cards -> cards.map { card ->
                    if (card.id != id) card else card.copy(
                        customTitle = name.trim().take(100).ifBlank { null }, monochrome = mono,
                        icon = icon ?: card.icon, customIcon = icon != null || card.customIcon,
                    )
                } }
                enqueueHistory()
                _cards.value.firstOrNull { it.id == id }?.let { card ->
                    runCatching { shortcuts.update(card) }.onFailure { notice(text(R.string.shortcut_update_error)) }
                }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                notice(text(R.string.icon_save_error))
            }
        }
    }

    internal fun pinShortcut(card: InstallCard, name: String, mono: Boolean, bitmap: android.graphics.Bitmap?) {
        val pinned = runCatching { shortcuts.pin(card, name, mono, bitmap ?: card.icon) }.getOrDefault(false)
        if (pinned) updateCard(card.id, name, mono, bitmap)
        else notice(text(R.string.shortcut_error))
    }

    internal suspend fun readIcon(uri: Uri): android.graphics.Bitmap? = history.importIcon(uri)

    internal fun requestUninstall(id: String) { pendingUninstall = id }

    internal fun finishUninstall(removed: Boolean) {
        val id = pendingUninstall
        pendingUninstall = null
        if (!removed || id == null) return
        _cards.value.firstOrNull { it.id == id }?.let { runCatching { shortcuts.disable(it) } }
        _cards.update { cards -> cards.filterNot { it.id == id } }
        enqueueHistory()
        viewModelScope.launch(Dispatchers.IO) { history.forgetIcon(id) }
    }

    private fun createCard(title: String, format: PackageFormat) {
        val id = java.util.UUID.randomUUID().toString()
        selectedCard = id
        _cards.update { listOf(InstallCard(id, title, format)) + it }
    }

    private fun updateSelected(change: (InstallCard) -> InstallCard) {
        val id = selectedCard ?: return
        _cards.update { cards -> cards.map { if (it.id == id) change(it) else it } }
    }

    override fun onCleared() {
        systemInstaller.unregisterSessionCallback(sessionProgress)
        super.onCleared()
    }

    private fun errorText(error: Exception): String = when (error) {
        is PackageInputException -> text(error.messageId, *error.args)
        is IncompatibleDeviceException -> text(R.string.no_apks_variant)
        is SecurityException -> text(R.string.access_error)
        is IOException -> text(R.string.io_error)
        else -> text(R.string.package_error)
    }
}

internal fun searchTerms(text: String): List<String> =
    text.trim().split(Regex("[\\s._/\\-]+")).filter(String::isNotBlank).distinctBy { it.lowercase(Locale.ROOT) }

fun filterPackages(files: List<PackageFile>, text: String, format: PackageFormat?,
    aliases: Map<Uri, String> = emptyMap()): List<PackageFile> {
    val terms = searchTerms(text)
    return files.asSequence().filter { format == null || format == it.format }
        .mapNotNull { file ->
            var score = 0
            for (term in terms) {
                val index = file.name.indexOf(term, ignoreCase = true)
                score += when {
                    index == 0 -> 4
                    index > 0 && !file.name[index - 1].isLetterOrDigit() -> 3
                    index > 0 -> 2
                    aliases[file.uri]?.contains(term, ignoreCase = true) == true -> 2
                    file.location.contains(term, ignoreCase = true) -> 1
                    term.length >= 5 && fuzzyRanges(file.name, term).isNotEmpty() -> 1
                    else -> return@mapNotNull null
                }
            }
            file to score
        }.sortedByDescending { it.second }.map { it.first }.toList()
}

internal fun matchRanges(text: String, terms: List<String>): List<IntRange> {
    val ranges = mutableListOf<IntRange>()
    for (term in terms) {
        val before = ranges.size
        var cursor = 0
        while (cursor < text.length) {
            val index = text.indexOf(term, cursor, ignoreCase = true)
            if (index < 0) break
            ranges += index until index + term.length
            cursor = index + term.length
        }
        if (ranges.size == before && term.length >= 5) ranges += fuzzyRanges(text, term)
    }
    return ranges
}

private val searchWord = Regex("[\\p{L}\\p{N}]+")

private fun fuzzyRanges(text: String, term: String): List<IntRange> =
    searchWord.findAll(text).filter { hit ->
        val word = hit.value
        if (kotlin.math.abs(word.length - term.length) > 1) return@filter false
        val shorter = if (word.length <= term.length) word else term
        val longer = if (word.length <= term.length) term else word
        var offset = 0
        var usedEdit = false
        for (i in shorter.indices) {
            if (shorter[i].equals(longer[i + offset], ignoreCase = true)) continue
            if (usedEdit) return@filter false
            usedEdit = true
            if (shorter.length != longer.length) {
                offset = 1
                if (!shorter[i].equals(longer[i + offset], ignoreCase = true)) return@filter false
            }
        }
        true
    }.map { it.range }.toList()
