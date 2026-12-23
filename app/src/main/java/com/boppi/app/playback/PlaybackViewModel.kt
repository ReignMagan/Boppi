package com.boppi.app.playback

import android.app.Application
import android.content.ComponentName
import android.os.Bundle
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlaybackState(
    val trackId: String? = null, val title: String = "", val artist: String = "",
    val playing: Boolean = false, val position: Long = 0, val duration: Long = 0,
    val loading: Boolean = false, val error: String? = null
)

@UnstableApi
class PlaybackViewModel(application: Application) : AndroidViewModel(application) {
    private val mutableState = MutableStateFlow(PlaybackState())
    val state = mutableState.asStateFlow()
    private val future = MediaController.Builder(application,
        SessionToken(application, ComponentName(application, BoppiPlaybackService::class.java))).buildAsync()
    private var controller: MediaController? = null

    init {
        future.addListener({
            try {
                controller = future.get().also { it.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) { update() }
                }) }
                update()
            } catch (_: Exception) { mutableState.value = PlaybackState(error = "Player couldn't connect. Reopen Boppi to retry.") }
        }, ContextCompat.getMainExecutor(application))
        viewModelScope.launch { while (isActive) { delay(500); update() } }
    }

    private fun update() {
        val player = controller ?: return
        val metadata = player.mediaMetadata
        mutableState.value = PlaybackState(
            trackId = metadata.extras?.getString("track_id"), title = metadata.title?.toString().orEmpty(),
            artist = metadata.artist?.toString().orEmpty(), playing = player.playWhenReady,
            position = player.currentPosition.coerceAtLeast(0), duration = player.duration.takeIf { it != C.TIME_UNSET }?.coerceAtLeast(0) ?: 0,
            loading = player.playbackState == Player.STATE_BUFFERING || PlaybackStatus.loading.value,
            error = PlaybackStatus.error.value
        )
    }

    fun playQueue(ids: List<String>, startId: String, strict: Boolean = false) {
        val player = controller ?: run {
            mutableState.value = mutableState.value.copy(error = "Player is connecting. Try Play again.")
            return
        }
        player.sendCustomCommand(SessionCommand(BoppiPlaybackService.PLAY_LIBRARY, Bundle.EMPTY),
            Bundle().apply { putStringArrayList("ids", ArrayList(ids)); putString("start", startId); putBoolean("strict", strict) })
    }
    fun toggle() { controller?.let { if (it.playWhenReady) it.pause() else it.play() } }
    fun next() { controller?.seekToNextMediaItem() }
    fun previous() { controller?.seekToPrevious() }
    fun seek(position: Long) { controller?.seekTo(position) }
    fun stop() { controller?.stop(); controller?.clearMediaItems() }
    fun removeTrack(id: String) {
        controller?.let { player ->
            for (index in player.mediaItemCount - 1 downTo 0) {
                if (player.getMediaItemAt(index).mediaMetadata.extras?.getString("track_id") == id) player.removeMediaItem(index)
            }
        }
    }
    override fun onCleared() { MediaController.releaseFuture(future); super.onCleared() }
}
