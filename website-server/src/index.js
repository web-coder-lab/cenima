'use strict';

const fs = require('fs');
const path = require('path');
const envPath = path.join(__dirname, '..', '.env');
if (fs.existsSync(envPath)) {
  if (typeof process.loadEnvFile === 'function') {
    process.loadEnvFile(envPath);
  } else {
    // Small fallback for Node 20 versions before process.loadEnvFile().
    for (const line of fs.readFileSync(envPath, 'utf8').split(/\r?\n/)) {
      const match = line.match(/^\s*(?:export\s+)?([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*)\s*$/);
      if (!match || process.env[match[1]] !== undefined) continue;
      let value = match[2].trim();
      if ((value.startsWith('"') && value.endsWith('"')) || (value.startsWith("'") && value.endsWith("'"))) value = value.slice(1, -1);
      else value = value.replace(/\s+#.*$/, '');
      process.env[match[1]] = value;
    }
  }
}

const express = require('express');
const http = require('http');
const https = require('https');
const crypto = require('crypto');
const net = require('net');
const dns = require('dns').promises;
const argon2 = require('argon2');
const { Server } = require('socket.io');
const { q, init, claimSeat, addMember } = require('./db');
const { parseYouTubeUrl } = require('./youtube');

const OWNER_PASSWORD = process.env.OWNER_PASSWORD;
if (!OWNER_PASSWORD || OWNER_PASSWORD.length < 12) {
  throw new Error('Set OWNER_PASSWORD to a unique password with at least 12 characters.');
}

const app = express();
app.disable('x-powered-by');
app.set('trust proxy', 1);
app.use((req, res, next) => {
  res.set({
    'X-Content-Type-Options': 'nosniff',
    'X-Frame-Options': 'DENY',
    'Referrer-Policy': 'strict-origin-when-cross-origin',
    'Permissions-Policy': 'camera=(), microphone=(self), geolocation=()',
    'Cross-Origin-Opener-Policy': 'same-origin'
  });
  next();
});
app.use(express.json({ limit: '150kb' }));
const server = http.createServer(app);
const io = new Server(server, {
  serveClient: true,
  maxHttpBufferSize: 1e6,
  pingInterval: 25000,
  pingTimeout: 20000
});

const sha = value => crypto.createHash('sha256').update(String(value)).digest();
const wrap = fn => (req, res, next) => Promise.resolve(fn(req, res, next)).catch(next);
const fail = (res, code, error) => res.status(code).json({ error });

async function newSession(memberId) {
  const token = crypto.randomBytes(32).toString('hex');
  const hours = memberId === null ? 12 : 24 * 30;
  await q(
    "INSERT INTO sessions(token_hash,member_id,expires_at) VALUES($1,$2,now()+($3 * interval '1 hour'))",
    [sha(token).toString('hex'), memberId, hours]
  );
  return token;
}
async function findSession(token) {
  if (typeof token !== 'string' || !/^[a-f0-9]{64}$/i.test(token)) return null;
  const result = await q('SELECT member_id,expires_at FROM sessions WHERE token_hash=$1 AND expires_at>now()', [sha(token).toString('hex')]);
  return result.rows[0] || null;
}
function bearer(req) {
  const value = req.get('authorization') || '';
  return value.startsWith('Bearer ') ? value.slice(7) : '';
}
function guard(role) {
  return (req, res, next) => findSession(bearer(req)).then(session => {
    if (!session || (role === 'owner') !== (session.member_id === null)) {
      return fail(res, 401, 'Your session is invalid or has expired. Please sign in again.');
    }
    req.memberId = session.member_id;
    req.sessionToken = bearer(req);
    next();
  }).catch(next);
}

// Login limits are applied per client IP and reset after each five-minute window.
const loginAttempts = new Map();
const LOGIN_WINDOW_MS = 5 * 60_000;
const LOGIN_MAX_ATTEMPTS = 10;
setInterval(() => {
  const now = Date.now();
  for (const [key, value] of loginAttempts) if (now - value.startedAt >= LOGIN_WINDOW_MS) loginAttempts.delete(key);
}, 60_000).unref();
function rateLimited(req) {
  const entry = loginAttempts.get(req.ip);
  if (!entry || Date.now() - entry.startedAt >= LOGIN_WINDOW_MS) return false;
  return entry.count >= LOGIN_MAX_ATTEMPTS;
}
function recordFailedLogin(req) {
  const current = loginAttempts.get(req.ip);
  if (!current || Date.now() - current.startedAt >= LOGIN_WINDOW_MS) {
    loginAttempts.set(req.ip, { startedAt: Date.now(), count: 1 });
  } else {
    current.count += 1;
  }
}

const online = new Map();
const leaving = new Map();
const voice = new Set();
const micStatus = new Map();
const dropVoice = id => {
  if (voice.delete(id)) io.emit('voice:gone', id);
  micStatus.set(id, false);
};
const iceServers = () => [
  { urls: 'stun:stun.l.google.com:19302' },
  ...(process.env.TURN_URL ? [{
    urls: process.env.TURN_URL,
    username: process.env.TURN_USER,
    credential: process.env.TURN_PASS
  }] : [])
];

async function getRoomState() {
  const result = await q(
    'SELECT m.id,m.name,m.dp,s.seat FROM members m LEFT JOIN seats s ON s.member_id=m.id ORDER BY m.id'
  );
  const members = result.rows.map(member => ({
    ...member,
    online: online.has(member.id),
    micOn: micStatus.get(member.id) === true
  }));
  return { members, online: online.size, max: 8 };
}
const broadcastState = async () => io.emit('state', await getRoomState());

// Signed, same-origin media proxy. The signing secret remains stable across restarts.
const STREAM_SECRET = process.env.STREAM_SIGNING_SECRET || '';
if (Buffer.byteLength(STREAM_SECRET, 'utf8') < 32) {
  throw new Error('Set STREAM_SIGNING_SECRET to a private random value of at least 32 bytes.');
}
const signStreamUrl = url => crypto.createHmac('sha256', STREAM_SECRET).update(url).digest('hex');
const proxyStreamUrl = url => `/api/stream?u=${encodeURIComponent(url)}&s=${signStreamUrl(url)}`;
const streamType = url => {
  try { return new URL(url).pathname.toLowerCase().endsWith('.m3u8') ? 'hls' : 'mp4'; }
  catch { return 'mp4'; }
};
function ipv6Groups(address) {
  let value = address.toLowerCase().split('%')[0];
  if (value.includes('.')) {
    const lastColon = value.lastIndexOf(':');
    const ipv4 = value.slice(lastColon + 1).split('.').map(Number);
    if (ipv4.length !== 4 || ipv4.some(n => !Number.isInteger(n) || n < 0 || n > 255)) return null;
    const hexA = ((ipv4[0] << 8) | ipv4[1]).toString(16);
    const hexB = ((ipv4[2] << 8) | ipv4[3]).toString(16);
    value = `${value.slice(0, lastColon + 1)}${hexA}:${hexB}`;
  }
  const halves = value.split('::');
  if (halves.length > 2) return null;
  const left = halves[0] ? halves[0].split(':').filter(Boolean) : [];
  const right = halves.length === 2 && halves[1] ? halves[1].split(':').filter(Boolean) : [];
  const missing = 8 - left.length - right.length;
  if ((halves.length === 1 && missing !== 0) || (halves.length === 2 && missing < 1)) return null;
  const parts = [...left, ...Array(missing).fill('0'), ...right];
  if (parts.length !== 8 || parts.some(part => !/^[0-9a-f]{1,4}$/.test(part))) return null;
  return parts.map(part => parseInt(part, 16));
}
function ipv4FromGroups(groups, offset) {
  const a = groups[offset], b = groups[offset + 1];
  return `${a >> 8}.${a & 255}.${b >> 8}.${b & 255}`;
}
function isPrivateIp(hostname) {
  const version = net.isIP(hostname);
  if (version === 4) {
    const p = hostname.split('.').map(Number);
    return p[0] === 0 || p[0] === 10 || p[0] === 127 || p[0] >= 224 ||
      (p[0] === 169 && p[1] === 254) || (p[0] === 172 && p[1] >= 16 && p[1] <= 31) ||
      (p[0] === 192 && (p[1] === 168 || p[1] === 0 || p[1] === 2)) ||
      (p[0] === 100 && p[1] >= 64 && p[1] <= 127) ||
      (p[0] === 198 && (p[1] === 18 || p[1] === 19 || p[1] === 51)) ||
      (p[0] === 203 && p[1] === 0 && p[2] === 113);
  }
  if (version === 6) {
    const h = hostname.toLowerCase();
    const groups = ipv6Groups(h);
    if (groups) {
      const firstSixZero = groups.slice(0, 6).every(part => part === 0);
      const mappedOrCompatible = groups.slice(0, 5).every(part => part === 0) && (groups[5] === 0 || groups[5] === 0xffff);
      if (mappedOrCompatible) return isPrivateIp(ipv4FromGroups(groups, 6));
      if (groups[0] === 0x2002) return isPrivateIp(ipv4FromGroups(groups, 1)); // 6to4 embeds an IPv4 address.
      if (groups[0] === 0x0064 && groups[1] === 0xff9b && groups.slice(2, 6).every(part => part === 0)) {
        return isPrivateIp(ipv4FromGroups(groups, 6)); // Well-known NAT64 prefix.
      }
    }
    return h.startsWith('fc') || h.startsWith('fd') || /^fe[89ab][0-9a-f]:/.test(h) ||
      h.startsWith('ff') || h.startsWith('2001:db8:') || h.startsWith('64:ff9b:');
  }
  return false;
}
const dnsSafetyCache = new Map();
async function parseMovieSource(value) {
  const raw = String(value || '').trim();
  const youtube = parseYouTubeUrl(raw);
  if (youtube) return youtube;
  let target;
  try { target = await validateStreamUrl(raw); }
  catch (error) { throw error; }
  if (!/\.(mp4|m3u8)(?:$|\?)/i.test(target.href) && !/\.m3u8/i.test(target.pathname)) {
    throw new Error('Use a YouTube watch, youtu.be, Shorts or live URL, or a direct HTTPS MP4/M3U8 stream URL.');
  }
  return { type: streamType(target.href), url: target.href, videoId: null };
}
async function validateStreamUrl(value) {
  let target;
  try { target = new URL(value); } catch { throw new Error('Invalid movie stream URL.'); }
  if (target.protocol !== 'https:' || !target.hostname || target.username || target.password) {
    throw new Error('Movie streams must use a valid HTTPS URL.');
  }
  // URL.hostname includes square brackets for IPv6 literals. Strip them before IP checks.
  const host = target.hostname.toLowerCase().replace(/^\[|\]$/g, '');
  if (host === 'localhost' || host.endsWith('.localhost') || host.endsWith('.local')) {
    throw new Error('Private network addresses cannot be used as movie sources.');
  }
  let resolvedAddresses;
  if (net.isIP(host)) {
    if (isPrivateIp(host)) throw new Error('Private network addresses cannot be used as movie sources.');
    resolvedAddresses = [host];
  } else {
    const cached = dnsSafetyCache.get(host);
    let addresses;
    if (cached && Date.now() - cached.checkedAt < 120000) addresses = cached.addresses;
    else {
      try { addresses = (await dns.lookup(host, { all: true, verbatim: true })).map(item => item.address); }
      catch { throw new Error('The movie source host could not be resolved.'); }
      dnsSafetyCache.set(host, { addresses, checkedAt: Date.now() });
    }
    if (!addresses.length || addresses.some(isPrivateIp)) {
      throw new Error('The movie source resolves to a private or unsupported network address.');
    }
    resolvedAddresses = addresses;
  }
  // Pin the DNS answer used for validation so a DNS-rebinding response cannot
  // change the destination between validation and the HTTPS connection.
  target._cenimaPinnedAddress = resolvedAddresses[0];
  target._cenimaPinnedFamily = net.isIP(resolvedAddresses[0]);
  return target;
}

app.get('/api/stream', async (req, res) => {
  const rawUrl = String(req.query.u || '');
  const suppliedSignature = String(req.query.s || '');
  const expectedSignature = signStreamUrl(rawUrl);
  if (!/^[a-f0-9]{64}$/i.test(suppliedSignature) ||
      !crypto.timingSafeEqual(Buffer.from(suppliedSignature, 'hex'), Buffer.from(expectedSignature, 'hex'))) {
    return res.status(403).send('This movie stream link is invalid.');
  }

  let target;
  try { target = await validateStreamUrl(rawUrl); }
  catch (error) { return res.status(400).send(error.message); }

  const upstreamHeaders = {
    'user-agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/126.0 Safari/537.36',
    accept: '*/*',
    referer: target.origin + '/'
  };
  if (req.headers.range) upstreamHeaders.range = req.headers.range;

  const upstream = https.request(target, {
    method: 'GET', headers: upstreamHeaders, timeout: 20000,
    lookup: (_hostname, _options, callback) => callback(null, target._cenimaPinnedAddress, target._cenimaPinnedFamily)
  }, upstreamResponse => {
    const status = upstreamResponse.statusCode || 502;
    if (status >= 300 && status < 400 && upstreamResponse.headers.location) {
      upstreamResponse.resume();
      const redirected = new URL(upstreamResponse.headers.location, target).href;
      validateStreamUrl(redirected).then(() => {
        if (!res.headersSent && !res.destroyed) res.redirect(302, proxyStreamUrl(redirected));
      }).catch(() => {
        if (!res.headersSent && !res.destroyed) res.status(502).send('The movie source redirected to an unsupported address.');
      });
      return;
    }

    const contentType = String(upstreamResponse.headers['content-type'] || '').toLowerCase();
    const isManifest = /mpegurl|vnd\.apple\.mpegurl/.test(contentType) || /\.m3u8(?:$|\?)/i.test(target.href);
    if (isManifest && status >= 200 && status < 300) {
      const chunks = [];
      let size = 0;
      upstreamResponse.on('data', chunk => {
        size += chunk.length;
        if (size > 2 * 1024 * 1024) {
          upstream.destroy(new Error('Manifest is too large.'));
          return;
        }
        chunks.push(chunk);
      });
      upstreamResponse.on('end', () => {
        if (res.destroyed) return;
        const manifest = Buffer.concat(chunks).toString('utf8');
        const rewritten = manifest.split(/\r?\n/).map(line => {
          const trimmed = line.trim();
          if (!trimmed) return line;
          if (trimmed.startsWith('#')) {
            return line.replace(/URI="([^"]+)"/g, (_match, uri) => {
              try { return `URI="${proxyStreamUrl(new URL(uri, target).href)}"`; }
              catch { return _match; }
            });
          }
          try { return proxyStreamUrl(new URL(trimmed, target).href); }
          catch { return line; }
        }).join('\n');
        res.status(status);
        res.set({
          'Content-Type': 'application/vnd.apple.mpegurl',
          'Cache-Control': 'no-store',
          'Access-Control-Allow-Origin': 'same-origin'
        });
        res.send(rewritten);
      });
      upstreamResponse.on('error', () => { if (!res.headersSent) res.status(502).end('The movie manifest could not be read.'); });
      return;
    }

    res.status(status);
    for (const header of ['content-type', 'content-length', 'content-range', 'accept-ranges', 'last-modified', 'etag']) {
      if (upstreamResponse.headers[header]) res.setHeader(header, upstreamResponse.headers[header]);
    }
    res.setHeader('Cache-Control', 'no-store');
    if (!upstreamResponse.headers['content-type']) res.setHeader('Content-Type', 'video/mp4');
    upstreamResponse.pipe(res);
  });

  upstream.on('timeout', () => upstream.destroy(new Error('Movie source timed out.')));
  upstream.on('error', error => {
    if (!res.headersSent && !res.destroyed) res.status(502).send(error.message === 'Movie source timed out.' ? 'The movie source timed out.' : 'The movie source is unavailable.');
  });
  res.on('close', () => { if (!res.writableEnded) upstream.destroy(); });
  upstream.end();
});

