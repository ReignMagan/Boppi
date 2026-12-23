package com.boppi.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import com.boppi.app.data.LibraryViewModel
import com.boppi.app.data.SocialViewModel
import com.boppi.app.data.PlaylistViewModel
import com.boppi.app.playback.PlaybackViewModel
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.boppi.app.data.ThemePreference

private enum class Destination(val label: String) {
    Home("Home"), Search("Search"), Library("Library"), Jam("Jam")
}

private data class SoloPlaylistRequest(val ids: List<String>, val startId: String, val roomId: String, val userId: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BoppiApp(library: LibraryViewModel, playback: PlaybackViewModel, social: SocialViewModel, playlists: PlaylistViewModel) {
    val context = LocalContext.current
    var darkTheme by remember { mutableStateOf(ThemePreference.read(context)) }
    var destination by rememberSaveable { mutableStateOf(Destination.Home) }
    var onSettings by rememberSaveable { mutableStateOf(false) }
    var selectedTrack by rememberSaveable { mutableStateOf<String?>(null) }
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    var previewPlaying by rememberSaveable { mutableStateOf(false) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    var soloPlaylist by remember { mutableStateOf<SoloPlaylistRequest?>(null) }

    val libraryState by library.state.collectAsState()
    val playbackState by playback.state.collectAsState()
    val socialState by social.state.collectAsState()
    val room by social.room.collectAsState()
    LaunchedEffect(socialState.libraryRevision) { library.reload() }
    LaunchedEffect(destination, libraryState.userId) {
        if (destination == Destination.Library && libraryState.userId != null) {
            library.reload(); playlists.reload(); social.session.reloadLibraries()
        }
    }
    val snackbar = remember { SnackbarHostState() }
    var observedPlaylistVersion by remember(socialState.userId) { mutableStateOf(socialState.playlistAddVersion) }
    LaunchedEffect(socialState.playlistAddVersion) {
        val accepted = socialState.playlistAddVersion > observedPlaylistVersion
        observedPlaylistVersion = socialState.playlistAddVersion
        if (accepted) {
            snackbar.showSnackbar("${socialState.lastPlaylistAddedCount} songs added to the queue")
        }
    }
    LaunchedEffect(libraryState.notice) {
        libraryState.notice?.let {
            destination = Destination.Library
            onSettings = false
            playlists.reload()
            snackbar.showSnackbar(it)
            library.clearNotice()
            social.session.reloadLibraries()
        }
    }
    val signedIn = libraryState.userId != null
    val tracks = if (signedIn) libraryState.tracks.map {
        MusicTrack(it.id, it.title, it.artist, it.owner_id != libraryState.userId, Color(0xFF7155B8), sample = false)
    } else sampleTracks
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) message = "No MP3 was selected. Try Add music again, choose a file in Files, and tap Open."
        uri?.let {
            try { context.contentResolver.takePersistableUriPermission(it, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            catch (_: SecurityException) { /* Some providers grant access only for this session. */ }
            library.prepare(it)
        }
    }
    val addMusic: () -> Unit = {
        if (!signedIn) { onSettings = true; message = "Sign in with Google in Account to upload your music." }
        else if (libraryState.stage == null && libraryState.prepared == null) picker.launch(arrayOf("audio/mpeg"))
    }
    LaunchedEffect(libraryState.userId) { selectedTrack = null; playerOpen = false; soloPlaylist = null }
    val activeTrack = playbackState.trackId?.let {
        MusicTrack(it, playbackState.title, playbackState.artist, false, Color(0xFF7155B8), sample = false)
    }
    val track = activeTrack ?: tracks.firstOrNull { it.id == selectedTrack }
    val chooseTrack: (String) -> Unit = { id ->
        if (tracks.firstOrNull { it.id == id }?.sample == true) {
            selectedTrack = id; previewPlaying = false; playerOpen = true
        } else if (room != null) {
            message = "Leave your jam before switching to solo listening, or add your song to the shared queue."
        } else {
            playback.playQueue(libraryState.tracks.map { it.id }, id)
            playerOpen = true
        }
    }
    val choosePlaylist: (List<String>, String) -> Unit = { ids, startId ->
        val user = libraryState.userId
        val currentRoom = room
        if (user == null) message = "Sign in to play your playlists."
        else if (currentRoom != null) soloPlaylist = SoloPlaylistRequest(ids, startId, currentRoom.room_id, user)
        else {
            playback.playQueue(ids, startId, strict = true)
            playerOpen = true
        }
    }
    LaunchedEffect(playbackState.error) { playbackState.error?.let { snackbar.showSnackbar(it) } }
    BoppiTheme(darkTheme) {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                Column {
                    if (track != null && !(destination == Destination.Jam && room != null && !onSettings)) {
                        MiniPlayer(track, if (track.sample) previewPlaying else playbackState.playing,
                            onOpen = { playerOpen = true }, loading = playbackState.loading,
                            onToggle = if (track.sample) null else playback::toggle)
                    }
                    BoppiNavigation(selectedIndex = destination.ordinal,
                        onSelect = { destination = Destination.entries[it]; onSettings = false })
                }
            }
        ) { insets ->
            AnimatedContent(
                targetState = onSettings to destination,
                label = "screen"
            ) { (settings, page) ->
                Column(
                    modifier = Modifier.fillMaxSize().padding(insets),
                    verticalArrangement = Arrangement.Top
                ) {
                    when {
                        settings -> SettingsScreen(
                            darkTheme = darkTheme,
                            onThemeChanged = {
                                darkTheme = it
                                ThemePreference.write(context, it)
                            },
                            onBack = { onSettings = false }
                        )
                        page == Destination.Home -> HomeScreen(
                            onSettings = { onSettings = true },
                            onAddMusic = addMusic,
                            onStartJam = { destination = Destination.Jam },
                            onTrack = chooseTrack,
                            tracks = tracks, signedIn = signedIn, loading = libraryState.loading
                        )
                        page == Destination.Search -> SearchScreen(onTrack = chooseTrack, tracks = tracks)
                        page == Destination.Library -> LibraryScreen(
                            onTrack = chooseTrack,
                            onAddMusic = addMusic,
                            libraryTracks = tracks, loading = libraryState.loading,
                            error = libraryState.error, onRetry = { library.reload(); playlists.reload(); social.session.reloadLibraries() },
                            onDelete = { deleteId = it }, unfinished = libraryState.unfinished,
                            sharing = {
                                socialState.libraries.filter { it.owner_id == libraryState.userId }.forEach {
                                    Text("Share your library", style = MaterialTheme.typography.titleMedium)
                                    LibrarySharingPanel(social, it.id)
                                }
                                TextButton(onClick = { destination = Destination.Jam }) { Text("Join a shared library") }
                            },
                            playlists = { modifier ->
                                PlaylistBrowser(playlists, libraryState.tracks, choosePlaylist,
                                    onAddToJam = if (room?.closed == false) ({ detail -> social.session.appendPlaylist(detail.id, detail.revision) }) else null,
                                    roomRemaining = room?.let { (500 - it.queue.size).coerceAtLeast(0) },
                                    busy = socialState.busy, modifier = modifier,
                                    completedVersion = socialState.playlistAddVersion,
                                    addedPlaylistId = socialState.lastAddedPlaylistId, addError = socialState.playlistError)
                            }
                        )
                        else -> SocialHub(social, libraryState.tracks.filter { it.owner_id == libraryState.userId },
                            onSoloPlaybackStop = playback::stop, soloPlaying = playbackState.trackId != null && room == null,
                            playlists = playlists
                        )
                    }
                }
            }
        }
        if (playerOpen && track != null) {
            ModalBottomSheet(onDismissRequest = { playerOpen = false }) {
                if (!track.sample) PlayerSheet(track, playbackState, room != null,
                    onToggle = playback::toggle, onPrevious = playback::previous, onNext = playback::next,
                    onSeek = playback::seek, onQueue = { playerOpen = false; destination = if (room != null) Destination.Jam else Destination.Library })
                else
                NowPlayingPreview(
                    track = track,
                    previewPlaying = previewPlaying,
                    onToggle = { previewPlaying = !previewPlaying },
                    onNext = {
                        val nextIndex = tracks.indexOfFirst { it.id == selectedTrack }
                        selectedTrack = tracks[(nextIndex + 1) % tracks.size].id
                        previewPlaying = false
                    },
                    onQueue = { playerOpen = false; destination = Destination.Library; onSettings = false }
                )
            }
        }
        UploadDialog(libraryState, onDismiss = library::dismissUpload, onUpload = library::upload)
        soloPlaylist?.let { request ->
            AlertDialog(onDismissRequest = { if (!socialState.busy) soloPlaylist = null },
                title = { Text("Leave the jam and listen alone?") },
                text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("You'll leave this jam before playing your playlist. Everyone else can keep listening together.")
                    socialState.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (socialState.busy) LinearProgressIndicator()
                } },
                confirmButton = { TextButton(onClick = {
                    if (social.room.value?.room_id != request.roomId || library.state.value.userId != request.userId) {
                        soloPlaylist = null
                        message = "Your jam or account changed. Review the playlist and try Play again."
                    } else social.session.leaveRoom(onLeft = {
                        soloPlaylist = null
                        if (library.state.value.userId == request.userId && social.room.value == null) {
                            playback.playQueue(request.ids, request.startId, strict = true)
                            playerOpen = true
                        }
                    })
                }, enabled = !socialState.busy) { Text(if (socialState.busy) "Leaving…" else "Leave and play") } },
                dismissButton = { TextButton(onClick = { soloPlaylist = null }, enabled = !socialState.busy) { Text("Stay in jam") } })
        }
        deleteId?.let { id ->
            AlertDialog(onDismissRequest = { deleteId = null }, title = { Text("Remove this song?") },
                text = { Text("This removes your file from your library and shared queues, then releases its storage.") },
                confirmButton = { TextButton(onClick = { if (room == null) playback.removeTrack(id); library.deleteTrack(id); deleteId = null }) { Text("Remove") } },
                dismissButton = { TextButton(onClick = { deleteId = null }) { Text("Keep song") } })
        }
        if (libraryState.error != null && libraryState.prepared == null && !libraryState.loading) {
            AlertDialog(onDismissRequest = library::dismissUpload,
                title = { Text("Your library") }, text = { Text(libraryState.error!!) },
                confirmButton = { TextButton(onClick = library::dismissUpload) { Text("Got it") } })
        }
        if (libraryState.stage != null && libraryState.prepared == null) {
            AlertDialog(onDismissRequest = {}, title = { Text("Your music") },
                text = { Column { LinearProgressIndicator(); Text(libraryState.stage!!) } }, confirmButton = {})
        }
        message?.let { text ->
            AlertDialog(
                onDismissRequest = { message = null },
                title = { Text("Boppi") },
                text = { Text(text) },
                confirmButton = { TextButton(onClick = { message = null }) { Text("Got it") } }
            )
        }
    }
}
