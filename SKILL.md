---
name: boppi-development-plan
description: Use when developing or reviewing Boppi, the Android music player with user-uploaded MP3 libraries and synchronized listening rooms backed by Supabase Free.
---

# Boppi Development Plan

Status: Android redesign, Google identity, verified private uploads, Media3 background playback, owner deletion/unfinished cleanup, library invitations, and room queue/timeline integration implemented. Live backend tests and timeline unit tests pass; solo/background playback observed on physical phone. Multi-phone synchronization and interruption calibration remain pilot verification work.
Last reviewed: 2026-11-17.

Approved playlist extension: private ordered playlists and atomic Add all to Jam are implemented with migrations `202611170004` and `202611170005`. The latter preserves account-deletion cascades. Live API checks cover owner isolation, revision conflicts, ordering, rollback, retries, concurrency, capacity, track deletion, and account cleanup. The feature plan and remaining device checks are tracked in [the playlist plan](docs/superpowers/plans/2026-11-17-playlists.md).

## 1. Goal and agreed requirements

Build an Android music player for personal listening and listening online with friends. Users upload their own MP3 files, maintain their own libraries, choose what to share, and join duo or group rooms. Everyone in a room can manage the shared queue and control playback.

Use Kotlin, Jetpack Compose, and Supabase Free. The first complete milestone must work across separate internet connections, not just on a developer's computer.

Implementation order update: build the front-end preview first, before implementing backend services. The preview uses clearly labeled sample content and disables actions that require those services.

### Defaults chosen for the first version

These are implementation defaults, not additional requirements explicitly chosen by the user:

- Use Boppi as the working name and Android API 26 as the minimum supported version.
- Use Google sign-in through Android Credential Manager and Supabase Auth. Do not depend on a custom email delivery service for the prototype.
- Libraries are private by default. An owner may invite read-only listeners to a library; those listeners can browse and play it independently.
- A user may also explicitly share a track into a room without sharing the rest of its library. Only its owner can grant that room access.
- Library invitations and room invitations are separate. Joining a room never grants access to someone's complete private library.
- Start with a maximum of 10 members per room. All members have equal queue and playback controls; the creator additionally manages invitations and closes the room.
- Library owners manage uploads, metadata, deletion, and library membership. Collaborative library editing is outside v1.
- Distribute an APK directly to invited testers initially. Store publication is a later decision.

### Out of scope

No Spotify catalog integration, music purchasing, voice/text chat, live instrument performance, recommendations, public room discovery, iOS/web clients, transcoding, or offline downloads. A small temporary playback cache is permitted; it is not an offline library feature.

## 2. Architecture and project organization

Use one Android application module with feature packages for authentication, libraries, rooms, and playback. Use Compose Material 3, Navigation Compose, ViewModels, coroutines, and StateFlow. Keep Supabase calls in focused repositories and share the same playback service between solo and room modes.

Use Media3 ExoPlayer inside a MediaSessionService. Compose screens connect through a MediaController; they do not own an independent player. This keeps playback alive across navigation, rotation, and screen locking. Route notification/headset playback commands through the same room command path as on-screen controls when in a room.

Use the Supabase Kotlin client with Auth, PostgREST, Storage, Realtime, and a compatible Ktor engine. Pin tested stable dependency versions in a Gradle version catalog during setup. The Kotlin client is maintained separately from the Android platform; verify its current compatibility rather than copying stale versions from tutorials.

Backend responsibilities:

| Component | Responsibility |
| --- | --- |
| Supabase Auth | Identity, sign-in, session refresh |
| Postgres | Profiles, libraries, permissions, tracks, memberships, queues, authoritative room state |
| Supabase Storage | Private MP3 objects |
| Supabase Realtime | Notify authorized clients about committed room changes |
| Postgres functions exposed as RPCs | Atomic room commands, invitations, upload reservations, access checks |

