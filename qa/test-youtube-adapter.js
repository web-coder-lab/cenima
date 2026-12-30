'use strict';
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');

const calls = [];
const YT = {
  PlayerState: { UNSTARTED: -1, ENDED: 0, PLAYING: 1, PAUSED: 2, BUFFERING: 3, CUED: 5 },
  Player: class MockPlayer {
    constructor(host, config) {
      this.config = config;
      this.events = config.events;
      this.state = -1;
      this.time = 0;
      this.volume = 100;
      this.rate = 1;
      this.destroyed = false;
      calls.push({ type: 'created', config });
      setTimeout(() => this.events.onReady(), 0);
    }
    cueVideoById({ startSeconds = 0 } = {}) { this.state = 5; this.time = startSeconds; calls.push({ type: 'cue', time: this.time }); }
    loadVideoById({ startSeconds = 0 } = {}) { this.state = 1; this.time = startSeconds; calls.push({ type: 'load', time: this.time }); }
    playVideo() { this.state = 1; calls.push({ type: 'play' }); }
    pauseVideo() { this.state = 2; calls.push({ type: 'pause' }); }
    stopVideo() { this.state = 0; this.time = 0; calls.push({ type: 'stop' }); }
    seekTo(t) { this.time = Number(t); calls.push({ type: 'seek', time: this.time }); }
    setVolume(v) { this.volume = v; calls.push({ type: 'volume', value: v }); }
    setPlaybackRate(v) { this.rate = v; calls.push({ type: 'rate', value: v }); }
    getAvailablePlaybackRates() { return [1, 2]; }
    getCurrentTime() { return this.time; }
    getDuration() { return 600; }
    getPlayerState() { return this.state; }
    destroy() { this.destroyed = true; }
  }
};
const window = { YT, location: { origin: 'https://cenima.example' } };
const context = { window, document: {}, setTimeout, clearTimeout, setInterval, clearInterval, Promise, Date, Math, Number, Object, String };
vm.runInNewContext(fs.readFileSync(path.join(__dirname, '../website-server/public/assets/js/cenima-youtube.js'), 'utf8'), context);

(async () => {
  const player = new window.CenimaYouTube.Player({ id: 'player' }, {}, { controls: false, disablekb: true, fullscreen: false });
  await new Promise(resolve => setTimeout(resolve, 10));
  const mock = calls.find(x => x.type === 'created').config;
  assert.equal(mock.playerVars.controls, 0);
  assert.equal(mock.playerVars.disablekb, 1);
  assert.equal(mock.playerVars.fs, 0);
  assert.equal(mock.playerVars.origin, 'https://cenima.example');
  assert.match(window.CenimaYouTube.errors[2], /valid/);
  assert.match(window.CenimaYouTube.errors[100], /unavailable|private|removed/i);
  assert.match(window.CenimaYouTube.errors[101], /does not allow playback/i);
  assert.match(window.CenimaYouTube.errors[150], /does not allow playback/i);
  assert.match(window.CenimaYouTube.errors[153], /Referer/i);

  const now = Date.now();
  player.sync({ type: 'youtube', videoId: 'M7lc1UVf-VE', position: 4, rate: 1, playing: false, stopped: false, countdown: 0, at: now, serverTime: now, revision: 1 });
  await new Promise(resolve => setTimeout(resolve, 5));
  assert.equal(player.playFromGesture(), false, 'a member cannot start while the owner has paused');

  player.sync({ type: 'youtube', videoId: 'M7lc1UVf-VE', position: 4, rate: 1, playing: true, stopped: false, countdown: 50, at: Date.now() + 50, serverTime: Date.now(), revision: 2 });
  await new Promise(resolve => setTimeout(resolve, 150));
  assert.equal(player.player.getPlayerState(), YT.PlayerState.PLAYING, 'scheduled countdown starts playback');

  player.player.pauseVideo();
  player.enforceOwnerState();
  assert.equal(player.player.getPlayerState(), YT.PlayerState.PLAYING, 'local pause is corrected to owner playback state');
  player.player.seekTo(99);
  player.enforceOwnerState();
  assert.ok(player.player.getCurrentTime() < 20, 'local seek is corrected to the synchronized position');

  player.sync({ type: 'youtube', videoId: 'M7lc1UVf-VE', position: 10, rate: 1, playing: false, stopped: false, countdown: 0, at: Date.now(), serverTime: Date.now(), revision: 3 });
  assert.equal(player.player.getPlayerState(), YT.PlayerState.PAUSED, 'owner pause is applied to the member player');
  player.player.playVideo();
  player.enforceOwnerState();
  assert.equal(player.player.getPlayerState(), YT.PlayerState.PAUSED, 'local play is corrected while owner has paused');

  player.setLocalAudio(0.5, false, true);
  assert.equal(player.player.volume, 15, 'voice ducking attenuates only this local player');
  player.setLocalAudio(0.5, true, false);
  assert.equal(player.player.volume, 0, 'local mute is respected');
  assert.deepEqual(player.getAvailablePlaybackRates(), [1, 2]);
  player.destroy();
  assert.equal(player.player, null);
  console.log('YouTube IFrame adapter: controls lock, countdown, owner state enforcement, local volume, mute, rate query and teardown passed.');
})().catch(error => { console.error(error); process.exitCode = 1; });
