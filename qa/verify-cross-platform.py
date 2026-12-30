#!/usr/bin/env python3
from pathlib import Path
import re, sys

root = Path(__file__).resolve().parents[1]
android = root / 'android/app/src/main'
web = root / 'website-server'
checks = []

def check(label, ok):
    checks.append((label, bool(ok)))

voice = (android / 'java/com/family/cinema/Voice.kt').read_text()
web_page = (web / 'public/index.html').read_text()
server = (web / 'src/index.js').read_text()
net = (android / 'java/com/family/cinema/Net.kt').read_text()
cinema = (android / 'java/com/family/cinema/Cinema.kt').read_text()

check('Android sends browser-compatible SDP envelope', '"description"' in voice and '"sdp"' in voice)
check('Android sends browser-compatible nested ICE envelope', '"candidate"' in voice and '"sdpMid"' in voice and '"sdpMLineIndex"' in voice)
check('Android accepts nested browser SDP and ICE envelopes', 'optJSONObject("description")' in voice and 'optJSONObject("candidate")' in voice)
check('Browser handles the same SDP and ICE envelopes', 'if (data.description)' in web_page and 'else if (data.candidate)' in web_page)
check('Server relays signaling payloads without reshaping', "io.to(`m:${message.to}`).emit('voice:signal', { from: id, data: message.data })" in server)
check('Android sends microphone as a MediaStream for browser ontrack', 'createLocalMediaStream' in voice and 'addTrack(track, listOf(stream))' in voice)
check('Android resolves relative signed stream URLs', 'URI.create("$base/").resolve(uri)' in net)
check('Android selects HLS using server-provided stream type', 'MimeTypes.APPLICATION_M3U8' in cinema and 'm.optString("type")' in net)
check('Android fetches member-authenticated VTT subtitles', '"/api/subtitle"' in net and '"subId"' in net)
check('Server supplies the same countdown and subtitle fields', 'countdown:' in server and 'subId:' in server)
check('Android queue controls are absent from member room', 'movie queue' not in cinema.lower() and 'next movie' not in cinema.lower())
check('Owner queue remains implemented in owner page', 'Queue' in (web / 'private/administration.html').read_text())

public_assets = web / 'public/assets'
android_drawables = android / 'res/drawable-nodpi'
source_pngs = list(public_assets.rglob('*.png'))
check('Website has 106 PNG assets', len(source_pngs) == 106)
missing, mismatched = [], []
for src in source_pngs:
    rel = src.relative_to(public_assets).with_suffix('')
    name = 'asset_' + re.sub(r'[^a-zA-Z0-9]+', '_', str(rel)).strip('_').lower() + '.png'
    dest = android_drawables / name
    if not dest.exists():
        missing.append(name)
    elif src.read_bytes() != dest.read_bytes():
        mismatched.append(name)
check('Every website PNG has an identical Android resource copy', not missing and not mismatched)
drawable_refs = set(re.findall(r'R\.drawable\.([A-Za-z0-9_]+)', '\n'.join(p.read_text(errors='ignore') for p in (android / 'java/com/family/cinema').glob('*.kt'))))
resource_stems = {p.stem for p in (android / 'res').rglob('*.png')}
check('Android resource references all resolve', drawable_refs.issubset(resource_stems))

# Verify that Android UI source does not contain Urdu/Arabic Unicode script.
ui_sources = list((android / 'java/com/family/cinema').glob('*.kt'))
text = '\n'.join(p.read_text(errors='ignore') for p in ui_sources)
check('Android visible source contains no Urdu/Arabic script', not re.search(r'[\u0600-\u06FF\u0750-\u077F\u08A0-\u08FF]', text))
check('Android launcher icon files are included', all((android / 'res' / f'mipmap-{d}/ic_launcher.png').exists() for d in ['mdpi','hdpi','xhdpi','xxhdpi','xxxhdpi']))
check('Admin dashboard stays outside public directory', (web / 'private/administration.html').exists() and not (web / 'public/Administration_panel').exists())

failed = [label for label, ok in checks if not ok]
for label, ok in checks:
    print(('PASS' if ok else 'FAIL') + ' ' + label)
print(f'\nCross-platform verification: {len(checks)-len(failed)}/{len(checks)} passed.')
if missing: print('Missing Android PNG copies:', ', '.join(missing))
if mismatched: print('Mismatched Android PNG copies:', ', '.join(mismatched))
if failed: sys.exit(1)
