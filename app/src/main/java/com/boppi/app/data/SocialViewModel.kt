package com.boppi.app.data

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.exception.PostgrestRestException
import io.github.jan.supabase.postgrest.query.filter.FilterOperator
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import io.github.jan.supabase.realtime.realtime
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*
import java.time.Instant
import java.util.UUID

@Serializable data class SocialLibrary(val id: String, val owner_id: String, val title: String)
@Serializable data class SocialRoom(val id: String, val title: String)
@Serializable data class LibraryMember(val user_id: String)
@Serializable data class RoomMember(val user_id: String, val display_name: String = "Listener")
@Serializable data class RoomPlayback(val entry_id: String? = null, val playing: Boolean = false,
    val position_ms: Long = 0, val anchor_time: String)
@Serializable data class RoomEntry(val entry_id: String, val track_id: String, val position: Int,
    val title: String, val artist: String, val duration_ms: Long, val object_path: String,
    val owner_id: String, val library_id: String) {
    val track get() = LibraryTrack(track_id, title, artist, object_path, duration_ms, 0, owner_id, library_id)
}
@Serializable data class RoomSnapshot(val room_id: String, val title: String, val creator_id: String,
    val closed: Boolean, val revision: Long, val server_time: String, val playback: RoomPlayback,
    val queue: List<RoomEntry> = emptyList(), val members: List<RoomMember> = emptyList(),
    val conflict: Boolean = false, val deduplicated: Boolean = false,
    val playlist_conflict: Boolean = false, val added_count: Int? = null) {
    val currentTrack get() = queue.find { it.entry_id == playback.entry_id }?.track
}
data class RoomClock(val serverAtElapsedZeroMs: Long, val uncertaintyMs: Long) {
    fun serverNowMs(elapsedMs: Long = SystemClock.elapsedRealtime()) = serverAtElapsedZeroMs + elapsedMs
}
data class SocialState(val userId: String? = null, val busy: Boolean = false,
    val connected: Boolean = false, val error: String? = null, val notice: String? = null,
    val inviteToken: String? = null, val inviteScope: String? = null,
    val inviteResourceId: String? = null,
    val libraries: List<SocialLibrary> = emptyList(), val rooms: List<SocialRoom> = emptyList(), val members: List<LibraryMember> = emptyList(),
    val memberLibraryId: String? = null, val canRetryCommand: Boolean = false, val libraryRevision: Long = 0,
    val playlistAddVersion: Long = 0, val lastAddedPlaylistId: String? = null,
    val lastPlaylistAddedCount: Int = 0, val playlistError: String? = null)

/** Application lifetime: notification controls and room updates keep working without an Activity. */
object SocialSession {
    private data class CachedInvite(val token: String, val expiresAt: Instant)
    private val invites = mutableMapOf<String, CachedInvite>()
    private val resumeRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val localResumeRequests = resumeRequests.asSharedFlow()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutableState = MutableStateFlow(SocialState())
    val state = mutableState.asStateFlow()
    private val mutableRoom = MutableStateFlow<RoomSnapshot?>(null)
    val room = mutableRoom.asStateFlow()
    private val mutableClock = MutableStateFlow<RoomClock?>(null)
    val clock = mutableClock.asStateFlow()
    private val client get() = BoppiAuth.client
    private var roomJob: Job? = null
    private var operation: Job? = null
    private var channel: RealtimeChannel? = null
    private val snapshotMutex = Mutex()
    private var pending: PendingCommand? = null
    private data class PendingCommand(val roomId: String, val requestId: String, val revision: Long,
        val action: String, val payload: JsonObject)

    init {
        if (BoppiAuth.configured) scope.launch {
            client.auth.awaitInitialization()
            client.auth.sessionStatus.collect { status ->
                if (status !is SessionStatus.Authenticated && status !is SessionStatus.NotAuthenticated) return@collect
                val user = client.auth.currentUserOrNull()?.id
                if (user != state.value.userId) {
                    invites.clear()
                    operation?.cancel()
                    clearRoom()
                    mutableState.value = SocialState(userId = user)
                    if (user != null) reloadLibraries()
                }
            }
        }
    }