app.get('/health', wrap(async (_req, res) => {
  await q('SELECT 1');
  res.json({ ok: true, service: 'cenima', database: 'connected', uptime: Math.floor(process.uptime()) });
}));

app.post('/api/owner/login', wrap(async (req, res) => {
  if (rateLimited(req)) return fail(res, 429, 'Too many failed sign-in attempts. Please try again in five minutes.');
  const supplied = String(req.body?.password || '');
  if (!crypto.timingSafeEqual(sha(supplied), sha(OWNER_PASSWORD))) {
    recordFailedLogin(req);
    return fail(res, 401, 'The password is incorrect.');
  }
  loginAttempts.delete(req.ip);
  res.json({ token: await newSession(null) });
}));

app.post('/api/login', wrap(async (req, res) => {
  if (rateLimited(req)) return fail(res, 429, 'Too many failed sign-in attempts. Please try again in five minutes.');
  const name = String(req.body?.name || '').trim().slice(0, 20);
  const password = String(req.body?.password || '');
  const result = await q('SELECT id,name,password_hash,dp FROM members WHERE lower(name)=lower($1)', [name]);
  const member = result.rows[0];
  if (!member || !(await argon2.verify(member.password_hash, password))) {
    recordFailedLogin(req);
    return fail(res, 401, 'The member name or password is incorrect.');
  }
  loginAttempts.delete(req.ip);
  res.json({ token: await newSession(member.id), me: { id: member.id, name: member.name, dp: member.dp } });
}));

