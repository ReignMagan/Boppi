package com.boppi.app.data

import android.app.Application
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.util.UUID

@Serializable
data class LibraryTrack(
    val id: String,
    val title: String,
    val artist: String,
    val object_path: String,
    val duration_ms: Long,
    val size_bytes: Long,
    val owner_id: String = "",
    val library_id: String = "",
    val status: String = "ready"
)

data class PreparedUpload(val id: String, val file: File, val title: String, val artist: String, val duration: Long, val attempted: Boolean = false)
data class LibraryState(
    val userId: String? = null,
    val tracks: List<LibraryTrack> = emptyList(),
    val unfinished: List<LibraryTrack> = emptyList(),
    val loading: Boolean = true,
    val stage: String? = null,
    val prepared: PreparedUpload? = null,
    val error: String? = null,
    val notice: String? = null
)

class LibraryViewModel(application: Application) : AndroidViewModel(application) {
    private val mutableState = MutableStateFlow(LibraryState())
    val state = mutableState.asStateFlow()
    private var operation: Job? = null
    private var refresh: Job? = null
    private var selectedUri: Uri? = null
    private var restoreSelection: Job? = null
    private val client get() = BoppiAuth.client

    init {
        if (BoppiAuth.configured) viewModelScope.launch {
            client.auth.awaitInitialization()
            client.auth.sessionStatus.collect { status ->
                if (status !is SessionStatus.Authenticated && status !is SessionStatus.NotAuthenticated) return@collect
                val user = client.auth.currentUserOrNull()?.id
                if (user != mutableState.value.userId) {
                    operation?.cancel()
                    refresh?.cancel()
                    mutableState.value.prepared?.file?.delete()
                    mutableState.value = LibraryState(userId = user, loading = user != null)
                    if (user != null) {
                        reload()
                    }
                } else if (user == null) {
                    // Auth can briefly emit no user before the saved session is restored.
                    mutableState.value = mutableState.value.copy(loading = false)
                }
            }
        } else mutableState.value = LibraryState(loading = false)
    }

    fun reload() {
        val user = mutableState.value.userId ?: return
        refresh?.cancel()
        refresh = viewModelScope.launch {
            mutableState.value = mutableState.value.copy(loading = true, error = null)
            try {
                val rows = client.from("tracks").select(Columns.list("id", "title", "artist", "object_path", "duration_ms", "size_bytes", "owner_id", "library_id", "status")).decodeList<LibraryTrack>()
                if (mutableState.value.userId == user) mutableState.value = mutableState.value.copy(
                    tracks = rows.filter { it.status == "ready" },
                    unfinished = rows.filter { it.owner_id == user && it.status != "ready" }, loading = false)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (mutableState.value.userId == user) mutableState.value = mutableState.value.copy(loading = false, error = "Couldn't load your library. Check your connection and retry.")
            }
        }
    }

    fun prepare(uri: Uri) {
        if (mutableState.value.userId == null) {
            selectedUri = uri
            mutableState.value = mutableState.value.copy(stage = "Restoring your account...", error = null)
            restoreSelection?.cancel()
            restoreSelection = viewModelScope.launch {
                val restored = withTimeoutOrNull(15_000) { state.first { it.userId != null } }
                val pending = selectedUri
                selectedUri = null
                if (restored != null && pending != null) {
                    mutableState.value = mutableState.value.copy(stage = null)
                    prepare(pending)
                } else {
                    mutableState.value = mutableState.value.copy(stage = null,
                        error = "Your account couldn't be restored. Sign in again, then choose your MP3.")
                }
            }
            return
        }
        if (mutableState.value.stage != null) return
        operation = viewModelScope.launch {
            mutableState.value = mutableState.value.copy(stage = "Checking MP3…", error = null, notice = null)
            try {
                val upload = withContext(Dispatchers.IO) { inspect(uri) }
                mutableState.value = mutableState.value.copy(prepared = upload, stage = null)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: IllegalArgumentException) {
                mutableState.value = mutableState.value.copy(stage = null, error = error.message)
            } catch (_: Exception) {
                mutableState.value = mutableState.value.copy(stage = null, error = "Couldn't read that file. Choose a valid MP3 and try again.")
            }
        }
    }

