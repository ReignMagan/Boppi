# Playlists and Add Playlist to Jam Implementation Plan

> **For agentic workers:** Use the existing Boppi roadmap and execute this plan task by task after the proposed behavior is approved. Check off deliverables only after their checks pass.

**Goal:** Let a user create an ordered playlist of uploaded songs and add that entire playlist to a jam with one action.

**Architecture:** Store playlist metadata and ordered song references in Supabase Postgres. Reuse the current library, Media3 player, room snapshot, permissions, revision checks, and command retry mechanism. Extend the existing transactional room command with `append_playlist`; do not loop over the single-song network action.

**Tech stack:** Existing Kotlin/Jetpack Compose Android module, Supabase Kotlin client, Postgres RPCs/RLS, Media3. No new service or dependency is expected.

**Status:** Implemented. Migrations 004/005 applied. Live backend checks and Android unit tests pass; one-phone creation, persistence, playback, batch append, and deletion observed. Remaining cross-phone and accessibility checks are listed below.

## Proposed product decisions

These defaults were accepted with the plan approval.

- Playlists are private and belong to their creator.
- The first version uses the creator's own uploaded, finalized MP3s. This keeps every saved playlist eligible for room sharing under Boppi's existing owner-only grant rule.
- A playlist stores references to songs; it does not upload or duplicate the MP3 files.
- Users can create, rename, delete, add/remove songs, and reorder songs in a playlist.
- One song appears once per playlist in this version. Room queues still allow duplicates, including songs already present before a playlist is added.
- Adding a playlist appends its songs to the end of the jam queue in the saved order. It does not replace the queue, interrupt the current song, or automatically press Play.
- Adding to an empty room selects the first added entry at position zero and leaves playback paused, matching today's single-song behavior.
- Later playlist edits do not modify a queue that already received it. The room receives a snapshot of the playlist at the accepted command.
- Deleting a playlist deletes only the playlist and its entries. Uploaded songs and existing jam queue entries remain.
- Start with a maximum of 500 songs per playlist and 500 retained entries per room queue. The playlist size matches the existing solo player's queue limit. Show the capacity limit before submitting; enforce it on the server too.

## Why this approach

Use saved playlists plus one atomic `append_playlist` action on the existing `apply_room_command` RPC. It fits the current permissions and synchronization design and provides one clear success/failure result.

Repeatedly calling the current `append` action would allow partial completion, multiple room revisions, and ambiguous retry behavior. A client-only playlist would disappear across reinstall or another phone. Neither meets the proposed feature's reliability needs.

## User experience

### Create a playlist

1. Open Library and choose the new Playlists section.
2. Tap Create playlist, enter a name, and select songs from My music with search and checkboxes.
3. Tap Save. Show progress, then the playlist detail with its name, song count, total duration, and ordered tracks.
4. Provide Edit songs and a simple reorder control in the detail screen. A clear empty state offers Add songs.

Keep Fredoka, the existing rounded artwork placeholders, lavender accents, icon playback controls, and the current custom bottom navigation. Playlists live in Library; do not add another navigation destination. Use a generated local cover treatment rather than another artwork upload pipeline.

### Listen alone

- Playlist detail has Play and track selection. Both use the existing MediaController and background service with the playlist's order.
- Tapping a particular track starts there, with the rest of that playlist as the solo queue.
- If currently in a jam, preserve the existing explicit switch/leave behavior before solo playback.

### Add a whole playlist to a jam

1. In Jam, tap Add songs and switch between Songs and Playlists in that panel.
2. Select a playlist and review its name, track count, and duration.
3. Tap **Add all N songs**. Show that it will add to the end of the shared queue and share those tracks with this room.
4. Disable duplicate submission while pending. Submit one room command with one request ID.
5. On success, dismiss the picker, show **N songs added to the queue**, and show the refreshed Up next list. All listeners receive the same committed revision through existing Realtime handling.

Also provide Add to current jam in playlist detail when a room is active. Both entry points use the same client method and RPC action.

### Clear failure behavior

