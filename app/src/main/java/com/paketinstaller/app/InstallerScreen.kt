package com.paketinstaller.app

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.ui.draw.blur
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.zIndex
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.AnnotatedString
import android.graphics.Bitmap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.pow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InstallerScreen(
    index: IndexState,
    preferences: PaketPreferences,
    onPreferences: (PaketPreferences) -> Unit,
    details: Details?,
    currentCardId: String?,
    cards: List<InstallCard>,
    pinned: Set<String>,
    queued: Int,
    batch: BatchProgress?,
    onTogglePin: (String) -> Unit,
    onQueue: (List<PackageFile>) -> Unit,
    onNext: () -> Unit,
    onClearQueue: () -> Unit,
    onExport: (InstallCard) -> Unit,
    onClean: (List<PackageFile>) -> Unit,
    onVersion: (VersionEntry) -> Unit,
    installAllowed: Boolean,
    storageAllowed: Boolean,
    notice: String?,
    onNotice: (String?) -> Unit,
    onOpenFiles: () -> Unit,
    onAddFolder: () -> Unit,
    onStorageSettings: () -> Unit,
    onRemoveFolders: () -> Unit,
    onRefresh: () -> Unit,
    onFile: (PackageFile) -> Unit,
    onDismiss: () -> Unit,
    onInstall: () -> Unit,
    onInstallSettings: () -> Unit,
    onPassword: (String) -> Unit,
    onSaveObb: () -> Unit,
    onVariant: (String?, Int?) -> Unit,
    onOpenApp: (InstallCard) -> Unit,
    onDeleteApp: (InstallCard) -> Unit,
    onHide: (String) -> Unit,
    onRetry: (InstallCard) -> Unit,
    onShortcut: (InstallCard, String, Boolean, Bitmap?) -> Unit,
    onCelebrate: (String, Long) -> Unit,
    onDismissError: (String) -> Unit,
    onSaveCard: (String, String, Boolean, android.graphics.Bitmap?) -> Unit,
    onReadIcon: suspend (android.net.Uri) -> android.graphics.Bitmap?,
) {
    val strings = LocalContext.current
    var browsing by rememberSaveable { mutableStateOf(false) }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var sourcesOpen by rememberSaveable { mutableStateOf(false) }
    var historyId by rememberSaveable { mutableStateOf<String?>(null) }
    var cleanId by rememberSaveable { mutableStateOf<String?>(null) }
    var fileAnchor by remember { mutableStateOf<AvatarAnchor?>(null) }
    var dialogAnchor by remember { mutableStateOf<AvatarAnchor?>(null) }
    var returnAvatarId by remember { mutableStateOf<String?>(null) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val hideFlights = remember { mutableStateMapOf<String, Animatable<Float, AnimationVector1D>>() }
    val exitDistance = LocalConfiguration.current.screenWidthDp.dp
    fun hide(card: InstallCard) {
        if (card.id in hideFlights) return
        val flight = Animatable(0f)
        hideFlights[card.id] = flight
        onHide(card.id)
        scope.launch {
            try {
                flight.animateTo(1f, tween(370, easing = FastOutLinearInEasing))
            } finally {
                hideFlights.remove(card.id)
            }
        }
    }
    val arrived = rememberSaveable { arrayListOf<String>() }
    val visibleCards = cards.filter { !it.hidden || it.id in hideFlights }
    var editingId by rememberSaveable { mutableStateOf<String?>(null) }
    var detailsOpen by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(details) {
        if (details == Details.Reading) {
            settingsOpen = false
            browsing = false
            detailsOpen = true
        }
    }
    val editing = cards.firstOrNull { it.id == editingId }
    val ready = details as? Details.Ready
    val modal = details.takeIf { !settingsOpen && detailsOpen && ready?.phase != InstallPhase.WRITING && ready?.phase != InstallPhase.CONFIRMING }
    val blur by animateDpAsState(if (modal != null || editing != null) 15.dp else 0.dp,
        MaterialTheme.motionScheme.defaultEffectsSpec(), label = "modal-blur")
    val motion = MaterialTheme.motionScheme
    val snackbar = remember { SnackbarHostState() }
    val list = rememberLazyListState()
    val firstCard = cards.firstOrNull()?.id
    LaunchedEffect(firstCard) {
        if (firstCard != null && visibleCards.firstOrNull()?.id == firstCard &&
            (list.firstVisibleItemIndex != 0 || list.firstVisibleItemScrollOffset != 0)) {
            list.animateScrollToItem(0)
        }
    }
    LaunchedEffect(notice) {
        if (notice != null) {
            snackbar.showSnackbar(notice)
            onNotice(null)
        }
    }

    Box(Modifier.fillMaxSize()) {
        val browserAlpha by animateFloatAsState(if (browsing) 1f else 0f,
            motion.defaultEffectsSpec(), label = "browser-backdrop")
        FooterWaves(
            Modifier.align(Alignment.BottomEnd).fillMaxWidth().blur(blur)
                .height(230.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
                .graphicsLayer { alpha = 1f - browserAlpha },
        )
        val browserBackground = MaterialTheme.colorScheme.background
        Box(Modifier.matchParentSize().graphicsLayer { alpha = browserAlpha }.background(browserBackground))
        Scaffold(
            containerColor = Color.Transparent,
            modifier = Modifier.blur(blur),
            snackbarHost = { if (!settingsOpen) SnackbarHost(snackbar) },
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                PaketTopAppBar(
                    title = {
                        Crossfade(browsing, animationSpec = tween(220), label = "browser-title") { files ->
                            Text(stringResource(if (files) R.string.files else R.string.app_name), fontWeight = FontWeight.SemiBold)
                        }
                    },
                    navigationIcon = {
                        Crossfade(browsing, Modifier.size(56.dp), tween(220), label = "browser-icon") { files ->
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                if (files) {
                                    IconButton(onClick = { browsing = false }) {
                                        Glyph(R.drawable.ic_close, strings.getString(R.string.close_files))
                                    }
                                } else {
                                    Surface(shape = RoundedCornerShape(13.dp), color = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary) {
                                        Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                                            Glyph(R.drawable.ic_download, size = 21)
                                        }
                                    }
                                }
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = onRefresh, enabled = !index.loading) {
                            Glyph(R.drawable.ic_refresh, strings.getString(R.string.refresh))
                        }
                        FilledTonalIconButton(onClick = { settingsOpen = true }, Modifier.padding(end = 12.dp)) {
                            Glyph(R.drawable.ic_sources, strings.getString(R.string.settings))
                        }
                    },
                )
            },
        ) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 16.dp)) { ScanPill(index) }
                AnimatedContent(
                    targetState = browsing,
                    modifier = Modifier.widthIn(max = 680.dp).fillMaxSize(),
                    transitionSpec = {
                        val direction = if (targetState) 1 else -1
                        (slideInHorizontally(motion.defaultSpatialSpec()) { direction * it / 6 } + fadeIn(motion.defaultEffectsSpec())) togetherWith
                            (slideOutHorizontally(motion.defaultSpatialSpec()) { -direction * it / 8 } + fadeOut(motion.fastEffectsSpec()))
                    },
                    label = "file-browser",
                ) { files ->
                    if (files) {
                        FileBrowser(index, storageAllowed, pinned, onTogglePin,
                            onOpenFiles = { fileAnchor = null; detailsOpen = true; onOpenFiles() },
                            onStorage = onStorageSettings, onSources = { sourcesOpen = true },
                            onClose = { browsing = false }, onFile = { file, anchor ->
                                fileAnchor = anchor
                                dialogAnchor = null
                                detailsOpen = true
                                browsing = false
                                onFile(file)
                            },
                            onQueue = { files ->
                                fileAnchor = null
                                dialogAnchor = null
                                browsing = false
                                detailsOpen = true
                                onQueue(files)
                            })
                    } else {
                        Box(Modifier.fillMaxSize()) {
                            Column(Modifier.fillMaxSize()) {
                                LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth(),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (batch != null) item("install-queue") {
                                        Surface(Modifier.animateItem(), shape = MaterialTheme.shapes.large,
                                            color = MaterialTheme.colorScheme.secondaryContainer) {
                                            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                                                val done = batch.installed + batch.failed + batch.skipped
                                                Text(if (done >= batch.total) strings.getString(R.string.queue_done) else strings.getString(R.string.queue_progress, done, batch.total),
                                                    style = MaterialTheme.typography.titleMedium)
                                                Text(strings.getString(R.string.queue_summary, batch.installed, batch.failed, batch.skipped),
                                                    style = MaterialTheme.typography.bodyMedium)
                                                Row {
                                                    if (queued > 0) TextButton(onClick = { fileAnchor = null; detailsOpen = true; onNext() },
                                                        enabled = ready?.busy != true) { Text(strings.getString(R.string.next)) }
                                                    TextButton(onClick = onClearQueue) {
                                                        Text(if (done >= batch.total) strings.getString(R.string.close) else strings.getString(R.string.clear_queue))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (visibleCards.isEmpty()) item("empty-history") {
                                        Surface(Modifier.animateItem(), color = MaterialTheme.colorScheme.surfaceContainerLow, shape = MaterialTheme.shapes.extraLarge) {
                                            Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Text(strings.getString(R.string.installs), style = MaterialTheme.typography.headlineSmall,
                                                    modifier = Modifier.semantics { heading() })
                                                Text(strings.getString(R.string.empty_installs), color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                    items(visibleCards, key = { it.id }) { card ->
                                        val installed = card.phase == CardPhase.INSTALLED
                                        val flight = hideFlights[card.id]
                                        InstallCardRow(
                                            card = card,
                                            vibrateOnSuccess = preferences.vibrateOnSuccess,
                                            useIconColor = preferences.avatarSuccess,
                                            modifier = Modifier.animateItem(
                                                fadeInSpec = null,
                                                fadeOutSpec = if (flight == null) tween(190) else null,
                                                placementSpec = motion.defaultSpatialSpec(),
                                            ).zIndex(if (flight != null) 2f else 0f)
                                                .cardArrival(card.id, arrived)
                                                .graphicsLayer {
                                                    translationX = (flight?.value ?: 0f) * exitDistance.toPx()
                                                },
                                            onClick = if (flight != null) null else if (installed) { { onOpenApp(card) } } else if (card.id == currentCardId && details != null && ready?.busy != true) {
                                                { detailsOpen = true }
                                            } else null,
                                            onOpen = { onOpenApp(card) },
                                            onEdit = { editingId = card.id },
                                            onDelete = { deleteId = card.id },
                                            onHide = { hide(card) },
                                            onRetry = { detailsOpen = false; onRetry(card) },
                                            onCelebrate = { onCelebrate(card.id, card.successEvent) },
                                            onDismissError = { onDismissError(card.id) },
                                            onVersionHistory = { historyId = card.id },
                                            onExport = { onExport(card) },
                                            onClean = if (card.removableSources.isEmpty()) null else { { cleanId = card.id } },
                                            avatarOrigin = if (card.id == returnAvatarId) dialogAnchor else null,
                                        )
                                    }
                                }
                                Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(
                                        onClick = {
                                            if (ready?.busy == true) onNotice(strings.getString(R.string.wait_install))
                                            else browsing = true
                                        },
                                        modifier = Modifier.weight(1f).heightIn(min = 54.dp),
                                    ) {
                                        Glyph(R.drawable.ic_folder, size = 20)
                                        Text(strings.getString(R.string.choose_files), Modifier.padding(start = 8.dp))
                                    }
                                    FilledTonalIconButton(
                                        onClick = {
                                            if (ready?.busy == true) onNotice(strings.getString(R.string.wait_install))
                                            else { detailsOpen = true; onOpenFiles() }
                                        },
                                        modifier = Modifier.size(54.dp),
                                    ) { Glyph(R.drawable.ic_storage, strings.getString(R.string.system_picker)) }
                                }
                            }
                        }
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = settingsOpen,
            enter = slideInHorizontally(motion.defaultSpatialSpec()) { it / 5 } + fadeIn(motion.defaultEffectsSpec()),
            exit = slideOutHorizontally(motion.defaultSpatialSpec()) { it / 5 } + fadeOut(motion.fastEffectsSpec()),
        ) {
            SettingsScreen(preferences, installAllowed, onPreferences, onInstallSettings,
                onSources = { sourcesOpen = true }, onBack = { settingsOpen = false }, snackbar = snackbar)
        }
    }
    BackHandler(enabled = settingsOpen && !sourcesOpen) { settingsOpen = false }
    if (sourcesOpen) {
        SourcesSheet(index, onDismiss = { sourcesOpen = false },
            onFolder = { sourcesOpen = false; onAddFolder() }, onRemove = onRemoveFolders,
            storage = storageAllowed, onStorage = onStorageSettings)
    }
    DetailsSheet(
        details = modal,
        queued = queued,
        avatarOrigin = fileAnchor,
        onAvatar = { dialogAnchor = it },
        installAllowed = installAllowed,
        onDismiss = {
            fileAnchor = null
            if (batch != null) onNext() else onDismiss()
        },
        onInstall = {
            returnAvatarId = currentCardId
            detailsOpen = false
            onInstall()
        },
        onInstallSettings = onInstallSettings,
        onSaveObb = onSaveObb,
        onPassword = onPassword,
        onOpenFiles = onOpenFiles,
        onVariant = onVariant,
    )
    MotionDialog(cards.firstOrNull { it.id == historyId }, onDismiss = { historyId = null }) { journal ->
        VersionHistory(journal, close = { historyId = null }, open = {
            historyId = null
            fileAnchor = null
            detailsOpen = true
            onVersion(it)
        })
    }
    MotionDialog(cards.firstOrNull { it.id == cleanId }, onDismiss = { cleanId = null }) { cleaning ->
        ConfirmCardAction(
            title = strings.getString(R.string.delete_installers_title),
            message = cleaning.removableSources.joinToString("\n", limit = 6) { it.name },
            confirm = strings.getString(R.string.delete_files),
            onDismiss = { cleanId = null },
            onConfirm = { cleanId = null; onClean(cleaning.removableSources) },
        )
    }
    MotionDialog(cards.firstOrNull { it.id == deleteId }, onDismiss = { deleteId = null }) { deleting ->
        ConfirmCardAction(
            title = strings.getString(R.string.uninstall_title),
            message = deleting.displayTitle,
            confirm = strings.getString(R.string.delete),
            onDismiss = { deleteId = null },
            onConfirm = { deleteId = null; onDeleteApp(deleting) },
        )
    }
    MotionDialog(editing, onDismiss = { editingId = null }) { card ->
        CardEditor(card, onClose = { editingId = null }, onReadIcon = onReadIcon,
            onSave = { name, mono, icon ->
                onSaveCard(card.id, name, mono, icon)
                editingId = null
            },
            onShortcut = { name, mono, icon -> onShortcut(card, name, mono, icon) })
    }
}

@Composable
private fun FileBrowser(
    index: IndexState,
    storageAllowed: Boolean,
    pinned: Set<String>,
    onTogglePin: (String) -> Unit,
    onOpenFiles: () -> Unit,
    onStorage: () -> Unit,
    onSources: () -> Unit,
    onClose: () -> Unit,
    onFile: (PackageFile, AvatarAnchor?) -> Unit,
    onQueue: (List<PackageFile>) -> Unit,
) {
    val strings = LocalContext.current
    var recent by rememberSaveable { mutableStateOf(false) }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var chosen by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var expandedGroups by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var query by rememberSaveable { mutableStateOf("") }
    var formatName by rememberSaveable { mutableStateOf<String?>(null) }
    var folder by rememberSaveable { mutableStateOf(if (storageAllowed) InternalStorageLabel else "") }
    var atInitialLocation by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(storageAllowed) {
        if (storageAllowed && atInitialLocation) folder = InternalStorageLabel
        if (!storageAllowed && (folder == InternalStorageLabel || folder.startsWith("$InternalStorageLabel/"))) folder = ""
    }
    val context = LocalContext.current.applicationContext
    val fileIcons = remember(context) { FileIcons(context) }
    val motion = MaterialTheme.motionScheme
    val terms = remember(query) { searchTerms(query) }
    val format = formatName?.let(PackageFormat::valueOf)
    var visibleFiles by remember { mutableStateOf<List<PackageFile>>(emptyList()) }
    var folders by remember { mutableStateOf<List<String>>(emptyList()) }
    val focus = LocalFocusManager.current
    val list = rememberLazyListState()
    LaunchedEffect(query, format, folder, recent) { list.requestScrollToItem(0) }
    var metadata by remember { mutableStateOf<Map<android.net.Uri, FileAppInfo>>(emptyMap()) }
    var readingNames by remember { mutableStateOf(false) }
    val metadataNeeded = remember(index.files, folder, terms, format, recent) {
        if (terms.isNotEmpty()) index.files.filter { format == null || it.format == format }
        else index.files.filter { recent || it.location == folder || (format != null && it.location.startsWith("$folder/")) }
            .take(150)
    }
    LaunchedEffect(metadataNeeded, terms) {
        metadata = emptyMap()
        readingNames = terms.isNotEmpty() && metadataNeeded.isNotEmpty()
        if (readingNames) kotlinx.coroutines.delay(170)
        val matches = linkedMapOf<android.net.Uri, FileAppInfo>()
        for ((n, file) in metadataNeeded.withIndex()) {
            val info = fileIcons.load(file)
            if (info == null) continue
            if (terms.isEmpty() || terms.any { term ->
                    info.label?.contains(term, ignoreCase = true) == true || info.packageName.contains(term, ignoreCase = true)
                }) matches[file.uri] = info
            if ((n + 1) % 12 == 0) metadata = matches.toMap()
        }
        metadata = matches.toMap()
        readingNames = false
    }
    LaunchedEffect(index.files, index.folders, query, format, folder, recent, metadata) {
        val (files, subfolders) = withContext(Dispatchers.Default) {
            val searching = terms.isNotEmpty()
            val scoped = if (searching) index.files else if (recent) index.files.take(150) else index.files.filter { file ->
                if (format == null) file.location == folder
                else folder.isEmpty() || file.location == folder || file.location.startsWith("$folder/")
            }
            val prefix = if (folder.isEmpty()) "" else "$folder/"
            val sub = if (searching) {
                index.folders.filter { path -> terms.all { path.contains(it, ignoreCase = true) } }.sorted()
            } else if (format == null && !recent) {
                index.folders.asSequence().filter { it.startsWith(prefix) }
                    .map { it.removePrefix(prefix).substringBefore('/') }.filter(String::isNotBlank)
                    .distinct().sortedWith(String.CASE_INSENSITIVE_ORDER).map { "$prefix$it" }.toList()
            } else emptyList()
            filterPackages(scoped, query, format, metadata.mapValues { (_, info) -> "${info.label.orEmpty()} ${info.packageName}" }) to sub
        }
        // Keep the top anchored while the filter adds earlier rows, ignoring the previous first key.
        if (list.firstVisibleItemIndex == 0 && list.firstVisibleItemScrollOffset == 0 &&
            (visibleFiles != files || folders != subfolders)) {
            list.requestScrollToItem(0)
        }
        visibleFiles = files
        folders = subfolders
    }
    fun up() {
        focus.clearFocus()
        if (selectionMode) {
            selectionMode = false
            chosen = arrayListOf()
        } else if (recent) recent = false
        else if (folder.isEmpty()) onClose() else {
            atInitialLocation = false
            folder = folder.substringBeforeLast('/', "")
        }
    }
    BackHandler { up() }
    val arrivedFiles = remember { mutableSetOf<String>() }
    val groups = remember(visibleFiles, metadata, expandedGroups, selectionMode) {
        val grouped = visibleFiles.groupBy { metadata[it.uri]?.packageName ?: it.uri.toString() }
        grouped.flatMap { (key, files) ->
            if (files.size == 1 || selectionMode) files.map { BrowserEntry(it) }
            else {
                val sorted = files.sortedByDescending { metadata[it.uri]?.versionCode }
                if (key in expandedGroups) listOf(BrowserEntry(sorted.first(), sorted.size, key, expanded = true)) +
                    sorted.drop(1).map { BrowserEntry(it, nested = true) }
                else listOf(BrowserEntry(sorted.first(), sorted.size, key))
            }
        }
    }
    fun jump(path: String) {
        atInitialLocation = false
        folder = path
        recent = false
        query = ""
        formatName = null
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().firstArrival("search"),
            shape = RoundedCornerShape(24.dp),
            label = { Text(strings.getString(R.string.search)) },
            placeholder = { Text(strings.getString(R.string.search_hint)) },
            singleLine = true,
            leadingIcon = { Glyph(R.drawable.ic_search) },
            trailingIcon = if (query.isEmpty()) null else {
                { IconButton(onClick = { query = "" }) { Glyph(R.drawable.ic_close, strings.getString(R.string.clear_search)) } }
            },
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item("all") {
                FilterChip(selected = format == null, onClick = { formatName = null }, label = { Text(strings.getString(R.string.all)) },
                    modifier = Modifier.firstArrival("All"))
            }
            items(PackageFormat.entries, key = { it.name }) { item ->
                FilterChip(selected = item == format, onClick = { formatName = item.name },
                    label = { Text(if (item == PackageFormat.OTHER) strings.getString(R.string.other) else item.label) })
            }
        }
        AnimatedVisibility(
            visible = terms.isEmpty(),
            enter = expandVertically(tween(220)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(190)) + fadeOut(tween(140)),
        ) {
            Column {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val downloads = index.folders.firstOrNull {
                        it.substringBeforeLast('/', "") == InternalStorageLabel &&
                            it.substringAfterLast('/').equals("Download", ignoreCase = true)
                    }
                    if (downloads != null) item("downloads") {
                        AssistChip(onClick = { jump(downloads) }, label = { Text(strings.getString(R.string.downloads)) })
                    }
                    item("recent") {
                        FilterChip(selected = recent, onClick = {
                            query = ""
                            recent = !recent
                        }, label = { Text(strings.getString(R.string.recent)) })
                    }
                    items(pinned.sorted(), key = { "pinned:$it" }) { target ->
                        AssistChip(onClick = { jump(target) }, label = { Text(localizedPath(strings, target.substringAfterLast('/'))) })
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (recent || folder.isNotEmpty()) TextButton(onClick = ::up, modifier = Modifier.weight(1f, false)) {
                        Glyph(R.drawable.ic_back, size = 16)
                        Text(if (recent) strings.getString(R.string.recent) else localizedPath(strings, folder.substringAfterLast('/')),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp))
                    }
                    if (!recent && folder.isNotEmpty()) TextButton(onClick = { onTogglePin(folder) }) {
                        Text(if (folder in pinned) strings.getString(R.string.unpin) else strings.getString(R.string.pin))
                    }
                    TextButton(onClick = {
                        selectionMode = !selectionMode
                        if (!selectionMode) chosen = arrayListOf()
                    }) { Text(if (selectionMode) strings.getString(R.string.cancel) else strings.getString(R.string.multiple)) }
                }
            }
        }
        LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            index.issue?.let { issue -> item("issue") { Text(issue, Modifier.animateItem(), color = MaterialTheme.colorScheme.error) } }
            items(folders, key = { "folder:$it" }) { name ->
                Surface(
                    onClick = {
                        focus.clearFocus()
                        jump(name)
                    },
                    modifier = Modifier.fillMaxWidth().animateItem(placementSpec = motion.defaultSpatialSpec())
                        .cardArrival("folder:$name", arrivedFiles), shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                ) {
                    Row(Modifier.padding(16.dp).heightIn(min = 22.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Glyph(R.drawable.ic_folder)
                        val directory = localizedPath(strings, if (terms.isEmpty()) name.substringAfterLast('/') else name)
                        Text(remember(directory, terms) { highlighted(directory, terms) },
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            items(groups, key = { it.file.uri.toString() }, contentType = { "file" }) { entry ->
                val file = entry.file
                val preview by produceState<FileAppInfo?>(null, file) { value = fileIcons.load(file) }
                val app = metadata[file.uri] ?: preview
                val key = file.uri.toString()
                var anchor by remember(file) { mutableStateOf<AvatarAnchor?>(null) }
                Column(Modifier.animateItem(fadeInSpec = tween(240), fadeOutSpec = tween(160),
                    placementSpec = motion.defaultSpatialSpec()).cardArrival(key, arrivedFiles)
                    .padding(start = if (entry.nested) 16.dp else 0.dp)) {
                    FileRow(file, terms, app, entry, key in chosen, selectionMode,
                        onAnchor = { anchor = it }, onGroup = {
                            val group = entry.group ?: return@FileRow
                            expandedGroups = ArrayList(if (group in expandedGroups) expandedGroups - group else expandedGroups + group)
                        }) {
                        if (selectionMode) {
                            chosen = ArrayList(if (key in chosen) chosen - key else chosen + key)
                        } else {
                            focus.clearFocus()
                            onFile(file, anchor)
                        }
                    }
                }
            }
            if (visibleFiles.isEmpty() && folders.isEmpty() && !index.loading) item("empty") {
                Column(Modifier.animateItem()) {
                    val filtered = query.isNotBlank() || format != null
                    Text(if (readingNames) strings.getString(R.string.search_names) else if (filtered) strings.getString(R.string.no_results) else if (folder.isNotEmpty()) strings.getString(R.string.empty_folder)
                        else strings.getString(R.string.no_folders), Modifier.padding(12.dp))
                    if (filtered) TextButton(onClick = { query = ""; formatName = null }) { Text(strings.getString(R.string.reset_filters)) }
                    else if (!storageAllowed) TextButton(onClick = onStorage) { Text(strings.getString(R.string.allow_files)) }
                    if (folder.isEmpty() && !filtered && !storageAllowed) TextButton(onClick = onSources) { Text(strings.getString(R.string.add_folder)) }
                }
            }
        }
        val keyboardOpen = WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
        val footer = when {
            selectionMode -> BrowserFooter.QUEUE
            keyboardOpen -> BrowserFooter.NONE
            else -> BrowserFooter.SYSTEM_PICKER
        }
        AnimatedContent(footer, transitionSpec = {
            (fadeIn(tween(200)) togetherWith fadeOut(tween(135)))
                .using(SizeTransform { _, _ -> tween(220) })
        }, label = "browser-footer") { action ->
            when (action) {
                BrowserFooter.QUEUE -> Button(
                    onClick = {
                        val selected = index.files.associateBy { it.uri.toString() }
                        focus.clearFocus()
                        onQueue(chosen.mapNotNull(selected::get))
                        chosen = arrayListOf()
                        selectionMode = false
                    },
                    enabled = chosen.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).heightIn(min = 48.dp),
                ) { Text(strings.getString(R.string.queue_add, chosen.size)) }
                BrowserFooter.SYSTEM_PICKER -> FilledTonalButton(
                    onClick = { focus.clearFocus(); onOpenFiles() },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).heightIn(min = 48.dp),
                ) { Text(strings.getString(R.string.open_android)) }
                BrowserFooter.NONE -> Spacer(Modifier.fillMaxWidth().height(0.dp))
            }
        }
    }
}

private enum class BrowserFooter { NONE, SYSTEM_PICKER, QUEUE }

@Composable
private fun Modifier.firstArrival(key: String): Modifier {
    var entered by rememberSaveable(key) { mutableStateOf(false) }
    val progress = animateFloatAsState(if (entered) 1f else 0f,
        tween(310, easing = LinearOutSlowInEasing), label = "arrival")
    LaunchedEffect(key) { entered = true }
    return graphicsLayer {
        val fraction = 1f - progress.value
        alpha = progress.value
        translationX = -18.dp.toPx() * fraction
        translationY = -7.dp.toPx() * fraction
    }
}

@Composable
private fun Modifier.cardArrival(id: String, arrived: MutableCollection<String>): Modifier {
    val entry = remember(id) { Animatable(if (id in arrived) 1f else 0f) }
    LaunchedEffect(id) {
        if (id !in arrived) {
            arrived.add(id)
            entry.animateTo(1f, tween(310, easing = LinearOutSlowInEasing))
        }
    }
    return graphicsLayer {
        alpha = entry.value
        translationX = -18.dp.toPx() * (1f - entry.value)
    }
}

@Composable
private fun FooterWaves(modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val phase = rememberInfiniteTransition(label = "footer-waves").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(32000, easing = LinearEasing)), label = "wave-phase",
    )
    val paths = remember { List(3) { androidx.compose.ui.graphics.Path() } }
    androidx.compose.foundation.Canvas(modifier) {
        for ((layer, wave) in paths.withIndex()) {
            wave.reset()
            val start = .24f + layer * .24f
            wave.moveTo(start * size.width, size.height)
            for (point in 0..32) {
                val t = point / 32f
                val x = start + (1f - start) * t
                val angle = x * 7f + phase.value * 6.283185f + layer * .32f
                val rise = t.toDouble().pow(.84).toFloat() * (.94f - layer * .17f)
                val ripple = kotlin.math.sin(angle) * .055f * t
                wave.lineTo(x * size.width, size.height * (1f - rise + ripple))
            }
            wave.lineTo(size.width, size.height)
            wave.close()
            drawPath(wave, if (layer == 1) colors.tertiary.copy(alpha = .12f) else colors.primary.copy(alpha = .10f))
        }
    }
}

private data class BrowserEntry(
    val file: PackageFile, val count: Int = 1, val group: String? = null, val nested: Boolean = false, val expanded: Boolean = false,
)

@Composable
private fun FileRow(
    file: PackageFile, terms: List<String>, app: FileAppInfo?, entry: BrowserEntry,
    selected: Boolean, selectionMode: Boolean, onAnchor: (AvatarAnchor) -> Unit,
    onGroup: () -> Unit, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val root = LocalContext.current
    val supporting = localizedPath(root, file.location).ifBlank { file.size?.let { Formatter.formatShortFileSize(root, it) }.orEmpty() }
    val installed = app?.installedVersion?.let { root.getString(VersionRelation.of(app.versionCode, it).label) }
    ListItem(
        onClick = onClick,
        leadingContent = { FlyingAvatar(app?.icon, file.format, 43, null, onPosition = onAnchor) },
        trailingContent = {
            if (selectionMode) Checkbox(checked = selected, onCheckedChange = { onClick() })
            else if (entry.count > 1) {
                val angle by animateFloatAsState(if (entry.expanded) 0f else -90f,
                    MaterialTheme.motionScheme.defaultSpatialSpec(), label = "group-chevron")
                OutlinedButton(onClick = onGroup, contentPadding = PaddingValues(horizontal = 9.dp)) {
                    Text(androidx.compose.ui.res.pluralStringResource(R.plurals.file_count, entry.count, entry.count))
                    Box(Modifier.padding(start = 3.dp).graphicsLayer { rotationZ = angle }) {
                        Glyph(R.drawable.ic_chevron, root.getString(if (entry.expanded) R.string.collapse_group else R.string.expand_group), size = 17)
                    }
                }
            }
            else Text(if (file.format == PackageFormat.OTHER) root.getString(R.string.other) else file.format.label, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (app != null) {
                    val displayName = app.label ?: app.packageName
                    Text(remember(displayName, terms) { highlighted(displayName, terms) }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (terms.any { app.packageName.contains(it, true) } && displayName != app.packageName) {
                        Text(remember(app.packageName, terms) { highlighted(app.packageName, terms) },
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (supporting.isNotBlank()) Text(remember(supporting, terms) { highlighted(supporting, terms) },
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (installed != null) Text(installed, style = MaterialTheme.typography.labelMedium, color = colors.primary)
            }
        },
        colors = ListItemDefaults.colors(containerColor = if (selected) colors.primaryContainer else colors.surfaceContainerLow),
        shapes = ListItemDefaults.shapes(shape = MaterialTheme.shapes.medium),
    ) {
        Text(remember(file.name, terms) { highlighted(file.name, terms) }, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private fun highlighted(value: String, terms: List<String>): AnnotatedString = buildAnnotatedString {
    append(value)
    for (range in matchRanges(value, terms)) {
        addStyle(SpanStyle(fontWeight = FontWeight.Bold), range.first, range.last + 1)
    }
}

@Composable
internal fun Glyph(
    @DrawableRes id: Int,
    description: String? = null,
    size: Int = 24,
    tint: Color = androidx.compose.material3.LocalContentColor.current,
) {
    Icon(painterResource(id), description, Modifier.size(size.dp), tint = tint)
}

private fun localizedPath(context: android.content.Context, path: String): String =
    if (path == InternalStorageLabel || path.startsWith("$InternalStorageLabel/")) {
        context.getString(R.string.internal_storage) + path.removePrefix(InternalStorageLabel)
    } else path
