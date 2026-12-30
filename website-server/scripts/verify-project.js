'use strict';

const fs = require('fs');
const path = require('path');
const vm = require('vm');
const root = path.resolve(__dirname, '..');
const publicDir = path.join(root, 'public');
const checks = [];
function pass(label) { checks.push(`PASS ${label}`); }
function assert(condition, message) { if (!condition) throw new Error(message); pass(message); }

for (const relative of ['src/index.js', 'src/db.js']) {
  assert(fs.existsSync(path.join(root, relative)), `${relative} exists`);
}
for (const relative of ['public/index.html', 'private/administration.html']) {
  const file = path.join(root, relative);
  const html = fs.readFileSync(file, 'utf8');
  assert(/<html\s+lang=["']en["']/i.test(html), `${relative} declares English`);
  const scripts = [...html.matchAll(/<script(?:\s[^>]*)?>([\s\S]*?)<\/script>/gi)]
    .map(match => match[1]).filter(code => code.trim());
  try { new vm.Script(scripts.join('\n'), { filename: relative + ' (combined inline scripts)' }); }
  catch (error) { throw new Error(`${relative} inline JavaScript: ${error.message}`); }
  pass(`${relative} combined inline JavaScript parses (${scripts.length} inline blocks)`);

  const refs = new Set();
  for (const match of html.matchAll(/(?:src|href)=["'](\/assets\/[^"']+)["']/gi)) refs.add(match[1]);
  for (const match of html.matchAll(/["'](\/assets\/[A-Za-z0-9_./-]+\.(?:png|jpg|jpeg|webp))["']/gi)) refs.add(match[1]);
  for (const ref of refs) {
    const diskPath = path.join(publicDir, ref.replace(/^\//, ''));
    assert(fs.existsSync(diskPath), `${relative} asset resolves: ${ref}`);
  }
}

const pngs = [];
function walk(dir) {
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const file = path.join(dir, entry.name);
    if (entry.isDirectory()) walk(file);
    else if (entry.isFile() && entry.name.toLowerCase().endsWith('.png')) pngs.push(file);
  }
}
walk(path.join(publicDir, 'assets'));
assert(pngs.length === 106, `106 transparent PNG assets present (found ${pngs.length})`);
for (const file of pngs) {
  const data = fs.readFileSync(file);
  assert(data.length > 33 && data.subarray(0, 8).equals(Buffer.from([137,80,78,71,13,10,26,10])), `${path.relative(root, file)} is a PNG`);
  const colorType = data[25];
  let offset = 8, hasTransparencyChunk = false;
  while (offset + 12 <= data.length) {
    const size = data.readUInt32BE(offset);
    const type = data.toString('ascii', offset + 4, offset + 8);
    if (type === 'tRNS') hasTransparencyChunk = true;
    offset += 12 + size;
    if (type === 'IEND' || offset > data.length) break;
  }
  assert([4, 6].includes(colorType) || hasTransparencyChunk, `${path.relative(root, file)} has alpha transparency`);
}

for (const relative of [
  'README.md', 'DEPLOYMENT-CHECKLIST.md', 'FEATURES.md', 'NETWORK-FLOW.md',
  'QA-REPORT.md', 'ASSET-LIBRARY.md', '.env.example', 'render.yaml', 'Dockerfile'
]) assert(fs.existsSync(path.join(root, relative)), `${relative} included`);

const server = fs.readFileSync(path.join(root, 'src/index.js'), 'utf8');
const member = fs.readFileSync(path.join(publicDir, 'index.html'), 'utf8');
const owner = fs.readFileSync(path.join(root, 'private/administration.html'), 'utf8');
const allXml = [];
(function findXml(dir) {
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const file = path.join(dir, entry.name);
    if (entry.isDirectory()) findXml(file);
    else if (entry.isFile() && entry.name.toLowerCase().endsWith('.xml')) allXml.push(path.relative(root, file));
  }
})(root);
assert(server.includes("app.get(['/Administration_panel', '/Administration_panel/']"), 'private owner route exists');
assert(server.includes("'Referrer-Policy': 'strict-origin-when-cross-origin'"), 'admin route preserves the origin Referer required by YouTube embeds');
const youtubeAdapter = fs.readFileSync(path.join(publicDir, 'assets/js/cenima-youtube.js'), 'utf8');
const androidYoutubeAdapter = fs.readFileSync(path.join(root, '..', 'android/app/src/main/assets/cenima-youtube.js'), 'utf8');
assert(youtubeAdapter.includes('https://www.youtube.com/iframe_api'), 'official YouTube IFrame Player API is used');
assert(youtubeAdapter.includes('controls: this.options.controls === undefined ? 0') && youtubeAdapter.includes('disablekb: this.options.disablekb === undefined ? 1'), 'member player hides controls and disables keyboard seeking');
assert(youtubeAdapter.includes('enforceOwnerState') && youtubeAdapter.includes('this.player.seekTo(expected, true)'), 'member-local pause and seek attempts are corrected to owner state');
assert(youtubeAdapter === androidYoutubeAdapter, 'Android and browser use the identical YouTube playback adapter');
assert(member.includes('youtube-active:before') && owner.includes('youtube-active .landscape{display:none}'), 'YouTube player presentation removes Cenima artwork from the player viewport');
assert(fs.readFileSync(path.join(root, '..', 'android/app/src/main/java/com/family/cinema/YouTube.kt'), 'utf8').includes('loadDataWithBaseURL(\n                    "https://com.family.cinema/"'), 'Android WebView supplies the application identity base URL for YouTube');
assert(member.includes('name="referrer" content="strict-origin-when-cross-origin"') && owner.includes('name="referrer" content="strict-origin-when-cross-origin"'), 'member and owner pages explicitly send a safe cross-origin Referer policy');
assert(server.includes("guard('owner')"), 'owner API routes enforce owner sessions');
assert(server.includes("app.get('/health'"), 'health endpoint exists');
assert(server.includes('STREAM_SIGNING_SECRET'), 'media proxy signing secret is required');
assert(member.includes('voiceWanted') && member.includes('joinVoice(!!localStream && !micMuted)'), 'voice intent is restored after reconnect');
assert(server.includes('stored.history[stored.url] = stored.position'), 'current movie resume point is restored into history');
assert(owner.includes('Add to queue') && owner.includes('Play next'), 'owner-only queue controls exist');
assert(!/queue/i.test(member), 'member page contains no queue controls');
assert(allXml.length === 0, 'no XML files are included');
assert(!/[\u0600-\u06ff]/.test(member + owner), 'member and owner page source contains no Urdu/Arabic script in UI copy');
for (let i = 1; i <= 8; i++) assert(fs.existsSync(path.join(publicDir, 'assets', 'avatars', `avatar-${String(i).padStart(2,'0')}.png`)), `fallback avatar ${i} exists`);
for (const file of ['laugh.png', 'love.png', 'popcorn.png', 'clap.png']) assert(fs.existsSync(path.join(publicDir, 'assets', 'reactions', file)), `reaction asset ${file} exists`);

// Exercise the actual IPv4/IPv6 SSRF address classifier without loading DB/server dependencies.
const ipStart = server.indexOf('function ipv6Groups(');
const ipEnd = server.indexOf('const dnsSafetyCache', ipStart);
assert(ipStart >= 0 && ipEnd > ipStart, 'stream destination IP validation exists');
const ipModule = { exports: {} };
const ipCode = server.slice(ipStart, ipEnd) + '\nmodule.exports = { isPrivateIp };';
vm.runInNewContext(ipCode, { module: ipModule, require, net: require('net') });
for (const [address, expectedPrivate] of [
  ['127.0.0.1', true], ['10.0.0.5', true], ['172.20.0.1', true], ['192.168.1.1', true],
  ['8.8.8.8', false], ['2606:4700:4700::1111', false], ['::', true], ['::1', true],
  ['::ffff:127.0.0.1', true], ['::ffff:7f00:1', true], ['::ffff:8.8.8.8', false],
  ['::7f00:1', true], ['2002:7f00:1::1', true], ['64:ff9b::7f00:1', true], ['fd00::1', true], ['fe80::1', true]
]) {
  const got = ipModule.exports.isPrivateIp(address);
  assert(got === expectedPrivate, `SSRF IP classification ${address}`);
}

console.log(checks.join('\n'));
console.log(`\nCenima static verification complete: ${checks.length} checks passed.`);