    private fun runOperation(block: suspend () -> Unit) {
        if (state.value.busy || state.value.userId == null) return
        operation = scope.launch {
            mutableState.update { it.copy(busy = true, error = null, notice = null) }
            try { block() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { mutableState.update { it.copy(error = "Couldn't finish. Check your connection and access, then retry.") } }
            finally { mutableState.update { it.copy(busy = false) } }
        }
    }
    private suspend fun rpc(name: String, params: JsonObject = buildJsonObject {}) =
        client.postgrest.rpc(name, params).data
    fun reloadLibraries() = runOperation {
        val libraries = client.from("libraries").select(Columns.list("id", "owner_id", "title")).decodeList<SocialLibrary>()
        mutableState.update { it.copy(libraries = libraries) }
        fetchRooms()
    }
    fun reloadRooms() = runOperation { fetchRooms() }
    private suspend fun fetchRooms() {
        val rooms = client.from("rooms").select(Columns.list("id", "title")) {
            filter { eq("closed", false) }
        }.decodeList<SocialRoom>()
        mutableState.update { it.copy(rooms = rooms) }
    }
    fun resumeRoom(id: String) = runOperation {
        val snapshot = decodeSnapshot(rpc("get_room_snapshot", buildJsonObject { put("p_room_id", id) }))
        check(!snapshot.closed)
        watchRoom(id, snapshot)
    }
    fun loadMembers(libraryId: String) = runOperation { fetchMembers(libraryId) }
    private suspend fun fetchMembers(libraryId: String) {
        val members = client.from("library_members").select(Columns.list("user_id")) {
            filter { eq("library_id", libraryId) }
        }.decodeList<LibraryMember>()
        mutableState.update { it.copy(members = members, memberLibraryId = libraryId) }
    }
    fun invite(scope: String, scopeId: String, replace: Boolean = false) = runOperation {
        val key = "$scope:$scopeId"
        val cached = invites[key]?.takeIf { !replace && it.expiresAt.isAfter(Instant.now()) }
        if (cached != null) {
            mutableState.update { it.copy(inviteToken = cached.token, inviteScope = scope, inviteResourceId = scopeId) }
            return@runOperation
        }
        val result = Json.parseToJsonElement(rpc("create_invitation", buildJsonObject {
            put("p_scope", scope); put("p_scope_id", scopeId)
        })).jsonObject
        val token = result["token"]!!.jsonPrimitive.content
        invites[key] = CachedInvite(token, Instant.parse(result["expires_at"]!!.jsonPrimitive.content))
        mutableState.update { it.copy(inviteToken = token, inviteScope = scope, inviteResourceId = scopeId, notice = null) }
    }
    fun revokeInvite(scope: String, scopeId: String) = runOperation {
        rpc("revoke_invitation", buildJsonObject { put("p_scope", scope); put("p_scope_id", scopeId) })
        invites.remove("$scope:$scopeId")
        mutableState.update { it.copy(inviteToken = null, inviteScope = null, inviteResourceId = null, notice = "Invite code disabled. Existing listeners keep their access.") }
    }
    fun revokeMember(libraryId: String, userId: String) = runOperation {
        rpc("revoke_library_member", buildJsonObject { put("p_library_id", libraryId); put("p_user_id", userId) })
        fetchMembers(libraryId)
        mutableState.update { it.copy(libraryRevision = it.libraryRevision + 1) }
    }
    fun joinLibrary(token: String) = runOperation {
        require(token.isNotBlank())
        rpc("join_library", buildJsonObject { put("p_token", token.trim()) })
        val libraries = client.from("libraries").select(Columns.list("id", "owner_id", "title")).decodeList<SocialLibrary>()
        mutableState.update { it.copy(libraries = libraries, libraryRevision = it.libraryRevision + 1, notice = "Library joined. Open Shared in your Library to listen.") }
    }
    fun createRoom(title: String) = runOperation {
        require(title.trim().length in 1..100)
        val result = decodeSnapshot(rpc("create_room", buildJsonObject { put("p_title", title.trim()) }))
        watchRoom(result.room_id, result)
    }
    fun joinRoom(token: String) = runOperation {
        require(token.isNotBlank())
        val result = decodeSnapshot(rpc("join_room", buildJsonObject { put("p_token", token.trim()) }))
        watchRoom(result.room_id, result)
    }
    private val json = Json { ignoreUnknownKeys = true }
    private fun decodeSnapshot(value: String) = json.decodeFromString<RoomSnapshot>(value)

    private suspend fun clearRoom() {
        roomJob?.cancel()
        roomJob = null
        val old = channel
        channel = null
        if (old != null) scope.launch { runCatching { client.realtime.removeChannel(old) } }
        activeRoomId = null
        mutableRoom.value = null
        mutableClock.value = null
        pending = null
        mutableState.update { it.copy(connected = false, canRetryCommand = false, inviteToken = null, inviteScope = null) }
    }
    private suspend fun watchRoom(id: String, initial: RoomSnapshot? = room.value) {
        val retry = pending
        clearRoom()
        activeRoomId = id
        mutableRoom.value = initial?.takeIf { it.room_id == id }
        pending = retry?.takeIf { it.roomId == id }
        mutableState.update { it.copy(canRetryCommand = pending != null) }
        // Hold membership identity while subscribing; controls remain unavailable until a fresh snapshot.
        roomJob = scope.launch {
            val activeChannel = client.channel("room-$id-${UUID.randomUUID()}")
            channel = activeChannel
            val changes = activeChannel.postgresChangeFlow<PostgresAction>("public") {
                table = "room_playback"; filter("room_id", FilterOperator.EQ, id)
            }
            launch { changes.collect { refreshSnapshot(id) } }
            launch {
                activeChannel.status.collect { status ->
                    mutableState.update { it.copy(connected = false) }
                    if (status == RealtimeChannel.Status.SUBSCRIBED) refreshSnapshot(id)
                }
            }
            launch {
                client.realtime.status.collect { status ->
                    if (status != Realtime.Status.CONNECTED) mutableState.update { it.copy(connected = false) }
                    else if (activeChannel.status.value == RealtimeChannel.Status.SUBSCRIBED) refreshSnapshot(id)
                }
            }
            try {
                withTimeout(20_000) { activeChannel.subscribe(blockUntilSubscribed = true) }
            } catch (cancelled: CancellationException) {
                if (cancelled is TimeoutCancellationException) mutableState.update {
                    it.copy(connected = false, error = "Room connection timed out. Retry to reconnect.")
                } else throw cancelled
            } catch (_: Exception) {
                mutableState.update { it.copy(connected = false, error = "Room connection unavailable. Retry to reconnect.") }
            }
            while (isActive) {
                delay(60_000)
                if (activeChannel.status.value == RealtimeChannel.Status.SUBSCRIBED) refreshSnapshot(id)
            }
        }
    }
    private var activeRoomId: String? = null
    fun reconnect() {
        val id = activeRoomId ?: return
        runOperation { watchRoom(id) }
    }
    private suspend fun refreshSnapshot(id: String) = snapshotMutex.withLock {
        try {
            val started = SystemClock.elapsedRealtime()
            val snapshot = decodeSnapshot(rpc("get_room_snapshot", buildJsonObject { put("p_room_id", id) }))
            val ended = SystemClock.elapsedRealtime()
            if (activeRoomId != id) return@withLock
            accept(snapshot, started, ended)
            val closed = room.value?.closed != false
            mutableState.update { it.copy(connected = !closed && channel?.status?.value == RealtimeChannel.Status.SUBSCRIBED && client.realtime.status.value == Realtime.Status.CONNECTED, error = if (closed) "This room has closed." else null) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { mutableState.update { it.copy(connected = false, error = "Couldn't refresh this room. Reconnect to continue.") } }
    }
    private fun accept(snapshot: RoomSnapshot, started: Long, ended: Long) {
        val old = room.value
        if (old != null && old.room_id == snapshot.room_id && snapshot.revision < old.revision) return
        val sample = RoomClock(Instant.parse(snapshot.server_time).toEpochMilli() - (started + (ended - started) / 2), (ended - started) / 2)
        if (clock.value == null || sample.uncertaintyMs <= clock.value!!.uncertaintyMs || ended - lastClockSample > 60_000) {
            mutableClock.value = sample
            lastClockSample = ended
        }
        mutableRoom.value = snapshot
        if (snapshot.closed) mutableState.update { it.copy(connected = false, error = "This room has closed.") }
    }
    private var lastClockSample = 0L

    fun command(action: String, payload: JsonObject = buildJsonObject {}) {
        val snapshot = room.value ?: return
        if (!state.value.connected || snapshot.closed || state.value.canRetryCommand) return
        val request = PendingCommand(snapshot.room_id, UUID.randomUUID().toString(), snapshot.revision, action, payload)
        sendCommand(request)
    }
    private fun sendCommand(request: PendingCommand) = runOperation {
        pending = request
        try {
            val started = SystemClock.elapsedRealtime()
            val snapshot = decodeSnapshot(rpc("apply_room_command", buildJsonObject {
                put("p_room_id", request.roomId); put("p_request_id", request.requestId)
                put("p_expected_revision", request.revision); put("p_action", request.action); put("p_payload", request.payload)
            }))
            if (room.value?.room_id != request.roomId) return@runOperation
            if (snapshot.deduplicated) refreshSnapshot(request.roomId)
            else accept(snapshot, started, SystemClock.elapsedRealtime())
            pending = null
            mutableState.update { it.copy(canRetryCommand = false, notice = if (snapshot.conflict) "Someone changed the room. Review the updated queue and try your action again." else null) }
            if (request.action == "append_playlist") {
                val error = when {
                    snapshot.conflict -> "The jam queue changed. Review it, then try adding the playlist again."
                    snapshot.playlist_conflict -> "This playlist changed. Refresh it and review its songs again."
                    snapshot.added_count == null || snapshot.added_count <= 0 -> "The playlist wasn't added. Refresh it and try again."
                    else -> null
                }
                mutableState.update { it.copy(playlistError = error,
                    playlistAddVersion = it.playlistAddVersion + if (error == null) 1 else 0,
                    lastAddedPlaylistId = if (error == null) request.payload["playlist_id"]?.jsonPrimitive?.content else it.lastAddedPlaylistId,
                    lastPlaylistAddedCount = if (error == null) snapshot.added_count!! else it.lastPlaylistAddedCount,
                    notice = null) }
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: PostgrestRestException) {
            pending = null
            mutableState.update { it.copy(canRetryCommand = false) }
            refreshSnapshot(request.roomId)
            mutableState.update { it.copy(
                playlistError = if (request.action == "append_playlist") when (failure.code) {
                    "BP001" -> "A song is unavailable or can't be shared by your account. Refresh the playlist."
                    "BP002" -> "This playlist is empty. Add songs to it first."
                    "BP003" -> "This playlist won't fit. A jam can hold up to 500 queued entries."
                    else -> "Couldn't add this playlist. Refresh it and check your access to the jam."
                } else it.playlistError,
                notice = if (request.action == "append_playlist") null else "The room rejected that action. Review the refreshed queue before trying again.") }
        }
        catch (_: Exception) {
            mutableState.update { it.copy(connected = false, canRetryCommand = true,
                error = "Command result unknown. Reconnect, then retry the same request safely.",
                playlistError = if (request.action == "append_playlist") "Connection interrupted. Reconnect and retry the last request; don't add the playlist again." else it.playlistError) }
        }
    }
    fun retryCommand() { val request = pending ?: return; if (state.value.connected) sendCommand(request) }
    fun discardPendingCommand() {
        if (!state.value.connected || state.value.busy) return
        pending = null
        mutableState.update { it.copy(canRetryCommand = false, error = null, notice = "Pending request discarded. Review the refreshed room before another action.") }
    }
    fun play() { resumeRequests.tryEmit(Unit); command("play") }
    fun pause() = command("pause")
    fun seek(positionMs: Long) = command("seek", buildJsonObject { put("position_ms", positionMs.coerceIn(0, room.value?.currentTrack?.duration_ms ?: 0)) })
    fun next() = command("next")
    fun previous() = command("previous")
    fun advance(entryId: String) = command("advance", buildJsonObject { put("entry_id", entryId) })
    fun append(trackId: String) = command("append", buildJsonObject { put("track_id", trackId) })
    fun appendPlaylist(playlistId: String, revision: Long) {
        val error = when {
            room.value == null -> "Join a jam before adding this playlist."
            !state.value.connected -> "Reconnect to your jam before adding a playlist."
            state.value.busy || state.value.canRetryCommand -> "Finish or resolve the current room action first."
            else -> null
        }
        mutableState.update { it.copy(playlistError = error) }
        if (error == null) command("append_playlist", buildJsonObject {
            put("playlist_id", playlistId); put("playlist_revision", revision)
        })
    }
    fun remove(entryId: String) = command("remove", buildJsonObject { put("entry_id", entryId) })
    fun reorder(entryIds: List<String>) = command("reorder", buildJsonObject {
        put("entry_ids", buildJsonArray { entryIds.forEach { add(it) } })
    })
    fun unshare(trackId: String) {
        val id = room.value?.room_id ?: return
        if (!state.value.connected) return
        runOperation {
            val started = SystemClock.elapsedRealtime()
            accept(decodeSnapshot(rpc("unshare_track_from_room", buildJsonObject {
                put("p_room_id", id); put("p_track_id", trackId)
            })), started, SystemClock.elapsedRealtime())
        }
    }
    fun leaveRoom(close: Boolean = false, onLeft: () -> Unit = {}) = runOperation {
        val id = activeRoomId ?: return@runOperation
        rpc(if (close) "close_room" else "leave_room", buildJsonObject { put("p_room_id", id) })
        clearRoom(); activeRoomId = null
        onLeft()
        fetchRooms()
    }
    fun dismissNotice() { mutableState.update { it.copy(notice = null, inviteToken = null, inviteScope = null, inviteResourceId = null) } }
}

class SocialViewModel : ViewModel() {
    val session = SocialSession
    val state = session.state
    val room = session.room
    val clock = session.clock
}







