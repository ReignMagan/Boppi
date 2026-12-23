# Boppi

Boppi is an Android music app for personal libraries and listening with friends. The current build has Fredoka, the Boppi logo, four music-focused tabs, and saved light/dark themes. Sign in with Google under Home > Settings > Account, upload private MP3s, and play through the background media service. Share a read-only library by invitation or start a private jam with an equal-control shared queue. Signed-out browsing shows samples.

## Backend configuration

Copy `backend.properties.example` to `backend.properties` and fill in your Supabase URL, publishable (or legacy anon) key, and Google Web OAuth client ID. This file is ignored by source control. These client values are bundled into the APK; never supply a service-role key or Google client secret. Builds without these values show an account configuration message while keeping the preview available.

Google Cloud must register the application package and signing certificate, and Supabase must enable Google with the corresponding client IDs. See [Supabase setup](docs/supabase-setup.md). Supabase Auth manages saved sessions and refresh. Verify account selection, cancellation, sign-out, and relaunch on a real device before inviting testers.

Signed-in users can pick an MP3, edit its title/artist, and upload to a private personal library. The 20 MiB file limit and storage reservation allowances are enforced in Postgres/Storage. Delete owned songs or remove unfinished uploads in Library to release storage after object removal. See [private library behavior](docs/private-library.md), [sharing and room client behavior](docs/social-client.md), and [backend RPCs](docs/social-rpc.md).

Playback uses Media3 ExoPlayer inside a MediaSessionService, including notification/headset controls and signed URL renewal. Rooms use authorized Realtime notifications plus versioned snapshots and a server-clock timeline; losing connectivity pauses that listener. Members may add only their own tracks to a room. Library members cannot re-share an owner's songs.

Create private playlists in **Library > Playlists > Create playlist**. Select your uploaded songs, then use Edit songs to remove or reorder them. Play starts the saved order through the existing background player. In a jam, choose **Add songs > Playlists > Review playlist > Add all N songs**. The server appends the whole list atomically without restarting the current song. Deleting a playlist keeps your MP3s and songs already queued in a jam. Playlists and retained room queues each allow up to 500 songs. See [playlist RPCs and tests](docs/playlists-rpc.md) and [Android behavior](docs/playlists-client.md).

Playlist verification (2026-11-17): 49 live playlist API assertions, 36 existing social regression assertions, and 17 Android unit tests passed. On the connected Infinix, creation with two real MP3s, persistence after force-stop/relaunch, background solo playback, ordered empty-room append, a second append during playback without restarting the song, confirmed leave-and-play, and playlist deletion were observed. Cross-phone propagation and synchronization, large-font layouts, and a full light-theme device pass remain unverified.

Verification so far: live permission/concurrency/deletion API checks, focused timeline unit tests, and solo/background playback observed on the connected phone. Multi-phone synchronization accuracy, real call/Bluetooth behavior, and a long-duration pilot remain unverified. A five-minute signed URL may remain usable until expiry after access is revoked.

## Run the preview

Open this folder in Android Studio, allow Gradle to sync, and run the `app` configuration on an Android 8.0 (API 26) or newer device or emulator. The Android SDK and internet access for the first dependency download are required.

To build from a terminal, set `ANDROID_HOME` to your Android SDK and use JDK 17 or 21:

```powershell
.\gradlew.bat :app:assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. The interface tests can be run on a connected device with `./gradlew.bat :app:connectedDebugAndroidTest`.

The development roadmap and future backend requirements are in [SKILL.md](SKILL.md). Do not add service-role credentials to the app or repository.
