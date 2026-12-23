package com.boppi.app.playback

import android.content.Intent
import android.app.PendingIntent
import android.os.Bundle
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.boppi.app.data.BoppiAuth
import com.boppi.app.data.LibraryTrack
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.storage.storage
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.time.Duration.Companion.minutes

object PlaybackStatus {
    val error = MutableStateFlow<String?>(null)
    val loading = MutableStateFlow(false)
}

@UnstableApi
class BoppiPlaybackService : MediaSessionService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null
    private var queueJob: Job? = null
    private val urls = ConcurrentHashMap<String, Pair<String, Long>>()
    private var roomFrame: RoomFrame? = null
    private var interrupted = false
    private var advanced: Pair<String?, Long>? = null
    private var retries = 0
    private var retryJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        val http = DefaultHttpDataSource.Factory().setConnectTimeoutMs(15_000).setReadTimeoutMs(20_000)
        val resolver = ResolvingDataSource.Factory(DefaultDataSource.Factory(this, http)) { spec ->
            if (spec.uri.scheme != "boppi") spec else {
                val path = spec.uri.path.orEmpty().removePrefix("/")
                val now = SystemClock.elapsedRealtime()
                val cached = urls[path]?.takeIf { it.second > now }
                val signed = cached?.first ?: runBlocking {
                    BoppiAuth.client.storage.from("music").createSignedUrl(path, 5.minutes)
                }.also { urls[path] = it to (now + 240_000) }
                spec.withUri(android.net.Uri.parse(signed))
            }
        }
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(resolver)).build().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
                setHandleAudioBecomingNoisy(true)
                setWakeMode(C.WAKE_MODE_NETWORK)
            }
        val transport = object : ForwardingPlayer(player) {
            override fun play() { if (roomFrame != null) roomCommand("play") else super.play() }
            override fun pause() { if (roomFrame != null) roomCommand("pause") else super.pause() }
            override fun setPlayWhenReady(playWhenReady: Boolean) {
                if (roomFrame != null) roomCommand(if (playWhenReady) "play" else "pause") else super.setPlayWhenReady(playWhenReady)
            }
            override fun seekTo(positionMs: Long) {
                if (roomFrame != null) roomCommand("seek", positionMs) else super.seekTo(positionMs)
            }
            override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
                if (roomFrame != null) roomCommand("seek", positionMs) else super.seekTo(mediaItemIndex, positionMs)
            }
            override fun seekToNext() { if (roomFrame != null) roomCommand("next") else super.seekToNext() }
            override fun seekToNextMediaItem() { if (roomFrame != null) roomCommand("next") else super.seekToNextMediaItem() }
            override fun seekToPrevious() { if (roomFrame != null) roomCommand("previous") else super.seekToPrevious() }
            override fun seekToPreviousMediaItem() { if (roomFrame != null) roomCommand("previous") else super.seekToPreviousMediaItem() }
            override fun stop() { if (roomFrame != null) roomCommand("pause") else super.stop() }
            override fun seekToDefaultPosition() { if (roomFrame != null) roomCommand("seek", 0) else super.seekToDefaultPosition() }
            override fun seekToDefaultPosition(mediaItemIndex: Int) { if (roomFrame != null) roomCommand("seek", 0) else super.seekToDefaultPosition(mediaItemIndex) }
            override fun seekBack() { seekTo((currentPosition - 10_000).coerceAtLeast(0)) }
            override fun seekForward() { seekTo(currentPosition + 10_000) }
            override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().buildUpon().apply {
                if (roomFrame != null) {
                    add(Player.COMMAND_SEEK_TO_NEXT); add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
                    add(Player.COMMAND_SEEK_TO_PREVIOUS); add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
                }
            }.build()
        }
        session = MediaSession.Builder(this, transport)
            .setSessionActivity(PendingIntent.getActivity(this, 0, Intent(this, com.boppi.app.MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .setCallback(object : MediaSession.Callback {
            override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
                if (controller.packageName != packageName && !controller.isTrusted)
                    return MediaSession.ConnectionResult.reject()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                        .add(SessionCommand(PLAY_LIBRARY, Bundle.EMPTY)).build()).build()
            }
            override fun onCustomCommand(session: MediaSession, controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand, args: Bundle): ListenableFuture<SessionResult> {
                if (customCommand.customAction != PLAY_LIBRARY || controller.packageName != packageName || com.boppi.app.data.SocialSession.room.value != null)
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
                if (roomFrame != null) {
                    roomFrame = null
                    queueJob?.cancel(); player.stop(); player.clearMediaItems(); urls.clear(); interrupted = false; advanced = null
                }
                loadSolo(args.getStringArrayList("ids").orEmpty(), args.getString("start"), args.getBoolean("strict", false))
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            override fun onPlayerCommandRequest(session: MediaSession, controller: MediaSession.ControllerInfo, playerCommand: Int): Int {
                if (playerCommand == Player.COMMAND_SET_MEDIA_ITEM && controller.packageName != packageName)
                    return SessionResult.RESULT_ERROR_NOT_SUPPORTED
                return SessionResult.RESULT_SUCCESS
            }
        }).build()
        player.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY ||
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)) interrupted = true
            }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { retries = 0; retryJob?.cancel() }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) { PlaybackStatus.loading.value = false; PlaybackStatus.error.value = null }
                if (playbackState == Player.STATE_ENDED) advanceRoom()
            }
            override fun onPlayerError(error: PlaybackException) {
                if (com.boppi.app.BuildConfig.DEBUG) android.util.Log.w("BoppiPlayback", "Playback error code=${error.errorCode}")
                if (retries++ < 2) {
                    urls.clear()
                    val id = player.currentMediaItem?.mediaId
                    val position = player.currentPosition
                    val resume = player.playWhenReady
                    retryJob?.cancel()
                    retryJob = scope.launch {
                        delay(750)
                        if (player.currentMediaItem?.mediaId == id) {
                            player.seekTo(position); player.prepare(); player.playWhenReady = resume
                            if (roomFrame != null) reconcile()
                        }
                    }
                } else {
                    PlaybackStatus.loading.value = false
                    PlaybackStatus.error.value = "Couldn't play this song. Check your connection or library access and try again."
                }
            }
        })
        attachRoomPlayback(scope) { emitted ->
            val frame = emitted?.takeIf { it.roomId == com.boppi.app.data.SocialSession.room.value?.room_id }
            val previous = roomFrame
            roomFrame = frame
            if (previous?.roomId != frame?.roomId) {
                queueJob?.cancel(); player.stop(); player.clearMediaItems(); urls.clear(); interrupted = false; advanced = null
            }
            reconcile()
        }
        scope.launch { while (isActive) { delay(2_000); reconcile() } }
        scope.launch {
            com.boppi.app.data.SocialSession.localResumeRequests.collect {
                interrupted = false; reconcile()
            }
        }
        if (BoppiAuth.configured) scope.launch {
            var owner: String? = null
            BoppiAuth.client.auth.awaitInitialization()
            BoppiAuth.client.auth.sessionStatus.collect { status ->
                if (status !is SessionStatus.Authenticated && status !is SessionStatus.NotAuthenticated) return@collect
                val current = BoppiAuth.client.auth.currentUserOrNull()?.id
                if (owner != null && current != owner) { queueJob?.cancel(); player.stop(); player.clearMediaItems(); urls.clear() }
                owner = current
            }
        }
    }

    private fun roomCommand(action: String, positionMs: Long? = null) {
        if (roomFrame?.connected != true) return
        if (action == "play") interrupted = false
        sendRoomPlaybackCommand(action, positionMs, null)
    }

    private fun reconcile() {
        val frame = roomFrame ?: return
        if (!frame.connected || frame.clockUncertaintyMs > 2_000) { player.pause(); return }
        if (frame.entryId == null || frame.path == null || frame.trackId == null) { player.stop(); player.clearMediaItems(); return }
        val target = targetPosition(frame, SystemClock.elapsedRealtime())
        if (player.currentMediaItem?.mediaId != frame.entryId) {
            player.setMediaItem(item(frame.entryId, frame.trackId, frame.path, frame.title, frame.artist), target)
            player.prepare(); retries = 0
        } else if (player.playbackState != Player.STATE_BUFFERING && abs(player.currentPosition - target) > 500) {
            player.seekTo(target)
        }
        if (player.playbackState == Player.STATE_IDLE && retries < 3) player.prepare()
        player.playWhenReady = frame.playing && !interrupted
        if (frame.playing && target >= frame.durationMs) advanceRoom()
    }

    private fun advanceRoom() {
        val frame = roomFrame ?: return
        val social = com.boppi.app.data.SocialSession.state.value
        if (social.busy || social.canRetryCommand) return
        if (targetPosition(frame, SystemClock.elapsedRealtime() - frame.clockUncertaintyMs - 100) < frame.durationMs) return
        val key = frame.entryId to frame.revision
        if (frame.playing && frame.connected && key != advanced) {
            advanced = key
            sendRoomPlaybackCommand("advance", null, frame.entryId)
        }
    }

    private fun loadSolo(ids: List<String>, start: String?, strict: Boolean) {
        if (ids.isEmpty() || ids.size > 500) return
        queueJob?.cancel()
        queueJob = scope.launch {
            PlaybackStatus.loading.value = true; PlaybackStatus.error.value = null
            try {
                val tracks = mutableListOf<LibraryTrack>()
                for (batch in ids.chunked(100)) {
                    tracks += BoppiAuth.client.from("tracks").select(Columns.list("id", "title", "artist", "object_path", "duration_ms", "size_bytes", "owner_id", "library_id")) {
                        filter { isIn("id", batch); eq("status", "ready") }
                    }.decodeList<LibraryTrack>()
                }
                val ordered = selectQueue(ids, tracks, start, strict)
                player.setMediaItems(ordered.map { item(it.id, it.id, it.object_path, it.title, it.artist) },
                    ordered.indexOfFirst { it.id == start }.coerceAtLeast(0), 0)
                player.prepare(); player.play(); interrupted = false
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { PlaybackStatus.loading.value = false; PlaybackStatus.error.value = "Couldn't open this queue. Refresh your library and try again." }
        }
    }

    private fun item(mediaId: String, trackId: String, path: String, title: String, artist: String) =
        MediaItem.Builder().setMediaId(mediaId).setUri("boppi://music/$path")
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).setArtist(artist)
                .setExtras(Bundle().apply { putString("track_id", trackId) }).build()).build()

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session
    override fun onTaskRemoved(rootIntent: Intent?) { if (!player.playWhenReady) stopSelf() }
    override fun onDestroy() {
        scope.cancel(); player.release(); session?.release(); session = null; super.onDestroy()
    }

    companion object { const val PLAY_LIBRARY = "boppi.PLAY_LIBRARY" }
}
