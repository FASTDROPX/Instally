package com.paketinstaller.app

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.os.Build
import androidx.compose.animation.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.graphics.luminance
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(PreferenceStore(newBase).load().language.wrap(newBase))
    }

    private val model: InstallerViewModel by viewModels()

    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        model.openUris(uris, keepAccess = true)
    }
    private val exportPicker = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        model.finishExport(it)
    }
    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(model::addFolder)
    }
    private val obbPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(model::saveObb)
    }
    private val storagePermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        model.refreshPermissions()
    }
    private val uninstall = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        model.finishUninstall(it.resultCode == Activity.RESULT_OK)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        if (savedInstanceState == null) importIntent(intent)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                model.confirmation.collect { intent ->
                    if (intent != null) model.confirmUsing(::startActivity)
                }
            }
        }
        setContent {
            val preferences by model.preferences.collectAsStateWithLifecycle()
            val index by model.index.collectAsStateWithLifecycle()
            val onboarding by model.onboarding.collectAsStateWithLifecycle()
            val storage by model.storageAllowed.collectAsStateWithLifecycle()
            val pinned by model.pinned.collectAsStateWithLifecycle()
            val queued by model.queued.collectAsStateWithLifecycle()
            val batch by model.batch.collectAsStateWithLifecycle()
            val cards by model.cards.collectAsStateWithLifecycle()
            val notice by model.notice.collectAsStateWithLifecycle()
            val details by model.details.collectAsStateWithLifecycle()
            val installAllowed by model.installAllowed.collectAsStateWithLifecycle()
            PaketTheme(preferences = preferences) {
                val lightBars = MaterialTheme.colorScheme.surface.luminance() > .19f
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = lightBars
                        isAppearanceLightNavigationBars = lightBars
                    }
                }
                val motion = MaterialTheme.motionScheme
                Surface(Modifier.fillMaxSize()) {
                    AnimatedContent(targetState = onboarding, transitionSpec = {
                        (slideInVertically(motion.slowSpatialSpec()) { it / 10 } + fadeIn(motion.defaultEffectsSpec())) togetherWith
                            (slideOutVertically(motion.defaultSpatialSpec()) { -it / 12 } + fadeOut(motion.defaultEffectsSpec()))
                    }, label = "welcome-to-installer") { welcome ->
                        if (welcome) WelcomeScreen(storage, installAllowed, ::openStorageSettings,
                            ::openInstallSettings, model::finishWelcome)
                        else InstallerScreen(
                            index = index,
                            preferences = preferences,
                            onPreferences = { next ->
                                model.changePreferences(next)
                                if (next.language != preferences.language) recreate()
                            },
                            details = details,
                            currentCardId = model.currentCardId,
                            cards = cards,
                            pinned = pinned,
                            queued = queued,
                            batch = batch,
                            onTogglePin = model::toggleFolderPin,
                            onQueue = model::queue,
                            onNext = model::advanceQueue,
                            onClearQueue = model::clearQueue,
                            onExport = { model.exportApp(it, exportPicker::launch) },
                            onClean = model::cleanInstallers,
                            onVersion = model::openVersion,
                            storageAllowed = storage,
                            notice = notice,
                            onNotice = model::notice,
                            onStorageSettings = ::openStorageSettings,
                            onOpenFiles = { filePicker.launch(arrayOf("*/*")) },
                            onAddFolder = { folderPicker.launch(null) },
                            onRemoveFolders = model::removeFolders,
                            onRefresh = model::refresh,
                            onFile = model::open,
                            onDismiss = model::dismiss,
                            installAllowed = installAllowed,
                            onInstall = model::startInstall,
                            onInstallSettings = ::openInstallSettings,
                            onPassword = model::unlock,
                            onSaveObb = { obbPicker.launch(null) },
                            onVariant = model::selectVariant,
                            onOpenApp = ::openApp,
                            onDeleteApp = ::deleteApp,
                            onHide = model::hideCard,
                            onRetry = { model.retry(it, { filePicker.launch(arrayOf("*/*")) }, ::openInstallSettings) },
                            onCelebrate = model::consumeSuccess,
                            onDismissError = model::dismissFailedCard,
                            onSaveCard = model::updateCard,
                            onShortcut = model::pinShortcut,
                            onReadIcon = model::readIcon,
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        importIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        model.refreshPermissions()
    }

    private fun importIntent(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        if (uri.scheme == "content" && !uri.authority.isNullOrEmpty()) model.openUris(listOf(uri))
    }

    private fun openStorageSettings() {
        if (Build.VERSION.SDK_INT < 30) {
            storagePermission.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
            return
        }
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        } catch (_: ActivityNotFoundException) {
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            } catch (_: ActivityNotFoundException) {
                model.notice(getString(R.string.storage_settings_error))
            }
        }
    }

    private fun openApp(card: InstallCard) {
        val packageName = card.packageName ?: return
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                packageManager.getLaunchIntentSenderForPackage(packageName).sendIntent(this, 0, null, null, null)
            } else {
                val intent = packageManager.getLaunchIntentForPackage(packageName)
                    ?: throw ActivityNotFoundException()
                startActivity(intent)
            }
        } catch (_: Exception) {
            model.notice(getString(R.string.app_open_error))
        }
    }

    private fun deleteApp(card: InstallCard) {
        val packageName = card.packageName ?: return
        try {
            model.requestUninstall(card.id)
            uninstall.launch(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", packageName, null))
                .putExtra(Intent.EXTRA_RETURN_RESULT, true))
        } catch (_: ActivityNotFoundException) {
            model.finishUninstall(false)
            model.notice(getString(R.string.uninstall_error))
        }
    }

    private fun openInstallSettings() {
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
        } catch (_: ActivityNotFoundException) {
            model.installSettingsUnavailable()
        }
    }

}
