# Boppi hosted Supabase setup

Use the Supabase CLI from the project folder. Docker is only needed for running the local Supabase stack, not for creating a hosted project.

## Account login

Run this in your own interactive PowerShell terminal and finish the browser login:

```powershell
cd C:\Boppi
.\.tools\supabase.exe login
.\.tools\supabase.exe orgs list
```

Do not paste account access tokens or database passwords into chat or commit them. Organization IDs and project references are safe to share with the developer.

The local executable is CLI 2.65.5, downloaded from its npm distribution and verified with `--version` and `login --help`. It is kept in the ignored `.tools/` directory. This bypasses the incomplete global npx cache. New checkouts need the CLI installed separately; the binary is not committed.

## Provisioning

After login, inspect `projects create --help` for the installed CLI before provisioning. Use an existing Free organization, name the project `boppi`, and choose an available region close to the users. Do not upgrade the organization or enable paid services. Save the generated database password in a password manager.

Check existing projects first to avoid creating a duplicate. After provisioning, link this workspace with `supabase link --project-ref PROJECT_REF`. Review committed SQL migrations before applying them with `supabase db push`.

The Android application will use only the project URL and publishable key. A service-role/secret key must never enter the Android configuration or APK.

## Google identity

Configure Google OAuth separately in Google Cloud and Supabase Auth. The Android application ID is `com.boppi.app`. Native Google sign-in also requires the debug signing certificate fingerprint and a Web OAuth client ID. Keep the Google client secret in the Supabase provider configuration, never in Android source.

## Current status

The hosted `boppi` project is created and linked. Project reference: `syvafvejvzyomswdqetc`. Region: Singapore (`ap-southeast-1`). API URL: `https://syvafvejvzyomswdqetc.supabase.co`.

The generated database password is saved locally in `.tools/db-password`, excluded from source control. Move a copy into a password manager. Never include it in the Android application.

Google OAuth provider is enabled (confirmed using the public auth settings endpoint). Web client ID: `978438087486-rnekr9c54hcodgans57c0rb1ll3sm8m9.apps.googleusercontent.com`. Native sign-in uses Credential Manager with a SHA-256 nonce passed to Google and the original nonce passed to Supabase. End-to-end account selection and session verification are still required. Add your own account and invited testers in Google Auth Platform while the app is in testing. Use only `openid`, email, and profile scopes.

Create a Web application OAuth client with this authorized redirect URI:

```text
https://syvafvejvzyomswdqetc.supabase.co/auth/v1/callback
```

Create an Android OAuth client in the same Google project with:

- Package name: `com.boppi.app`
- Debug SHA-1: `91:B2:60:20:14:C1:61:17:E8:CB:A9:CD:F4:73:F9:67:09:E6:5D:C6`

In Supabase Authentication > Sign In / Providers > Google, enable Google, add the Web client ID and Android client ID (Web first), and save the Web client secret there. Do not disable nonce checking for native sign-in. The Android client will use the Web client ID as its server client ID.

The account UI is in Home > Settings > Account. Local client configuration lives in ignored `backend.properties`; copy the example file for a new checkout. Missing configuration leaves the music preview accessible and explains account availability. Google client secrets stay in Supabase, and user tokens are never logged by Boppi.

Auth lifecycle configuration: the Android SDK's Activity/process lifecycle callbacks are disabled, while automatic session loading, saving, and refresh remain enabled. Music and jam sessions must continue when the Activity backgrounds. Session observers retain the last authenticated identity during Initializing/RefreshFailure and clear it on NotAuthenticated; a temporary lifecycle status must never be treated as sign-out or clear the player. This was checked on the physical phone by pressing Home during playback and observing PLAYING with foreground media service active on the launcher.

Music storage, uploads, playback, and jam synchronization are not implemented yet. Authentication integration alone does not complete the backend roadmap.

References: [Supabase CLI](https://supabase.com/docs/reference/cli/introduction), [Google sign-in](https://supabase.com/docs/guides/auth/social-sign-in/auth-google).
