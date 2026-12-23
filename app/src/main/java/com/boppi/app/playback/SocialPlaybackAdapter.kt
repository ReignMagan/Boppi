package com.boppi.app.playback

import com.boppi.app.data.SocialSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.Instant

fun attachRoomPlayback(scope: CoroutineScope, onFrame: (RoomFrame?) -> Unit) = scope.launch {
    combine(SocialSession.room, SocialSession.state, SocialSession.clock) { room, state, clock ->
        if (room == null || room.closed) null else {
            val track = room.currentTrack
            RoomFrame(room.room_id, room.playback.entry_id, track?.id, track?.object_path,
                track?.title.orEmpty(), track?.artist.orEmpty(), track?.duration_ms ?: 0,
                room.playback.position_ms, Instant.parse(room.playback.anchor_time).toEpochMilli(),
                room.playback.playing, room.revision, clock?.serverAtElapsedZeroMs ?: 0,
                state.connected && clock != null, clock?.uncertaintyMs ?: Long.MAX_VALUE)
        }
    }.collect(onFrame)
}

fun sendRoomPlaybackCommand(action: String, positionMs: Long?, entryId: String?) {
    when (action) {
        "play" -> SocialSession.play()
        "pause" -> SocialSession.pause()
        "seek" -> SocialSession.seek(positionMs ?: 0)
        "next" -> SocialSession.next()
        "previous" -> SocialSession.previous()
        "advance" -> entryId?.let(SocialSession::advance)
    }
}
