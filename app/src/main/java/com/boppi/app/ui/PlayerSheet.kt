package com.boppi.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.painterResource
import com.boppi.app.R
import com.boppi.app.playback.PlaybackState

@Composable
fun PlayerSheet(track: MusicTrack, state: PlaybackState, inRoom: Boolean,
    onToggle: () -> Unit, onPrevious: () -> Unit, onNext: () -> Unit,
    onSeek: (Long) -> Unit, onQueue: () -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (inRoom) "LISTENING TOGETHER" else "YOUR MUSIC", color = MaterialTheme.colorScheme.primary,
            style = MaterialTheme.typography.labelMedium)
        TrackArtwork(track, Modifier.fillMaxWidth().height(210.dp))
        Text(track.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(track.artist, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        var dragged by remember { mutableStateOf<Float?>(null) }
        MusicProgress(value = dragged ?: state.position.coerceAtMost(state.duration).toFloat(),
            onValueChange = { dragged = it },
            onFinished = { dragged?.let { onSeek(it.toLong()) }; dragged = null },
            duration = state.duration.toFloat(), enabled = state.duration > 0)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime((dragged?.toLong() ?: state.position)), style = MaterialTheme.typography.bodySmall)
            Text(formatTime(state.duration), style = MaterialTheme.typography.bodySmall)
        }
        PlaybackControls(state.playing, onToggle, onPrevious, onNext)
        IconButton(onClick = onQueue, modifier = Modifier.align(Alignment.End).size(48.dp)) {
            Icon(painterResource(R.drawable.ic_queue), if (inRoom) "Open shared queue" else "Open library queue")
        }
    }
}

private fun formatTime(ms: Long): String = "${ms.coerceAtLeast(0) / 60_000}:${((ms.coerceAtLeast(0) / 1_000) % 60).toString().padStart(2, '0')}"
