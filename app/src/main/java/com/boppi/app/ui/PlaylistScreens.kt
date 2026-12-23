package com.boppi.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.boppi.app.R
import com.boppi.app.data.*

@Composable
fun PlaylistBrowser(
    vm: PlaylistViewModel, ownTracks: List<LibraryTrack>, onPlay: (List<String>, String) -> Unit,
    onAddToJam: ((PlaylistDetail) -> Unit)? = null, roomRemaining: Int? = null,
    busy: Boolean = false, modifier: Modifier = Modifier, completedVersion: Long = 0,
    addedPlaylistId: String? = null, addError: String? = null
) {
    val state by vm.state.collectAsState()
    var editor by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<PlaylistDetail?>(null) }
    LaunchedEffect(state.userId) { editor = false; creating = false; renaming = false; deleting = false; review = null }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PlaylistHeader(state, vm)
        PlaylistMessages(state, vm)
        if (state.selectedId == null) {
            Button(onClick = { creating = true }, enabled = !state.busy && state.userId != null) { Text("Create playlist") }
            PlaylistList(state, vm, Modifier.weight(1f))
        } else if (state.detailLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        else state.detail?.let { detail ->
            Text(detail.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text(playlistDescription(detail.song_count, detail.duration_ms), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onPlay(detail.trackIds, detail.trackIds.first()) }, enabled = detail.playable && !state.busy && !busy) {
                    Icon(Icons.Default.PlayArrow, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)); Text("Play")
                }
                OutlinedButton(onClick = { editor = true }, enabled = !state.busy) { Text(if (detail.entries.isEmpty()) "Add songs" else "Edit songs") }
            }
            if (onAddToJam != null) OutlinedButton(onClick = { review = detail }, enabled = canAddPlaylist(detail, roomRemaining) && !state.busy && !busy) { Text("Add to current jam") }
            PlaylistAvailability(detail, roomRemaining)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { renaming = true }, enabled = !state.busy) { Text("Rename") }
                TextButton(onClick = { deleting = true }, enabled = !state.busy) { Text("Delete") }
            }
            PlaylistTracks(detail, !state.busy && !busy && detail.playable, Modifier.weight(1f)) { id -> onPlay(detail.trackIds, id) }
        }
    }
    if (creating || editor) PlaylistEditor(
        detail = if (creating) null else state.detail, tracks = ownTracks.filter { it.owner_id == state.userId && it.status == "ready" },
        state = state, onDismiss = { if (!state.busy) { creating = false; editor = false } },
        onRefresh = { creating = false; editor = false; state.selectedId?.let(vm::open) ?: vm.reload() },
        onSave = { title, ids ->
            val done = { creating = false; editor = false }
            if (creating) vm.create(title, ids, done) else state.detail?.let { vm.setEntries(it, ids, done) }
        })
    if (renaming) state.detail?.let { detail ->
        var title by rememberSaveable(detail.id, detail.revision) { mutableStateOf(detail.title) }
        AlertDialog(onDismissRequest = { if (!state.busy) renaming = false }, title = { Text("Rename playlist") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it.take(100) }, label = { Text("Playlist name") }, singleLine = true, enabled = !state.busy)
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (state.refreshRequired) TextButton(onClick = { renaming = false; vm.open(detail.id) }) { Text("Refresh playlist") }
            }
        }, confirmButton = { TextButton(onClick = { vm.rename(detail, title) { renaming = false } }, enabled = !state.busy && !state.refreshRequired && title.trim().isNotEmpty()) { Text(if (state.busy) "Saving…" else "Save") } },
            dismissButton = { TextButton(onClick = { renaming = false }, enabled = !state.busy) { Text("Cancel") } })
    }
    if (deleting) state.detail?.let { detail ->
        AlertDialog(onDismissRequest = { if (!state.busy) deleting = false }, title = { Text("Delete ${detail.title}?") },
            text = { Column { Text("Your audio files are kept. Songs already added to a jam stay in its queue."); state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }; if (state.refreshRequired) TextButton(onClick = { deleting = false; vm.open(detail.id) }) { Text("Refresh playlist") } } },
            confirmButton = { TextButton(onClick = { vm.delete(detail) { deleting = false } }, enabled = !state.busy && !state.refreshRequired) { Text(if (state.busy) "Deleting…" else "Delete playlist") } },
            dismissButton = { TextButton(onClick = { deleting = false }, enabled = !state.busy) { Text("Cancel") } })
    }
    review?.let { detail ->
        PlaylistReview(detail, busy || state.busy, roomRemaining, completedVersion, addedPlaylistId, addError,
            onDismiss = { review = null }, onRefresh = { review = null; vm.open(detail.id) }, onAdd = { onAddToJam?.invoke(detail) })
    }
}

