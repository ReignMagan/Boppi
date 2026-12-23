package com.boppi.app.playback

import com.boppi.app.data.LibraryTrack
import org.junit.Assert.assertEquals
import org.junit.Test

class QueueSelectionTest {
    private fun track(id: String) = LibraryTrack(id, id, "Artist", "path/$id", 1000, 100)
    @Test fun savedOrderWinsOverDatabaseOrder() {
        assertEquals(listOf("b", "a"), selectQueue(listOf("b", "a"), listOf(track("a"), track("b")), "b", true).map { it.id })
    }
    @Test(expected = IllegalArgumentException::class) fun playlistNeverSilentlyDropsUnavailableSongs() {
        selectQueue(listOf("a", "b"), listOf(track("a")), "a", true)
    }
    @Test(expected = IllegalArgumentException::class) fun selectedStartMustStillExist() {
        selectQueue(listOf("a"), listOf(track("a")), "b", true)
    }
    @Test fun ordinaryLibraryQueueRetainsExistingAvailableSongBehavior() {
        assertEquals(listOf("a"), selectQueue(listOf("a", "b"), listOf(track("a")), "a", false).map { it.id })
    }
}