app.post('/api/logout', wrap(async (req, res) => {
  const token = bearer(req);
  if (token) {
    const session = await findSession(token);
    await q('DELETE FROM sessions WHERE token_hash=$1', [sha(token).toString('hex')]);
    if (session) {
      if (session.member_id === null) {
        io.in('owner').disconnectSockets(true);
      } else {
        dropVoice(session.member_id);
        await q('DELETE FROM seats WHERE member_id=$1', [session.member_id]);
        io.in(`m:${session.member_id}`).disconnectSockets(true);
        await broadcastState();
      }
    }
  }
  res.json({ ok: true });
}));

app.put('/api/me/dp', guard('member'), wrap(async (req, res) => {
  const dp = String(req.body?.dp || '');
  if (!/^data:image\/(jpeg|png);base64,[A-Za-z0-9+/=]+$/.test(dp) || dp.length > 80_000) {
    return fail(res, 400, 'Upload a JPG or PNG image smaller than 60 KB.');
  }
  await q('UPDATE members SET dp=$1 WHERE id=$2', [dp, req.memberId]);
  await broadcastState();
  res.json({ ok: true });
}));

app.post('/api/owner/members', guard('owner'), wrap(async (req, res) => {
  const name = String(req.body?.name || '').trim();
  const password = String(req.body?.password || '');
  if (!name || name.length > 20 || password.length < 6) {
    return fail(res, 400, 'Enter a member name (up to 20 characters) and a password of at least 6 characters.');
  }
  try {
    const result = await addMember(name, await argon2.hash(password, { type: argon2.argon2id }));
    if (result.full) return fail(res, 409, 'All 8 member accounts have been created.');
  } catch (error) {
    if (error.code === '23505') return fail(res, 409, 'That member name is already in use.');
    throw error;
  }
  await broadcastState();
  res.json({ ok: true });
}));

