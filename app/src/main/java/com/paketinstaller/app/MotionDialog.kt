package com.paketinstaller.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider

@Composable
internal fun <T : Any> MotionDialog(value: T?, onDismiss: () -> Unit, content: @Composable (T) -> Unit) {
    val visibility = remember { MutableTransitionState(false) }
    var previous by remember { mutableStateOf<T?>(null) }
    SideEffect {
        if (value != null) previous = value
        else if (visibility.isIdle && !visibility.currentState) previous = null
        visibility.targetState = value != null
    }
    val shown = value ?: previous ?: return
    if (value == null && !visibility.currentState && !visibility.targetState) return

    Dialog(onDismissRequest = onDismiss) {
        val dim by animateFloatAsState(if (visibility.targetState) .32f else 0f,
            tween(if (visibility.targetState) 245 else 165), label = "dialog-scrim")
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.setWindowAnimations(0)
            window?.setDimAmount(dim)
        }
        AnimatedVisibility(
            visibleState = visibility,
            enter = fadeIn(tween(220)) + scaleIn(tween(245), initialScale = .95f) +
                slideInVertically(tween(245)) { it / 14 },
            exit = fadeOut(tween(165)) + scaleOut(tween(165), targetScale = .97f) +
                slideOutVertically(tween(165)) { it / 18 },
        ) {
            content(shown)
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun ConfirmCardAction(
    title: String,
    message: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainer) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Text(message, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                TextButton(onClick = onConfirm) { Text(confirm, color = colors.error) }
            }
        }
    }
}
