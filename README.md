# Aniyomi: AniPM Extension

Standalone Kotlin/Gradle Aniyomi anime extension project for `https://anipm.pk/` using its `/api/anime/` REST API.

## Endpoints Used
- **Popular:** `GET /api/anime/browse?sort=popular&page={page}`
- **Latest:** `GET /api/anime/latest-episodes?page={page}`
- **Search:** `GET /api/anime/search?q={query}` (or `/api/anime/browse?sort={sort}&page={page}` when query is blank)
- **Details & Episodes:**
  - `settlar` source: `GET /api/anime/series/{id}`
  - `anilist` source: `GET /api/anime/ani/{anilistId}`
- **Video Sessions:**
  - `GET /api/anime/playback-bootstrap/{source}/{id}?ep={ep}&lang=sub`
  - `GET /api/anime/settlar/session?selection={settlarSelection}&provider=anipm&ep={ep}&channel={sub|subhard|dub|dubhard}&telemetry=0`

## Playback Note
`videoListParse` returns each channel's `embed.settlar.io` URL via the standard Aniyomi `Video(url, quality, videoUrl, headers)` interface. No Cloudflare-bypass or anti-bot evasion code is included.

## How to Build the APK

### Option 1: GitHub Actions (No Local Android SDK Needed)
1. Push this `aniyomi-anipm` folder to a GitHub repository.
2. Open the **Actions** tab and run **Build Aniyomi AniPM APK** (it also runs automatically on every push to `main`).
3. Download the `aniyomi-anipm-debug` artifact containing `app-debug.apk`.

### Option 2: Local Build (Android Studio / Gradle)
Requirements: JDK 17, Android SDK 34, Gradle 8.9+.
```bash
gradle assembleDebug
```
The compiled APK will be at `app/build/outputs/apk/debug/app-debug.apk`.

## Installing in Aniyomi / AnymeX
1. Transfer `app-debug.apk` to your Android device (or load it through your Aniyomi extension loader).
2. Install the APK.
3. Open **Aniyomi** / **AnymeX** → **Extensions** → enable **AniPM**.