app.delete('/api/owner/members/:id', guard('owner'), wrap(async (req, res) => {
  const id = Number(req.params.id);
  if (!Number.isSafeInteger(id) || id < 1) return fail(res, 400, 'Invalid member account.');
  await q('INSERT INTO removed(token_hash) SELECT token_hash FROM sessions WHERE member_id=$1 ON CONFLICT DO NOTHING', [id]);
  await q('DELETE FROM members WHERE id=$1', [id]);
  io.to(`m:${id}`).emit('removed');
  micStatus.delete(id);
  dropVoice(id);
  io.in(`m:${id}`).disconnectSockets(true);
  await broadcastState();
  res.json({ ok: true });
}));

let movie = { url: null, type: null, videoId: null, position: 0, rate: 1, playing: false, stopped: false, revision: 0, at: Date.now() };
const moviePosition = () => movie.playing
  ? movie.position + (Math.max(0, Date.now() - movie.at) / 1000) * movie.rate
  : movie.position;
function movieView() {
  const type = movie.type || (movie.url ? streamType(movie.url) : null);
  return {
    url: movie.url ? (type === 'youtube' ? movie.url : proxyStreamUrl(movie.url)) : null,
    type,
    videoId: type === 'youtube' ? (movie.videoId || parseYouTubeUrl(movie.url)?.videoId || null) : null,
    position: moviePosition(),
    rate: movie.rate,
    playing: !!movie.playing,
    countdown: movie.playing ? Math.max(0, movie.at - Date.now()) : 0,
    stopped: !!movie.stopped,
    revision: Number.isSafeInteger(movie.revision) ? movie.revision : 0,
    at: movie.playing && movie.at > Date.now() ? movie.at : Date.now(),
    serverTime: Date.now(),
    subId: movie.subId || null
  };
}
setInterval(() => io.emit('movie', movieView()), 5000).unref();

