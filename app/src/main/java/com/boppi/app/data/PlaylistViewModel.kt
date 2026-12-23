package com.boppi.app.data

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable
data class PlaylistSummary(val id: String, val owner_id: String, val title: String, val revision: Long,
    val created_at: String = "", val updated_at: String = "", val song_count: Int, val duration_ms: Long)

@Serializable
data class PlaylistEntry(val entry_id: String, val position: Int, val track_id: String, val title: String,
    val artist: String, val duration_ms: Long, val object_path: String, val owner_id: String,
    val library_id: String, val status: String, val available: Boolean)

@Serializable
data class PlaylistDetail(val id: String, val owner_id: String, val title: String, val revision: Long,
    val created_at: String = "", val updated_at: String = "", val song_count: Int, val duration_ms: Long,
    val entries: List<PlaylistEntry> = emptyList(), val conflict: Boolean = false) {
    val playable get() = entries.isNotEmpty() && entries.all { it.available }
    val trackIds get() = entries.sortedBy { it.position }.map { it.track_id }
}

data class PlaylistState(val userId: String? = null, val playlists: List<PlaylistSummary> = emptyList(),
    val selectedId: String? = null, val detail: PlaylistDetail? = null, val loading: Boolean = true,
    val detailLoading: Boolean = false, val busy: Boolean = false, val error: String? = null,
    val notice: String? = null, val refreshRequired: Boolean = false)

class PlaylistViewModel : ViewModel() {
    private val mutableState = MutableStateFlow(PlaylistState())
    val state = mutableState.asStateFlow()
    private val client get() = BoppiAuth.client
    private val json = Json { ignoreUnknownKeys = true }
    private var listJob: Job? = null
    private var detailJob: Job? = null
    private var operation: Job? = null

    init {
        if (BoppiAuth.configured) viewModelScope.launch {
            client.auth.awaitInitialization()
            client.auth.sessionStatus.collect { status ->
                if (status !is SessionStatus.Authenticated && status !is SessionStatus.NotAuthenticated) return@collect
                val user = if (status is SessionStatus.NotAuthenticated) null
                    else (client.auth.currentUserOrNull()?.id ?: return@collect)
                if (user != state.value.userId) {
                    listJob?.cancel(); detailJob?.cancel(); operation?.cancel()
                    mutableState.value = PlaylistState(userId = user, loading = user != null)
                    if (user != null) reload()
                } else if (user == null) mutableState.update { it.copy(loading = false) }
            }
        } else mutableState.value = PlaylistState(loading = false, error = "Backend configuration is missing.")
    }

    private fun ready(): String? {
        val user = state.value.userId
        if (user == null) mutableState.update { it.copy(error = if (it.loading) "Restoring your account. Please try again shortly." else "Sign in to use your playlists.") }
        return user
    }

    fun reload() {
        val user = ready() ?: return
        listJob?.cancel()
        listJob = viewModelScope.launch {
            mutableState.update { it.copy(loading = true, error = null) }
            try {
                val rows = json.decodeFromString<List<PlaylistSummary>>(client.postgrest.rpc("list_playlists").data)
                if (state.value.userId == user) mutableState.update { it.copy(playlists = rows, loading = false, refreshRequired = if (it.selectedId == null) false else it.refreshRequired) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (state.value.userId == user) mutableState.update { it.copy(loading = false, error = "Couldn't load playlists. Check your connection and retry.") }
            }
        }
    }

    fun open(id: String) {
        val user = ready() ?: return
        if (state.value.busy) return
        detailJob?.cancel()
        mutableState.update { it.copy(selectedId = id, detail = null, detailLoading = true, error = null, notice = null) }
        detailJob = viewModelScope.launch {
            try {
                val detail = json.decodeFromString<PlaylistDetail>(client.postgrest.rpc("get_playlist_detail", buildJsonObject { put("p_playlist_id", id) }).data)
                if (state.value.userId == user && state.value.selectedId == id) mutableState.update { it.copy(detail = detail, detailLoading = false, refreshRequired = false) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (state.value.userId == user && state.value.selectedId == id) mutableState.update { it.copy(detailLoading = false, error = "Couldn't open this playlist. It may have been deleted. Refresh or go back and retry.") }
            }
        }
    }

    fun close() {
        if (state.value.busy) return
        detailJob?.cancel()
        mutableState.update { it.copy(selectedId = null, detail = null, detailLoading = false, error = null, notice = null) }
    }

    fun create(title: String, ids: List<String>, onSaved: () -> Unit = {}) = save("create_playlist", null, title, ids, onSaved)
    fun rename(detail: PlaylistDetail, title: String, onSaved: () -> Unit = {}) = save("rename_playlist", detail, title, null, onSaved)
    fun setEntries(detail: PlaylistDetail, ids: List<String>, onSaved: () -> Unit = {}) = save("set_playlist_entries", detail, null, ids, onSaved)
    fun delete(detail: PlaylistDetail, onSaved: () -> Unit = {}) = save("delete_playlist", detail, null, null, onSaved)

    private fun save(rpc: String, detail: PlaylistDetail?, title: String?, ids: List<String>?, onSaved: () -> Unit) {
        val user = ready() ?: return
        if (state.value.busy || state.value.refreshRequired) return
        if (title != null && title.trim().length !in 1..100 || ids != null && (ids.size > 500 || ids.distinct().size != ids.size)) {
            mutableState.update { it.copy(error = "Use a name of 1–100 characters and up to 500 different songs.") }; return
        }
        // A pending read must not replace the result of a newer write.
        listJob?.cancel(); detailJob?.cancel()
        mutableState.update { it.copy(busy = true, loading = false, detailLoading = false, error = null, notice = null) }
        operation = viewModelScope.launch {
            try {
                val response = client.postgrest.rpc(rpc, buildJsonObject {
                    if (detail != null) { put("p_playlist_id", detail.id); put("p_expected_revision", detail.revision) }
                    if (title != null) put("p_title", title.trim())
                    if (ids != null) putJsonArray("p_track_ids") { ids.forEach { add(it) } }
                }).data
                if (state.value.userId != user) return@launch
                val deleted = Json.parseToJsonElement(response).jsonObject["deleted"]?.jsonPrimitive?.booleanOrNull == true
                val result = if (deleted) null else json.decodeFromString<PlaylistDetail>(response)
                mutableState.update { it.copy(selectedId = result?.id, detail = result,
                    notice = if (result?.conflict == true) "This playlist changed. The latest version is shown; review it before editing again." else if (deleted) "Playlist deleted. Your audio files are kept." else "Playlist saved.") }
                onSaved()
                reload()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (state.value.userId == user) mutableState.update { it.copy(refreshRequired = true, error = "Couldn't confirm the change. Refresh before trying again; your change may already be saved.") }
            } finally {
                if (state.value.userId == user) mutableState.update { it.copy(busy = false) }
            }
        }
    }

    fun clearMessage() { mutableState.update { it.copy(error = null, notice = null) } }
}