Use Postgres Changes for room notifications initially. Clients fetch an authorized snapshot after joining/reconnecting. Realtime is a notification mechanism, not the only copy of room state. Do not build a separate Kotlin server or add Redis, Firebase, or a message broker.

Keep Android code under `app/`, SQL migrations and backend tests under `supabase/`, and this roadmap in `SKILL.md`. Use local developer configuration for the Supabase URL and publishable key. Never put service-role keys, signing keys, or user tokens in source control or the APK.

## 3. Product behavior

### Screens and navigation

1. Sign-in: Google sign-in, loading, cancellation, and retry states.
2. Library: owned libraries and libraries shared with the user; create a library, browse/search tracks, open upload and sharing actions.
3. Library detail: title, track list, playback, upload progress, and owner-only management actions.
4. Now playing: artwork placeholder, track details, play/pause, seek, next, previous, and queue.
5. Rooms: create a private room or enter an invitation code.
6. Room: member list, shared queue, room playback controls, add owned tracks, leave, and creator-only invitation/close actions.
7. Account/settings: sign-out, cache clearing, and a plain explanation of connection or quota failures.

Use a persistent mini-player while playback is active. Support accessibility labels, readable contrast, system font scaling, and adequate touch targets. Show empty, loading, unavailable, and retry states without exposing backend error details to users.

### Libraries and uploads

- Select an MP3 using Android's system document picker; do not request access to all files on the device.
- Read title, artist, and duration where available; fall back to the filename and allow title/artist editing. Use placeholder artwork in v1 rather than adding another upload pipeline.
- Limit each upload to 20 MiB. Check file size and local decoder compatibility before uploading. Client file checks improve usability; server-side size, ownership, and declared content-type checks remain mandatory.
- Store files under owner-scoped generated object names, not user-controlled filenames. Do not treat a claimed MIME type as proof that arbitrary uploaded bytes are valid MP3 audio.
- Reserve quota before upload, then finalize the track after success. A pending or failed upload must never appear as a playable track. Retry failed uploads explicitly and clean up abandoned objects/reservations through a documented maintenance operation.
- Use a starting application allowance of 100 MiB per user and an aggregate reservation ceiling of 800 MiB, including pending uploads. Serialize reservations in the database so concurrent uploads cannot bypass these allowances. Expired reservations require object cleanup before their capacity is released.
- These application limits leave storage headroom; they do not enforce Supabase's bandwidth quota or account for files uploaded manually through the dashboard.
- Only owners can delete tracks. Mark a track unavailable first, remove it from affected queues, and invalidate access grants before deleting its Storage object. Retrying partial deletion must be safe.

### Sharing and permissions

Use a private Storage bucket and Row Level Security on every exposed application table and storage operation. Permit track reads only for its owner, a current member of its shared library, or a current member of a room with an explicit grant for that track.

Library members have read-only access. For v1, a library member who did not upload a track cannot re-share it into another room; the owner must do so. Explain this in the add-to-room UI.

Generate unguessable invitation tokens on the server, store token hashes, expire them after 24 hours, and allow the owner/creator to rotate them. Joining through an invitation is an authenticated RPC that creates membership and checks room capacity atomically. Do not expose a list of all invitations or private resources to authenticated users.

Use short-lived signed playback URLs with a five-minute lifetime, obtained only after authorization. Refresh expired URLs and resume from the authoritative position. Do not persist URLs in track records or logs. Revocation blocks new URLs; an existing URL can remain usable until expiry, and previously downloaded audio cannot be recalled.

Room sharing grants expire when the owner unshares the track, the track is deleted, or the room closes. Removing the last queue occurrence of a track removes its grant unless it is still playing. Removing a member immediately blocks subsequent database and URL access for that member.

### Solo listening and rooms

