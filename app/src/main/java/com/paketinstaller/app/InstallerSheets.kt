package com.paketinstaller.app

import android.text.format.Formatter
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SourcesSheet(
    index: IndexState,
    onDismiss: () -> Unit,
    onFolder: () -> Unit,
    onRemove: () -> Unit,
    storage: Boolean,
    onStorage: () -> Unit,
) {
    val strings = LocalContext.current
    val sheet = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheet,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(strings.getString(R.string.sources), modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(3.dp))
            SourceRow(strings.getString(R.string.all_files), if (storage) strings.getString(R.string.access_allowed) else strings.getString(R.string.allow_internal),
                R.drawable.ic_storage, onStorage)
            SourceRow(
                title = strings.getString(R.string.add_folder),
                description = if (index.folderCount > 0) strings.getString(R.string.folders_connected, index.folderCount) else strings.getString(R.string.folder_detail),
                icon = R.drawable.ic_folder,
                onClick = onFolder,
            )
            if (index.folderCount > 0) {
                TextButton(onClick = onRemove) { Text(strings.getString(R.string.remove_folders)) }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SourceRow(title: String, description: String, icon: Int, onClick: () -> Unit) {
    ListItem(
        onClick = onClick,
        leadingContent = { Glyph(icon) },
        supportingContent = { Text(description) },
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        shapes = ListItemDefaults.shapes(shape = MaterialTheme.shapes.medium),
    ) { Text(title) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DetailsSheet(
    details: Details?,
    queued: Int,
    avatarOrigin: AvatarAnchor?,
    onAvatar: (AvatarAnchor) -> Unit,
    installAllowed: Boolean,
    onDismiss: () -> Unit,
    onInstall: () -> Unit,
    onInstallSettings: () -> Unit,
    onSaveObb: () -> Unit,
    onPassword: (String) -> Unit,
    onOpenFiles: () -> Unit,
    onVariant: (String?, Int?) -> Unit,
) {
    val strings = LocalContext.current
    var last by remember { mutableStateOf<Details?>(null) }
    val transition = remember { MutableTransitionState(false) }
    var afterExit by remember { mutableStateOf<(() -> Unit)?>(null) }
    var closing by remember { mutableStateOf(false) }
    val motion = MaterialTheme.motionScheme
    LaunchedEffect(details) {
        if (details != null) last = details
        if (!closing) transition.targetState = details != null
    }
    LaunchedEffect(transition.isIdle, transition.currentState, closing) {
        if (closing && transition.isIdle && !transition.currentState) {
            val finish = afterExit
            afterExit = null
            finish?.invoke()
            closing = false
        }
        if (transition.isIdle && !transition.currentState && details == null) last = null
    }
    val closeWith: (() -> Unit) -> Unit = { action ->
        if (!closing) {
            closing = true
            afterExit = action
            transition.targetState = false
        }
    }
    val close = { if ((details as? Details.Ready)?.busy != true) closeWith(onDismiss) }
    val shownState = last ?: details ?: return
    if (!transition.currentState && !transition.targetState && details == null) return
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false,
        decorFitsSystemWindows = false, dismissOnClickOutside = false)) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        androidx.compose.runtime.SideEffect { window?.setDimAmount(0f) }
        val dim by animateFloatAsState(if (transition.targetState) .38f else 0f, tween(170), label = "details-scrim")
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color.Black.copy(alpha = dim))
                .clickable(interactionSource = null, indication = null, onClick = close), contentAlignment = Alignment.Center) {}
            AnimatedVisibility(visibleState = transition,
                enter = fadeIn(motion.defaultEffectsSpec()) + scaleIn(initialScale = .93f, animationSpec = motion.defaultSpatialSpec()),
                exit = fadeOut(tween(160)) + scaleOut(targetScale = .96f, animationSpec = tween(160)),
                modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing).imePadding().padding(22.dp)) {
                val corner by animateDpAsState(
                    if (shownState == Details.Reading) 26.dp else 36.dp,
                    tween(420, easing = FastOutSlowInEasing),
                    label = "package-dialog-corners",
                )
                Surface(shape = RoundedCornerShape(corner), color = MaterialTheme.colorScheme.surfaceContainer) {
                    AnimatedContent(
                        targetState = shownState,
                        transitionSpec = {
                            if (initialState == Details.Reading || targetState == Details.Reading) {
                                (fadeIn(tween(220, delayMillis = 135)) togetherWith fadeOut(tween(110)))
                                    .using(SizeTransform(clip = true) { _, _ ->
                                        tween(420, easing = FastOutSlowInEasing)
                                    })
                            } else {
                                fadeIn(motion.defaultEffectsSpec()) togetherWith fadeOut(motion.defaultEffectsSpec())
                            }
                        },
                        contentAlignment = Alignment.Center,
                        contentKey = { it::class },
                        label = "package-details",
                    ) { state ->
                        if (state == Details.Reading) {
                            val label = stringResource(R.string.reading_package)
                            Box(
                                Modifier.size(112.dp).semantics { contentDescription = label },
                                contentAlignment = Alignment.Center,
                            ) { LoadingIndicator() }
                            return@AnimatedContent
                        }
                        Column(
                            Modifier.widthIn(max = 468.dp).fillMaxWidth()
                                .verticalScroll(rememberScrollState()).padding(22.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            if (queued > 0) Text(strings.getString(R.string.queue_remaining, queued), style = MaterialTheme.typography.labelMedium)
                            when (state) {
                                Details.Reading -> Unit
                                Details.ConvertAab -> {
                                    Text(strings.getString(R.string.aab_title), modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                                    Text(strings.getString(R.string.aab_help))
                                    Button(onClick = onOpenFiles, modifier = Modifier.fillMaxWidth()) { Text(strings.getString(R.string.choose_apks)) }
                                }
                                is Details.Password -> {
                                    val password = remember(state) { TextFieldState() }
                                    Text(strings.getString(R.string.apkv_password), modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                                    Text(state.file.name)
                                    OutlinedSecureTextField(
                                        state = password,
                                        label = { Text(strings.getString(R.string.archive_password)) },
                                        modifier = Modifier.fillMaxWidth().imePadding(),
                                        textObfuscationMode = TextObfuscationMode.Hidden,
                                        isError = state.rejected,
                                        supportingText = if (state.rejected) {
                                            { Text(strings.getString(R.string.bad_password)) }
                                        } else null,
                                    )
                                    Button(
                                        onClick = {
                                            onPassword(password.text.toString())
                                            password.edit { replace(0, length, "") }
                                        },
                                        enabled = password.text.isNotEmpty(),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) { Text(strings.getString(R.string.open_archive)) }
                                }
                                is Details.Failed -> {
                                    Glyph(R.drawable.ic_alert, tint = MaterialTheme.colorScheme.error)
                                    Text(strings.getString(R.string.package_unreadable), modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                                    Text(state.message, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                                    if (state.chooseFile) FilledTonalButton(onClick = onOpenFiles,
                                        modifier = Modifier.fillMaxWidth()) { Text(strings.getString(R.string.choose_again)) }
                                    Button(onClick = close, modifier = Modifier.fillMaxWidth()) { Text(strings.getString(R.string.close)) }
                                }
                                is Details.Ready -> ReadyDetails(
                                    state, installAllowed, close, { closeWith(onInstall) }, onInstallSettings, onSaveObb, onVariant,
                                        avatarOrigin, onAvatar,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReadyDetails(
    state: Details.Ready,
    installAllowed: Boolean,
    onClose: () -> Unit,
    onInstall: () -> Unit,
    onInstallSettings: () -> Unit,
    onSaveObb: () -> Unit,
    onVariant: (String?, Int?) -> Unit,
    avatarOrigin: AvatarAnchor?,
    onAvatar: (AvatarAnchor) -> Unit,
) {
    val strings = LocalContext.current
    val item = state.item
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Row(Modifier.detailArrival(0), horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        FlyingAvatar(item.icon, item.format, 64, avatarOrigin, onPosition = onAvatar)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Text(item.base.packageName, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
    Column(Modifier.detailArrival(45), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        DetailLine(strings.getString(R.string.file), item.source)
        DetailLine(strings.getString(R.string.version), item.base.versionName ?: item.base.versionCode.toString())
        DetailLine(strings.getString(R.string.apk_size), Formatter.formatShortFileSize(context, item.size))
        if (item.parts.size > 1) DetailLine(strings.getString(R.string.apk_parts), item.parts.size.toString())
    }
    state.upgrade?.let { UpgradeSummary(it) }
    if (item.variants != null) {
        val variants = item.variants
        if (variants.languages.isNotEmpty()) {
            VariantMenu(strings.getString(R.string.language), state.language?.let(::languageLabel) ?: strings.getString(R.string.as_device),
                listOf(null to strings.getString(R.string.as_device)) + variants.languages.map { it to languageLabel(it) }) {
                onVariant(it, state.density)
            }
        }
        if (variants.densityOptions.isNotEmpty()) {
            VariantMenu(strings.getString(R.string.density), state.density?.let { "$it dpi" } ?: strings.getString(R.string.as_device),
                listOf(null to strings.getString(R.string.as_device)) + variants.densityOptions.map { (label, dpi) -> dpi to "$label ($dpi dpi)" }) {
                onVariant(state.language, it)
            }
        }
    }
    if (item.obb.isNotEmpty()) {
        Text(
            strings.getString(R.string.obb_help),
            color = colors.onSurfaceVariant,
            style = MaterialTheme.typography.bodyMedium,
        )
        FilledTonalButton(onClick = onSaveObb, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (state.exporting) strings.getString(R.string.saving_obb) else strings.getString(R.string.save_obb))
        }
        state.exportMessage?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    }
    when (state.phase) {
        InstallPhase.WRITING -> {
            Text(strings.getString(R.string.preparing_install), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        InstallPhase.CONFIRMING -> Text(strings.getString(R.string.confirm_install), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        else -> Unit
    }
    state.detail?.let { message ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val failed = state.phase == InstallPhase.ERROR
            val tint = if (failed) colors.error else colors.primary
            Glyph(if (failed) R.drawable.ic_alert else R.drawable.ic_check, size = 20, tint = tint)
            Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = tint)
        }
    }
    if (!state.busy) {
        if (state.phase == InstallPhase.SUCCESS) {
            Button(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text(strings.getString(R.string.done)) }
        } else {
            if (installAllowed) {
                Button(onClick = onInstall, modifier = Modifier.fillMaxWidth().detailArrival(110)) { Text(strings.getString(R.string.install)) }
            } else {
                Text(strings.getString(R.string.install_help),
                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                Button(onClick = onInstallSettings, modifier = Modifier.fillMaxWidth().detailArrival(110)) {
                    Text(strings.getString(R.string.install_settings))
                }
            }
            TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text(strings.getString(R.string.close)) }
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun <T> VariantMenu(label: String, selected: String, options: List<Pair<T?, String>>, onSelect: (T?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.detailArrival(78)) {
        FilledTonalButton(onClick = { open = true }, modifier = Modifier.fillMaxWidth()) {
            Column { Text(label); Text(selected, style = MaterialTheme.typography.bodySmall) }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 320.dp)) {
            options.forEach { (value, title) ->
                DropdownMenuItem(text = { Text(title) }, onClick = { open = false; onSelect(value) })
            }
        }
    }
}

@Composable
private fun Modifier.detailArrival(delay: Int): Modifier {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val progress = animateFloatAsState(if (shown) 1f else 0f,
        tween(285, delayMillis = delay, easing = LinearOutSlowInEasing), label = "details-arrival")
    return graphicsLayer {
        alpha = progress.value
        translationY = 12.dp.toPx() * (1f - progress.value)
    }
}