/** Embed in the existing Jam Add songs sheet's Playlists tab. */
@Composable
fun PlaylistPicker(vm: PlaylistViewModel, busy: Boolean, roomRemaining: Int?, onAdd: (PlaylistDetail) -> Unit,
    modifier: Modifier = Modifier, completedVersion: Long = 0, addedPlaylistId: String? = null, addError: String? = null) {
    val state by vm.state.collectAsState()
    var review by remember { mutableStateOf<PlaylistDetail?>(null) }
    LaunchedEffect(Unit) { vm.close(); vm.reload() }
    LaunchedEffect(state.userId) { review = null }
    Column(modifier.fillMaxWidth().heightIn(max = 500.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        PlaylistHeader(state, vm)
        PlaylistMessages(state, vm)
        if (state.selectedId == null) PlaylistList(state, vm, Modifier.weight(1f, fill = false))
        else if (state.detailLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        else state.detail?.let { detail ->
            Text(detail.title, style = MaterialTheme.typography.titleLarge)
            Text(playlistDescription(detail.song_count, detail.duration_ms))
            PlaylistAvailability(detail, roomRemaining)
            Button(onClick = { review = detail }, enabled = canAddPlaylist(detail, roomRemaining) && !busy && !state.busy) { Text("Review playlist") }
            PlaylistTracks(detail, false, Modifier.weight(1f, fill = false)) {}
        }
    }
    review?.let { detail ->
        PlaylistReview(detail, busy || state.busy, roomRemaining, completedVersion, addedPlaylistId, addError,
            onDismiss = { review = null }, onRefresh = { review = null; vm.open(detail.id) }, onAdd = { onAdd(detail) })
    }
}

@Composable
private fun PlaylistHeader(state: PlaylistState, vm: PlaylistViewModel) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (state.selectedId != null) TextButton(onClick = vm::close, enabled = !state.busy) { Text("Back to playlists") }
        else Text("Your playlists", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        TextButton(onClick = { state.selectedId?.let(vm::open) ?: vm.reload() }, enabled = !state.busy && !state.detailLoading && !state.loading) { Text("Refresh") }
    }
}

@Composable
private fun PlaylistMessages(state: PlaylistState, vm: PlaylistViewModel) {
    state.error?.let { message ->
        Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        TextButton(onClick = { state.selectedId?.let(vm::open) ?: vm.reload() }, enabled = !state.busy) { Text("Retry / refresh") }
    }
    state.notice?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium) }
    if (state.loading || state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
}

@Composable
private fun PlaylistList(state: PlaylistState, vm: PlaylistViewModel, modifier: Modifier) {
    if (state.playlists.isEmpty() && !state.loading && state.error == null) {
        Text(if (state.userId == null) "Sign in to create private playlists." else "Keep your favorite uploaded songs together. Create your first playlist.")
    }
    LazyColumn(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(state.playlists, key = { it.id }) { playlist ->
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth().clickable(enabled = !state.busy) { vm.open(playlist.id) }) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)) {
                        Icon(painterResource(R.drawable.ic_queue), null, Modifier.padding(14.dp).size(28.dp), tint = MaterialTheme.colorScheme.primary)
                    }
                    Column(Modifier.weight(1f)) {
                        Text(playlist.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(playlistDescription(playlist.song_count, playlist.duration_ms), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistTracks(detail: PlaylistDetail, playable: Boolean, modifier: Modifier, onPlay: (String) -> Unit) {
    if (detail.entries.isEmpty()) Text("This playlist is empty. Add songs from your uploads.")
    LazyColumn(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(detail.entries.sortedBy { it.position }, key = { it.entry_id }) { entry ->
            Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth().clickable(enabled = playable) { onPlay(entry.track_id) }) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("${entry.position}", style = MaterialTheme.typography.labelLarge)
                    Column(Modifier.weight(1f)) {
                        Text(entry.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(if (entry.available) entry.artist else "Unavailable · ${entry.status}", style = MaterialTheme.typography.bodySmall,
                            color = if (entry.available) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error)
                    }
                    if (playable) Icon(Icons.Default.PlayArrow, "Play ${entry.title}", Modifier.size(22.dp))
                }
            }
        }
    }
}

private fun canAddPlaylist(detail: PlaylistDetail, remaining: Int?) = detail.playable && (remaining == null || detail.entries.size <= remaining)
private fun playlistDescription(count: Int, duration: Long): String {
    val seconds = duration / 1000
    val time = if (seconds >= 3600) "${seconds / 3600} hr ${(seconds % 3600) / 60} min" else "${seconds / 60} min"
    return "$count ${if (count == 1) "song" else "songs"} · $time"
}

@Composable
private fun PlaylistAvailability(detail: PlaylistDetail, remaining: Int?) {
    if (detail.entries.any { !it.available }) Text("Some songs are unavailable. Refresh or edit this playlist before playing or adding it.", color = MaterialTheme.colorScheme.error)
    if (remaining != null && detail.entries.size > remaining) Text("This jam has space for ${remaining.coerceAtLeast(0)} more songs. The whole playlist must fit.", color = MaterialTheme.colorScheme.error)
}

@Composable
private fun PlaylistReview(detail: PlaylistDetail, busy: Boolean, remaining: Int?, completedVersion: Long,
    addedPlaylistId: String?, error: String?, onDismiss: () -> Unit, onRefresh: () -> Unit, onAdd: () -> Unit) {
    var submittedAt by remember(detail.id, detail.revision) { mutableStateOf<Long?>(null) }
    LaunchedEffect(completedVersion, addedPlaylistId) {
        if (submittedAt != null && completedVersion > submittedAt!! && addedPlaylistId == detail.id) onDismiss()
    }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() }, title = { Text("Add ${detail.title}?") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(playlistDescription(detail.song_count, detail.duration_ms))
            Text("Add these songs to the end of the shared queue and share them with this room. The current song keeps playing.")
            PlaylistAvailability(detail, remaining)
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton(onClick = onRefresh, enabled = !busy) { Text("Refresh playlist") }
        }
    }, confirmButton = { TextButton(onClick = { submittedAt = completedVersion; onAdd() }, enabled = !busy && canAddPlaylist(detail, remaining) && (submittedAt == null || error != null)) { Text(if (busy) "Adding…" else "Add all ${detail.song_count} songs") } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancel") } })
}

