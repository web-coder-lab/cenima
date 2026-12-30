# Cenima Deployment Checklist

## Before deployment

- [ ] Upload the contents of the ZIP to the repository root.
- [ ] Keep the repository private.
- [ ] Create/configure PostgreSQL.
- [ ] Set `OWNER_PASSWORD` (12+ characters; unique).
- [ ] Set `STREAM_SIGNING_SECRET` (at least 32 random bytes).
- [ ] Configure `TURN_URL`, `TURN_USER`, `TURN_PASS` if reliable voice chat across restrictive networks is required.
- [ ] Confirm HTTPS is enabled.

## After deployment

- [ ] `GET /health` returns `ok: true` and `database: connected`.
- [ ] `GET /` shows the Cenima member page.
- [ ] `GET /Administration_panel` shows the owner sign-in page.
- [ ] `GET /api/owner/status` without an owner token returns HTTP 401.
- [ ] Owner can sign in and create no more than eight member accounts.
- [ ] Members can sign in and claim seats.
- [ ] A licensed direct MP4 source can play and seek.
- [ ] A licensed HLS M3U8 source can play.
- [ ] Chat, reactions, fullscreen reactions, voice and auto-duck work across two browsers.
- [ ] Owner subtitle upload works; each member can toggle subtitles independently.
- [ ] Per-person volume affects only the local listener.
- [ ] Owner queue and Play next work; queue is not shown in member UI.
- [ ] Countdown and curtain reveal appear on member and owner preview.
- [ ] Continue Watching resumes the current movie after reloading/restarting the service.
- [ ] Disconnect/reconnect during playback restores current room and movie state.

Run `npm run verify` before deployment and `./scripts/smoke-test.sh https://YOUR-DOMAIN` after deployment.
