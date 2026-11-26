package com.paketinstaller.app

import androidx.compose.ui.platform.LocalContext

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun CardEditor(
    card: InstallCard,
    onClose: () -> Unit,
    onReadIcon: suspend (Uri) -> Bitmap?,
    onSave: (String, Boolean, Bitmap?) -> Unit,
    onShortcut: (String, Boolean, Bitmap?) -> Unit,
) {
    val strings = LocalContext.current
    var title by rememberSaveable(card.id) { mutableStateOf(card.displayTitle) }
    var mono by rememberSaveable(card.id) { mutableStateOf(card.monochrome) }
    var icon by remember(card.id) { mutableStateOf<Bitmap?>(null) }
    var reading by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            reading = true
            issue = null
            try {
                val bitmap = onReadIcon(uri)
                if (bitmap == null) issue = strings.getString(R.string.open_image_error) else icon = bitmap
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                issue = strings.getString(R.string.open_image_error)
            } finally {
                reading = false
            }
        }
    }
    Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState()).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(strings.getString(R.string.edit_card), Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AppAvatar(icon ?: card.icon, card.format, 66, mono)
                FilledTonalButton(onClick = { picker.launch(arrayOf("image/*")) }, enabled = !reading) {
                    Text(if (reading) strings.getString(R.string.reading) else strings.getString(R.string.replace_icon))
                }
            }
            AnimatedVisibility(issue != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Text(issue.orEmpty(), color = MaterialTheme.colorScheme.error)
            }
            OutlinedTextField(value = title, onValueChange = { title = it.take(100) }, singleLine = true,
                label = { Text(strings.getString(R.string.name)) }, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(strings.getString(R.string.monochrome), Modifier.weight(1f))
                Switch(checked = mono, onCheckedChange = { mono = it })
            }
            Text(strings.getString(R.string.shortcut_help),
                style = MaterialTheme.typography.bodySmall)
            FilledTonalButton(onClick = { onShortcut(title, mono, icon) }, enabled = !reading,
                modifier = Modifier.fillMaxWidth()) { Text(strings.getString(R.string.add_home)) }
            Button(onClick = { onSave(title, mono, icon) }, enabled = !reading, modifier = Modifier.fillMaxWidth()) {
                Text(strings.getString(R.string.save))
            }
            TextButton(onClick = onClose, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text(strings.getString(R.string.cancel)) }
        }
    }
}
