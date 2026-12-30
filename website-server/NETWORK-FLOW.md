# Cenima Network and Server Request Flow

All browser requests use the same HTTPS Cenima origin. There is no browser-side connection directly to PostgreSQL, and no database password or owner password is delivered to the browser.

## Member sign-in and room connection

1. The member submits their name and password to `POST /api/login`.
2. The server looks up the member by name and verifies the stored Argon2id password hash.
3. The server creates a random session token, stores only its SHA-256 hash in PostgreSQL, and returns the token to that browser tab.
4. The browser opens the Socket.IO connection at `/socket.io/` with the token in the handshake authentication payload.
5. The server verifies that session before accepting the socket, joins the member to their private socket room, and sends the current room state, movie state, reaction counts, and chat history.
6. Seat assignment is sent as `seat:take`; chat is sent as `chat:send`; reactions use `react`; voice uses `voice:join`, `voice:mic`, `voice:signal`, `voice:leave`, and the server's `voice:mute` / `voice:gone` events.

## Owner sign-in and dashboard

1. The owner opens `/Administration_panel`.
2. The browser submits the password to `POST /api/owner/login`.
3. The server compares the password without returning it, rate-limits repeated failed attempts, and creates a 12-hour owner session.
4. The dashboard connects to Socket.IO using that session. The owner socket receives member status, live chat, and synchronized movie state.
5. Every management action uses a protected API request with `Authorization: Bearer <session-token>`.

Protected owner requests:

| Request | Purpose |
|---|---|
| `GET /api/owner/status` | Check server and PostgreSQL availability |
| `POST /api/owner/members` | Create a member account |
| `DELETE /api/owner/members/:id` | Remove a member account |
| `POST /api/owner/movie` | Load, play, stop, seek, or change playback speed |
| `POST /api/owner/mute/:id` | Mute a member microphone |
| `DELETE /api/owner/messages/:id` | Delete a chat message |
| `DELETE /api/owner/reactions` | Reset reaction counters |

`/api/owner/login` is the authentication entry point. The other owner endpoints require an owner session. Owner Socket.IO connections also require a valid owner session. Expired or logged-out sessions are disconnected.

## Movie delivery and synchronization

1. The owner submits a direct HTTPS MP4 or HLS M3U8 URL to `POST /api/owner/movie` with `action: "load"`.
2. The server validates the URL and rejects private/local network destinations.
3. The original URL is saved in PostgreSQL. The server emits a movie state event containing a signed same-origin `/api/stream` URL, current playback position, speed, and play/pause state.
4. MP4 byte-range requests are forwarded to the upstream media host so seeking can work.
5. HLS playlists are rewritten so nested playlists, media segments, and quoted URI resources use signed same-origin proxy URLs. This avoids browser cross-origin restrictions for the HLS playlist and its resources.
6. The server broadcasts movie position and state to connected clients every five seconds. A new or reconnecting client receives the current movie state immediately.

The movie URL must be a direct stream URL. A movie page, search result, or YouTube watch page is not a direct MP4/M3U8 stream.

## Offline and reconnect behavior

- Browser `offline` events immediately show an animated full-screen offline panel and pause local video playback.
- The client closes its stale socket and disables actions that require the server.
- When the browser reports `online`, the socket reconnects with the existing session token.
- The client keeps the reconnect panel visible until it has received both a fresh room-state event and a fresh movie-state event.
- Video is reloaded through the same-origin media proxy and seeks to the current server-reported position.
- A member's seat is reserved for up to 60 seconds after a transient disconnect. After that grace period, the seat becomes available again.
- The owner dashboard also polls the protected status endpoint to display PostgreSQL connectivity.

## Voice transport

Voice uses browser WebRTC peer connections. Cenima signals connection offers, answers, and ICE candidates through Socket.IO. Audio is exchanged peer-to-peer; the Cenima server does not record microphone audio. A STUN server is configured by default. A TURN service is recommended for restrictive Wi-Fi, mobile carrier NAT, and networks where direct peer connections fail.


## v4 synchronized family features

- **Automatic ducking:** the member browser analyzes its own active microphone/remote voice streams and lowers only that browser's movie volume while speech is detected. The selected movie-volume slider remains the baseline level.
- **Floating reactions:** a `reaction` Socket.IO event is rendered as a transparent PNG overlay in the cinema screen container. The same container is the fullscreen target, so reactions remain visible in fullscreen.
- **Continue watching:** owner movie commands persist the current playhead into the URL-keyed history stored with the movie row. The owner-only status response exposes saved positions so the dashboard can show the resume position before loading.
- **Subtitles:** the owner uploads VTT text to `POST /api/owner/subtitle`; a member requests the current VTT using `GET /api/subtitle` and independently switches its browser TextTrack between `showing` and `hidden`.
- **Per-person volume:** remote WebRTC audio elements are keyed by member ID. Each browser keeps a local volume map and applies it only to that person's remote audio element.
- **Owner-only queue:** Add to queue and Play next are dashboard controls calling `POST /api/owner/movie` with `action: "queue"` or `action: "next"`. Queue metadata is returned only by the owner-guarded status API. The member UI has no queue control.
- **Countdown and curtain reveal:** the server schedules movie start using a shared `at` timestamp five seconds in the future. Each client calculates the remaining countdown from the server timestamp and opens the curtain overlay at the shared start boundary.

## Sign-out

`POST /api/logout` deletes the session hash. The server disconnects the sockets belonging to that session owner/member; for a member it also releases the seat and voice state. The browser clears its session token.

The stream proxy validates public HTTPS destinations and pins the resolved IP address for the outbound request. This helps prevent a hostname from changing to a private destination between validation and connection.
