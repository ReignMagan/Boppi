package com.boppi.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.boppi.app.R

data class MusicTrack(
    val id: String,
    val title: String,
    val artist: String,
    val shared: Boolean,
    val tint: Color,
    val sample: Boolean = true
)

val sampleTracks = listOf(
    MusicTrack("sample-1", "Midnight Bloom", "Mira Sol", false, Color(0xFF7155B8)),
    MusicTrack("sample-2", "Soft Focus", "Nico Vale", true, Color(0xFFB86F9C)),
    MusicTrack("sample-3", "Sunday Drive", "The Coastline", false, Color(0xFF557E91))
)

@Composable
fun HomeScreen(
    onSettings: () -> Unit,
    onAddMusic: () -> Unit,
    onStartJam: () -> Unit,
    onTrack: (String) -> Unit,
    tracks: List<MusicTrack> = sampleTracks,
    signedIn: Boolean = false,
    loading: Boolean = false
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(
                painter = painterResource(R.drawable.boppi_logo),
                contentDescription = "Boppi logo",
                modifier = Modifier.size(46.dp).clip(RoundedCornerShape(14.dp))
            )
            Text("Boppi", Modifier.padding(start = 10.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onSettings) {
                Icon(Icons.Default.Settings, contentDescription = "Settings")
            }
        }
        Text("Your music, your people.", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "Keep your own songs close. Bring your people along.",
            modifier = Modifier.padding(top = 6.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodyLarge
        )
        Row(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            QuickAction("Add music", "From your device", Icons.Default.Add, onAddMusic, Modifier.weight(1f))
            QuickAction("Start a jam", "Listen together", Icons.Default.PlayArrow, onStartJam, Modifier.weight(1f))
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(if (signedIn) "Recently added" else "Try the preview", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            if (!signedIn) Text("SAMPLE", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
        }
        if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (tracks.isEmpty() && !loading) Text("Add your first MP3 to start your collection.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        tracks.forEach { TrackRow(it, onClick = { onTrack(it.id) }) }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun QuickAction(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit, modifier: Modifier) {
    Card(
        modifier = modifier.height(108.dp).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        shape = RoundedCornerShape(22.dp)
    ) {
        Column(Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            Column {
                Text(title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onPrimaryContainer, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = .75f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun SearchScreen(onTrack: (String) -> Unit, tracks: List<MusicTrack> = sampleTracks) {
    var query by remember { mutableStateOf("") }
    val matches = tracks.filter { "${it.title} ${it.artist}".contains(query.trim(), ignoreCase = true) }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Text("Search", Modifier.padding(top = 22.dp, bottom = 14.dp), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 15.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        if (query.isEmpty()) Text("Songs or artists", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        inner()
                    }
                )
            }
        }
        Text("YOUR LIBRARIES", Modifier.padding(top = 24.dp, bottom = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        if (matches.isEmpty()) {
            Text("No matches yet", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text("Try another song or artist name.", Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                matches.forEach { TrackRow(it, onClick = { onTrack(it.id) }) }
            }
        }
    }
}

@Composable
fun LibraryScreen(onTrack: (String) -> Unit, onAddMusic: () -> Unit,
    libraryTracks: List<MusicTrack> = sampleTracks, loading: Boolean = false,
    error: String? = null, onRetry: () -> Unit = {},
    onDelete: (String) -> Unit = {}, unfinished: List<com.boppi.app.data.LibraryTrack> = emptyList(),
    sharing: @Composable () -> Unit = {}, playlists: (@Composable (Modifier) -> Unit)? = null) {
    var section by rememberSaveable { mutableStateOf("My music") }
    val sharedOnly = section == "Shared"
    val tracks = libraryTracks.filter { it.shared == sharedOnly }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Text("Your library", Modifier.padding(top = 22.dp), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Your collection, plus songs shared with you.", Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.padding(top = 16.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = section == "My music", onClick = { section = "My music" }, label = { Text("My music") })
            FilterChip(selected = sharedOnly, onClick = { section = "Shared" }, label = { Text("Shared") })
            if (playlists != null) FilterChip(selected = section == "Playlists", onClick = { section = "Playlists" }, label = { Text("Playlists") })
        }
        if (section == "Playlists" && playlists != null) playlists(Modifier.weight(1f))
        else Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            TextButton(onClick = onRetry, enabled = !loading) { Text("Refresh") }
            if (!sharedOnly) {
                OutlinedButton(onClick = onAddMusic, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text("Add music", Modifier.padding(start = 8.dp))
                }
            }
            Text(if (sharedOnly) "Shared with you" else "Recently added", Modifier.padding(top = 20.dp, bottom = 8.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            if (loading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text("Loading your music…")
            }
            error?.let {
                Text(it, color = MaterialTheme.colorScheme.error)
                OutlinedButton(onClick = onRetry) { Text("Retry") }
            }
            if (tracks.isEmpty() && !loading) {
                Text(if (sharedOnly) "No shared music yet. Join a library with an invitation." else "Add your first MP3 to start your collection.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else tracks.forEach { track -> TrackRow(track, onClick = { onTrack(track.id) },
                onDelete = if (!track.sample && !track.shared) ({ onDelete(track.id) }) else null) }
            if (!sharedOnly && unfinished.isNotEmpty()) {
                Text("Unfinished uploads", Modifier.padding(top = 20.dp), style = MaterialTheme.typography.titleLarge)
                Text("Remove an unfinished upload to release its reserved storage.")
                unfinished.forEach { pending ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(pending.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { onDelete(pending.id) }) { Text("Remove") }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
            sharing()
        }
    }
}

@Composable
fun JamScreen(onCreate: () -> Unit, onJoin: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Text("Jam together", Modifier.padding(top = 22.dp), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Listen in sync with one shared queue.", Modifier.padding(top = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Card(
            Modifier.fillMaxWidth().padding(top = 22.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(24.dp)
        ) {
            Column(Modifier.padding(20.dp)) {
                Text("One queue. Everyone's say.", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text(
                    "Make a private room for two or invite a group. Friends can add songs and share the same controls.",
                    Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(onClick = onCreate, modifier = Modifier.fillMaxWidth().padding(top = 18.dp)) { Text("Create a jam") }
                FilledTonalButton(onClick = onJoin, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) { Text("Join with invite") }
            }
        }
        Text("Jams are not connected yet", Modifier.padding(top = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun SettingsScreen(darkTheme: Boolean, onThemeChanged: (Boolean) -> Unit, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
            Text("Settings", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
        Text("APPEARANCE", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        Card(Modifier.fillMaxWidth().padding(top = 8.dp), shape = RoundedCornerShape(20.dp)) {
            Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (darkTheme) "Dark theme" else "Light theme", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Choose the look that feels right.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = darkTheme, onCheckedChange = onThemeChanged)
            }
        }
        AccountPanel()
        Text("ABOUT BOPPI", Modifier.padding(top = 26.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
        Text(
            "Your MP3 uploads are private unless you share a library or add a track to a jam. Signed-out browsing shows samples. Shared playback uses an internet connection.",
            Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun TrackRow(track: MusicTrack, onClick: () -> Unit, onDelete: (() -> Unit)? = null) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TrackArtwork(track, Modifier.size(54.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
            Text("${track.artist}  ·  ${if (track.sample) "Sample" else "Your music"}", maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete") }
        Icon(Icons.Default.PlayArrow, contentDescription = if (track.sample) "Open ${track.title} preview" else "Play ${track.title}", tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(6.dp))
    }
}

@Composable
fun TrackArtwork(track: MusicTrack, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(14.dp)).background(track.tint), contentAlignment = Alignment.Center) {
        Text("♫", color = Color.White.copy(alpha = .9f), fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun MiniPlayer(track: MusicTrack, previewPlaying: Boolean, onOpen: () -> Unit, loading: Boolean = false, onToggle: (() -> Unit)? = null) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(20.dp),
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp).clickable(onClick = onOpen)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TrackArtwork(track, Modifier.size(42.dp))
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                Text(if (track.sample) "Sample preview" else if (loading) "Buffering..." else if (previewPlaying) "Playing · ${track.artist}" else "Paused · ${track.artist}", maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            if (onToggle != null) IconButton(onClick = onToggle) { PlayPauseIcon(previewPlaying) }
            else Icon(Icons.Default.PlayArrow, contentDescription = "Open player preview", tint = MaterialTheme.colorScheme.primary)
        }
    }
}
