# Cenima Android App

This is the Kotlin + Jetpack Compose Android client for the Cenima V4 server. The app uses the same Cenima logo, dark navy/purple surfaces, gold accents, reactions, connection artwork, and feature graphics as the desktop website. All member-facing UI copy is in English.

## Requirements

- Android Studio with Android SDK 35
- JDK 17
- Gradle 8.9 (or use the supplied GitHub Actions workflow)
- A deployed Cenima HTTPS server URL

## Build a debug APK

From this directory, set the actual HTTPS URL of the deployed website/server:

```bash
gradle :app:assembleDebug -PserverUrl=https://YOUR-CENIMA-DOMAIN
```

The APK is generated at `app/build/outputs/apk/debug/app-debug.apk`. The URL must be HTTPS and must point to the same V4 server used by the desktop website. Do not put owner passwords or database credentials in the Android project.

Alternatively, in the combined repository, set the GitHub Actions repository variable `SERVER_URL` and run **Actions → Build Cenima Android APK**. The workflow uploads `Cenima-debug.apk`.

## Included Android features

- Registered member sign-in and eight-seat room
- Synchronized MP4 and HLS playback through the signed server media proxy
- Reconnecting/offline state overlay
- Live voice chat with microphone permission handling
- Automatic movie-volume ducking while another member speaks
- Per-person local voice volume controls
- Animated image-based reactions in normal and fullscreen playback
- Member-side subtitle enable/disable for owner-uploaded WebVTT subtitles
- Five-second synchronized countdown and animated curtain reveal
- Fullscreen player, room chat, playback progress, quality selection, and leave confirmation

The movie queue and Continue Watching controls remain owner-only in the website administration dashboard at `/Administration_panel`; there is deliberately no member-side queue button.

## Official YouTube Sync Playback

The app embeds the official YouTube IFrame Player API inside Android's system WebView. The bundled `youtube-player.html` calls `loadDataWithBaseURL("https://com.family.cinema/", ...)` so the player receives the app identity through its Referer. Keep this base URL synchronized with `applicationId` (`com.family.cinema`) and the app ID registered with the distribution channel.

YouTube playhead, countdown, playback speed and owner pause/stop/seek state are received from the same authenticated Cenima server as the desktop site. The member player hides its native controls/keyboard seeking and the adapter corrects local pause/seek attempts. Each member's movie volume/mute and voice auto-duck are local. YouTube captions use YouTube's CC control; uploaded VTT subtitles remain for MP4/M3U8. Ads are not blocked and YouTube videos are not downloaded.

The official player can reject unavailable or embed-restricted videos. Autoplay may require a user gesture; the external **Start YouTube** action is only permitted while the owner has started playback. 2x speed depends on the rates that the particular YouTube player makes available.

## Network and permissions

The app requires internet access. Microphone access is requested only when a member turns on voice chat. The app accepts the V4 server's same-origin signed media URLs and resolves relative URLs against `SERVER_URL`.
