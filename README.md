# Cenima — Complete Android + Website + Server Project

This is the consolidated Cenima project: Kotlin Android client, desktop member website, password-protected owner dashboard, Node.js real-time server, PostgreSQL configuration, and shared transparent PNG assets.

## Project structure

```text
Cenima-All-Platforms/
├── android/                     Kotlin + Jetpack Compose Android app
│   └── app/src/main/            English UI, player, chat, voice and PNG resources
├── website-server/              Desktop website, owner dashboard and Node.js server
│   ├── public/                  Desktop member site and 106 transparent PNG assets
│   ├── private/                 Protected /Administration_panel HTML
│   └── src/                     APIs, sessions, playback, voice, sync and database
├── .github/workflows/           Server verification and Android APK build
├── qa/                          Cross-platform static contract verifier
├── render.yaml                  Combined Render web service + PostgreSQL blueprint
├── DEPLOYMENT-GUIDE.md
└── COMBINED-QA-REPORT.md
```

## Visual design parity

The Android app follows the website's Cenima design system: near-black navy background (`#090912`), purple (`#8D5CFF`), gold (`#F5BD58`), off-white text, lavender secondary text, rounded dark panels, and gold-highlighted controls. It reuses the same logo, member avatars, reaction illustrations, network status images, feature icons, and countdown curtain PNGs. Android is landscape-first and rearranges the composition for a mobile display; it preserves the website's visual language and feature hierarchy rather than shrinking a desktop browser page to phone size.

## Included experience

### Member experience — Android and website

- English-only login and member UI.
- Private eight-seat room with member avatars and live status.
- Synchronized MP4 and HLS playback through the server's signed media proxy.
- Live chat, floating reactions, and fullscreen playback.
- Voice chat, permission handling, offline/reconnect handling, and member-specific local voice volume.
- Movie auto-ducking while remote members are speaking.
- Owner-uploaded WebVTT subtitles; each member can switch captions on or off locally.
- Synchronized five-second movie countdown with opening curtains.
- Playback progress, elapsed/duration time, and quality selection where the stream exposes supported variants.

### Owner experience — website dashboard only

Open `/Administration_panel` on the deployed Cenima domain. The dashboard includes member management, playback control, movie subtitle upload, owner-only movie queue, Continue Watching history, chat moderation, reaction reset, and service/database status. Member Android and website screens do not include queue or owner-only history controls.

## Official YouTube Sync Playback

The owner dashboard accepts these official YouTube URL forms: `youtube.com/watch?v=...`, `youtu.be/...`, `youtube.com/shorts/...`, and `youtube.com/live/...`. MP4 and M3U8 remain supported and continue to use the signed same-origin media proxy. YouTube playback is implemented with the official YouTube IFrame Player API; the project does not download videos, extract streams, or block YouTube ads.

- The owner confirms a YouTube source from `/Administration_panel`. Play, pause, stop, seek, 1x/2x speed, queue/next and the five-second synchronized countdown are owner controls sent through the authenticated server.
- The server stores video ID, playhead, rate, command revision and server timestamp. Late joiners and reopened clients use the latest shared position.
- YouTube member players use the documented `controls=0` and `disablekb=1` parameters; the adapter also corrects local pause/seek attempts to the current owner state. Owner controls remain outside the YouTube iframe.
- No Cenima reactions, curtains, modal dialogs, network overlays, volume popups or other visual elements are placed over the YouTube player. Reactions/status and volume controls stay outside it.
- Each member's movie volume/mute and per-person voice volume are local to that member. Voice activity locally ducks that member's YouTube audio.
- Use YouTube's own captions (CC) for YouTube videos. Owner-uploaded WebVTT subtitles remain available for MP4/M3U8 only.
- YouTube can reject invalid, private, removed or embed-restricted videos. The player displays a specific error where the IFrame API supplies one. 2x is only offered when the owner preview reports it as an available playback rate.

### Android WebView identity

The member and owner pages set `Referrer-Policy: strict-origin-when-cross-origin`; the protected admin route must not use `no-referrer`, because that would suppress the identity YouTube requires for the embedded player.

