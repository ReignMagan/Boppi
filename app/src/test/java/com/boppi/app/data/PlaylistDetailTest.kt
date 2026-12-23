package com.boppi.app.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistDetailTest {
    private fun entry(id: String, position: Int, available: Boolean = true) = PlaylistEntry(
        entry_id = "entry-$id", position = position, track_id = id, title = id, artist = "Artist",
        duration_ms = 120_000, object_path = "owner/$id.mp3", owner_id = "owner", library_id = "library",
        status = if (available) "ready" else "deleting", available = available)

    private fun detail(vararg entries: PlaylistEntry) = PlaylistDetail(
        id = "playlist", owner_id = "owner", title = "My playlist", revision = 4,
        song_count = entries.size, duration_ms = entries.sumOf { it.duration_ms }, entries = entries.toList())

    @Test fun playbackUsesSavedPositionsAndPreservesSelectedTrack() {
        val playlist = detail(entry("third", 3), entry("first", 1), entry("second", 2))
        assertEquals(listOf("first", "second", "third"), playlist.trackIds)
        assertEquals(1, playlist.trackIds.indexOf("second"))
        assertTrue(playlist.playable)
    }

    @Test fun emptyPlaylistCannotPlay() {
        assertFalse(detail().playable)
        assertTrue(detail().trackIds.isEmpty())
    }

    @Test fun unavailableSongBlocksTheWholePlaylistWithoutRemovingIt() {
        val playlist = detail(entry("first", 1), entry("unavailable", 2, available = false))
        assertFalse(playlist.playable)
        assertEquals(listOf("first", "unavailable"), playlist.trackIds)
        assertEquals(240_000L, playlist.duration_ms)
    }

    @Test fun serverConflictRetainsFreshRevisionAndUnavailableEntryMetadata() {
        val playlist = Json { ignoreUnknownKeys = true }.decodeFromString<PlaylistDetail>("""
            {"id":"playlist","owner_id":"owner","title":"Changed elsewhere","revision":8,
             "song_count":1,"duration_ms":120000,"conflict":true,"future_field":"ignored",
             "entries":[{"entry_id":"stable-entry","position":1,"track_id":"track","title":"Song",
               "artist":"Artist","duration_ms":120000,"object_path":"owner/track.mp3",
               "owner_id":"owner","library_id":"library","status":"deleting","available":false}]}
        """.trimIndent())
        assertTrue(playlist.conflict)
        assertEquals(8L, playlist.revision)
        assertEquals("stable-entry", playlist.entries.single().entry_id)
        assertFalse(playlist.playable)
    }
}