- Empty playlist: Add all is unavailable; offer Add songs.
- Deleted/deleting/unavailable song: show the affected entries and require a refresh or edit. Do not silently add only part of the playlist.
- Playlist changed after preview: refresh its contents and ask the user to submit the updated selection.
- Room changed after preview: return the existing revision-conflict behavior; refresh the queue before retrying with a new intent.
- Network result unknown: retain the original request ID/payload and offer the existing safe retry. Do not issue a new batch automatically.
- Room closed, membership revoked, or insufficient queue capacity: make no queue or grant changes and explain the failure.

## Data and permission design

New migration: `supabase/migrations/202611170004_playlists.sql`.

| Table | Fields and purpose |
|---|---|
| `playlists` | UUID ID, owner ID, title (trimmed, 1–100 characters), increasing revision, creation/update timestamps |
| `playlist_entries` | Stable UUID entry ID, playlist ID, track ID, ordered position; unique playlist/song and playlist/position |

- Enable RLS on both tables. Only the owner can read a playlist or its entries.
- Revoke direct client writes. Checked RPCs enforce ownership, valid ready tracks, title limits, size limits, and ordering.
- Entry inserts must reject another user's tracks, including tracks accessible through a shared library or room grant.
- Reuse advisory lock `790162001` for mutations that interact with tracks/rooms. Acquire it before room/playlist/track locks, consistently with existing append/share/deletion operations.
- Playlist write RPCs check `expected_revision` so two devices cannot silently overwrite each other's edits.
- Use a deferrable position uniqueness constraint, as needed, to reorder without transient collisions.
- Final track deletion cascades its playlist references and increments affected playlist revisions in the same transaction, using a BEFORE DELETE track trigger while the references still exist. A deleting track remains visibly unavailable until final deletion.
- Playlist deletion cascades only playlist entries. It must never delete audio or room queue entries.

Suggested RPC interfaces:

- `create_playlist(p_title, p_track_ids[])` → playlist detail. An empty list is allowed.
- `rename_playlist(p_playlist_id, p_expected_revision, p_title)` → updated detail or conflict.
- `set_playlist_entries(p_playlist_id, p_expected_revision, p_track_ids[])` → checked ordered replacement. Use for adding, removing, and reordering up to 500 songs.
- `delete_playlist(p_playlist_id)` → idempotent owner-only deletion result, without disclosing foreign playlist data.
- `get_playlist_detail(p_playlist_id)` → header/revision, ordered entries, availability, song count, and duration.

Use fixed safe search paths, restricted execution grants, explicit caller checks, and validated UUID arrays in every definer function.

## Atomic add-to-jam command

Extend the current `apply_room_command` with:

```text
action: append_playlist
payload: { playlist_id, playlist_revision }
```

Keep the existing room ID, request ID, and expected room revision parameters.

Within the same transaction:

1. Acquire the established advisory lock, then the room and playlist locks in documented order.
2. Verify current active room membership.
3. Deduplicate an already accepted request before checking old room/playlist revisions. An accepted retry must remain a no-op even if the playlist has since changed or been deleted.
4. Check room revision and playlist ownership/revision.
5. Load entries in saved order. Validate the complete set: not empty, within limits, owned by the caller, and all tracks finalized/available.
6. Validate that the entire batch fits the room queue. Add the same queue-cap check to single-song append; legacy rooms already over the cap may still play/remove/reorder but cannot grow.
7. Grant this room access to each included track using the existing track-grant rules. Keep duplicate grants idempotent.
8. Insert one new stable room queue entry per playlist song, after the existing last position. Songs already elsewhere in the room still get a new queue occurrence.
9. Preserve current playback/anchor for nonempty rooms. If empty, initialize the first entry paused at zero.
10. Increment the room revision once, record the accepted command once, and return the existing snapshot plus an `added_count` result.

If any validation fails, roll back all queue entries and grants from this action. Do not upload files or create signed URLs in this transaction. Other members retain equal controls afterward; editing the original playlist does not update room entries.

## Implementation tasks

### 1. Private playlist persistence

Files: new playlist migration and `tests/playlists-backend.ps1`.

- [x] Add tables, indexes, RLS, checked edit/read/delete RPCs, and track-deletion revision handling.
- [x] Exercise actual API requests with two temporary accounts: owner CRUD works, foreign read/write is denied, shared-only tracks cannot be inserted, invalid titles/arrays/positions are rejected, and stale edits conflict.
- [x] Verify playlist deletion leaves Storage objects and room queues untouched.