Android embeds the IFrame Player API in the system WebView and uses `loadDataWithBaseURL("https://com.family.cinema/", ...)` to supply the required Referer identity. Keep the Android `applicationId` and this base URL aligned with the application ID registered for the distribution channel. If the package ID is changed, update both. YouTube documents the need for a Referer in WebView integrations and recommends an embedded player size of at least 200×200 pixels (480×270 for 16:9 is recommended).

**YouTube player limitation:** native player controls and keyboard seeking are hidden using the documented IFrame parameters, with owner commands enforced by the adapter. YouTube still controls the embedded playback itself; autoplay can be blocked by browser/device policy, in which case each member can tap the external **Start synchronized YouTube playback** button, which only works while the owner has set the room to Playing. A video may disallow embedding or may not expose 2x on a particular device.

## 1. Deploy website and server

1. Push the complete project folder to a private GitHub repository.
2. In Render, create a Blueprint deployment from the repository root using `render.yaml`.
3. Configure:
   - `OWNER_PASSWORD`: a unique password with at least 12 characters.
   - `STREAM_SIGNING_SECRET`: a random secret with at least 32 bytes.
   - `DATABASE_URL`: the PostgreSQL connection string provisioned by Render.
   - `TURN_URL`, `TURN_USER`, `TURN_PASS`: optional but recommended for reliable voice chat behind restrictive networks.
4. Deploy and verify `https://YOUR-CENIMA-DOMAIN/health`.
5. Open the member website at `/` and the owner dashboard at `/Administration_panel`.

Use HTTPS for deployment and for configured movie sources. Only provide direct MP4 or HLS M3U8 streams you are authorized to distribute. YouTube watch-page URLs are handled separately by the official IFrame Player API.

## 2. Build Android APK

Requirements: Android SDK 35, JDK 17, Gradle 8.9.

### Local build

```bash
cd android
gradle :app:assembleDebug -PserverUrl=https://YOUR-CENIMA-DOMAIN
```

The debug APK is created at `android/app/build/outputs/apk/debug/app-debug.apk`.

Alternatively, run `build-android.sh` on macOS/Linux or `build-android.bat` on Windows after setting `SERVER_URL` to the deployed HTTPS site.

### GitHub Actions build

1. Open repository **Settings → Secrets and variables → Actions → Variables**.
2. Add `SERVER_URL` with the deployed HTTPS site URL.
3. Open **Actions → Build Cenima Android APK → Run workflow**.
4. Download the `Cenima-debug-apk` artifact.

The workflow builds a debug/test APK. A public release APK needs a signing key and separate release-signing configuration; do not distribute a debug APK as a store release.

## 3. Local server development

```bash
cd website-server
cp .env.example .env
# Edit DATABASE_URL, OWNER_PASSWORD and STREAM_SIGNING_SECRET.
npm install
npm run verify
npm start
```

The server listens on port `3000` by default. The app intentionally requires an HTTPS `SERVER_URL`; use a trusted HTTPS development tunnel for local Android testing.

## 4. Protocol and synchronization

- Login: `POST /api/login` using member name and password.
- Profile image: `PUT /api/me/dp` with member bearer token.
- Socket.IO: authenticated with the member token.
- Shared events: `state`, `movie`, `chat`, `reactions`, `reaction`, `joined`, and `voice:*`.
- Signed movie path: the server returns a same-origin relative URL; Android resolves it against the configured HTTPS server URL.
- HLS: the server includes a `type` field and Android selects Media3 HLS explicitly.
- Subtitles: authenticated `GET /api/subtitle` returns WebVTT for the currently loaded movie.
- WebRTC: Android and web exchange the same `description` and nested `candidate` envelopes through the server relay.
- Owner-only queue/history/subtitle upload: protected owner session and `/Administration_panel`.

## 5. QA and known limitations

Run:

```bash
cd website-server && npm run verify
python ../qa/verify-cross-platform.py
```

See `COMBINED-QA-REPORT.md` for the passed static checks and tests that still need a real Android device and deployed server. Android SDK/Gradle and a live PostgreSQL instance were not available in the preparation workspace, so no APK or live end-to-end test is claimed here.


## Official YouTube references

- IFrame Player API: https://developers.google.com/youtube/iframe_api_reference
- Player parameters (`controls`, `disablekb`, `origin`): https://developers.google.com/youtube/player_parameters
- Embedded-player identity, WebView Referer, viewport and no-overlay requirements: https://developers.google.com/youtube/terms/required-minimum-functionality
