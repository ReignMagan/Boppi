# Private MP3 upload milestone

The `music` bucket is private. Owners can insert only into a database-reserved path. Track reads require ownership, shared-library membership, or a current room grant. Clients cannot directly write track rows or overwrite objects. Storage deletion is allowed only for an owner's tombstoned (`deleting`) object, after the database has removed its sharing grants and queue entries.

`reserve_upload` takes a client request UUID and immutable metadata, locks the aggregate quota, and reserves capacity before Storage accepts the MP3. Retrying the same request is idempotent. Each file is limited to 20 MiB; pending and ready rows count toward a 100 MiB owner allowance and an 800 MiB project allowance. These allowances do not control bandwidth or dashboard uploads.

`finalize_upload` checks the stored object's size and declared MIME type before marking a track ready. The Android app validates a bounded private cache copy with Android's MP3 extractor and reads its duration before reservation. Storage MIME restrictions do not prove that arbitrary clients submitted real MP3 audio. Do not treat uploads as trusted executable content; server audio decoding/transcoding is outside this milestone.

## User flow

Sign in, tap Add music, choose an MP3 from Android's document picker, edit its title/artist, and upload. The app shows checking, reserving, uploading, and finishing stages. A successful upload refreshes Home, Search, and Library. Retry a failed upload with unchanged metadata; it reuses the reservation ID and can finalize an object after an ambiguous network response. No broad storage permission is requested.

Account changes cancel work and clear the previous user's in-memory library. A ViewModel preserves the selected file during rotation. Process death does not restore an unfinished transfer. Pending uploads appear under Unfinished uploads with an explicit removal action; they continue consuming quota until object removal and database finalization succeed. Playback, shared libraries, and rooms are now connected. Post-upload metadata editing is still outside this implementation.

File-picker callbacks arriving while authentication restores are queued instead of silently discarded. Persistable read permission is requested when the provider supports it. A null picker result shows an explicit no-selection message. Checking, upload, and library refresh show progress indicators; success opens Library and displays confirmation. If the provider returns no URI, no reservation or upload has occurred.

Device regression observation: Auth can briefly report no user after initialization, before emitting the restored session. Library loading is not an authentication-readiness signal. A picker result during this interval now waits for a signed-in library state for up to 15 seconds and retains its URI across the transient event. Failure to restore shows an explicit sign-in error. The same MP3 from the reported failing flow was selected, inspected, uploaded, and observed in the personal Library on the connected Infinix phone after this fix.

## Deletion and pending reservation cleanup

There is no quota release based solely on age. An expired row can still have a stored object. In Library, Delete (owned songs) or Remove (unfinished uploads) first calls an authenticated RPC to mark the row deleting, invalidate sharing grants, and update affected room queues. The Storage API then removes the object. A final RPC verifies absence before deleting the reservation row and releasing capacity. Both phases are safe to retry. Cancelling a failed upload uses the same path; cancellation before any attempted upload simply discards the local file.

`can_insert_music` holds a row lock for the Storage metadata insert, so the tombstone operation waits for an in-flight insert instead of reclaiming its capacity prematurely. Global mutation locking serializes append/share/deletion before room locks. Automated scheduled cleanup and durable process-death transfer retries remain later pilot work; owners can clean up through the app without an operator. Do not directly delete Storage metadata rows.

## Verification

Run `supabase/tests/private-library.ps1` from PowerShell after CLI login. It reads privileged credentials in memory, creates two temporary email-confirmed accounts without sending mail, exercises actual REST/Storage requests, and removes its objects and accounts in `finally`. Do not run this against an unrelated project. Its project reference is intentionally pinned to Boppi.

The original checks cover private row isolation, anonymous denial, denied direct writes, reservation idempotency, oversized-file rejection, missing-object finalization, forbidden foreign uploads/URLs, and pending reservations counting toward quota. `tests/social-backend.ps1` adds 36 live sharing/room/deletion assertions using isolated accounts, including concurrent commands and actual Storage removal. Tiny Storage fixtures test authorization, not audio validity. A real MP3 upload and playback were observed on the phone. Concurrent quota saturation, large-library pagination, and interrupted/process-death transfer recovery still need pilot checks.
