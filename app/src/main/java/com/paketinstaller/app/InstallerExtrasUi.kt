package com.paketinstaller.app

import android.graphics.Bitmap
import android.text.format.DateFormat
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Date

internal data class AvatarAnchor(val center: Offset, val width: Float)

@Composable
internal fun FlyingAvatar(
    bitmap: Bitmap?, format: PackageFormat, size: Int, origin: AvatarAnchor?,
    monochrome: Boolean = false, onPosition: (AvatarAnchor) -> Unit = {},
) {
    var local by remember { mutableStateOf<AvatarAnchor?>(null) }
    val fraction = remember { Animatable(if (origin == null) 1f else 0f) }
    val transform = remember(origin) { mutableStateOf<Pair<Offset, Float>?>(null) }
    LaunchedEffect(origin, local != null) {
        val target = local ?: return@LaunchedEffect
        if (origin == null) return@LaunchedEffect
        transform.value = (origin.center - target.center) to (origin.width / target.width).coerceIn(.45f, 1.6f)
        fraction.snapTo(0f)
        fraction.animateTo(1f, tween(310, easing = FastOutSlowInEasing))
    }
    Box(Modifier.size(size.dp).onGloballyPositioned { coordinates ->
        val bounds = coordinates.boundsInWindow(clipBounds = false)
        if (bounds.width > 0f) {
            val anchor = AvatarAnchor(bounds.center, bounds.width)
            local = anchor
            onPosition(anchor)
        }
    }.graphicsLayer {
        val (offset, scale) = transform.value ?: (Offset.Zero to 1f)
        val remaining = 1f - fraction.value
        translationX = offset.x * remaining
        translationY = offset.y * remaining
        scaleX = 1f + (scale - 1f) * remaining
        scaleY = scaleX
        alpha = if (origin != null && transform.value == null) 0f else 1f
    }) {
        AppAvatar(bitmap, format, size, monochrome)
    }
}

@Composable
internal fun VersionHistory(card: InstallCard, close: () -> Unit, open: (VersionEntry) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val date = remember(context) { DateFormat.getMediumDateFormat(context) }
    val strings = LocalContext.current
    Surface(shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(shape = MaterialTheme.shapes.large, color = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer) {
                Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    AppAvatar(card.icon, card.format, 46, card.monochrome)
                    Column(Modifier.weight(1f)) {
                        Text(strings.getString(R.string.versions), style = MaterialTheme.typography.titleLarge)
                        Text(card.displayTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Column(Modifier.heightIn(max = 390.dp).verticalScroll(rememberScrollState())) {
                if (card.versions.isEmpty()) Text(strings.getString(R.string.history_empty), Modifier.padding(12.dp))
                card.versions.forEachIndexed { index, version ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(Modifier.width(28.dp).height(78.dp)) {
                            Canvas(Modifier.fillMaxSize()) {
                                val mid = center.x
                                if (index > 0) drawLine(colors.outlineVariant, Offset(mid, 0f), Offset(mid, center.y), 3.dp.toPx())
                                if (index != card.versions.lastIndex) drawLine(colors.outlineVariant,
                                    Offset(mid, center.y), Offset(mid, size.height), 3.dp.toPx())
                                drawCircle(if (index == 0) colors.primary else colors.secondary, 6.dp.toPx())
                            }
                        }
                        Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                            Text(version.label, style = MaterialTheme.typography.titleMedium)
                            Text(date.format(Date(version.date)), style = MaterialTheme.typography.bodySmall)
                        }
                        if (version.sources.isNotEmpty()) {
                            TextButton(onClick = { open(version) }, modifier = Modifier.align(Alignment.CenterVertically)) {
                                Text(strings.getString(R.string.app_name))
                            }
                        }
                    }
                }
            }
            TextButton(onClick = close, modifier = Modifier.align(Alignment.End)) { Text(strings.getString(R.string.close)) }
        }
    }
}

@Composable
internal fun UpgradeSummary(upgrade: UpgradePreview) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
    val strings = LocalContext.current
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(strings.getString(upgrade.relation.label), style = MaterialTheme.typography.labelLarge)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(upgrade.currentVersion, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f, fill = false))
                Glyph(R.drawable.ic_forward, size = 21)
                Text(upgrade.candidateVersion, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f, fill = false))
            }
            Text(when (upgrade.signerMatch) {
                true -> strings.getString(R.string.signature_match)
                false -> strings.getString(R.string.signature_different)
                null -> strings.getString(R.string.signature_unknown)
            })
            if (upgrade.addedPermissions.isNotEmpty()) {
                Text(strings.getString(R.string.new_permissions), style = MaterialTheme.typography.labelLarge)
                upgrade.addedPermissions.forEach { permission ->
                    Text(permission, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
