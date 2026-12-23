# Playlist RPC contract

All playlist RPCs require an authenticated caller. Playlists and entries are readable only by their owner through RLS. Client table writes are revoked; use these RPCs. Tracks must be owned by the caller and `ready`, including when the caller can read another person's library. A playlist contains at most 500 distinct track references.

| RPC | Parameters | JSON result |
|---|---|---|
| `list_playlists` | none | array of summaries, oldest creation first (ID breaks ties) |
| `get_playlist_detail` | `p_playlist_id` UUID | detail |
| `create_playlist` | `p_title` text, `p_track_ids` UUID array (default empty) | detail plus `conflict:false` |
| `rename_playlist` | `p_playlist_id`, `p_expected_revision` bigint, `p_title` | detail plus `conflict` |
| `set_playlist_entries` | `p_playlist_id`, `p_expected_revision`, `p_track_ids` UUID array | detail plus `conflict` |
| `delete_playlist` | `p_playlist_id`, `p_expected_revision` bigint | `{deleted:true}`, or fresh detail plus `conflict:true` |

A summary contains `id`, `owner_id`, `title`, `revision`, `created_at`, `updated_at`, `song_count`, and `duration_ms`. A detail contains the same fields plus an ordered `entries` array. Each entry contains `entry_id`, `track_id`, `position` (one-based), `title`, `artist`, `duration_ms`, `object_path`, `owner_id`, `library_id`, `status`, and `available` (`status == ready`). Duration includes unavailable references so the detail still describes the saved selection. Entry IDs survive a reorder when their track remains in the playlist.

Titles are trimmed and must contain 1–100 characters. Arrays must be non-null, one-dimensional, contain no null or duplicate UUIDs, and contain at most 500 songs. Empty playlists are allowed. Replacement controls ordering, adding, and removing. A stale rename/replacement/deletion returns fresh owner detail with `conflict:true` without applying the write; retrying a revised intent requires the refreshed revision. Missing/foreign detail or mutation raises `BP001`; deleting a missing/foreign ID returns the same opaque `{deleted:true}` and changes nothing. An existing owner's deletion requires its expected revision; omitted/null revisions conflict.

Playlist deletion removes only its entries. It never removes Storage audio or room queue entries. Beginning track deletion leaves the playlist reference visibly unavailable. Final track deletion increments each affected playlist revision in a BEFORE DELETE trigger, then cascades references in the same transaction. Position values can have gaps after this cascade; readers always sort them, and the next replacement normalizes positions.

`apply_room_command` adds action `append_playlist` with payload `{playlist_id,playlist_revision}` and the existing room ID, request UUID, and expected room revision parameters. It returns the complete room snapshot plus `conflict:false, added_count:N` on acceptance. A room revision mismatch returns the existing `conflict:true` snapshot. A playlist revision mismatch returns the fresh room snapshot plus `conflict:false, playlist_conflict:true`; it does not accept or record the command. The caller must refresh the playlist and submit a new intent. RPC exceptions expose SQLSTATE `BP001` for unavailable playlist/track, `BP002` for an empty playlist, and `BP003` for insufficient queue capacity.

Accepted request IDs are deduplicated before playlist lookup or either revision check. A retry by the same member returns a fresh room snapshot with a fresh `server_time`, `deduplicated:true`, and the original `added_count`, even after source playlist edits/deletion. A retry never appends again. An intentionally repeated batch uses a new request ID. Existing room actions retain their response fields and behavior, with the addition that single-song append enforces the same 500 retained-entry limit.

The entire batch validates before grants/inserts and commits with one room revision increment. It appends in playlist order, allows room track duplicates with new entry IDs, and keeps the existing nonempty room playback anchor unchanged. An empty room selects the first added occurrence paused at zero. Failure rolls back the whole batch. Legacy rooms at/above capacity can still control, remove, and reorder; neither append path may exceed 500 entries. Retained past/current entries count toward this cap.

Lock order is advisory lock `790162001`, then room, playlist, then track rows in UUID order. Playlist-only writes take the same advisory lock before their playlist/track rows; existing deletion RPCs already take it before rooms/tracks. Read RPCs return a single-statement committed view. Helpers and the trigger are not executable by authenticated clients. Definer functions fix `search_path` to empty and qualify application objects.

Run `powershell -ExecutionPolicy Bypass -File tests/playlists-backend.ps1` after applying migration `202611170004_playlists.sql`. The script creates two temporary accounts and isolated fixtures, exercises actual REST/RPC/Storage requests, then removes fixtures. It uses administrative credentials only for account creation/cleanup and capacity fixture seeding; owner/foreign assertions run with their actual sessions. Credentials are never printed. Run the existing `tests/social-backend.ps1` as a regression check for other room actions.

Migration `202611170005_playlist_owner_deletion.sql` repairs account-deletion cascades: the track trigger skips a playlist revision update when that playlist's owner has already been removed from `auth.users`, because the same transaction is deleting the playlist through its owner foreign key. Ordinary finalized track deletion still increments revisions when the owner exists. The test cleanup intentionally deletes accounts while playlists and tracks remain, exercising this path.

Hosted verification on 2026-11-17: migrations 004 and 005 applied to the linked project. `tests/playlists-backend.ps1` completed with exit 0 and 49 PASS results, including both temporary account cascades and the normal finalized-deletion revision check. The pre-existing `tests/social-backend.ps1` regression suite completed with exit 0 and 36 PASS results. Both suites removed their temporary accounts and Storage fixtures; playlist tests also explicitly removed their temporary rooms. No user library content was changed.
