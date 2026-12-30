# Cenima Combined QA Report — YouTube Sync Build

Prepared: 2026-12-31

## Included project

- `website-server/`: desktop member website, protected `/Administration_panel`, Node.js API/socket server, PostgreSQL integration and signed MP4/HLS proxy.
- `android/`: Kotlin/Jetpack Compose app with Android WebView YouTube IFrame Player, Media3 MP4/HLS player, chat, seats, voice and shared PNG resources.
- `.github/workflows/`: server verification and Android debug APK build workflows.
- `qa/`: server static verifier, YouTube URL tests, IFrame adapter mock test, cross-platform protocol checks and source-check note.
- 106 transparent PNG assets are included on the website and copied byte-identically into Android resources.

## YouTube Sync implementation

- Official YouTube IFrame Player API only; no video download, stream extraction or ad blocking.
- Owner accepts `youtube.com/watch`, `youtu.be`, `youtube.com/shorts`, and `youtube.com/live` URLs.
- Owner-only server commands include load/confirm, play, pause, stop, seek, 1x/2x, queue/next and synchronized countdown.
- Server state includes video ID, playhead, rate, server timestamp, command revision, countdown and stop/play state for late join/reopen synchronization.
- Member player uses `controls=0` and `disablekb=1`, and the adapter corrects local pause/seek attempts to the owner-authoritative state.
- Each client has independent YouTube volume/mute and voice-triggered local audio ducking.
- Player errors include invalid ID, unavailable/private/removed video, embed permission denied, HTML5 player errors and missing Referer identity.
- No Cenima overlays or UI are placed over the YouTube viewport. Reactions, status, member controls and owner controls remain outside it.
- Android WebView uses `loadDataWithBaseURL` and application ID `com.family.cinema`; both website and admin route use `strict-origin-when-cross-origin` so the required Referer is not suppressed.
- YouTube subtitles use YouTube's own CC control; custom VTT remains for MP4/M3U8.

## Tests run and passed

Command: `npm --prefix website-server run verify`

- Node.js syntax checks: `src/index.js`, `src/db.js`, `src/youtube.js`, and the browser IFrame adapter.
- Website/admin HTML inline JavaScript parsing: 2 inline blocks on each page.
- Website/server verifier: 316 checks passed after YouTube regression checks were added. It validates page/assets, 106 PNG alpha channels, owner route/API guards, stream proxy safety, no XML, English UI, admin Referer policy, API adapter wiring and Android WebView identity.
- YouTube URL parser: 6 valid URL formats and 7 invalid/malicious cases passed. This tests syntax/host/video-ID validation, not whether a real video is available.
- IFrame adapter mock test: API player parameters, origin, known error messages, owner-only play state, scheduled countdown, local pause/seek correction, local volume ducking, mute, rate query and teardown passed. This is a mocked IFrame API test, not a live YouTube session.
- Cross-platform integration: 18/18 checks passed for SDP/ICE envelope compatibility, audio stream identity, signed URL resolution, HLS selection, subtitle retrieval, owner-only queue, PNG parity and Android resource references.
- YouTube adapter file hash is identical in browser assets and Android local assets.
- ZIP archive CRC and top-level structure are checked after packaging.

## Not run / still requires external environment

- Full Gradle Android build and APK generation: this workspace has no Android SDK, no `ANDROID_HOME`, no Gradle executable and no Gradle wrapper. The GitHub Actions workflow is included to build the debug APK in CI.
- Physical Android WebView test: YouTube Referer identity, playback/autoplay policy, fullscreen and media behavior must be verified on a device. The Android package ID `com.family.cinema` must match the ID registered for its distribution channel; change both manifest/applicationId and WebView base URL together if the ID changes.
- Live YouTube videos: no real network playback, embed-restricted video, private/deleted video or device-specific 2x capability was tested here. IFrame API errors are mapped in code; the mock test exercises error mapping only.
- Live deployed server, PostgreSQL, multi-browser/member synchronization, voice/WebRTC/TURN, real Wi-Fi handoff and MP4/M3U8 playback were not run because the dependencies and a deployed service/database were not available.
- `controls=0` and `disablekb=1` are documented YouTube player parameters; the adapter additionally corrects local playback deviations. YouTube/OS-level behavior still needs real-device acceptance testing.

This package is a complete source/deployment project, not a compiled APK or a live deployment. Run the included GitHub Actions workflow and deployment checklist before production use.
