# Cenima Transparent Asset Library — v4

This library is bundled with the Cenima v4 desktop website and owner dashboard. It contains individual raster PNG assets with alpha transparency; the app does not depend on XML drawables, SVG files, external icon fonts, or remote image links. JPG files are previews only.

## Palette
- Near-black navy: `#090912`
- Deep purple: `#8D5CFF`
- Warm gold: `#F5BD58`
- White text: `#F7F4FF`
- Muted lavender: `#9D9AB2`
- Offline/error: `#FF6F83`
- Connected: `#52D6A0`

## Folders
- `brand/` — Cenima film-strip mark, wordmarks, favicons.
- `icons/` — transparent UI glyphs for playback, voice, navigation, users and status.
- `icon-badges/` — premium round button badges.
- `avatars/` — generic fallback member portraits.
- `reactions/` — reaction PNGs used in chat and floating in the fullscreen cinema.
- `states/` — offline, reconnecting and connected art.
- `decor/` — film reel, film strip and sparkles.
- `features/` — auto-duck, continue watching, subtitles, per-person volume, owner queue, countdown dial, and left/right curtain panels.
- `previews/` — JPG catalog previews (not runtime assets).

## Integration
The public player and private owner dashboard load assets from `/assets/...`. The new v4 feature images are actively referenced by the player/dashboard; the rest of the library remains available for additional UI refinement.

PNG is used wherever transparency is needed. JPEG/JPG does not support alpha and is used only for previews. See `MANIFEST.csv` for the dimensions and alpha modes of every PNG.
