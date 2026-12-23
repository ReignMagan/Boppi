package com.boppi.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.boppi.app.data.LibraryState

@Composable
fun UploadDialog(state: LibraryState, onDismiss: () -> Unit, onUpload: (String, String) -> Unit) {
    val file = state.prepared ?: return
    var title by rememberSaveable(file.id) { mutableStateOf(file.title) }
    var artist by rememberSaveable(file.id) { mutableStateOf(file.artist) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to your library") },
        text = {
            Column {
                Text("Private MP3 · ${"%.1f".format(file.file.length() / 1048576.0)} MiB")
                OutlinedTextField(value = title, onValueChange = { title = it.take(200) }, label = { Text("Title") }, enabled = state.stage == null, singleLine = true)
                OutlinedTextField(value = artist, onValueChange = { artist = it.take(200) }, label = { Text("Artist") }, enabled = state.stage == null, singleLine = true)
                state.stage?.let {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 12.dp))
                    Text(it, Modifier.padding(top = 8.dp))
                }
                state.error?.let { Text(it) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onUpload(title, artist) }, enabled = state.stage == null && title.isNotBlank() && artist.isNotBlank()) {
                Text(if (state.stage != null) "Uploading..." else if (state.error != null) "Retry upload" else "Upload MP3")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = state.stage == null) { Text("Cancel") } }
    )
}
