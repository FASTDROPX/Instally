package com.paketinstaller.app

import androidx.compose.ui.platform.LocalContext

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun WelcomeScreen(
    storage: Boolean,
    install: Boolean,
    onStorage: () -> Unit,
    onInstallSettings: () -> Unit,
    onContinue: () -> Unit,
) {
    val strings = LocalContext.current
    var step by rememberSaveable { mutableIntStateOf(0) }
    var finishing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val motion = MaterialTheme.motionScheme
    val colors = MaterialTheme.colorScheme
    val progress = remember { Animatable(0f) }
    val allowed = if (step == 0) storage else install
    LaunchedEffect(step, allowed) {
        if (!finishing) progress.animateTo(if (step == 0) {
            if (allowed) .42f else .18f
        } else if (allowed) .87f else .65f, tween(360, easing = LinearOutSlowInEasing))
    }
    val next = {
        if (step == 0) step = 1 else if (!finishing) {
            finishing = true
            scope.launch {
                progress.animateTo(1f, tween(340, easing = LinearOutSlowInEasing))
                onContinue()
            }
        }
    }
    Box(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 24.dp), contentAlignment = Alignment.Center) {
        BoxWithConstraints(Modifier.widthIn(max = 500.dp).fillMaxSize()) {
            val compact = maxHeight < 570.dp
            Column(Modifier.fillMaxSize().padding(vertical = if (compact) 8.dp else 22.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(strings.getString(R.string.app_name), style = MaterialTheme.typography.titleLarge)
                    Surface(color = colors.secondaryContainer, shape = RoundedCornerShape(24.dp)) {
                        Text(strings.getString(R.string.welcome_step, step + 1), Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                            style = MaterialTheme.typography.labelLarge)
                    }
                }
                AnimatedContent(
                    targetState = step,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    transitionSpec = {
                        (slideInVertically(motion.defaultSpatialSpec()) { it / 10 } +
                            scaleIn(motion.defaultSpatialSpec(), initialScale = .94f) + fadeIn(tween(220, 45))) togetherWith
                            (slideOutVertically(motion.defaultSpatialSpec()) { -it / 12 } +
                                scaleOut(tween(180), targetScale = .97f) + fadeOut(tween(150)))
                    },
                    label = "welcome-permission",
                ) { page ->
                    val files = page == 0
                    val granted = if (files) storage else install
                    val container = if (files) colors.primaryContainer else colors.tertiaryContainer
                    val content = if (files) colors.onPrimaryContainer else colors.onTertiaryContainer
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                            .padding(top = if (compact) 12.dp else 24.dp, bottom = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(if (compact) 11.dp else 20.dp),
                    ) {
                        Surface(shape = MaterialTheme.shapes.extraLarge, color = container, contentColor = content) {
                            Column(Modifier.fillMaxWidth().padding(if (compact) 18.dp else 24.dp),
                                verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 20.dp)) {
                                Row(Modifier.fillMaxWidth().heightIn(min = if (compact) 70.dp else 150.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    WelcomeMark(files, granted, if (compact) 66 else 110)
                                    Column(horizontalAlignment = if (files) Alignment.End else Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                        if (files) {
                                            WelcomeBadge("APK", colors.surface.copy(alpha = .66f))
                                            WelcomeBadge("XAPK", colors.surface.copy(alpha = .54f))
                                            if (!compact) WelcomeBadge("APKS", colors.surface.copy(alpha = .46f))
                                        } else {
                                            WelcomeBadge(strings.getString(R.string.app_name), colors.surface.copy(alpha = .64f))
                                            Glyph(R.drawable.ic_chevron, size = 20)
                                            WelcomeBadge("Android", colors.surface.copy(alpha = .52f))
                                        }
                                    }
                                }
                                Text(if (files) strings.getString(R.string.files_access) else strings.getString(R.string.install_permission),
                                    Modifier.semantics { heading() }, style = if (compact) MaterialTheme.typography.headlineSmall
                                        else MaterialTheme.typography.headlineLarge)
                            }
                        }
                        Text(if (files) strings.getString(R.string.welcome_files)
                            else strings.getString(R.string.welcome_install),
                            Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodyLarge,
                            color = colors.onSurfaceVariant)
                    }
                }
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearWavyProgressIndicator(
                        progress = { progress.value },
                        modifier = Modifier.fillMaxWidth().padding(bottom = if (compact) 8.dp else 14.dp),
                        amplitude = { 1f - (progress.value - .75f).coerceIn(0f, .25f) * 4f }, stopSize = 0.dp)
                    Button(
                        onClick = if (allowed) next else if (step == 0) onStorage else onInstallSettings,
                        enabled = !finishing,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
                    ) {
                        Text(if (allowed) { if (step == 0) strings.getString(R.string.continue_action) else strings.getString(R.string.done) } else strings.getString(R.string.open_settings))
                    }
                    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
                        if (!allowed) TextButton(onClick = next, enabled = !finishing) { Text(strings.getString(R.string.skip)) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WelcomeMark(files: Boolean, granted: Boolean, size: Int) {
    val colors = MaterialTheme.colorScheme
    val motion = MaterialTheme.motionScheme
    val outline = remember(files) { Morph(if (files) MaterialShapes.Cookie9Sided else MaterialShapes.Gem, MaterialShapes.Pill) }
    val path = remember { Path() }
    val t by animateFloatAsState(if (granted) 1f else 0f, motion.defaultSpatialSpec(), label = "permission-mark")
    val foreground = if (files) colors.onPrimary else colors.onTertiary
    val fill = if (files) colors.primary else colors.tertiary
    Box(Modifier.size(size.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            outline.toPath(t.coerceIn(0f, 1f), path)
            scale(this.size.width, this.size.height, pivot = Offset.Zero) { drawPath(path, fill) }
        }
        AnimatedContent(granted, transitionSpec = {
            (scaleIn(initialScale = .6f) + fadeIn()) togetherWith (scaleOut(targetScale = .7f) + fadeOut())
        }, label = "permission-symbol") { good ->
            Glyph(if (good) R.drawable.ic_check else if (files) R.drawable.ic_folder else R.drawable.ic_download,
                size = (size * .46f).toInt(), tint = foreground)
        }
    }
}

@Composable
private fun WelcomeBadge(title: String, color: androidx.compose.ui.graphics.Color) {
    Surface(color = color, contentColor = MaterialTheme.colorScheme.onSurface, shape = RoundedCornerShape(24.dp)) {
        Text(title, Modifier.padding(horizontal = 14.dp, vertical = 7.dp), style = MaterialTheme.typography.labelLarge)
    }
}
