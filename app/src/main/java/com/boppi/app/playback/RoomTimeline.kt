package com.boppi.app.playback

data class RoomFrame(
    val roomId: String, val entryId: String?, val trackId: String?, val path: String?,
    val title: String, val artist: String, val durationMs: Long,
    val positionMs: Long, val anchorTimeMs: Long, val playing: Boolean,
    val revision: Long, val serverAtElapsedZeroMs: Long,
    val connected: Boolean, val clockUncertaintyMs: Long
)

fun targetPosition(frame: RoomFrame, elapsedNowMs: Long): Long =
    (frame.positionMs + if (frame.playing)
        (elapsedNowMs + frame.serverAtElapsedZeroMs - frame.anchorTimeMs).coerceAtLeast(0) else 0)
        .coerceIn(0, frame.durationMs.coerceAtLeast(0))
