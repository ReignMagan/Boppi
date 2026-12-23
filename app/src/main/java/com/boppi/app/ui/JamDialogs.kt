package com.boppi.app.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.boppi.app.data.*

@Composable
fun InviteDialog(state: SocialState, session: SocialSession) {
    val token = state.inviteToken ?: return
    val scopeId = state.inviteResourceId ?: return
    val scope = state.inviteScope ?: return
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var showCode by remember(token) { mutableStateOf(false) }
    var copied by remember(token) { mutableStateOf(false) }
    var replace by remember { mutableStateOf(false) }
    if (replace) {
        AlertDialog(onDismissRequest = { replace = false }, title = { Text("Replace the invite code?") },
            text = { Text("The previous code will stop working. People already in the ${if (scope == "room") "jam" else "library"} keep their access.") },
            confirmButton = { TextButton(onClick = { replace = false; session.invite(scope, scopeId, replace = true) }, enabled = !state.busy) { Text("Replace code") } },
            dismissButton = { TextButton(onClick = { replace = false }) { Text("Keep current code") } })
        return
    }
    AlertDialog(onDismissRequest = session::dismissNotice,
        icon = { Icon(Icons.Default.Share, null) },
        title = { Text(if (scope == "room") "Invite your people" else "Share your library") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (scope == "room") "Send this invite to a friend. They'll paste it into Join a jam in Boppi." else "Friends can paste this invite into Join a library to browse and listen.")
                Text("Private invite · expires after 24 hours", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = {
                    clipboard.setText(AnnotatedString(token)); copied = true
                }, modifier = Modifier.fillMaxWidth(), enabled = !state.busy) { Text(if (copied) "Invite copied" else "Copy invite") }
                OutlinedButton(onClick = {
                    try {
                        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"; putExtra(Intent.EXTRA_TEXT, token); putExtra(Intent.EXTRA_TITLE, "Boppi invitation")
                        }, "Share Boppi invite"))
                    } catch (_: ActivityNotFoundException) {
                        clipboard.setText(AnnotatedString(token)); copied = true
                    }
                }, modifier = Modifier.fillMaxWidth(), enabled = !state.busy) { Icon(Icons.Default.Share, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Share invite") }
                TextButton(onClick = { showCode = !showCode }) { Text(if (showCode) "Hide invite code" else "Show invite code") }
                if (showCode) OutlinedTextField(token, {}, readOnly = true, label = { Text("Private invite code") }, modifier = Modifier.fillMaxWidth())
                if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                TextButton(onClick = { replace = true }, enabled = !state.busy) { Text("Replace this code") }
                TextButton(onClick = { session.revokeInvite(scope, scopeId) }, enabled = !state.busy) { Text("Disable this code") }
            }
        },
        confirmButton = { TextButton(onClick = session::dismissNotice) { Text("Done") } })
}

@Composable
fun JamEntryDialog(title: String, description: String, label: String, action: String,
    initial: String, isCode: Boolean, onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var value by rememberSaveable(title) { mutableStateOf(initial) }
    val clipboard = LocalClipboardManager.current
    val normalized = if (isCode) value.filterNot(Char::isWhitespace).lowercase() else value.trim()
    val valid = if (isCode) normalized.matches(Regex("[0-9a-f]{64}")) else normalized.length in 1..100
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(value, { value = it.take(if (isCode) 256 else 100) }, label = { Text(label) },
                modifier = Modifier.fillMaxWidth(), singleLine = !isCode, maxLines = if (isCode) 3 else 1,
                supportingText = { if (isCode && value.isNotEmpty() && !valid) Text("Paste the full invite code.") })
            if (isCode) TextButton(onClick = { value = clipboard.getText()?.text.orEmpty().take(256) }) { Text("Paste invite") }
        }
    }, confirmButton = { TextButton(onClick = { onSubmit(normalized) }, enabled = valid) { Text(action) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
fun Avatar(name: String, small: Boolean = false) {
    val initials = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1) }.uppercase().ifEmpty { "?" }
    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(if (small) 24.dp else 40.dp)) {
        Box(contentAlignment = Alignment.Center) {
            Text(initials, style = if (small) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun ListenersDialog(room: RoomSnapshot, userId: String?, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Listening together (${room.members.size})") }, text = {
        LazyColumn(Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(room.members, key = { it.user_id }) { member ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Avatar(member.display_name)
                    Column {
                        Text(member.display_name, style = MaterialTheme.typography.titleMedium)
                        val role = listOfNotNull(if (member.user_id == userId) "You" else null,
                            if (member.user_id == room.creator_id) "Host" else null).joinToString(" · ")
                        if (role.isNotEmpty()) Text(role, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddSongsSheet(tracks: List<LibraryTrack>, busy: Boolean, onDismiss: () -> Unit, onAdd: (String) -> Unit,
    remaining: Int = 500, playlists: (@Composable () -> Unit)? = null) {
    var search by rememberSaveable { mutableStateOf("") }
    var showPlaylists by rememberSaveable { mutableStateOf(false) }
    val filtered = tracks.filter { "${it.title} ${it.artist}".contains(search.trim(), ignoreCase = true) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Add to this jam", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            Text("Only songs you add are shared with this room.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (playlists != null) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !showPlaylists, onClick = { showPlaylists = false }, label = { Text("Songs") })
                FilterChip(selected = showPlaylists, onClick = { showPlaylists = true }, label = { Text("Playlists") })
            }
            if (showPlaylists && playlists != null) {
                playlists()
                return@Column
            }
            if (remaining <= 0) Text("This queue is full (500 songs). Remove a song before adding more.", color = MaterialTheme.colorScheme.error)
            OutlinedTextField(search, { search = it }, label = { Text("Find your songs") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            if (tracks.isEmpty()) Text("Upload an MP3 in your Library first.")
            else if (filtered.isEmpty()) Text("No songs match. Try another title or artist.")
            LazyColumn(Modifier.heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(filtered, key = { it.id }) { track ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TrackArtwork(MusicTrack(track.id, track.title, track.artist, false, androidx.compose.ui.graphics.Color(0xFF7155B8), false), Modifier.size(48.dp))
                        Column(Modifier.weight(1f)) {
                            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                            Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { onAdd(track.id) }, enabled = !busy && remaining > 0) { Icon(Icons.Default.Add, "Add ${track.title} to queue") }
                    }
                }
            }
        }
    }
}