app.post('/api/owner/movie', guard('owner'), wrap(async (req, res) => {
  const { action, url, position, rate } = req.body || {};
  const now = Date.now();
  const next = { ...movie, position: moviePosition(), at: now };
  const history = { ...(movie.history || {}) };
  if (movie.url) { delete history[movie.url]; history[movie.url] = next.position; }
  let queue = [...(movie.queue || [])];
  const incoming = action === 'next' ? queue.shift() : url;
  if (action === 'next' && !incoming) return fail(res, 409, 'The movie queue is empty.');

  if (action === 'load' || action === 'next' || action === 'queue') {
    let source;
    try { source = await parseMovieSource(incoming); }
    catch (error) { return fail(res, 400, error.message); }
    if (action === 'queue') {
      queue = [...queue, source.url].slice(0, 20);
    } else {
      Object.assign(next, {
        url: source.url,
        type: source.type,
        videoId: source.videoId,
        position: history[source.url] || 0,
        rate: 1,
        playing: false,
        stopped: false,
        at: now,
        subId: null,
        sub: null
      });
    }
  } else if (!movie.url) {
    return fail(res, 409, 'Confirm a movie or YouTube video before using playback controls.');
  } else if (action === 'play') {
    next.playing = true;
    next.stopped = false;
    next.at = now;
  } else if (action === 'pause' || action === 'stop') {
    next.playing = false;
    next.stopped = action === 'stop';
    next.position = action === 'stop' ? 0 : moviePosition();
    next.at = now;
  } else if (action === 'seek' && Number.isFinite(position)) {
    next.position = Math.max(0, Number(position));
    next.at = now;
  } else if (action === 'rate' && (rate === 1 || rate === 2)) {
    next.rate = rate;
    next.at = now;
  } else {
    return fail(res, 400, 'The playback command is invalid.');
  }
  if (action !== 'queue') next.revision = (Number.isSafeInteger(movie.revision) ? movie.revision : 0) + 1;
  Object.assign(next, { queue, history: Object.fromEntries(Object.entries(history).slice(-20)) });
  await q('INSERT INTO movie(id,data) VALUES(1,$1) ON CONFLICT (id) DO UPDATE SET data=EXCLUDED.data', [JSON.stringify(next)]);
  movie = next;
  io.emit('movie', movieView());
  if (movie.at > Date.now()) setTimeout(() => io.emit('movie', movieView()), movie.at - Date.now() + 50);
  res.json({ ok: true, movie: movieView(), queued: queue.length });
}));