    private fun inspect(uri: Uri): PreparedUpload {
        val app = getApplication<Application>()
        val id = UUID.randomUUID().toString()
        val file = File(app.cacheDir, "upload-$id.mp3")
        try {
            app.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Couldn't open that file." }
                file.outputStream().use { output ->
                    val buffer = ByteArray(8192)
                    var total = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count == -1) break
                        total += count
                        require(total <= 20L * 1024 * 1024) { "Choose an MP3 smaller than 20 MiB." }
                        output.write(buffer, 0, count)
                    }
                    require(total > 0) { "That file is empty." }
                }
            }
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(file.absolutePath)
                require((0 until extractor.trackCount).any {
                    extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME) == "audio/mpeg"
                }) { "Choose an MP3 audio file." }
            } finally { extractor.release() }
            val metadata = MediaMetadataRetriever()
            try {
                metadata.setDataSource(file.absolutePath)
                val duration = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0
                require(duration > 0) { "That MP3 has no readable duration." }
                val filename = app.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
                val title = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.takeIf { it.isNotBlank() } ?: filename?.substringBeforeLast('.') ?: "Untitled"
                val artist = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?.takeIf { it.isNotBlank() } ?: "Unknown artist"
                return PreparedUpload(id, file, title.take(200), artist.take(200), duration)
            } finally { metadata.release() }
        } catch (error: Exception) { file.delete(); throw error }
    }

    fun dismissUpload() {
        if (mutableState.value.stage != null) return
        val upload = mutableState.value.prepared
        if (upload?.attempted == true) {
            discardFailedUpload(upload)
            return
        }
        mutableState.value.prepared?.file?.delete()
        mutableState.value = mutableState.value.copy(prepared = null, error = null)
    }

    fun upload(title: String, artist: String) {
        val before = mutableState.value
        val prepared = before.prepared ?: return
        val user = before.userId ?: return
        if (before.stage != null) return
        if (title.trim().length !in 1..200 || artist.trim().length !in 1..200) {
            mutableState.value = before.copy(error = "Enter a title and artist, up to 200 characters each.")
            return
        }
        operation = viewModelScope.launch {
            mutableState.value = before.copy(prepared = prepared.copy(attempted = true), stage = "Reserving storage…", error = null)
            try {
                val params = buildJsonObject {
                    put("p_id", prepared.id); put("p_title", title.trim()); put("p_artist", artist.trim())
                    put("p_duration_ms", prepared.duration); put("p_size_bytes", prepared.file.length())
                }
                client.postgrest.rpc("reserve_upload", params)
                val finish = buildJsonObject { put("p_id", prepared.id) }
                // A retry may follow a completed object upload whose final response was lost.
                var finalized = false
                try { client.postgrest.rpc("finalize_upload", finish); finalized = true }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { /* The reservation can still need its object. */ }
                if (!finalized) {
                    mutableState.value = mutableState.value.copy(stage = "Uploading MP3…")
                    val bytes = withContext(Dispatchers.IO) { prepared.file.readBytes() }
                    try {
                        client.storage.from("music").upload("$user/${prepared.id}.mp3", bytes) {
                            upsert = false
                            contentType = ContentType.Audio.MPEG
                        }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (uploadError: Exception) {
                        // If the object exists after an ambiguous response, finalize is still safe.
                        client.postgrest.rpc("finalize_upload", finish)
                        finalized = true
                    }
                    mutableState.value = mutableState.value.copy(stage = "Finishing upload…")
                    if (!finalized) client.postgrest.rpc("finalize_upload", finish)
                }
                prepared.file.delete()
                mutableState.value = mutableState.value.copy(prepared = null, stage = null, notice = "MP3 uploaded to your private library.")
                reload()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                mutableState.value = mutableState.value.copy(stage = null, error = "Upload didn't finish. Retry with the same details. Storage may be full or the connection interrupted.")
            }
        }
    }

    override fun onCleared() {
        mutableState.value.prepared?.file?.delete()
        super.onCleared()
    }

    fun clearNotice() { mutableState.value = mutableState.value.copy(notice = null) }

    private suspend fun removeObjectAndReservation(id: String, cancel: Boolean) {
        val response = client.postgrest.rpc(if (cancel) "cancel_upload" else "begin_track_deletion",
            buildJsonObject { put("p_id", id) }).data
        val result = Json.parseToJsonElement(response).jsonObject
        val path = result["object_path"]?.jsonPrimitive?.content ?: return
        client.storage.from("music").delete(listOf(path))
        client.postgrest.rpc("finalize_track_deletion", buildJsonObject { put("p_id", id) })
    }

    private fun discardFailedUpload(upload: PreparedUpload) {
        operation = viewModelScope.launch {
            mutableState.value = mutableState.value.copy(stage = "Removing unfinished upload...", error = null)
            try {
                val reserved = client.from("tracks").select(Columns.list("id", "title", "artist", "object_path", "duration_ms", "size_bytes", "owner_id", "library_id", "status")) {
                    filter { eq("id", upload.id) }
                }.decodeList<LibraryTrack>()
                if (reserved.isNotEmpty() && reserved.first().status != "ready") removeObjectAndReservation(upload.id, cancel = true)
                upload.file.delete()
                mutableState.value = mutableState.value.copy(prepared = null, stage = null, error = null, notice = "Unfinished upload removed.")
                reload()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { mutableState.value = mutableState.value.copy(stage = null, error = "Couldn't remove this unfinished upload. Retry Cancel when connected.") }
        }
    }

    fun deleteTrack(id: String) {
        if (mutableState.value.stage != null || mutableState.value.prepared != null) return
        operation = viewModelScope.launch {
            mutableState.value = mutableState.value.copy(stage = "Removing song and releasing storage...", error = null)
            try {
                removeObjectAndReservation(id, cancel = false)
                mutableState.value = mutableState.value.copy(stage = null, notice = "Song removed. Storage released.")
                reload()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                mutableState.value = mutableState.value.copy(stage = null, notice = "Deletion didn't finish. Retry it under Unfinished uploads.")
                reload()
            }
        }
    }
}