Exit: playlists persist securely across app restarts and can be edited in order.

### 2. Atomic room batch command

Files: extend the new migration; extend backend tests; update `docs/social-rpc.md`.

- [x] Add `append_playlist`, room/playlist revision checks, deduplication, and consistent queue capacity validation.
- [x] Verify order, one room revision increment, unchanged current track/position, paused empty-room behavior, and complete rollback when any song is unavailable or unauthorized.
- [x] Verify lost-response retry adds no duplicates, an intentional second request appends another batch, stale requests conflict, concurrent batches serialize, and deletion cannot race an append into inconsistent grants/entries.

Exit: one request inserts a complete authorized playlist safely.

### 3. Android playlist library and solo listening

Files: new `data/PlaylistViewModel.kt`, new `ui/PlaylistScreens.kt`; modify `ui/BoppiScreens.kt`, `ui/BoppiApp.kt`, and `MainActivity.kt` to supply state and navigation.

- [x] Add Library's Playlists section, create dialog, searchable owned-song multi-select, playlist cards/detail, rename/delete, and reorder actions.
- [x] Preserve loading/error/retry states and clear account-specific data on real sign-out/account change, retaining the recent background-auth fix.
- [x] Reuse `PlaybackViewModel.playQueue` and the existing service. Do not create another player.
- [ ] Check playlist ordering, empty states, narrow screens, font scaling, accessibility labels, and light/dark appearance.

Exit: create a playlist, relaunch the app, open it, and play its songs in order with the screen off.

### 4. Jam playlist picker and feedback

Files: modify `data/SocialViewModel.kt`, `ui/JamDialogs.kt`, `ui/SocialScreens.kt`, and the playlist detail action.

- [x] Add one `appendPlaylist(playlistId, playlistRevision)` method using the existing pending-command retry machinery.
- [x] Add Songs/Playlists choices to the Add panel and the Add all N songs review action.
- [x] Make successful feedback reflect the server's committed added count; handle conflicts, missing songs, closure, capacity, and unknown network results without claiming premature success.
- [ ] Check the picker and resulting ordered queue on the phone; verify another listener receives the committed update.

Exit: a user adds a full playlist to an existing jam with one confirmed action.

### 5. Final checks and handoff

- [x] Run isolated backend permission/ordering/concurrency tests and focused Android client tests for batch retry/result handling.
- [x] Build the APK and install only on the intended connected phone.
- [x] Test a playlist with multiple real MP3s; add it while a jam song is playing and confirm that song does not restart.
- [x] Test empty room, duplicate batch retry, playlist edit after enqueue, deleted-track rejection, and playlist deletion without audio loss.
- [ ] Verify the queue update and continued synchronization on two phones. Report any unavailable hardware/network checks honestly.
- [x] Update README, roadmap, and feature documentation with actual verification results.

## Scope for a later version

Collaborative or public playlists, playlist invitation links, artwork uploads, external-service playlist imports, shuffle/repeat, offline editing, and replacing the entire room queue are separate features. They are not needed for creating a personal playlist and adding it to a jam.

## Verification recorded on 2026-11-17

- Hosted migrations 004 and 005 applied. Playlist API suite: 49 PASS; existing social regression suite: 36 PASS. Temporary API test accounts and objects removed.
- Final Android debug assembly and all 17 unit tests passed; installed on Infinix X6882, serial ending 9757.
- Phone: created a two-song playlist, force-stopped/relaunched and reopened it, played in background after Home, added it to an empty test jam in saved order, and deliberately added a second batch while playing. The same track advanced from 147655 ms to 150656 ms with no restart and Up next increased from 1 to 3.
- Confirmed leave-and-play switched to solo only after successful room departure. Deleting the test playlist kept playback/audio intact. Test playback was paused afterward.
- Reviewed and fixed reconnect visibility when a command result is unknown. Backend retries retain request IDs; the accepted batch retry after playlist deletion is covered by live API tests.
- Not checked: a second physical listener, different-network synchronization, full large-font/narrow-screen/light-theme device coverage, long screen-off transitions, or full instrumented/lint suites. These remain open above.