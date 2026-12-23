package com.boppi.app.data

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class PlaylistRoomResultTest {
    private val base = """"room_id":"r","title":"Jam","creator_id":"u","closed":false,"revision":2,"server_time":"2026-11-17T00:00:00Z","playback":{"anchor_time":"2026-11-17T00:00:00Z"}"""
    private fun result(extra: String = "") = Json.decodeFromString<RoomSnapshot>("{$base$extra}")

    @Test fun regularSnapshotDoesNotImplyPlaylistSuccess() {
        assertNull(result().added_count)
        assertFalse(result().playlist_conflict)
    }
    @Test fun acceptedRetryRetainsCommittedCount() {
        val snapshot = result(",\"deduplicated\":true,\"added_count\":3")
        assertTrue(snapshot.deduplicated)
        assertEquals(3, snapshot.added_count)
    }
    @Test fun playlistConflictIsDistinctFromRoomConflict() {
        val snapshot = result(",\"playlist_conflict\":true,\"conflict\":false")
        assertTrue(snapshot.playlist_conflict)
        assertFalse(snapshot.conflict)
        assertNull(snapshot.added_count)
    }
}
