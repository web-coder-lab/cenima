# Cenima V4.0.1 Final Build

- Consolidated the V4 desktop member website, private owner dashboard, Node.js server, PostgreSQL schema, deployment files, and 106 transparent PNG assets into one root-level project.
- Added automatic `.env` loading for local starts and required a dedicated 32-byte-or-longer `STREAM_SIGNING_SECRET`.
- Fixed voice recovery so previously enabled voice chat can rejoin after a transient reconnect; if a reserved seat expires, voice can rejoin after taking a seat again.
- Updated server startup to persist the current movie position into URL-keyed watch history, including after server restarts.
- Moved the current URL to the newest position in history so the 20-entry retention window does not drop the active movie.
- Added repeatable static verification, Windows and shell start helpers, Docker support, and an explicit deployment checklist.
- Kept all member/admin UI copy in English and the movie queue owner-only.