@Composable
private fun PlaylistEditor(detail: PlaylistDetail?, tracks: List<LibraryTrack>, state: PlaylistState,
    onDismiss: () -> Unit, onRefresh: () -> Unit, onSave: (String, List<String>) -> Unit) {
    var title by rememberSaveable(detail?.id) { mutableStateOf(detail?.title.orEmpty()) }
    var search by rememberSaveable(detail?.id) { mutableStateOf("") }
    var selected by remember(detail?.id, detail?.revision) { mutableStateOf(detail?.trackIds.orEmpty()) }
    val owned = tracks.associateBy { it.id }
    val existing = detail?.entries.orEmpty().associateBy { it.track_id }
    val filtered = tracks.filter { it.id !in selected && "${it.title} ${it.artist}".contains(search.trim(), ignoreCase = true) }
    val valid = (detail != null || title.trim().length in 1..100) && selected.size <= 500 && selected.all { it in owned }
    AlertDialog(onDismissRequest = { if (!state.busy) onDismiss() }, title = { Text(if (detail == null) "Create playlist" else "Edit songs") }, text = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (detail == null) OutlinedTextField(title, { title = it.take(100) }, label = { Text("Playlist name") }, singleLine = true, enabled = !state.busy)
            Text("${selected.size} / 500 songs · saved in this order", style = MaterialTheme.typography.bodySmall)
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (state.refreshRequired) TextButton(onClick = onRefresh, enabled = !state.busy) { Text("Refresh before editing again") }
            OutlinedTextField(search, { search = it }, label = { Text("Find your uploads") }, singleLine = true, enabled = !state.busy, modifier = Modifier.fillMaxWidth())
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 350.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(selected, key = { "selected:$it" }) { id ->
                    val name = owned[id]?.title ?: existing[id]?.title ?: "Unavailable song"
                    val index = selected.indexOf(id)
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = true, onCheckedChange = { selected = selected - id }, enabled = !state.busy,
                                modifier = Modifier.semantics { contentDescription = "Remove $name" })
                            Column(Modifier.weight(1f)) {
                                Text("${index + 1}. $name", maxLines = 2, overflow = TextOverflow.Ellipsis)
                                if (id !in owned) Text("Unavailable · remove to save", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { selected = selected.toMutableList().apply { add(index - 1, removeAt(index)) } }, enabled = !state.busy && index > 0,
                                modifier = Modifier.semantics { contentDescription = "Move $name up" }) { Text("Move up") }
                            TextButton(onClick = { selected = selected.toMutableList().apply { add(index + 1, removeAt(index)) } }, enabled = !state.busy && index < selected.lastIndex,
                                modifier = Modifier.semantics { contentDescription = "Move $name down" }) { Text("Move down") }
                        }
                    }
                }
                item { Text(if (filtered.isEmpty()) "No more matching uploads." else "Add songs", style = MaterialTheme.typography.titleSmall) }
                items(filtered, key = { "available:${it.id}" }) { track ->
                    Row(Modifier.fillMaxWidth().clickable(enabled = !state.busy && selected.size < 500) { selected = selected + track.id }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(false, { selected = selected + track.id }, enabled = !state.busy && selected.size < 500,
                            modifier = Modifier.semantics { contentDescription = "Add ${track.title}" })
                        Column(Modifier.weight(1f)) {
                            Text(track.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }, confirmButton = { TextButton(onClick = { onSave(title, selected) }, enabled = valid && !state.busy && !state.refreshRequired) { Text(if (state.busy) "Saving…" else "Save") } },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !state.busy) { Text("Cancel") } })
}

