package com.paketinstaller.app

import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalContext

import android.graphics.Bitmap
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.res.painterResource
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.random.Random
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontFamily
import android.content.ClipData
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.*

internal val PastelGreen = Color(0xFFBFE5C8)

@Composable
private fun cardSuccessColors(icon: Bitmap? = null): Pair<Color, Color> {
    val darkFraction = LocalPaketDarkFraction.current
    var seed by remember(icon) { mutableStateOf<Color?>(null) }
    LaunchedEffect(icon) {
        seed = icon?.let { bitmap ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { avatarHue(bitmap) }
        }
    }
    val tint = seed
    val light = tint?.let { lerp(Color.White, it, .23f) } ?: Color(0xFFC2EFCB)
    val dark = tint?.let { lerp(Color(0xFF161517), it, .30f) } ?: Color(0xFF194C2A)
    val onLight = if (tint == null) Color(0xFF143B23) else Color(0xFF17171A)
    val onDark = when {
        tint == null -> Color(0xFFBCF2C7)
        dark.luminance() < .19f -> Color.White
        else -> Color(0xFF17171A)
    }
    return lerp(light, dark, darkFraction) to lerp(onLight, onDark, darkFraction)
}

@Composable
internal fun AppAvatar(
    bitmap: Bitmap?,
    format: PackageFormat,
    size: Int,
    monochrome: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val grayscale = remember { ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) }) }
    val shape = RoundedCornerShape(25)
    Box(
        Modifier.size(size.dp).clip(shape).then(
            if (bitmap == null || monochrome) Modifier.background(colors.surfaceContainerHigh) else Modifier,
        ),
        contentAlignment = Alignment.Center,
    ) {
        Crossfade(bitmap, animationSpec = tween(230), label = "app-avatar") { image ->
            if (image != null) {
                val icon = remember(image) { image.asImageBitmap() }
                Image(icon, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                    colorFilter = if (monochrome) grayscale else null)
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Glyph(if (format == PackageFormat.APK) R.drawable.ic_package else R.drawable.ic_archive,
                        size = (size * .48f).toInt(), tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun InstallCardRow(
    card: InstallCard,
    vibrateOnSuccess: Boolean,
    useIconColor: Boolean,
    onClick: (() -> Unit)?,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onHide: () -> Unit,
    onRetry: () -> Unit,
    onVersionHistory: () -> Unit,
    onExport: () -> Unit,
    onClean: (() -> Unit)?,
    avatarOrigin: AvatarAnchor?,
    onCelebrate: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val strings = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val complete = card.phase == CardPhase.INSTALLED
    val failed = card.phase == CardPhase.ERROR
    val terminal = complete || failed
    val motion = MaterialTheme.motionScheme
    val (successFill, successText) = cardSuccessColors(card.icon.takeIf { useIconColor && complete })
    val sweepColor = if (complete) successFill else colors.errorContainer
    val onDestination = if (failed) colors.onErrorContainer else successText
    val progress = animateFloatAsState(card.progress, tween(370, easing = LinearOutSlowInEasing), label = "install-progress")
    val fill = remember(card.id) { Animatable(if (terminal && card.successEvent == 0L) 1f else 0f) }
    val particles = remember(card.id) { Animatable(1f) }
    val sparks = remember(card.id) {
        val random = Random(card.id.hashCode())
        List(32) { i ->
            val x = (i % 8 + .15f + .7f * random.nextFloat()) / 8f
            val y = (i / 8 + .15f + .7f * random.nextFloat()) / 4f
            CardSpark(
                origin = Offset(x, y),
                drift = Offset((x - .5f) * 112f, (if (y < .5f) -1f else 1f) * (34f + 66f * random.nextFloat())),
                radius = 1.6f + 3.7f * random.nextFloat(),
                filled = i % 3 != 0,
            )
        }
    }
    val haptic = LocalHapticFeedback.current
    var menu by remember { mutableStateOf(false) }
    var animatedEvent by remember(card.id) { mutableLongStateOf(0) }
    var showEndLine by remember(card.id) { mutableStateOf(card.successEvent > 0) }
    val line = remember(card.id) { Animatable(if (terminal && card.successEvent == 0L) 0f else 1f) }
    val reveal = remember(card.id) { Animatable(if (failed) 0f else 1f) }
    val wave = remember(card.id) { Animatable(if (complete && card.successEvent == 0L) 0f else 1f) }
    LaunchedEffect(card.phase, if (card.successEvent > 0) card.successEvent else animatedEvent) {
        when {
            complete && card.successEvent > 0 && card.successEvent != animatedEvent -> {
                animatedEvent = card.successEvent
                onCelebrate()
                if (vibrateOnSuccess) haptic.performHapticFeedback(HapticFeedbackType.Confirm)
                showEndLine = true
                fill.snapTo(0f)
                line.snapTo(1f)
                wave.snapTo(1f)
                kotlinx.coroutines.coroutineScope {
                    launch { fill.animateTo(1f, tween(670, easing = LinearOutSlowInEasing)) }
                    launch { particles.snapTo(0f); particles.animateTo(1f, tween(860, easing = LinearEasing)) }
                    launch { wave.animateTo(0f, tween(400, easing = FastOutSlowInEasing)) }
                    launch {
                        delay(750)
                        line.animateTo(0f, tween(300, easing = FastOutSlowInEasing))
                        showEndLine = false
                    }
                }
            }
            terminal -> {
                if (failed) {
                    reveal.snapTo(0f)
                    fill.animateTo(1f, tween(670, easing = LinearOutSlowInEasing))
                } else fill.snapTo(1f)
                showEndLine = false
            }
            else -> {
                line.snapTo(1f)
                wave.snapTo(1f)
                showEndLine = false
                kotlinx.coroutines.coroutineScope {
                    launch { fill.animateTo(0f, tween(440, easing = FastOutSlowInEasing)) }
                    launch {
                        if (card.phase == CardPhase.STAGING || card.phase == CardPhase.CONFIRMING) {
                            reveal.animateTo(1f, tween(420, easing = LinearOutSlowInEasing))
                        }
                    }
                }
            }
        }
    }
    val active = card.phase == CardPhase.STAGING || card.phase == CardPhase.CONFIRMING
    val label = when (card.phase) {
        CardPhase.READING -> strings.getString(R.string.reading_package)
        CardPhase.READY -> strings.getString(R.string.ready)
        CardPhase.STAGING -> null
        CardPhase.CONFIRMING -> strings.getString(R.string.confirming)
        CardPhase.INSTALLED -> strings.getString(R.string.installed)
        CardPhase.ERROR -> card.message ?: strings.getString(R.string.install_failed)
    }
    val labelScale = if (complete) 1f + .12f * (1f - line.value) else 1f
    val foreground = if (terminal && fill.value >= .88f) onDestination else colors.onSurface
    val corner by animateDpAsState(if (failed) 28.dp else 46.dp, motion.defaultSpatialSpec(), label = "card-shape")
    val shape = RoundedCornerShape(corner)
    Box(modifier.fillMaxWidth().zIndex(if (particles.value < 1f) 1f else 0f)) {
        Surface(
            modifier = Modifier.fillMaxWidth().clip(shape).then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick)),
            shape = shape,
            color = colors.surfaceContainerHigh,
        ) {
            Box {
                Canvas(Modifier.matchParentSize()) {
                    clipRect(right = size.width * fill.value.coerceIn(0f, 1f)) { drawRect(sweepColor) }
                }
                Column(Modifier.animateContentSize(motion.defaultSpatialSpec())) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 86.dp).padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        FlyingAvatar(card.icon, card.format, 54, avatarOrigin, card.monochrome)
                        Column(Modifier.weight(1f).animateContentSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(card.displayTitle, color = foreground,
                                style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            AnimatedVisibility(active || showEndLine || (complete && card.successEvent > 0),
                                enter = expandVertically() + fadeIn(),
                                exit = shrinkVertically(tween(260), shrinkTowards = Alignment.Top) + fadeOut(tween(240))) {
                                LinearWavyProgressIndicator(
                                    progress = { progress.value.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth().drawWithContent {
                                        val hidden = size.width * (1f - line.value)
                                        clipRect(left = hidden, top = -size.height, right = size.width * reveal.value, bottom = size.height * 2f) {
                                            this@drawWithContent.drawContent()
                                        }
                                    },
                                    amplitude = { wave.value },
                                    stopSize = 0.dp,
                                    waveSpeed = if (complete) 0.dp else WavyProgressIndicatorDefaults.LinearDeterminateWavelength,
                                    color = if (complete && fill.value >= .88f) onDestination else colors.primary,
                                )
                            }
                            AnimatedVisibility(label != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                                Text(label.orEmpty(), Modifier.graphicsLayer {
                                    scaleX = labelScale
                                    scaleY = labelScale
                                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, .5f)
                                }.semantics { liveRegion = LiveRegionMode.Polite },
                                    style = MaterialTheme.typography.bodySmall, color = foreground)
                            }
                        }
                        if (failed) {
                            FilledTonalButton(
                                onClick = onRetry,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = colors.error, contentColor = colors.onError,
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) { Text(strings.getString(R.string.retry)) }
                        } else Box(Modifier.widthIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                            val morph = animateFloatAsState(if (complete) 1f else 0f,
                                tween(390, easing = FastOutSlowInEasing), label = "install-actions")
                            if (active || (complete && morph.value < 1f)) {
                                Text("${(progress.value.coerceIn(0f, 1f) * 100).roundToInt()}%",
                                    Modifier.graphicsLayer {
                                        alpha = (1f - morph.value * 1.7f).coerceIn(0f, 1f)
                                        scaleX = 1f - .45f * morph.value
                                        scaleY = scaleX
                                    }.then(if (complete) Modifier.clearAndSetSemantics {} else Modifier),
                                    style = MaterialTheme.typography.labelLarge)
                            }
                            if (complete) {
                                IconButton(onClick = { menu = true }) {
                                    Icon(
                                        painterResource(R.drawable.ic_more),
                                        stringResource(R.string.actions),
                                        modifier = Modifier.size(24.dp).graphicsLayer {
                                            val t = morph.value.coerceIn(0f, 1f)
                                            alpha = t
                                            scaleX = .4f + .6f * t
                                            scaleY = .1f + .9f * t
                                        },
                                        tint = foreground,
                                    )
                                }
                                DropdownMenu(
                                    expanded = menu, onDismissRequest = { menu = false },
                                    shape = RoundedCornerShape(26.dp), containerColor = colors.surfaceContainerHigh,
                                    modifier = Modifier.widthIn(min = 218.dp), shadowElevation = 8.dp,
                                ) {
                                    val entry = remember { Animatable(0f) }
                                    LaunchedEffect(menu) {
                                        if (menu) {
                                            entry.snapTo(0f)
                                            entry.animateTo(1f, tween(240, easing = LinearOutSlowInEasing))
                                        }
                                    }
                                    Column(Modifier.graphicsLayer {
                                        alpha = entry.value
                                        translationY = -12.dp.toPx() * (1f - entry.value)
                                    }) {
                                        DropdownMenuItem(text = { Text(strings.getString(R.string.open)) }, leadingIcon = { Glyph(R.drawable.ic_launch) },
                                            onClick = { menu = false; onOpen() })
                                        DropdownMenuItem(text = { Text(strings.getString(R.string.edit_card)) }, leadingIcon = { Glyph(R.drawable.ic_sources) },
                                            onClick = { menu = false; onEdit() })
                                        DropdownMenuItem(text = { Text(strings.getString(R.string.versions)) }, leadingIcon = { Glyph(R.drawable.ic_archive) },
                                            onClick = { menu = false; onVersionHistory() })
                                        DropdownMenuItem(text = { Text(strings.getString(R.string.export)) }, leadingIcon = { Glyph(R.drawable.ic_download) },
                                            onClick = { menu = false; onExport() })
                                        if (onClean != null) DropdownMenuItem(text = { Text(strings.getString(R.string.clean_installers)) },
                                            onClick = { menu = false; onClean() })
                                        HorizontalDivider(Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                                        DropdownMenuItem(text = { Text(if (card.hidden) strings.getString(R.string.show) else strings.getString(R.string.hide)) },
                                            leadingIcon = { Glyph(R.drawable.ic_visibility_off) }, onClick = { menu = false; onHide() })
                                        DropdownMenuItem(text = { Text(strings.getString(R.string.delete), color = colors.error) },
                                            leadingIcon = { Glyph(R.drawable.ic_delete, tint = colors.error) },
                                            onClick = { menu = false; onDelete() })
                                    }
                                }
                            }
                        }
                    }
                    AnimatedVisibility(failed, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp)) {
                            ErrorLog(card.errorLog ?: card.message.orEmpty(), foreground, Modifier.fillMaxWidth())
                            androidx.compose.material3.TextButton(
                                onClick = onDismissError,
                                modifier = Modifier.align(Alignment.End),
                            ) {
                                Text(stringResource(R.string.dismiss_failed_card), color = foreground)
                            }
                        }
                    }
                }
            }
        }
        Canvas(Modifier.matchParentSize()) {
            val phase = particles.value.coerceIn(0f, 1f)
            if (phase >= 1f) return@Canvas
            val travel = LinearOutSlowInEasing.transform(phase)
            val fade = (1f - phase) / .6f
            val alpha = fade.coerceIn(0f, 1f) * (.62f + .38f * travel)
            sparks.forEachIndexed { i, spark ->
                val origin = Offset(size.width * spark.origin.x, size.height * spark.origin.y)
                val drift = Offset(spark.drift.x.dp.toPx(), spark.drift.y.dp.toPx())
                drawCircle(
                    color = if (i % 2 == 0) colors.primary else successText,
                    radius = spark.radius.dp.toPx(),
                    center = origin + drift * travel,
                    alpha = alpha,
                    style = if (spark.filled) androidx.compose.ui.graphics.drawscope.Fill else Stroke(1.dp.toPx()),
                )
            }
        }
    }
}

