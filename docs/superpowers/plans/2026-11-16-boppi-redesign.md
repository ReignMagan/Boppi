# Boppi Android Redesign Implementation Plan

> **For agentic workers:** Follow this plan task by task. Use the existing Android project and keep each change focused.

**Goal:** Redesign Boppi's Compose preview around fast music discovery, the supplied logo, Fredoka, and selectable light/dark themes.

**Architecture:** Keep the existing single-module Compose app. Add the logo and font as local Android resources, use one theme-aware color/type system, then reshape the UI into Home, Search, Library, Jam, Settings, and a now-playing preview with persistent bottom navigation and player.

**Tech Stack:** Kotlin, Jetpack Compose Material 3, Android preferences, Fredoka variable TTF (OFL), supplied PNG logo.

**Spec:** `docs/superpowers/specs/2026-11-16-boppi-redesign-design.md`

## Global Constraints

- App remains Android-only, minSdk 26, Kotlin, and Compose Material 3.
- Do not add backend, auth, upload, or audio playback services.
- Theme choice persists locally; do not add a preferences dependency.
- Keep all preview-only actions honest and clearly labeled.
- Use the supplied logo and a purple/lavender Boppi palette; keep the visual identity distinct from Spotify.
- Bundle Fredoka from Google Fonts under its OFL license so the UI works offline.
- Do not add or run tests for this request; build the debug APK and review it manually if a device is available.

## Review Focus

- Small screen or large system font: navigation labels, track titles, and the Home message remain readable and do not overlap.
- Light theme: black-field logo remains legible as a contained mark; text and controls retain contrast.
- Dark theme: logo integrates with dark surfaces and primary actions remain distinguishable.
- Empty search: show a helpful empty state rather than an empty blank screen.
- Preview actions: unavailable online/audio features explain their status and never claim the song is playing.

---

### Task 1: Brand assets and theme foundation

**Files:**
- Create: `app/src/main/res/drawable-nodpi/boppi_logo.png`
- Create: `app/src/main/res/font/fredoka_variable.ttf`
- Create: `app/src/main/res/raw/fredoka_license.txt`
- Modify: `app/build.gradle.kts`
- Create: `app/src/main/java/com/boppi/app/ui/BoppiTheme.kt`

**Produces:** `BoppiTheme(darkTheme: Boolean, content: @Composable () -> Unit)` applying Boppi light/dark colors and Fredoka typography; a locally bundled logo resource.

- [x] Copy the supplied `C:/Users/reign/Downloads/WSL CTF/boppi.png` into `drawable-nodpi/boppi_logo.png` without recoloring or modifying it.
- [x] Register the Boppi logo as Android's adaptive launcher and round icon.
- [x] Fetch the official Fredoka variable TTF and matching OFL license from Google Fonts; keep the font file name Android-resource-safe.
- [x] Add the Compose animation dependency for built-in crossfade and content-size transitions.
- [x] Define light/dark color schemes from the supplied black/lavender mark and a Fredoka type family with clear size and weight hierarchy.
- [x] Keep system font scaling and use readable body sizes.

**Verification:** Run `gradle :app:assembleDebug --no-daemon --console=plain` with Android Studio JDK and SDK configured. Expected: `BUILD SUCCESSFUL`.

### Task 2: Familiar music navigation and screen content

**Files:**
- Modify: `app/src/main/java/com/boppi/app/MainActivity.kt`
- Create: `app/src/main/java/com/boppi/app/ui/BoppiApp.kt`
- Create: `app/src/main/java/com/boppi/app/ui/BoppiScreens.kt`
- Create: `app/src/main/java/com/boppi/app/ui/NowPlayingPreview.kt`

**Consumes:** `BoppiTheme` and the logo/font resources from Task 1.

**Produces:** Four destinations named Home, Search, Library, and Jam; mini-player and full player preview shared across destinations.

- [x] Replace the current 3-tab layout with four persistent destinations: Home, Search, Library, and Jam; open Settings from the Home profile/settings control.
- [x] Rebuild Home's first viewport around “Your music, your people,” “Add music,” “Start a jam,” and recent sample tracks so the app purpose and primary actions are clear within five seconds.
- [x] Add Search over the existing sample/owned/shared track list and a useful no-results state; do not invent catalog charts or fake users/rooms.
- [x] Rework Library into clear personal/shared sections and readable track rows; make unavailable create/add actions explain that online services are not connected.
- [x] Rework Jam around create-room and join-by-invite actions plus one short explanation of shared queues; show preview explanations on tap instead of fake live state.
- [x] Keep selected-track state app-wide; mini-player opens a now-playing preview with local-only controls clearly labeled as non-audio preview.
- [x] Use restrained Compose transitions and touch feedback so tab, theme, mini-player, and preview-sheet changes feel continuous without adding an animation library unless existing dependencies require it.

**Verification:** Build debug APK. Inspect Home, Search, Library, Jam, mini-player, and now-playing surfaces at a narrow phone width; expected: no clipped controls or misleading playback state.

### Task 3: Persistent theme choice and handoff

**Files:**
- Create: `app/src/main/java/com/boppi/app/data/ThemePreference.kt`
- Modify: `app/src/main/java/com/boppi/app/ui/BoppiApp.kt`
- Modify: `app/src/main/java/com/boppi/app/ui/BoppiScreens.kt`
- Modify: `README.md`

**Consumes:** `BoppiTheme` and the screen navigation from Tasks 1-2.

**Produces:** `ThemePreference.read(context): Boolean` and `ThemePreference.write(context, darkTheme: Boolean)` using `SharedPreferences` key `dark_theme`; new installs default to dark to match the logo and selected visual direction.

- [x] Add a Light/Dark switch in settings and persist it with Android `SharedPreferences` key `dark_theme`; initialize to dark when there is no saved choice.
- [x] Confirm the logo, typography, surfaces, navigation, mini-player, preview sheets, and preview dialogs respond to both schemes.
- [x] Update the README preview description with the redesigned screens, local theme preference, and a clear reminder that account, uploads, network rooms, and real playback remain future work.
- [x] Run `gradle :app:assembleDebug --no-daemon --console=plain`; expected: `BUILD SUCCESSFUL` and an updated `app/build/outputs/apk/debug/app-debug.apk`.
- [ ] If an Android device is connected, manually inspect one short phone viewport in both themes and review the five cases in the Review Focus list; do not add automated tests in this task.

**Handoff:** State the APK path, summarize the changed experience, and report any device-review limitation or build failure.

> Build completed successfully. No phone or configured emulator was available for the optional visual review.