app.post('/api/owner/subtitle', guard('owner'), wrap(async (req, res) => {
  const vtt = String(req.body?.vtt || '');
  if (movie.type === 'youtube') return fail(res, 400, 'Use the YouTube player captions (CC) control for YouTube videos. Custom VTT overlays are available for MP4 and M3U8 sources.');
  if (!movie.url || !vtt.startsWith('WEBVTT') && !vtt.startsWith('\uFEFFWEBVTT') || vtt.length > 140000) return fail(res, 400, 'Load a movie, then choose a .vtt file under 140 KB.');
  movie = { ...movie, sub: vtt, subId: Date.now(), position: moviePosition(), at: Date.now() };
  await q('INSERT INTO movie(id,data) VALUES(1,$1) ON CONFLICT (id) DO UPDATE SET data=EXCLUDED.data', [JSON.stringify(movie)]);
  io.emit('movie', movieView());
  res.json({ ok: true });
}));
app.get('/api/subtitle', guard('member'), (_req, res) => res.json({ vtt: movie.sub || '' }));

let reactions = [0, 0, 0, 0];
async function getChatHistory() {
  const result = await q('SELECT id,name,text,at FROM messages ORDER BY id DESC LIMIT 50');
  return result.rows.reverse().map(message => ({ ...message, at: message.at.getTime() }));
}
app.delete('/api/owner/messages/:id', guard('owner'), wrap(async (req, res) => {
  const id = Number(req.params.id);
  if (!Number.isSafeInteger(id) || id < 1) return fail(res, 400, 'Invalid message.');
  await q('DELETE FROM messages WHERE id=$1', [id]);
  io.emit('chat', await getChatHistory());
  res.json({ ok: true });
}));
app.delete('/api/owner/reactions', guard('owner'), (_req, res) => {
  reactions = [0, 0, 0, 0];
  io.emit('reactions', reactions);
  res.json({ ok: true });
});
app.post('/api/owner/mute/:id', guard('owner'), wrap(async (req, res) => {
  const id = Number(req.params.id);
  if (!Number.isSafeInteger(id) || id < 1) return fail(res, 400, 'Invalid member.');
  micStatus.set(id, false);
  io.to(`m:${id}`).emit('voice:mute');
  await broadcastState();
  res.json({ ok: true });
}));
app.get('/api/owner/status', guard('owner'), wrap(async (_req, res) => {
  await q('SELECT 1');
  const labelFor = value => { const yt = parseYouTubeUrl(value); if (yt) return `YouTube · ${yt.videoId}`; try { const u = new URL(value); const tail = decodeURIComponent(u.pathname.split('/').filter(Boolean).pop() || 'Movie'); return `${u.hostname} · ${tail.slice(0, 48)}`; } catch { return 'Movie source'; } };
  const queue = (movie.queue || []).map((url, index) => ({ index: index + 1, label: labelFor(url) }));
  const history = Object.entries(movie.history || {}).slice(-20).map(([url, position]) => ({ url, position, label: labelFor(url) }));
  res.json({ ok: true, database: 'connected', onlineMembers: online.size, totalSeats: 8, queue, history, current: movie.url ? { label: labelFor(movie.url), position: moviePosition(), playing: movie.playing } : null });
}));