- Solo playback uses a local queue and local controls; it does not publish room commands.
- A device participates in one room at a time. Joining a room asks the user to replace any active solo session and follows the room's current track and position.
- Everyone may add owned tracks, remove/reorder queued tracks, play, pause, seek, skip, or go to the previous queue entry. Only future queue entries are reordered. Removing the currently playing entry advances atomically; the queue is not placed in an inconsistent state.
- Repeat and shuffle are deferred. Previous starts the current track again if more than three seconds have played; otherwise it selects the previous retained queue entry. At the start of the queue it restarts that entry.
- At queue end, pause at the end of the final track. Adding a new track does not unexpectedly start playback; a member presses play or next.
- Leaving a room stops that device's room playback and releases its subscription. A creator leaving does not end playback for everyone. Closing the room does.
- Losing audio focus pauses or ducks only that device according to Android audio behavior; a phone call must not pause the room for everybody. On recovery, the device resynchronizes.

## 4. Data model and backend interfaces

Use UUID identifiers, server-generated timestamps, foreign keys, and checked constraints. Keep playback positions and durations in milliseconds. Do not persist raw audio in database rows.

| Entity | Minimum purpose and fields |
| --- | --- |
| profiles | Auth user ID and display name; avoid publishing email addresses |
| libraries | Owner ID and title |
| library_members | Library ID and invited listener ID, unique per pair |
| tracks | Owner/library IDs, object path, title, artist, duration, size, upload/deletion status |
| upload_reservations | Owner, reserved bytes, pending object path, status, expiry |
| rooms | Creator, title, active/closed status |
| room_members | Room/user IDs and join time; unique membership |
| room_track_grants | Room/track IDs, granting owner, active status |
| queue_entries | Stable entry ID, room, track, order, adding member; duplicate tracks are allowed |
| room_playback | One row per room: current entry, playing flag, anchor position, anchor server time, increasing revision |
| invitations | Scope, scope ID, token hash, expiry, creator, revocation status |
| room_commands | Room and client request ID, result/revision for retry deduplication |

Expose the following application operations as database RPCs. Their exact SQL definitions belong in migrations alongside grants and policies:

- `reserve_upload`, `finalize_upload`, `cancel_upload`: enforce ownership and quota, and return a reservation/track identifier or a clear rejection.
- `create_invitation`, `join_library`, `join_room`: validate scope, expiry, membership, and capacity without disclosing unrelated private data.
- `get_room_snapshot(room_id)`: return server time, room revision, playback anchor, ordered queue, and authorized member information.
- `apply_room_command(room_id, request_id, expected_revision, action, payload)`: validate membership and action payload, lock the room row, apply one command, increment revision, and return the resulting snapshot.
- `share_track_to_room`, `unshare_track_from_room`, `leave_room`, `close_room`: enforce resource ownership and update related state atomically.

For concurrent commands, accept the first valid command against a revision. Return a conflict with fresh state to later commands; do not silently replay a stale seek/reorder. Deduplicate retries of an already accepted request before checking its old revision. The client may offer a retry after displaying current state.

Include append/remove/reorder, play/pause/seek, next/previous, and automatic track advancement in the command actions. Functions validate room membership, available track grants, queue entry identity, valid positions, and limits inside the transaction. Revoke unnecessary direct table writes so clients cannot bypass these checks. Any SECURITY DEFINER function must check the caller explicitly, use a fixed safe search path, and have restricted execution grants.

## 5. Synchronization design

Each device streams audio directly from Storage. Supabase synchronizes control state; one phone does not rebroadcast its audio to the other phones.

The database owns the timeline. When playing:

`target position = anchor position + estimated server time now - anchor server time`

When paused, the target is the anchor position. Clamp targets to valid track bounds. Use a monotonic Android clock plus an estimated server-time offset, not the phone's wall clock alone.

