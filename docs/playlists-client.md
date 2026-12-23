# Android playlist client

`PlaylistViewModel` loads private playlists after Supabase has restored authentication. Only real `NotAuthenticated` or an account change clears account data; initialization and token-refresh failures retain it. List/detail loading, retry messages, a mutation busy state, and an explicit refresh after an unknown write are separate from the library's upload state.

`PlaylistSummary`, `PlaylistDetail`, and `PlaylistEntry` mirror the RPC fields documented in `playlists-rpc.md`. Entries retain their stable IDs and availability flags. `PlaylistDetail.trackIds` returns saved position order. A playlist is playable only when nonempty and every entry is available.

The client uses only checked RPCs:

- `list_playlists()` and `get_playlist_detail(p_playlist_id)` read.
- `create_playlist(p_title, p_track_ids)` creates in one request, including empty playlists.
- `rename_playlist(p_playlist_id, p_expected_revision, p_title)` changes a name.
- `set_playlist_entries(p_playlist_id, p_expected_revision, p_track_ids)` saves the complete selected order in one request.
- `delete_playlist(p_playlist_id, p_expected_revision)` deletes references, preserving audio files and existing room queue entries.

A conflict replaces the preview with the server's latest detail and explains that the user must review before editing again. An unknown write does not retry automatically: Save remains disabled until a fresh read. This prevents blind resubmission; creation has no idempotency key, so check the refreshed list before creating again after a timeout. A failed refresh preserves existing data.

`PlaylistBrowser` provides Library's list/detail area, creation, rename/delete confirmation, search over the owner's ready uploads, multi-selection, removal, and labeled Move up/Move down controls. Changes remain local to its editor until Save. Unavailable existing entries remain visible and must be removed before a replacement can save. Theme colors and typography come from `BoppiTheme`, using the existing queue vector and Material play vector without new assets or dependencies.

Solo playback calls `onPlay(orderedTrackIds, selectedTrackId)`; the app supplies the existing playback service and any jam-leave confirmation. This component creates no player.

`PlaylistPicker` is a panel for the existing Jam Add songs sheet's Playlists tab. It accepts `vm`, `busy`, `roomRemaining`, `onAdd`, and an optional modifier. Both components accept `completedVersion`, `addedPlaylistId`, and `addError` from the shared room state. Both own the same review dialog showing the playlist name, song count, duration, append behavior, and sharing disclosure. Confirmation calls the supplied callback with the reviewed playlist ID/revision via its full `PlaylistDetail`. The dialog stays through submission and errors and closes only when the completion version increases for that playlist. Refresh closes the review and loads the latest detail for another explicit review. Capacity, availability, emptiness, and busy state disable submission before the server's final validation.

Build, model tests, and app integration are verified by the parent implementation task. This file does not claim device, font scaling, light/dark visual, screen-off playback, or two-phone synchronization checks have run. Those require the integrated app and connected devices.