function sendAdminPage(_req, res) {
  res.set({
    'Cache-Control': 'no-store, no-cache, must-revalidate, private',
    'Pragma': 'no-cache',
    'X-Robots-Tag': 'noindex, nofollow, noarchive',
    'X-Frame-Options': 'DENY',
    'Referrer-Policy': 'strict-origin-when-cross-origin'
  });
  res.sendFile(path.join(__dirname, '..', 'private', 'administration.html'));
}
app.get(['/Administration_panel', '/Administration_panel/'], sendAdminPage);
app.get('/vendor/hls.min.js', (_req, res) => {
  res.set('Cache-Control', 'public, max-age=86400');
  res.sendFile(path.join(path.dirname(require.resolve('hls.js')), 'hls.min.js'));
});
app.use(express.static(path.join(__dirname, '..', 'public'), { index: false, etag: true, maxAge: '1h' }));
app.get('/', (_req, res) => res.sendFile(path.join(__dirname, '..', 'public', 'index.html')));
app.use((req, res) => {
  if (req.path.startsWith('/api/')) return fail(res, 404, 'The requested API endpoint was not found.');
  res.status(404).send('Page not found.');
});
app.use((error, _req, res, _next) => {
  console.error('Request error:', error);
  if (res.headersSent) return res.end();
  fail(res, error.status || 500, 'The server could not complete this request. Please try again.');
});

io.use((socket, next) => {
  findSession(socket.handshake.auth?.token).then(session => {
    if (!session) {
      const token = String(socket.handshake.auth?.token || '');
      return q('SELECT 1 FROM removed WHERE token_hash=$1', [sha(token).toString('hex')])
        .then(r => next(new Error(r.rowCount ? 'removed' : 'unauthorized')));
    }
    socket.data.memberId = session.member_id;
    socket.data.expiresAt = new Date(session.expires_at).getTime();
    next();
  }).catch(() => next(new Error('server_error')));
});

