package com.boppi.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun NowPlayingPreview(
    track: MusicTrack,
    previewPlaying: Boolean,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onQueue: () -> Unit
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Surface(
            color = track.tint,
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(250.dp)
        ) {
            androidx.compose.foundation.layout.Box(contentAlignment = Alignment.Center) {
                androidx.compose.material3.Text("♫", color = androidx.compose.ui.graphics.Color.White, style = MaterialTheme.typography.displayLarge)
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(track.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(track.artist, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onQueue) { androidx.compose.material3.Text("Queue") }
        }
        Text("Preview controls only · audio is not connected", Modifier.padding(top = 14.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = onToggle) { androidx.compose.material3.Text(if (previewPlaying) "Pause control" else "Play control") }
            TextButton(onClick = onNext) { androidx.compose.material3.Text("Next ›") }
        }
        Spacer(Modifier.height(4.dp))
    }
}
