# Music Discovery Android App

A Kotlin + Jetpack Compose (Material 3) Android app targeting `minSdk 26` / `targetSdk 35` for exploring musical lineage, release credits, live recordings, and exporting curated playlists to YouTube Music.

## Tech Stack

- **UI:** Jetpack Compose + Material 3 + Navigation Compose
- **Networking:** Retrofit + OkHttp + Kotlinx Serialization
- **Local Caching:** Room (`search_history` & `discovery_cache` tables)
- **Live Audio Streaming:** AndroidX Media3 ExoPlayer (Archive.org MP3 streams)
- **YouTube Integration:** YouTube Data API v3 (`POST /youtube/v3/playlists`, `POST /youtube/v3/playlistItems`) via Google Play services OAuth (`https://www.googleapis.com/auth/youtube` scope)

## Screens

1. **Seed Search Screen:** Search for any seed artist, browse quick examples, or reopen cached searches stored in Room.
2. **Discovery Screen:**
   - **Lineage tab:** AllMusic Cloud Run (`similar_to`, `influenced_by`, `followers`, `associated_with`). Tap any artist to pivot, or tap `+` to queue for playlist building.
   - **Credits tab:** Discogs `/database/search` results with release/master/artist filtering and playlist queueing.
   - **Live tab:** Archive.org `advancedsearch.php` + `/metadata/{identifier}` playable MP3 recordings with inline Media3 ExoPlayer play/pause and a seekable mini-player bar.
3. **Playlist Builder Screen:** Manage selected tracks, add custom tracks, customize playlist title/privacy, and tap **Save to YouTube Music** to create and populate the playlist via Google OAuth and open it directly in YouTube Music via `Intent`.

---

## Manual Credential Setup

No API keys or OAuth client secrets are committed to this repository. Follow the steps below before building the app.

### 1. Create `local.properties`

Copy `local.properties.example` to `local.properties` inside `/android-app/`:

```bash
cp local.properties.example local.properties
```

Then fill in the `BuildConfig` fields (plus your Android SDK path if Android Studio doesn't add `sdk.dir` automatically):

```properties
sdk.dir=/path/to/your/Android/Sdk
DISCOGS_TOKEN=YOUR_DISCOGS_PERSONAL_ACCESS_TOKEN
ALLMUSIC_CLOUD_RUN_URL=https://YOUR_ALLMUSIC_CLOUD_RUN_URL.run.app/
```

### 2. Discogs Personal Access Token (`DISCOGS_TOKEN`)

1. Sign in to [Discogs](https://www.discogs.com/) and go to **Settings → Developers** ([https://www.discogs.com/settings/developers](https://www.discogs.com/settings/developers)).
2. Click **Generate new token**.
3. Paste the generated token into `DISCOGS_TOKEN` in `android-app/local.properties`.

### 3. AllMusic Cloud Run URL (`ALLMUSIC_CLOUD_RUN_URL`)

1. Deploy the microservice in `../allmusic-service/` following `../allmusic-service/README.md`.
2. Copy the deployed Cloud Run HTTPS URL (e.g., `https://allmusic-service-xxxxxxxxxx-uc.a.run.app/`).
3. Paste it into `ALLMUSIC_CLOUD_RUN_URL` in `android-app/local.properties`.

### 4. Google OAuth for YouTube Data API v3 (`https://www.googleapis.com/auth/youtube`)

The app uses Google Play services' `Identity.getAuthorizationClient()` to request an OAuth 2.0 access token with the `https://www.googleapis.com/auth/youtube` scope—no embedded client secret is needed on Android, but your app's package name and signing SHA-1 must be registered in Google Cloud:

1. Open [Google Cloud Console](https://console.cloud.google.com/) and select (or create) a project.
2. Navigate to **APIs & Services → Library**, search for **YouTube Data API v3**, and click **Enable**.
3. Navigate to **APIs & Services → OAuth consent screen**:
   - Choose **External** (or Internal for Workspace), fill out app name and support email.
   - Under **Scopes**, add `https://www.googleapis.com/auth/youtube`.
   - While in Testing mode, add your Google account under **Test users**.
4. Get your Android debug keystore SHA-1 fingerprint:
   ```bash
   keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android
   ```
5. Navigate to **APIs & Services → Credentials → Create Credentials → OAuth client ID**:
   - Application type: **Android**
   - Package name: `com.musicdiscovery.app`
   - SHA-1 certificate fingerprint: paste the SHA-1 from step 4.
6. Click **Create**. Wait a few minutes for Google Play services to propagate the Android OAuth client configuration.

> **Note:** Archive.org (`advancedsearch.php` and `/metadata/{identifier}`) is public and does not require an API key.

## Building & Running

1. Open `/android-app` in **Android Studio** (Ladybug / 2024.2+ with JDK 17).
2. Let Gradle sync (AGP 8.7.3 / Kotlin 2.0.21 / Gradle 8.9).
3. Run on a physical device or emulator with Google Play services installed (API 26–35).
