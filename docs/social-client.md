# Android sharing and rooms client

`SocialSession` is an application lifetime singleton. It owns auth-scoped room membership state, the Realtime subscription, clock samples, command request IDs, and RPC calls. `SocialViewModel` only exposes `session`, `state`, `room`, and `clock`; destroying an Activity does not stop room updates. Auth identity changes cancel in-flight UI operations, unsubscribe, clear invitations/room state, and reload visible libraries.

## Playback integration

- Observe `SocialSession.room: StateFlow<RoomSnapshot?>`. A non-null snapshot means room listening. `RoomSnapshot.currentTrack` is a `LibraryTrack?` containing private `object_path`, duration, owner, and library IDs. `playback` supplies `entry_id`, `playing`, `position_ms`, and ISO `anchor_time`.
- Observe `SocialSession.state`: `connected` is true only after a successful authorized snapshot while the Realtime socket and channel are connected. Pause local room audio when false. Disable commands when busy, closed, disconnected, or `canRetryCommand` is true.
- `clock: StateFlow<RoomClock?>` gives `serverAtElapsedZeroMs` and `uncertaintyMs`. `serverNowMs(elapsedRealtime)` uses Android's monotonic elapsed time. Clock samples use the RPC request/response midpoint and retain lower RTT samples, refreshing the estimate at least once per minute.
- Notification/headset controls call `play`, `pause`, `seek(positionMs)`, `next`, `previous`; guarded completion calls `advance(entryId)`. These submit RPCs and do not mutate local playback optimistically. Play also emits `localResumeRequests` so a listener may resume their own device after local focus/headset suppression. Seek positions are clamped to the current track duration.
- Sign-out clears room state. Explicit leave/close calls the corresponding RPC before clearing the session. No room ID/token is persisted across process death. The signed-in user can refresh their active rooms and explicitly resume a room whose membership still exists; the server reauthorizes the snapshot. This does not automatically resume audio on app launch.

## UI integration

`SocialHub(vm, ownTracks, onSoloPlaybackStop, soloPlaying)` renders room create/join/member/queue/control/leave/close flows, read-only library invitations, and library membership management. Supply only owner tracks (the UI also filters `owner_id`). A confirmation appears before replacing existing solo playback. Callbacks stop solo playback before the room request. `LibrarySharingPanel(vm, libraryId, showFeedback = true)` renders owner sharing actions with loading, errors, invitation text, copy, and hide controls when used independently. `SocialHub` passes `showFeedback = false` because it already displays shared feedback above the hub. Active rooms are loaded with the library list, and the hub has a dedicated room refresh action. Resume follows the same solo-playback confirmation as create/join.

Observe `SocialState.libraryRevision` to refresh the Library view after join/revocation. Shared libraries are read-only in the Library UI; only the owner may upload, delete, or manage invitations. Codes can be copied using the system clipboard, are kept only in memory, and are not logged. Library listeners currently display their account IDs so revocation is unambiguous.

## Concurrency and recovery

The client registers a Postgres Changes flow on `public.room_playback`, filtered by `room_id`, before subscribing and fetching its first snapshot. The subscription uses the closed-room-readable membership policy so a close revision remains visible to existing members. A closed snapshot pauses playback, disables controls, and shows a closed-room state without a reconnect action. Changes and successful reconnections trigger authorized snapshot reads; a 60-second snapshot refresh also updates the clock. Snapshots older than the accepted revision are ignored.

Every command carries a UUID request ID plus the observed revision. On an ambiguous request failure, controls stop and the pending request stays in memory. Reconnect first, then retry the same UUID; an accepted retry is deduplicated by the server. A deduplicated response triggers a fresh snapshot rather than treating an old server timestamp as a new clock sample. A conflict displays the new state and requires an explicit new user action. Explicit PostgREST rejections clear the pending request and fetch the current state; only ambiguous transport failures offer an idempotent retry. A pending request may be discarded after a successful refresh if it is no longer wanted.

Reordering sends each future entry exactly once and cannot move entries across the current playback boundary. Appending grants access only to a track owned by the caller. Unsharing removes the track's room grant and related queue entries through the server RPC.

## Verification and limits

Root integration must compile the Android app with Supabase Realtime 3.2.6 installed and run the project unit/lint checks. Actual multi-account library access, room synchronization, network interruption, system media controls, and screen-off listening require devices and the deployed migration. The Android UI does not claim those checks have passed. Library/member refreshes use explicit refresh actions; room snapshots use Realtime. Existing signed playback URLs may remain usable until their short expiry after access is revoked.

