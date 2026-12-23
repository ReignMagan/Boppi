# Boppi playback, sharing, and jams implementation ledger

Scope: continue the accepted SKILL.md roadmap after verified private uploads.

- Implemented: Media3 foreground playback, signed URL renewal, notification/headset controls, player UI.
- Implemented: owner deletion and failed-upload cancellation/cleanup with two-phase Storage removal.
- Implemented: hashed library/room invitations, read-only library sharing and revocation.
- Implemented: atomic room queue/timeline commands, Realtime snapshots, synchronization and reconnect.
- Verified: 36 live backend permission/concurrency/deletion assertions, six timeline/clock unit tests, APK compilation.
- Verified on phone: real MP3 playback, foreground media notification, screen-off advancement, system media Pause/Play, room creation, Realtime connection, append, room playback, system Pause reflected in room state, and closing the test room.
- Reviewed: independent read-only review; all five functional/concurrency findings addressed and rechecked.
- Pending pilot measurement: two phones on separate networks, Bluetooth/call interruptions, long-duration playback, and reconnect latency.

The workspace is not a Git repository; work continues in the user-authorized C:/Boppi project. Backend changes extend the existing migration without replacing uploaded files. No paid services are enabled.

Ruling: room state lives in an application-scoped session, independent of Activity and ViewModel destruction, so screen-off notification controls use the same command path as in-app controls.

Ruling: existing per-upload track rows continue to hold reservations; pending/deleting rows consume quota until Storage removal is verified. This extends the working schema instead of duplicating quota state into another reservation table.

Fixes recorded: globals serialize append/share/deletion before room locks; Storage insert row locks block deletion races; closed members can leave; local Play resumes after an interruption; bounded seeks distinguish rejection from unknown network results; system Stop becomes room pause; automatic advance waits for authoritative end bounds.

Background playback regression: the default Supabase Android lifecycle callback emitted Initializing on Home, causing currentUserOrNull-based observers to clear playback and room state. Disabled lifecycle-bound Auth suspension with automatic load/refresh retained, and guarded observers against transitional statuses. Rebuilt/installed; media session remains PLAYING and foreground service remains active while the launcher is visible.

Migrations 002 and 003 applied to the existing project. Migration 003 fixes PL/pgSQL local-variable qualification discovered by live tests. Temporary test users/objects were cleaned up. The physical-phone test room was closed; the user's uploaded song was retained.

Known verification requirement: one connected phone can verify solo/background playback and room integration, but synchronization acceptance needs two physical phones on separate networks. Do not claim that measurement from a single-device test.