1. Subscribe to room changes, then fetch a complete snapshot and server-time sample. Reconcile any overlapping notifications by revision.
2. Estimate clock offset from request/response midpoints. Refresh on reconnect and approximately every 60 seconds while connected; use low-round-trip samples and tolerate clock estimate uncertainty.
3. Publish a command only for an explicit user action or guarded end-of-track advancement. Never send playback progress every second.
4. Apply newer revisions only. Fetch a fresh snapshot after a connection gap or a version mismatch. Applying remote state must not emit another user command.
5. Check local drift approximately every two seconds. Initially tolerate up to 250 ms and seek when it exceeds 500 ms; avoid repeated corrections during active buffering. Calibrate these values using real devices.
6. At track end, any active client may request advance with its observed revision/current entry. The database accepts that transition once. Other clients refetch instead of advancing twice. If nobody is connected, there is no always-running server player; the next client reconciles the elapsed track on join.
7. A buffering device shows a local buffering indicator; other listeners continue. When ready, it seeks to the current timeline rather than resuming from a stale position.
8. On connection loss, pause the affected device, mark room controls unavailable, and avoid queuing offline commands. Reconnect with backoff, refresh authentication if necessary, fetch current state, and rejoin the timeline.

Acceptance target: on a stable connection, compatible devices converge within 500 ms after a three-second settling period. This is a test target, not a guarantee of sample-accurate synchronization. Bluetooth output latency and unstable networks can increase audible differences.

## 6. Development milestones and checks

Execute these in order. Complete each deliverable and its checks before expanding the next one. Add focused automated tests for new permission, queue, quota, and synchronization logic; use real devices for audio behavior.

### Milestone 1: Android foundation and identity

- [ ] Create the single-module Compose app, pin compatible dependencies, and establish local configuration without secrets in source control.
- [ ] Create the Supabase Free project and configure Google sign-in for debug/test application signatures.
- [ ] Implement session restoration, sign-out, and the Library/Rooms navigation shell.
- [ ] Verify sign-in, cancelled sign-in, expired-session recovery, rotation, and process restart on API 26 and a current Android version.

Exit: a tester can install the APK, sign in, restart the app, and safely sign out.

### Milestone 2: Private library and solo playback

- [ ] Add migrations, private bucket policies, upload reservations, track lifecycle, and owner-only library access.
- [ ] Implement MP3 selection/upload, progress/retry, metadata editing, local search, and deletion.
- [ ] Implement MediaSessionService playback with notification controls, seeking, audio focus, and headset disconnect handling.
- [ ] Test oversized/invalid files, denied access from another account, concurrent quota reservations, interrupted uploads, expired playback URLs, deleted objects, and deletion retries.

Exit: an owner uploads an MP3 and plays it with the screen locked; a second account cannot access it.

### Milestone 3: Shared libraries

- [ ] Add invitations and read-only memberships, with invite expiry/rotation and owner revocation.
- [ ] Show owned/shared libraries and make owner-only actions unavailable to listeners.
- [ ] Test independent playback by an invited account, rejected expired tokens, unrelated-account access, revocation, and inability to re-share another owner's track.

Exit: an invited friend can browse/play a shared library while private libraries remain inaccessible.

### Milestone 4: Rooms and equal controls

- [ ] Add room membership, explicit track grants, ordered queue, playback state, and atomic command RPCs.
- [ ] Implement create/join/leave/close flows and all-member queue/playback controls.
- [ ] Test a duo and a group; capacity checks; duplicate tracks with different entry IDs; unauthorized joins/commands; simultaneous skips, seeks, and appends; retry deduplication; removal/deletion of the playing track; and queue end behavior.

Exit: room state remains consistent when multiple people control it at once. Joining a room exposes only tracks explicitly shared there.

### Milestone 5: Synchronized listening and recovery

- [ ] Connect room revisions to the playback service, add server-clock estimation and drift correction, and route system media controls through room commands.
- [ ] Add late-join, reconnect, buffering, focus recovery, signed-URL refresh, and once-only automatic advancement.
- [ ] Unit-test target-position calculations, pause handling, bounds, stale revisions, uncertain clock samples, and correction thresholds using fake clocks.
- [ ] Test on at least two physical phones on different networks, then a three-person room. Measure convergence after joining, seeking, buffering, and reconnecting. Verify that a call or headset removal affects only that listener.

