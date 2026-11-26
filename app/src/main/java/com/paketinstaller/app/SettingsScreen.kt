package com.paketinstaller.app

import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun SettingsScreen(
    preferences: PaketPreferences,
    installAllowed: Boolean,
    onChange: (PaketPreferences) -> Unit,
    onInstallPermission: () -> Unit,
    onSources: () -> Unit,
    onBack: () -> Unit,
    snackbar: SnackbarHostState,
) {
    val strings = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val linkHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()
    val openLinkError = stringResource(R.string.app_open_error)
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            PaketTopAppBar(title = { Text(strings.getString(R.string.settings)) }, navigationIcon = {
                IconButton(onClick = onBack) { Glyph(R.drawable.ic_back, strings.getString(R.string.back)) }
            })
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding), contentAlignment = Alignment.TopCenter) {
            Column(
                Modifier.widthIn(max = 620.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp).padding(top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SettingsHeading(strings.getString(R.string.appearance))
                SettingsGroup {
                    Text(strings.getString(R.string.theme), Modifier.padding(horizontal = 16.dp).padding(top = 14.dp),
                        style = MaterialTheme.typography.titleMedium)
                    FlowRow(
                        Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 12.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = mode == preferences.theme,
                                onClick = { if (mode != preferences.theme) onChange(preferences.copy(theme = mode)) },
                                shape = RoundedCornerShape(8.dp),
                                label = { Text(strings.getString(mode.label)) },
                            )
                        }
                    }
                    SettingsToggle("AMOLED", strings.getString(R.string.amoled_detail), preferences.amoled) {
                        onChange(preferences.copy(amoled = it))
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outlineVariant)
                    SettingsDropdown(strings.getString(R.string.accent), strings.getString(preferences.accent.label)) {
                        Accent.entries.forEach { accent ->
                            val tint = if (accent == Accent.MONET) colors.primary else Color(accent.rgb)
                            SettingsOption(strings.getString(accent.label), accent == preferences.accent, tint) {
                                if (accent != preferences.accent) onChange(preferences.copy(accent = accent))
                            }
                        }
                    }
                    if (preferences.accent == Accent.MONET) {
                        Text(if (Build.VERSION.SDK_INT >= 31) strings.getString(R.string.monet_detail)
                            else strings.getString(R.string.monet_fallback),
                            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                    }
                }
                SettingsGroup {
                    val systemLanguage = strings.getString(R.string.system_language)
                    SettingsDropdown(strings.getString(R.string.language), preferences.language.nativeName.ifEmpty { systemLanguage }) {
                        AppLanguage.entries.forEach { language ->
                            SettingsOption(language.nativeName.ifEmpty { systemLanguage }, language == preferences.language) {
                                onChange(preferences.copy(language = language))
                            }
                        }
                    }
                }
                Spacer(Modifier.height(2.dp))
                SettingsHeading(strings.getString(R.string.installation))
                SettingsGroup {
                    SettingsToggle(strings.getString(R.string.auto_next),
                        strings.getString(R.string.auto_next_detail), preferences.autoAdvance) {
                        onChange(preferences.copy(autoAdvance = it))
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outlineVariant)
                    SettingsToggle(strings.getString(R.string.haptics), strings.getString(R.string.haptics_detail), preferences.vibrateOnSuccess) {
                        onChange(preferences.copy(vibrateOnSuccess = it))
                    }
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outlineVariant)
                    SettingsToggle(strings.getString(R.string.avatar_success), strings.getString(R.string.avatar_detail),
                        preferences.avatarSuccess) { onChange(preferences.copy(avatarSuccess = it)) }
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.outlineVariant)
                    SettingsAction(strings.getString(R.string.install_permission),
                        if (installAllowed) strings.getString(R.string.allowed_android) else strings.getString(R.string.permission_needed), R.drawable.ic_download,
                        onInstallPermission)
                    SettingsAction(strings.getString(R.string.sources), strings.getString(R.string.sources_detail), R.drawable.ic_folder,
                        onSources)
                }
                SettingsGroup {
                    SettingsAction("GitHub", "FASTDROPX", R.drawable.ic_launch, onClick = {
                        try {
                            linkHandler.openUri("https://github.com/FASTDROPX")
                        } catch (_: IllegalArgumentException) {
                            scope.launch { snackbar.showSnackbar(openLinkError) }
                        }
                    }, showTrailingIcon = false)
                }
            }
        }
    }
}

@Composable
private fun SettingsHeading(title: String) {
    Text(title, Modifier.padding(horizontal = 6.dp).semantics { heading() },
        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()) {
        Column(content = content)
    }
}

@Composable
private fun SettingsDropdown(title: String, selected: String, content: @Composable ColumnScope.() -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val angle by animateFloatAsState(if (expanded) 0f else -90f, label = "settings-expansion")
    TextButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(selected, style = MaterialTheme.typography.bodySmall)
        }
        Box(Modifier.graphicsLayer { rotationZ = angle }) { Glyph(R.drawable.ic_chevron) }
    }
    AnimatedVisibility(expanded, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        Column(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 10.dp, vertical = 4.dp), content = content)
    }
}

@Composable
private fun SettingsOption(
    title: String, selected: Boolean, swatch: Color? = null, onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
            .background(if (selected) colors.secondaryContainer else Color.Transparent)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        if (swatch != null) Box(Modifier.size(18.dp).clip(CircleShape).background(swatch))
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (selected) Glyph(R.drawable.ic_check, size = 18, tint = colors.primary)
    }
}

@Composable
private fun SettingsToggle(
    title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
        .padding(horizontal = 16.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
private fun SettingsAction(
    title: String, detail: String, icon: Int, onClick: () -> Unit, showTrailingIcon: Boolean = true,
) {
    val colors = MaterialTheme.colorScheme
    Surface(onClick = onClick, color = colors.surfaceContainerLow, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Glyph(icon, tint = colors.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                Text(detail, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            if (showTrailingIcon) Glyph(R.drawable.ic_launch, size = 18, tint = colors.onSurfaceVariant)
        }
    }
}
