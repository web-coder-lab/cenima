# Cenima Deployment Guide

## A. Deploy the common server

1. Push the repository to a private GitHub repository.
2. Create a Render Blueprint from the repository root using `render.yaml`.
3. Set `OWNER_PASSWORD` (12+ characters) and `STREAM_SIGNING_SECRET` (32+ random bytes).
4. Link the provisioned PostgreSQL connection string to `DATABASE_URL`.
5. Optionally configure `TURN_URL`, `TURN_USER`, and `TURN_PASS` for voice.
6. Deploy; verify `https://YOUR-DOMAIN/health`.
7. Open the member site at `/` and the owner dashboard at `/Administration_panel`.

## B. Build the Android app against that server

1. Add the GitHub Actions repository variable `SERVER_URL=https://YOUR-DOMAIN`.
2. Run **Actions → Build Cenima Android APK**.
3. Download `Cenima-debug-apk` and install it on a test Android device.
4. Confirm sign-in, seat selection, MP4/HLS playback, chat, reactions, voice, subtitles, countdown, and reconnect behavior.

Local build alternative:

```bash
cd android
gradle :app:assembleDebug -PserverUrl=https://YOUR-DOMAIN
```

## C. Owner access

Use the password stored in `OWNER_PASSWORD` at:

```text
https://YOUR-DOMAIN/Administration_panel
```

Do not publish the owner password, database URL, stream signing secret, or TURN credentials.
