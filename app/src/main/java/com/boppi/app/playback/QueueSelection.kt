package com.boppi.app.playback

import com.boppi.app.data.LibraryTrack

internal fun selectQueue(ids: List<String>, available: List<LibraryTrack>, start: String?, strict: Boolean): List<LibraryTrack> {
    val byId = available.associateBy { it.id }
    val ordered = ids.mapNotNull(byId::get)
    require(ordered.isNotEmpty()) { "No available songs" }
    if (strict) require(ordered.size == ids.size && ordered.any { it.id == start }) {
        "The playlist changed or contains unavailable songs"
    }
    return ordered
}
