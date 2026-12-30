# Cenima Complete Project Package

This is the single combined source package containing:

- `website-server/` — desktop member site, protected owner administration page, Node.js server, PostgreSQL integration, signed MP4/HLS proxy, official YouTube IFrame Player API sync, transparent PNG assets and tests.
- `android/` — Kotlin/Jetpack Compose app, Android WebView YouTube player, Media3 MP4/HLS playback, voice/chat/room code and matching PNG resources.
- `.github/workflows/` — server checks and Android debug APK build.
- `qa/` — project verification, YouTube URL parser tests, mocked IFrame adapter tests, cross-platform contract checks and Kotlin build-status note.
- `render.yaml`, deployment/build scripts, `.env.example` files and documentation.

No real `.env`, signing key, keystore, Gradle cache, node_modules or compiled APK is included.

Run server checks:

```sh
npm --prefix website-server run verify
```

Build Android with Android SDK 35, JDK 17 and Gradle 8.9:

```sh
cd android
gradle :app:assembleDebug -PserverUrl=https://YOUR-CENIMA-DOMAIN
```

YouTube uses the official IFrame Player API only. Review `YOUTUBE-SYNC-QA.md` and `DEPLOYMENT-GUIDE.md` before deployment.