Exit: the synchronization acceptance target is met in recorded stable-network trials; limitations are documented from measurements.

### Milestone 6: Free-tier pilot and handoff

- [ ] Verify RLS and RPC permissions with owner, invited listener, room-only member, unrelated user, and unauthenticated test identities. Exercise actual API requests, not only hidden UI buttons.
- [ ] Review storage, bandwidth, database, and Realtime usage in the Supabase dashboard during a small friend-group pilot.
- [ ] Finish accessible empty/error/loading states and test screen-off playback for at least 30 minutes with a track transition.
- [ ] Run Android unit tests, lint, debug assembly, and connected UI tests; run backend permission/concurrency tests against a local or isolated test Supabase instance.
- [ ] Produce a test APK and document configuration, migration application, stale-upload cleanup, usage checks, free-project resume, and private backup/recovery steps. Keep original MP3s outside Supabase.

Expected Android checks after the project exists: `./gradlew testDebugUnitTest lintDebug assembleDebug` and `./gradlew connectedDebugAndroidTest` (use `gradlew.bat` on Windows). Passing builds alone do not establish synchronization quality or backend isolation.

Exit: invited testers can sign in, upload, listen alone, share a library, and join a working synchronized room across the internet.

## 7. Free-tier limits, rollout, and maintenance

Supabase Free currently lists 1 GB file storage, a 500 MB database, 5 GB uncached egress, and a separate 5 GB cached egress allowance. Projects may pause after one week of inactivity. These quotas are shared by the project/organization as defined by Supabase, not granted separately to each user. Recheck current terms before deployment; do not enable a paid plan or paid add-ons as an implicit implementation step.

Do not assume private audio qualifies for cached transfer allowances. Conservatively budget against uncached egress. For illustration, 128 kbps audio is approximately 58 MB per listener-hour before protocol overhead; five listeners for one hour consume approximately 288 MB. Actual MP3 bitrates, seeks, retries, and other backend traffic change usage.

Start with three to five testers and a small library. Check usage before expanding. If free limits are reached, explain the restriction and stop/reduce testing; do not silently upgrade. Application upload caps cannot guarantee bandwidth availability. A prototype on Free is viable; unlimited or uninterrupted streaming is not promised.

Use a bounded session cache to avoid redundant requests, clear it at sign-out or room departure, and avoid exposing private media to another account on the same phone. Do not add cache prefetching that increases transfer merely to populate future tracks.

No production SLA, paid automated backups, music catalog, or publishing fees are included in this plan. Store only audio the uploader is permitted to share. Retain original files and export database/migrations privately before destructive changes. Measure playback failures and reconnect behavior without logging invitation tokens, signed URLs, or audio contents.

## 8. Documentation and implementation boundaries

This is a project-specific roadmap in the user-requested `SKILL.md` file. It is not installed as a global Codex skill and does not authorize deployment, paid services, or unrelated application features.

When implementation starts, inspect the current project and preserve existing work. Update checkboxes only after the deliverable and its verification pass. Record significant changes to the defaults here so the plan continues to describe the actual app. Create supporting documentation only when it serves a concrete implementation or maintenance need.

Before declaring the first version complete, confirm every milestone exit criterion with evidence and distinguish automated checks from real-device observations. Unfinished checks and measured limitations belong in the handoff.

### Primary references

- [Supabase pricing and free quotas](https://supabase.com/pricing)
- [Supabase egress accounting](https://supabase.com/docs/guides/platform/manage-your-usage/egress)
- [Supabase Kotlin installation and Android requirements](https://supabase.com/docs/reference/kotlin/installing)
- [Supabase Google sign-in](https://supabase.com/docs/guides/auth/social-sign-in/auth-google)
- [Supabase Storage access control](https://supabase.com/docs/guides/storage/security/access-control)
- [Supabase Realtime Postgres Changes](https://supabase.com/docs/guides/realtime/postgres-changes)
- [Android Media3 background playback](https://developer.android.com/media/media3/session/background-playback)
