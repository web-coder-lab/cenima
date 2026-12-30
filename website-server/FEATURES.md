# Cenima v4 — Feature Design and Behavior

All visible copy is English. The existing member-room layout, eight-seat arrangement, dark navy/purple panels, warm-gold accents, chat column, cinema player and owner dashboard structure are retained. The v4 feature additions use the same color palette and the transparent PNG asset system in `public/assets/`.

## 1. Automatic movie audio ducking

When the local microphone or a remote member's voice is detected, the player's movie volume is temporarily reduced to 30% of the member's selected movie volume. The level returns smoothly to the chosen level after speech stops. A small green-and-gold `Voice detected · Movie lowered` indicator appears only while ducking is active. This is local playback behavior; it does not alter the stream or other members' volume.

## 2. Floating reactions, including fullscreen

Room reactions continue to be sent through Socket.IO. The player overlays transparent reaction PNGs inside the cinema viewport, so the overlays remain visible while that viewport is in fullscreen. The reaction art is kept separate from the video stream.

## 3. Continue watching

Movie positions and the URL-keyed watch history are stored with the movie state in PostgreSQL. Loading a previously watched source resumes its saved position automatically. The owner dashboard now displays a saved-position hint when the matching source URL is entered. The member interface does not gain a new queue/history button.

## 4. Subtitles

The owner can upload a `.vtt` WebVTT file from the private administration page. The server validates the WebVTT header and file size. Each member has an independent Subtitles on/off control; changing one member's subtitle preference does not change it for anyone else.

## 5. Per-person volume

Clicking another member's occupied seat opens a local volume panel. The slider changes only that member's peer audio element in the current browser. Setting a member to 0 mutes that person locally; it does not mute that member for the rest of the room.

## 6. Owner-only movie queue

The owner dashboard includes Add to queue and Play next controls plus a visible upcoming-movies list. The queue is stored with the persisted movie state. No queue button or queue list is added to the member-facing room.

## 7. Synchronized start countdown and curtain reveal

When the owner loads or advances to a movie, the server schedules a shared five-second start. Connected players show a 5-to-1 countdown over the cinema viewport, framed by transparent purple/gold curtain panels. The curtains open as playback begins. The owner preview receives the same scheduled movie state.

## Asset locations

- `features/auto-duck.png`
- `features/continue-watching.png`
- `features/subtitles-cc.png`
- `features/person-volume.png`
- `features/movie-queue.png`
- `features/countdown.png`
- `features/countdown-curtain-left.png` and `features/countdown-curtain-right.png`
- `reactions/` — transparent PNGs used by the floating reaction animation.

All PNG files have alpha transparency and are individually listed in `public/assets/MANIFEST.csv`.
