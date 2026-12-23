package com.boppi.app.ui

import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.boppi.app.data.*
import kotlinx.coroutines.delay
import java.time.Instant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SocialHub(vm: SocialViewModel, ownTracks: List<LibraryTrack>, onSoloPlaybackStop: () -> Unit = {}, soloPlaying: Boolean = false,
    playlists: PlaylistViewModel? = null) {
    val session = vm.session
    val state by vm.state.collectAsState()
    val room by vm.room.collectAsState()
    val clock by vm.clock.collectAsState()
    var dialog by rememberSaveable { mutableStateOf<String?>(null) }
    var observedPlaylistVersion by remember(state.userId) { mutableStateOf(state.playlistAddVersion) }
    LaunchedEffect(state.playlistAddVersion) {
        if (state.playlistAddVersion > observedPlaylistVersion && dialog == "songs") dialog = null
        observedPlaylistVersion = state.playlistAddVersion
    }
    var confirmation by remember { mutableStateOf<(() -> Unit)?>(null) }
    var roomMenu by remember { mutableStateOf(false) }
    var showHistory by rememberSaveable(room?.room_id) { mutableStateOf(false) }
    val scroll = rememberScrollState()
    LaunchedEffect(room?.room_id) { scroll.scrollTo(0) }
    fun enterRoom(action: () -> Unit) {
        if (soloPlaying) confirmation = action else action()
    }
    Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)) {
        if (room == null) {
            Text("Listen together", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Text("Your music, with your people. One queue and shared controls.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            SocialFeedback(state, session)
            if (state.userId == null) {
                JamPanel { Text("Sign in from Settings to start or join a jam.") }
            } else {
                Button(onClick = { dialog = "create" }, modifier = Modifier.fillMaxWidth(), enabled = !state.busy) {
                    Icon(Icons.Default.Add, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)); Text("Start a jam")
                }
                OutlinedButton(onClick = { dialog = "join" }, modifier = Modifier.fillMaxWidth(), enabled = !state.busy) { Text("Join with an invite") }
                if (state.rooms.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Your jams", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        IconButton(onClick = session::reloadRooms, enabled = !state.busy) { Icon(Icons.Default.Refresh, "Refresh jams") }
                    }
                    state.rooms.forEach { existing ->
                        JamPanel(onClick = { enterRoom { session.resumeRoom(existing.id) } }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(existing.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("Tap to return", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Default.ArrowForward, null)
                            }
                        }
                    }
                }
                HorizontalDivider()
                TextButton(onClick = { dialog = "library" }) { Text("Have a shared-library invite?") }
            }
        } else {
            val snapshot = room!!
            val ready = state.connected && !state.busy && !snapshot.closed && !state.canRetryCommand
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("LISTENING TOGETHER", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                    Text(snapshot.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (snapshot.creator_id == state.userId && !snapshot.closed) {
                    FilledTonalButton(onClick = { session.invite("room", snapshot.room_id) }, enabled = !state.busy) {
                        Icon(Icons.Default.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Invite")
                    }
                }
                Box {
                    IconButton(onClick = { roomMenu = true }) { Icon(Icons.Default.MoreVert, "Jam options") }
                    DropdownMenu(expanded = roomMenu, onDismissRequest = { roomMenu = false }) {
                        DropdownMenuItem(text = { Text("Leave jam") }, onClick = { roomMenu = false; dialog = "leave" })
                        if (snapshot.creator_id == state.userId && !snapshot.closed) {
                            DropdownMenuItem(text = { Text("End jam for everyone") }, onClick = { roomMenu = false; dialog = "end" })
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val statusColor = if (state.connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                Box(Modifier.size(7.dp).clip(CircleShape).background(statusColor))
                Text(if (snapshot.closed) "Jam ended" else if (state.connected) "Connected" else "Connecting...",
                    Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodySmall, color = statusColor)
                Spacer(Modifier.weight(1f))
                Surface(onClick = { dialog = "listeners" }, shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        snapshot.members.take(3).forEach { Avatar(it.display_name, small = true) }
                        Text("${snapshot.members.size} listening", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            SocialFeedback(state, session)
            if (state.canRetryCommand) JamPanel {
                Text("Check the latest queue before retrying your last action.", style = MaterialTheme.typography.bodyMedium)
                Row {
                    TextButton(onClick = session::retryCommand, enabled = state.connected && !state.busy) { Text("Retry action") }
                    TextButton(onClick = session::discardPendingCommand, enabled = state.connected && !state.busy) { Text("Use latest queue") }
                }
            }
            if (!state.connected && !snapshot.closed && state.error != null) {
                OutlinedButton(onClick = session::reconnect, enabled = !state.busy) { Text("Reconnect to jam") }
            }
            val current = snapshot.queue.find { it.entry_id == snapshot.playback.entry_id }
            JamPanel {
                if (current == null) {
                    Text("Pick the first song", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text("Add something you love. Everyone can help with the queue.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    FilledTonalButton(onClick = { dialog = "songs" }, enabled = ready) { Text("Add a song") }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        TrackArtwork(current.music(), Modifier.size(72.dp))
                        Column(Modifier.weight(1f)) {
                            Text("NOW PLAYING", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text(current.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(current.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        QueueActions(current, snapshot, state, session, ready)
                    }
                    val elapsed by produceState(SystemClock.elapsedRealtime(), snapshot.room_id, snapshot.playback.playing) {
                        while (true) { value = SystemClock.elapsedRealtime(); delay(500) }
                    }
                    val anchor = remember(snapshot.playback.anchor_time) { Instant.parse(snapshot.playback.anchor_time).toEpochMilli() }
                    val position = (snapshot.playback.position_ms + if (snapshot.playback.playing && clock != null)
                        (clock!!.serverNowMs(elapsed) - anchor).coerceAtLeast(0) else 0).coerceIn(0, current.duration_ms)
                    var seeking by remember(snapshot.room_id) { mutableStateOf<Float?>(null) }
                    MusicProgress(value = seeking ?: position.toFloat(), onValueChange = { seeking = it },
                        onFinished = { seeking?.let { session.seek(it.toLong()) }; seeking = null },
                        duration = current.duration_ms.toFloat(), enabled = ready)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(jamTime(seeking?.toLong() ?: position), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(jamTime(current.duration_ms), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    PlaybackControls(snapshot.playback.playing,
                        onToggle = { if (snapshot.playback.playing) session.pause() else session.play() },
                        onPrevious = session::previous, onNext = session::next, enabled = ready)
                }
            }
            val future = snapshot.queue.filter { it.position > (current?.position ?: 0) }
            val past = snapshot.queue.filter { it.position < (current?.position ?: 0) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Up next", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text("  ${future.size}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { dialog = "songs" }, enabled = ready) {
                    Icon(Icons.Default.Add, null, Modifier.size(18.dp)); Text("Add songs")
                }
            }
            if (future.isEmpty()) {
                Text("Nothing up next. Add a song to keep the jam going.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            } else future.forEach { QueueRow(it, snapshot, state, session, ready) }
            if (past.isNotEmpty()) {
                TextButton(onClick = { showHistory = !showHistory }) { Text(if (showHistory) "Hide played songs" else "Played songs (${past.size})") }
                if (showHistory) past.forEach { QueueRow(it, snapshot, state, session, ready) }
            }
            if (snapshot.closed) Button(onClick = { session.leaveRoom() }) { Text("Leave this jam") }
        }
        Spacer(Modifier.height(12.dp))
    }
    confirmation?.let { action ->
        AlertDialog(onDismissRequest = { confirmation = null }, title = { Text("Listen with friends?") },
            text = { Text("This will replace your solo playback with the jam's shared queue.") },
            confirmButton = { TextButton(onClick = { confirmation = null; onSoloPlaybackStop(); action() }) { Text("Join listening") } },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("Keep listening solo") } })
    }
    when (dialog) {
        "create" -> JamEntryDialog("Start a jam", "Give your jam a name.", "Jam name", "Start jam", "Listening together", false,
            onDismiss = { dialog = null }, onSubmit = { name -> dialog = null; enterRoom { session.createRoom(name) } })
        "join", "library" -> {
            val library = dialog == "library"
            JamEntryDialog(if (library) "Join a library" else "Join a jam", "Paste the private invite code your friend sent you.", "Invite code", "Join", "", true,
                onDismiss = { dialog = null }, onSubmit = { code -> dialog = null; if (library) session.joinLibrary(code) else enterRoom { session.joinRoom(code) } })
        }
        "listeners" -> room?.let { ListenersDialog(it, state.userId) { dialog = null } }
        "songs" -> AddSongsSheet(ownTracks.filter { it.owner_id == state.userId },
            state.busy || !state.connected || state.canRetryCommand, { if (!state.busy) dialog = null },
            onAdd = { session.append(it); dialog = null }, remaining = (500 - (room?.queue?.size ?: 0)).coerceAtLeast(0),
            playlists = playlists?.let { playlistVm -> {
                PlaylistPicker(playlistVm, state.busy,
                    (500 - (room?.queue?.size ?: 0)).coerceAtLeast(0),
                    onAdd = { session.appendPlaylist(it.id, it.revision) },
                    completedVersion = state.playlistAddVersion, addedPlaylistId = state.lastAddedPlaylistId,
                    addError = state.playlistError)
            } })
        "leave", "end" -> {
            val ending = dialog == "end"
            AlertDialog(onDismissRequest = { dialog = null }, title = { Text(if (ending) "End this jam?" else "Leave this jam?") },
                text = { Text(if (ending) "Music will stop for everyone in this jam." else "Music will stop on this phone. Friends can keep listening.") },
                confirmButton = { TextButton(onClick = { dialog = null; session.leaveRoom(close = ending) }) { Text(if (ending) "End jam" else "Leave jam") } },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Stay") } })
        }
    }
}

@Composable
private fun JamPanel(onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(24.dp)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

private fun RoomEntry.music() = MusicTrack(track_id, title, artist, false, Color(0xFF7155B8), sample = false)
private fun jamTime(ms: Long) = "${ms / 60_000}:${((ms / 1_000) % 60).toString().padStart(2, '0')}"

@Composable
private fun QueueRow(entry: RoomEntry, room: RoomSnapshot, state: SocialState, session: SocialSession, enabled: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TrackArtwork(entry.music(), Modifier.size(48.dp))
        Column(Modifier.weight(1f)) {
            Text(entry.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(entry.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        QueueActions(entry, room, state, session, enabled)
    }
}

@Composable
private fun QueueActions(entry: RoomEntry, room: RoomSnapshot, state: SocialState, session: SocialSession, enabled: Boolean) {
    var menu by remember(entry.entry_id) { mutableStateOf(false) }
    var confirmUnshare by remember { mutableStateOf(false) }
    val current = room.queue.find { it.entry_id == room.playback.entry_id }?.position ?: 0
    val future = room.queue.filter { it.position > current }
    val index = future.indexOfFirst { it.entry_id == entry.entry_id }
    Box {
        IconButton(onClick = { menu = true }, enabled = enabled) { Icon(Icons.Default.MoreVert, "Options for ${entry.title}") }
        DropdownMenu(menu, onDismissRequest = { menu = false }) {
            if (index > 0) DropdownMenuItem(text = { Text("Move up") }, onClick = {
                menu = false
                val ids = future.map { it.entry_id }.toMutableList()
                val previous = ids[index - 1]; ids[index - 1] = ids[index]; ids[index] = previous
                session.reorder(ids)
            })
            DropdownMenuItem(text = { Text("Remove from queue") }, onClick = { menu = false; session.remove(entry.entry_id) })
            if (entry.owner_id == state.userId) DropdownMenuItem(text = { Text("Stop sharing this song") }, onClick = { menu = false; confirmUnshare = true })
        }
    }
    if (confirmUnshare) AlertDialog(onDismissRequest = { confirmUnshare = false }, title = { Text("Stop sharing this song?") },
        text = { Text("All copies will leave this jam. Your library keeps the file.") },
        confirmButton = { TextButton(onClick = { confirmUnshare = false; session.unshare(entry.track_id) }) { Text("Stop sharing") } },
        dismissButton = { TextButton(onClick = { confirmUnshare = false }) { Text("Keep sharing") } })
}

@Composable
private fun SocialFeedback(state: SocialState, session: SocialSession) {
    if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (state.error != null || (state.notice != null && state.inviteToken == null)) {
        Surface(shape = RoundedCornerShape(16.dp), color = if (state.error != null) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant) {
            Text(state.error ?: state.notice.orEmpty(), Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (state.inviteToken != null) InviteDialog(state, session)
}

@Composable
fun LibrarySharingPanel(vm: SocialViewModel, libraryId: String, showFeedback: Boolean = true) {
    val state by vm.state.collectAsState()
    val session = vm.session
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (showFeedback) SocialFeedback(state, session)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = { session.invite("library", libraryId) }, enabled = !state.busy) { Text("Invite listeners") }
            TextButton(onClick = { session.loadMembers(libraryId) }, enabled = !state.busy) { Text("Manage access") }
        }
        if (state.memberLibraryId == libraryId) {
            if (state.members.isEmpty()) Text("No invited listeners yet.")
            state.members.forEachIndexed { index, member ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(member.user_id, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = { session.revokeMember(libraryId, member.user_id) }, enabled = !state.busy) { Text("Remove access") }
                }
            }
        }
    }
}
