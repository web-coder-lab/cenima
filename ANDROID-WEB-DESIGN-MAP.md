# Android ↔ Website Design and Integration Map

The Android app uses the desktop website's Cenima design system: `#090912` background, `#141423` panels, `#8D5CFF` purple, `#F5BD58` gold, `#F7F4FF` text, and `#9D9AB2` muted text. It uses the same logo, avatar fallback, reactions, offline/reconnect art, countdown curtains, and feature artwork. The Android layout remains landscape-first and rearranges the desktop composition to fit a phone display while keeping the same components and visual language.

| Website visual | Android implementation |
|---|---|
| Cenima brand mark / wordmark | `asset_brand_cenima_mark*`, `asset_brand_cenima_stacked`, `asset_brand_cenima_wordmark` |
| Dark navy and purple panels | `Bg`, `Panel`, `Purple`, `Amber`, `Ink`, `Muted`, `PanelLine` in `MainActivity.kt` |
| Eight-seat room | `RoomSeatPanel()` in `Cinema.kt` |
| Live cinema player and progress | `Cinema()` in `Cinema.kt` |
| Floating reactions | `Reactions()` and `Burst()` in `Social.kt` / `Cinema.kt` |
| Offline and reconnect screens | `asset_states_offline_96`, `asset_states_reconnecting_96` |
| Auto-duck indicator | `asset_features_auto_duck` |
| Countdown curtain reveal | `asset_features_countdown_curtain_left`, `asset_features_countdown_curtain_right` |
| Subtitle toggle and VTT | `subtitleControl()` and `mediaItem()` in `Cinema.kt` |
| Per-person local volume | `MemberPopup()` and `Voice.apply()` |
| Owner-only queue and Continue Watching | Website owner dashboard only; no member-side queue controls in Android |

## Shared server protocol

- Member login: `POST /api/login` with `{ name, password }`.
- Profile: `PUT /api/me/dp` with member bearer token.
- Socket.IO authentication: `{ auth: { token } }`.
- Room, movie, chat and reactions: `state`, `movie`, `chat`, `reactions`, `reaction`, `joined`.
- Movie URL: server-signed same-origin relative URL resolved against the configured HTTPS `SERVER_URL`.
- HLS: server sends `type: "hls"`; Android selects the Media3 HLS source type.
- Subtitles: member-authenticated `GET /api/subtitle` returns `{ vtt }` for current movie's subtitle id.
- Voice: Android emits and accepts the same WebRTC message envelopes as the browser: `{ description: { type, sdp } }` and `{ candidate: { candidate, sdpMid, sdpMLineIndex } }`.
- Owner-only queue, history and subtitle upload stay on `/Administration_panel` and protected owner APIs.
