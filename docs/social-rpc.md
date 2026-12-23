# Sharing, rooms, and deletion RPCs

Apply `202611160002_social_rooms.sql` after the private-library migration. Every client RPC requires a signed-in Supabase user. All responses are plain JSON objects; SQL errors reject the operation. Never log invitation tokens, signed URLs, access tokens, or credentials.

Libraries and tracks remain normal RLS-filtered SELECTs. Select `owner_id` and `library_id` along with track metadata. A library listener can browse ready tracks but cannot upload, delete, edit, or re-share them. `library_members(library_id,user_id,joined_at)` is visible to the library owner and to each listener for their own membership. No email addresses are returned by snapshots.

| RPC | Arguments | Result |
| --- | --- | --- |
| create_room | p_title | snapshot |
| create_invitation | p_scope (`library` or `room`), p_scope_id | token, expires_at |
| revoke_invitation | p_scope, p_scope_id | revoked |
| join_library | p_token | library_id |
| revoke_library_member | p_library_id, p_user_id | revoked |
| join_room | p_token | snapshot |
| get_room_snapshot | p_room_id | snapshot |
| apply_room_command | p_room_id, p_request_id (fresh UUID per action), p_expected_revision, p_action, p_payload | snapshot with conflict or deduplicated |
| share_track_to_room | p_room_id, p_track_id | track_id |
| unshare_track_from_room | p_room_id, p_track_id | snapshot |
| leave_room | p_room_id | left |
| close_room | p_room_id | closed |
| begin_track_deletion | p_id | track row including object_path and status=deleting; or deleted=true if already absent |
| cancel_upload | p_id | same deletion preparation, pending/deleting tracks only |
| finalize_track_deletion | p_id | deleted (only after Storage object is absent) |
| cleanup_expired_uploads | none | array of prepared deletion rows |

Tokens contain 32 cryptographically random bytes, are stored only as SHA-256 hashes, and expire in 24 hours. Creating another invitation rotates the previous token without removing existing members. Revoking a membership blocks future reads immediately, but a still-valid invitation could be used to rejoin; rotate/revoke that invitation when permanently removing access. Room invitations are separate from library invitations. Room joins serialize capacity checks; maximum membership is ten, including the creator. A creator may leave without closing and can rejoin using a valid invite, or close using creator rights.

Snapshot shape:

```json
{
  "room_id":"uuid", "title":"Room", "creator_id":"uuid", "closed":false,
  "revision":5, "server_time":"2026-11-16T16:00:00+00:00",
  "playback":{"entry_id":"uuid or null", "playing":true,"position_ms":1000,"anchor_time":"2026-11-16T15:59:59+00:00"},
  "queue":[{"entry_id":"uuid","track_id":"uuid","position":1,"title":"Track","artist":"Artist","duration_ms":10000,"object_path":"owner/track.mp3","owner_id":"uuid","library_id":"uuid"}],
  "members":[{"user_id":"uuid","display_name":"Listener"}]
}
```

`position_ms` is the anchor position, not the extrapolated current position. While playing, add estimated elapsed server milliseconds and clamp to the current duration. Subscribe to `public.room_playback`, filtered by `room_id`, before fetching a snapshot. All accepted commands increase revision. Membership changes and deletion also increase it. Closed-room members can still read the closed snapshot and playback notification; they cannot issue commands or access room-granted audio. After leaving, unsubscribe and stop local room audio immediately.

| Action | Payload | Behavior |
| --- | --- | --- |
| append | track_id | Only the track owner can append; implicitly grants this room access. Duplicate tracks get distinct entry IDs. Empty queue selects the first entry, paused. |
| remove | entry_id | Any member; removing current selects next, or previous paused if no next remains, or clears playback. Last occurrence removal revokes its grant. |
| reorder | entry_ids | Array containing every future entry ID exactly once; current/past entries cannot move. |
| play / pause | {} | Uses current authoritative position. |
| seek | position_ms | Integer between zero and current duration. |
| next | {} | Next retained entry; at end pauses at final duration. |
| previous | {} | Restarts if over three seconds into current; otherwise selects previous retained entry or restarts first. |
| advance | entry_id | End notification, accepted only with matching current entry/revision, playing state, and server timeline at duration. |

All mutations lock the room row. A stale revision returns `conflict=true` and a fresh snapshot without applying the action. A previously accepted request ID from the same caller is deduplicated before checking the old revision, returning fresh state with `deduplicated=true`. A client must create a new request ID for a deliberate retry after a conflict. Request IDs cannot be reused across callers. Explicit sharing alone grants audio but does not add a queue item. Unsharing removes all occurrences and repairs playback atomically. Closing invalidates all grants and invitations. A member cannot re-share another person's library track.

Request playback URLs from the private `music` bucket with `expiresIn=300` after authorization. Do not persist URLs. Nonowners lose new URL access immediately after revocation; existing signed URLs can remain usable until expiry. Storage removal requires SELECT as well as DELETE, so the owner retains Storage cleanup access to their own `deleting` object until removal (including ability to sign their own object). Other listeners immediately lose access.

Deletion is intentionally two-phase: call `begin_track_deletion` (or `cancel_upload`), remove returned `object_path` through Storage API, then call `finalize_track_deletion`. The first call marks unavailable, removes queue occurrences, repairs current playback, and revokes grants. Quota remains charged until the final call verifies `storage.objects` no longer contains the path. Retry these steps safely after interruptions; never delete storage metadata directly. `cleanup_expired_uploads` prepares only the caller's expired pending uploads and unfinished deletions; remove each returned object then finalize each ID. Nothing expires quota automatically. Pending and deleting rows continue to count toward existing quotas.

Deletion currently locks all room rows in UUID order before changing track status. This favors correctness and avoids append/deletion deadlocks for the small pilot; use affected-room/advisory locking if room counts make this expensive. Commands are retained for deduplication until the room is removed; introduce bounded retention if long-lived rooms grow large.

Run `powershell -NoProfile -File tests/social-backend.ps1` only after migration review/application. It creates temporary users, uploads four-byte declared-MP3 fixtures solely to test authorization/storage lifecycle, and removes objects/users in `finally`. These fixtures do not prove MP3 decoder compatibility. SQL/backend checks do not establish real-device synchronization, media notification, or background audio quality.
