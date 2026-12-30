# Cenima V4 — Complete Desktop Website and Server

Cenima is a desktop-first, English-language private cinema website for PC and laptop browsers. This repository includes the public member website, authenticated owner dashboard, Node.js server, PostgreSQL persistence, realtime Socket.IO events, optional WebRTC voice, the seven V4 features, and 106 individual transparent PNG assets.

## Included pages

- Public member website: `/`
- Private owner sign-in/dashboard: `/Administration_panel`
- Server health endpoint: `/health`

The owner route is not linked from the public site and the dashboard is not stored in the public static folder. The route itself serves the sign-in page; all privileged owner APIs and owner sockets enforce a valid server-side owner session. Do not rely on the URL being secret as a security measure.

## Requirements

- Node.js 20.12 or newer.
- PostgreSQL 13 or newer.
- HTTPS in production (required for microphone access and recommended for all sessions).
- A licensed direct HTTPS MP4 or HLS M3U8 stream URL, or a YouTube watch/youtu.be/Shorts/live URL to be embedded through the official IFrame Player API.

## Run locally

1. Install Node.js and PostgreSQL.
2. Copy `.env.example` to `.env`.
3. Set `DATABASE_URL` to your PostgreSQL connection string.
4. Set `OWNER_PASSWORD` to a unique password of at least 12 characters.
5. Generate a private stream secret with `node -e "console.log(require('crypto').randomBytes(32).toString('hex'))"` and put it in `STREAM_SIGNING_SECRET`.
6. Install and start: 

   ```bash
   npm install
   npm run verify
   npm start
   ```

The server reads `.env` automatically. On Windows, run `scripts\start-windows.bat`; on macOS/Linux, run `scripts/start-local.sh`. You can also run `npm run verify` and `npm start` manually. Open `http://localhost:3000` for members and `http://localhost:3000/Administration_panel` for the owner dashboard. The schema and tables are created automatically on first start.

## Deploy on Render

1. Create a **private** Git repository and upload the contents of this project ZIP to its root (do not put the project inside an extra nested folder).
2. In Render, create a Blueprint from that repository and review the web-service and PostgreSQL plan before confirming.
3. Set `OWNER_PASSWORD` and `STREAM_SIGNING_SECRET` as private environment variables. Do not commit `.env`.
4. The Blueprint provisions PostgreSQL and connects `DATABASE_URL` to the service.
5. For voice chat to work across restrictive networks and mobile carrier NAT, configure `TURN_URL`, `TURN_USER`, and `TURN_PASS` from a TURN provider. This is optional but recommended.
6. After deploy, wait for `/health` to return `ok: true` and `database: connected`.
7. Run `./scripts/smoke-test.sh https://YOUR-DOMAIN` from a terminal.

The included `render.yaml` is the deployment blueprint. A `Dockerfile` is also provided for Docker-based hosting.

## Owner access and account setup

- Open `/Administration_panel`.
- Sign in with the `OWNER_PASSWORD` configured on the server.
- Create up to eight member accounts from the dashboard.
- Give each family member their own name and password.
- Member accounts sign in on `/`.

Owner sessions expire after 12 hours. Member sessions expire after 30 days. Login attempts are rate-limited by IP. Password hashes use Argon2id; raw passwords are not stored in PostgreSQL.

## V4 features

1. Automatic local movie audio ducking while a member voice is detected.
2. Floating reaction images inside the cinema viewport, including fullscreen.
3. URL-keyed continue-watching history and owner resume hints.
4. Owner WebVTT upload with independent member subtitle on/off.
5. Per-person remote voice volume in each member browser.
6. Owner-only movie queue and Play next controls.
7. Synchronized five-second movie start countdown and animated curtain reveal.

Feature behavior and placement are described in `FEATURES.md`. The movie queue is intentionally owner-only; no queue control is added to the member room.

## Official YouTube Sync Playback

YouTube sources are parsed server-side and played with the official YouTube IFrame Player API. MP4 and HLS media continue using the existing signed proxy. The owner dashboard exposes Play, Pause, Stop, seek, speed, queue and countdown controls; movie state includes the video ID, playhead, playback rate, revision and server timestamps for late-join synchronization.

The member player uses the documented `controls=0` and `disablekb=1` player parameters and an owner-state guard to prevent independent pause/seek actions from changing the shared session. No Cenima overlays are placed over the YouTube player. Per-member volume/mute and voice-triggered auto-duck are local to each client. YouTube CC is used for captions; custom VTT remains limited to MP4/M3U8. The app does not block ads or download/extract YouTube media.

For Android WebView, the bundled HTML is loaded with `loadDataWithBaseURL("https://com.family.cinema/", ...)` so the HTTP Referer identifies the app. Keep this value aligned with `applicationId` and the app ID registered for its distribution channel.

YouTube may reject invalid/private/removed videos or videos whose owner disabled embedding. Autoplay can be blocked by a device/browser gesture policy, in which case the member receives an external Start button that is only available while the owner has started the room. A 2x playback rate is available only when the YouTube player reports that rate for the video.

## Offline and reconnect behavior

Both member and owner pages show an animated offline/reconnecting overlay. Playback pauses while disconnected. Socket.IO reconnects automatically and each page waits for fresh room/movie data before hiding the overlay. The member's seat is reserved for up to 60 seconds during a transient disconnect. Voice peer connections are rebuilt after reconnect when the member had previously enabled voice chat and the seat is still assigned.

## Movie streaming

The owner may load a direct licensed HTTPS MP4/M3U8 URL or an official YouTube watch, youtu.be, Shorts, or live URL. Same-origin signed proxy URLs are generated by the server. MP4 byte-range requests are forwarded for seeking; HLS playlists, nested playlists, media segments, and URI attributes are rewritten through the signed proxy. Private/local IP destinations are rejected and validated DNS answers are pinned for outbound requests. This server does not host or supply movie content.

## Data and persistence

PostgreSQL stores member accounts, Argon2id password hashes, sessions, seats, current movie state, watch history, queue data, subtitles, and chat messages. The eight-member limit and seat claims are transactional. Startup restores the persisted movie playhead and adds the current URL to watch history so Continue Watching survives a server restart. Live presence, voice signaling, and reaction counters are in-memory and are rebuilt as users reconnect.

## Assets

`public/assets/` contains 106 valid transparent PNG files plus JPG previews and CSV manifests. The artwork is organized into brand, icons, badges, avatars, reactions, connection states, decorations, and V4 feature graphics. There are no XML drawable assets or SVG/icon-font runtime dependencies. See `ASSET-LIBRARY.md` and `public/assets/MANIFEST.csv`.

## Important production notes

- This ZIP contains the desktop website and backend source, not a compiled Android APK.
- The project cannot be marked live-tested until it is deployed with real PostgreSQL, configured environment variables, a licensed MP4/HLS stream, and (for broad voice connectivity) a TURN service.
- After deployment, test with at least two PC/laptop browsers: sign in, take seats, play a licensed stream, seek, test chat/reactions, test voice and ducking, upload VTT subtitles, adjust another member's local volume, queue and advance a movie, test countdown, and interrupt/reconnect the network.
