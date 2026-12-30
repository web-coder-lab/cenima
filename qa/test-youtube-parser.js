'use strict';
const assert = require('node:assert/strict');
const { parseYouTubeUrl } = require('../website-server/src/youtube.js');
const id = 'M7lc1UVf-VE';
const valid = [
  `https://www.youtube.com/watch?v=${id}`,
  `https://youtu.be/${id}?si=example`,
  `https://youtube.com/shorts/${id}`,
  `https://m.youtube.com/live/${id}?feature=share`,
  `https://youtube-nocookie.com/embed/${id}`,
  `https://youtube.com/embed/${id}`
];
for (const url of valid) {
  const parsed = parseYouTubeUrl(url);
  assert.deepEqual(parsed, { type: 'youtube', videoId: id, url: `https://www.youtube.com/watch?v=${id}` }, url);
}
const invalid = [
  'http://youtube.com/watch?v=' + id,
  'https://youtube.com.evil.test/watch?v=' + id,
  'https://youtu.be/short',
  'https://youtube.com/watch?v=../../evil',
  'javascript:alert(1)',
  'https://youtube.com/watch',
  'https://user:pass@youtube.com/watch?v=' + id
];
for (const url of invalid) assert.equal(parseYouTubeUrl(url), null, url);
console.log(`YouTube URL parser: ${valid.length} valid and ${invalid.length} invalid cases passed.`);