private data class CardSpark(val origin: Offset, val drift: Offset, val radius: Float, val filled: Boolean)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ScanPill(index: IndexState) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(index.loading) {
        if (index.loading) {
            delay(170)
            shown = true
        } else if (shown) {
            delay(520)
            shown = false
        }
    }
    val progress = animateFloatAsState(index.progress, tween(320, easing = LinearOutSlowInEasing), label = "scan-progress")
    val sweep = animateFloatAsState(if (!index.loading && index.issue == null) 1f else 0f,
        tween(490, easing = LinearOutSlowInEasing), label = "scan-color")
    val morph = animateIntAsState(if (index.loading) 22 else 34, label = "scan-shape")
    val (green, onGreen) = cardSuccessColors()
    val colors = MaterialTheme.colorScheme
    AnimatedVisibility(shown, enter = slideInVertically { -it } + expandVertically() + fadeIn(),
        exit = slideOutVertically { -it } + shrinkVertically() + fadeOut()) {
        Surface(shape = RoundedCornerShape(morph.value.dp), color = colors.primaryContainer, modifier = Modifier.fillMaxWidth()) {
            Box {
                Canvas(Modifier.matchParentSize()) {
                    clipRect(right = size.width * sweep.value) { drawRect(green) }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    LinearWavyProgressIndicator(progress = { progress.value }, modifier = Modifier.weight(1f),
                        amplitude = { if (index.loading) 1f else 0f }, stopSize = 0.dp, color = if (sweep.value >= .65f) onGreen else colors.primary)
                    Text("${(progress.value * 100).roundToInt()}%", style = MaterialTheme.typography.labelLarge,
                        color = if (sweep.value >= .8f) onGreen else colors.onPrimaryContainer)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CopyGlyph(copied: Boolean) {
    val progress = animateFloatAsState(
        if (copied) 1f else 0f, tween(300, easing = FastOutSlowInEasing), label = "copy-log",
    )
    val morph = remember {
        val page = RoundedPolygon(
            vertices = floatArrayOf(8.3f, 7.8f, 20.3f, 7.8f, 20.3f, 21f, 8.3f, 21f),
            rounding = CornerRounding(2.65f),
        )
        val check = RoundedPolygon(
            vertices = floatArrayOf(3f, 12.3f, 5f, 10.3f, 9.6f, 14.8f,
                19.3f, 5f, 21.5f, 7.2f, 9.6f, 19.2f),
            rounding = CornerRounding(1f),
        )
        Morph(page, check)
    }
    val path = remember { Path() }
    val description = stringResource(if (copied) R.string.copied else R.string.copy_log)
    Box(Modifier.size(22.dp).semantics { contentDescription = description }) {
        Icon(painterResource(R.drawable.ic_copy), null, Modifier.matchParentSize().graphicsLayer {
            alpha = (1f - progress.value / .21f).coerceIn(0f, 1f)
        }, tint = Color.White)
        Canvas(Modifier.matchParentSize()) {
            val t = progress.value.coerceIn(0f, 1f)
            val visible = minOf(t / .21f, (1f - t) / .2f).coerceIn(0f, 1f)
            if (visible > 0f) {
                morph.toPath(t, path)
                scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero) {
                    drawPath(path, lerp(Color.White, PastelGreen, t), alpha = visible)
                }
            }
        }
        Icon(painterResource(R.drawable.ic_check), null, Modifier.matchParentSize().graphicsLayer {
            alpha = ((progress.value - .8f) / .2f).coerceIn(0f, 1f)
        }, tint = PastelGreen)
    }
}

@Composable
private fun ErrorLog(log: String, foreground: Color, modifier: Modifier = Modifier) {
    val strings = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val rotation by animateFloatAsState(if (expanded) 180f else 0f, label = "log-chevron")
    LaunchedEffect(copied) {
        if (copied) {
            delay(3000)
            copied = false
        }
    }
    Column(modifier) {
        val buttonColor = lerp(MaterialTheme.colorScheme.errorContainer, Color.Black, .17f)
        Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(buttonColor).clickable { expanded = !expanded }
            .heightIn(min = 48.dp).padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(strings.getString(R.string.error_log), Modifier.weight(1f), color = foreground, style = MaterialTheme.typography.labelLarge)
            Box(Modifier.graphicsLayer { rotationZ = rotation }) {
                Glyph(R.drawable.ic_chevron, if (expanded) strings.getString(R.string.collapse_log) else strings.getString(R.string.expand_log), tint = foreground)
            }
        }
        AnimatedVisibility(expanded, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Surface(modifier = Modifier.padding(top = 9.dp), shape = MaterialTheme.shapes.medium,
                color = Color(0xFF27252B), contentColor = Color.White) {
                Row(Modifier.fillMaxWidth().padding(start = 12.dp), verticalAlignment = Alignment.Top) {
                    Text(log, Modifier.weight(1f).heightIn(max = 180.dp).verticalScroll(rememberScrollState())
                        .padding(vertical = 12.dp), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall)
                    IconButton(onClick = {
                        scope.launch {
                            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(strings.getString(R.string.error_log), log)))
                            copied = true
                        }
                    }) {
                        CopyGlyph(copied)
                    }
                }
            }
        }
    }
}

private fun avatarHue(bitmap: Bitmap): Color? {
    if (bitmap.isRecycled || bitmap.config == Bitmap.Config.HARDWARE) return null
    val weights = FloatArray(24)
    val hsv = FloatArray(3)
    for (y in 0 until 20) for (x in 0 until 20) {
        val pixel = bitmap.getPixel(x * bitmap.width / 20, y * bitmap.height / 20)
        if (android.graphics.Color.alpha(pixel) < 180) continue
        android.graphics.Color.colorToHSV(pixel, hsv)
        if (hsv[1] >= .23f && hsv[2] >= .22f) {
            weights[(hsv[0] / 15).toInt().coerceIn(weights.indices)] += hsv[1] * hsv[2]
        }
    }
    val strongest = weights.indices.maxBy { weights[it] }
    return if (weights[strongest] == 0f) null else Color.hsv(strongest * 15f + 7.5f, .62f, .90f)
}
