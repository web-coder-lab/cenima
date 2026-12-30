'use strict';

const YOUTUBE_HOSTS = new Set(['youtube.com', 'm.youtube.com', 'youtu.be', 'youtube-nocookie.com']);

function parseYouTubeUrl(value) {
  let target;
  try { target = new URL(String(value || '').trim()); } catch { return null; }
  const host = target.hostname.toLowerCase().replace(/^www\./, '');
  if (!YOUTUBE_HOSTS.has(host) || target.protocol !== 'https:' || target.username || target.password) return null;

  let videoId = null;
  if (host === 'youtu.be') videoId = target.pathname.split('/').filter(Boolean)[0] || null;
  else if (target.pathname === '/watch') videoId = target.searchParams.get('v');
  else {
    const match = target.pathname.match(/^\/(?:shorts|live|embed|v)\/([A-Za-z0-9_-]{11})(?:\/|$)/);
    if (match) videoId = match[1];
  }
  if (!videoId || !/^[A-Za-z0-9_-]{11}$/.test(videoId)) return null;
  return { type: 'youtube', videoId, url: `https://www.youtube.com/watch?v=${videoId}` };
}

module.exports = { parseYouTubeUrl };
