# Boppi Android Redesign

## Intent

Redesign the existing Kotlin and Jetpack Compose music-player preview so a first-time user can quickly understand that Boppi is for their own music and shared listening with friends. Keep the interface friendly to Fredoka, use the supplied Boppi logo, and offer both light and dark appearances. The visual direction may take familiar music-app navigation cues from Spotify, while keeping Boppi's own identity and the product's focus on user-uploaded music and listening rooms.

## Goals and acceptance

- Within five seconds on Home, a new user can identify Boppi as a personal music library with a way to start listening with friends.
- The main screens are reachable through four persistent bottom destinations: Home, Search, Library, and Jam.
- A compact player sits above navigation when a track is selected and opens a full now-playing view.
- A light/dark setting is easy to find and remains selected after app relaunch.
- Fredoka is bundled locally and used throughout the app with a clear size/weight hierarchy and readable supporting text.
- The provided logo is recognizable on both theme backgrounds and is used without replacing or redrawing it.
- Upload, account, playback, library sharing, and online room actions remain clearly preview-only until their services exist; the redesign must not imply those operations already work.
- Screens show useful empty/preview states, labels, touch feedback, and accessibility descriptions. Long labels, system font scaling, and narrow Android screens must remain usable.

## Approaches considered

1. **Spotify-like information architecture with Boppi's own styling — chosen.** Use Home, Search, Library, and Jam destinations, quick access to music, a persistent mini-player, and a focused player. Use Fredoka, the supplied mark, and a distinct Boppi purple/lavender palette. This gives familiar music-app flow without copying Spotify's brand or implying a commercial catalog.
2. **A room-first social app.** Lead Home with friend activity and rooms, then tuck personal music away. This underplays the user's own uploaded library and makes solo listening harder to find.
3. **A collection-first library manager.** Lead with files, folders, and management controls. This makes the product feel like a file browser and obscures the shared-listening idea.

The user selected support for both light and dark themes. Apply the same screen structure in each, using theme-specific surfaces and text colors. The supplied logo has a dark field; preserve it as a contained brand tile in the light theme and let it sit naturally against dark surfaces in the dark theme.

## Screen and interaction design

- **Home:** Boppi logo and profile/settings access; a concise welcome line such as “Your music, your people”; two immediately understandable actions, “Add music” and “Start a jam”; then recent/quick-pick tracks. Keep the first viewport focused on these choices. Clearly identify sample content.
- **Search:** A prominent search field scoped to the user's own and shared libraries, followed by recent tracks or a helpful empty state. No mock commercial catalog or genre charts.
- **Library:** Clear owned/shared library views, create/add entry points, and simple track rows with cover art, title, and artist.
- **Jam:** One clear create-room action, one join-by-invite action, and a brief explanation of shared queues and equal playback controls. Do not show fake live rooms or members.
- **Now playing:** Large supplied/sample artwork, track details, position, play/pause, previous/next, and queue entry point. Preview controls may update local presentation state only and must be labeled as a preview; they do not claim audio is playing.
- **Settings/theme:** Theme choice is available from the profile/settings area and is saved locally. Use the same layout and content in both themes.
- **Preview-only operations:** Tapping an unavailable service action opens a concise explanation that the feature is not connected yet, rather than silently doing nothing or pretending to complete it.

## Implementation boundaries

- Keep one Android application module, Kotlin, Compose Material 3, and existing project conventions. No backend, playback engine, authentication, uploads, or new server/API work is part of this redesign.
- Keep screen state local and minimal; persist only the theme choice using Android's existing local preference mechanism.
- Bundle the supplied logo as an Android image resource. Bundle Fredoka font files locally so the appearance does not depend on network access.
- Adapt the taste skill's emphasis on a cohesive visual system, readable hierarchy, distinct brand expression, and restrained interactions to native Compose. Its website-only scripts and browser page rules do not apply to Android screens. User-provided lavender branding takes precedence over its website palette rules.
- Modify the existing Compose UI, app resources, and dependencies only as needed for local font/resource support. Do not add a second design system or unrelated feature.

## Assumptions

- The four bottom destinations above are the preferred Spotify-familiar navigation; Settings stays reachable from the profile control instead of taking a fifth bottom slot.
- “Similar to Spotify” means familiar information architecture and low-friction playback discovery, not copied visuals, wording, logos, or a licensed catalog.
- Sample songs remain demonstrative content until real libraries and playback are implemented.
- The Android front-end preview is the deliverable. Cloud services and actual audio behavior follow in later work.