io.on('connection', socket => {
  const id = socket.data.memberId;
  let sessionExpiryTimer;
  const enforceSessionExpiry = () => {
    const remaining = socket.data.expiresAt - Date.now();
    if (remaining <= 0) return socket.disconnect(true);
    sessionExpiryTimer = setTimeout(enforceSessionExpiry, Math.min(remaining, 2_000_000_000));
  };
  enforceSessionExpiry();
  socket.on('disconnect', () => clearTimeout(sessionExpiryTimer));
  const safe = fn => (...args) => Promise.resolve(fn(...args)).catch(error => {
    console.error('Socket event error:', error);
    const ack = args.find(value => typeof value === 'function');
    if (ack) ack({ ok: false, error: 'The server could not complete this action.' });
  });

  if (id !== null) {
    socket.join(`m:${id}`);
    const pendingLeave = leaving.get(id);
    if (pendingLeave) clearTimeout(pendingLeave);
    leaving.delete(id);
    online.set(id, (online.get(id) || 0) + 1);

    socket.on('seat:take', safe(async (seat, ack) => {
      const valid = Number.isInteger(seat) && seat >= 1 && seat <= 8;
      const ok = valid && await claimSeat(id, seat);
      if (typeof ack === 'function') ack({ ok });
      if (!ok) return;
      await broadcastState();
      const member = await q('SELECT name FROM members WHERE id=$1', [id]);
      socket.broadcast.emit('joined', member.rows[0]?.name || 'A member');
    }));

    let lastChatAt = 0;
    socket.on('chat:send', safe(async (text, ack) => {
      const clean = typeof text === 'string' ? text.trim().slice(0, 300) : '';
      const seated = await q('SELECT 1 FROM seats WHERE member_id=$1', [id]);
      const ok = !!clean && !!seated.rowCount && Date.now() - lastChatAt >= 500;
      if (ok) {
        lastChatAt = Date.now();
        await q('INSERT INTO messages(name,text) SELECT name,$2 FROM members WHERE id=$1', [id, clean]);
        io.emit('chat', await getChatHistory());
      }
      if (typeof ack === 'function') ack({ ok, error: ok ? undefined : 'Join a seat before sending a message.' });
    }));

    let lastReactionAt = 0;
    socket.on('react', safe(async index => {
      if (![0, 1, 2, 3].includes(index) || Date.now() - lastReactionAt < 400) return;
      const seated = await q('SELECT 1 FROM seats WHERE member_id=$1', [id]);
      if (!seated.rowCount) return;
      lastReactionAt = Date.now();
      reactions[index] += 1;
      io.emit('reactions', reactions);
      io.emit('reaction', index);
    }));

    socket.on('voice:join', safe(async ack => {
      const seated = await q('SELECT 1 FROM seats WHERE member_id=$1', [id]);
      if (!seated.rowCount || typeof ack !== 'function') return;
      const peers = [...voice].filter(peerId => peerId !== id);
      voice.add(id);
      ack({ peers, ice: iceServers() });
    }));
    socket.on('voice:leave', () => {
      dropVoice(id);
      broadcastState().catch(error => console.error(error));
    });
    socket.on('voice:mic', safe(async enabled => {
      const seated = await q('SELECT 1 FROM seats WHERE member_id=$1', [id]);
      micStatus.set(id, !!enabled && !!seated.rowCount && voice.has(id));
      await broadcastState();
    }));
    socket.on('voice:signal', message => {
      if (!message || !Number.isSafeInteger(message.to) || !voice.has(id) || !voice.has(message.to)) return;
      io.to(`m:${message.to}`).emit('voice:signal', { from: id, data: message.data });
    });
    socket.on('leave', safe(async () => {
      dropVoice(id);
      await q('DELETE FROM seats WHERE member_id=$1', [id]);
      await broadcastState();
    }));
    socket.on('disconnect', safe(async () => {
      const remaining = Math.max(0, (online.get(id) || 1) - 1);
      if (remaining > 0) {
        online.set(id, remaining);
        return;
      }
      online.delete(id);
      dropVoice(id);
      const timer = setTimeout(safe(async () => {
        leaving.delete(id);
        await q('DELETE FROM seats WHERE member_id=$1', [id]);
        await broadcastState();
      }), 60_000);
      leaving.set(id, timer);
      await broadcastState();
    }));
  } else {
    socket.join('owner');
  }

  socket.emit('movie', movieView());
  socket.emit('reactions', reactions);
  safe(async () => socket.emit('chat', await getChatHistory()))();
  safe(async () => io.emit('state', await getRoomState()))();
});

init().then(async () => {
  const saved = await q('SELECT data FROM movie WHERE id=1');
  if (saved.rows[0]) {
    try {
      const stored = JSON.parse(saved.rows[0].data);
      if (stored.playing && Number.isFinite(stored.at) && Number.isFinite(stored.position)) {
        stored.position += Math.max(0, (Date.now() - stored.at) / 1000) * (stored.rate || 1);
      }
      if (!Number.isFinite(stored.position) || stored.position < 0) stored.position = 0;
      if (![1, 2].includes(stored.rate)) stored.rate = 1;
      if (!Number.isSafeInteger(stored.revision) || stored.revision < 0) stored.revision = 0;
      stored.history = { ...(stored.history || {}) };
      if (stored.url) { delete stored.history[stored.url]; stored.history[stored.url] = stored.position; }
      stored.history = Object.fromEntries(Object.entries(stored.history).slice(-20));
      const legacyYoutube = parseYouTubeUrl(stored.url);
      movie = { ...movie, ...stored, ...(legacyYoutube ? { type: 'youtube', videoId: legacyYoutube.videoId, url: legacyYoutube.url } : {}), type: stored.type || (legacyYoutube ? 'youtube' : (stored.url ? streamType(stored.url) : null)), at: Date.now() };
      await q('INSERT INTO movie(id,data) VALUES(1,$1) ON CONFLICT (id) DO UPDATE SET data=EXCLUDED.data', [JSON.stringify(movie)]);
    }
    catch (error) { console.error('Saved movie state is invalid:', error); }
  }
  server.listen(process.env.PORT || 3000, '0.0.0.0', () => console.log('Cenima server is ready.'));
}).catch(error => {
  console.error('Cenima startup failed:', error);
  process.exit(1);
});
