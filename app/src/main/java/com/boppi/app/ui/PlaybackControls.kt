package com.boppi.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.boppi.app.R

@Composable
fun MusicProgress(value: Float, onValueChange: (Float) -> Unit, onFinished: () -> Unit,
    duration: Float, enabled: Boolean = true) {
    Slider(value = value.coerceIn(0f, duration.coerceAtLeast(1f)), onValueChange = onValueChange,
        onValueChangeFinished = onFinished, valueRange = 0f..duration.coerceAtLeast(1f),
        enabled = enabled)
}

@Composable
fun PlayPauseIcon(playing: Boolean, modifier: Modifier = Modifier) {
    if (playing) Icon(painterResource(R.drawable.ic_pause), "Pause", modifier)
    else Icon(Icons.Default.PlayArrow, "Play", modifier)
}

@Composable
fun PlaybackControls(playing: Boolean, onToggle: () -> Unit, onPrevious: () -> Unit,
    onNext: () -> Unit, enabled: Boolean = true) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onPrevious, enabled = enabled, modifier = Modifier.size(48.dp)) {
            Icon(painterResource(R.drawable.ic_skip_previous), "Previous track", Modifier.size(30.dp))
        }
        FilledIconButton(onClick = onToggle, enabled = enabled, modifier = Modifier.size(64.dp)) {
            PlayPauseIcon(playing, Modifier.size(36.dp))
        }
        IconButton(onClick = onNext, enabled = enabled, modifier = Modifier.size(48.dp)) {
            Icon(painterResource(R.drawable.ic_skip_next), "Next track", Modifier.size(30.dp))
        }
    }
}
