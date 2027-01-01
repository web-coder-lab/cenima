/* Cenima YouTube playback adapter. Official YouTube IFrame Player API only. */
(function (global) {
  'use strict';
  let apiPromise = null;

  function loadApi() {
    if (global.YT && global.YT.Player) return Promise.resolve(global.YT);
    if (apiPromise) return apiPromise;
    apiPromise = new Promise((resolve, reject) => {
      const previous = global.onYouTubeIframeAPIReady;
      const timer = setTimeout(() => reject(new Error('The YouTube player API could not be loaded. Check your internet connection.')), 20000);
      global.onYouTubeIframeAPIReady = () => {
        clearTimeout(timer);
        try { if (typeof previous === 'function') previous(); } catch (_) {}
        resolve(global.YT);
      };
      let script = document.querySelector('script[src="https://www.youtube.com/iframe_api"]');
      if (!script) {
        script = document.createElement('script');
        script.src = 'https://www.youtube.com/iframe_api';
        script.async = true;
        script.onerror = () => { clearTimeout(timer); reject(new Error('The YouTube player API could not be downloaded.')); };
        document.head.appendChild(script);
      }
    });
    return apiPromise;
  }

  const errors = {
    2: 'YouTube rejected this video link. Check that the video ID is valid.',
    5: 'YouTube could not play this video in the embedded HTML5 player.',
    100: 'This YouTube video is unavailable, private, or has been removed.',
    101: 'The video owner does not allow playback on external websites.',
    150: 'The video owner does not allow playback on external websites.',
    153: 'YouTube could not verify this app or website. Check its registered identity and HTTP Referer.'
  };

  class CenimaYouTubePlayer {
    constructor(host, callbacks, options) {
      this.host = host;
      this.callbacks = callbacks || {};
      this.options = options || {};
      this.player = null;
      this.ready = false;
      this.videoId = null;
      this.state = null;
      this.revision = null;
      this.startTimer = null;
      this.guardTimer = null;
      this.autoplayBlocked = false;
      this.destroyed = false;
      this.localAudio = { volume: 1, muted: false, ducking: false };
      this.create();
    }

    async create() {
      try {
        const YT = await loadApi();
        if (this.destroyed) return;
        this.player = new YT.Player(this.host, {
          width: '100%', height: '100%',
          playerVars: {
            autoplay: 0,
            controls: this.options.controls === undefined ? 0 : (this.options.controls ? 1 : 0),
            disablekb: this.options.disablekb === undefined ? 1 : (this.options.disablekb ? 1 : 0),
            enablejsapi: 1,
            fs: this.options.fullscreen ? 1 : 0,
            playsinline: 1,
            rel: 0,
            origin: global.location.origin
          },
          events: {
            onReady: () => {
              this.ready = true;
              if (this.callbacks.onReady) this.callbacks.onReady();
              this.applyState(true);
              this.applyVolume();
              this.guardTimer = setInterval(() => this.enforceOwnerState(), 1000);
            },
            onError: event => {
              const message = errors[event.data] || `YouTube could not play this video (error ${event.data}).`;
              if (this.callbacks.onError) this.callbacks.onError(message, event.data);
            },
            onAutoplayBlocked: () => {
              this.autoplayBlocked = true;
              if (this.callbacks.onAutoplayBlocked) this.callbacks.onAutoplayBlocked();
            },
            onStateChange: event => {
              if (this.callbacks.onStateChange) this.callbacks.onStateChange(event.data);
            }
          }
        });
      } catch (error) {
        if (this.callbacks.onError) this.callbacks.onError(error.message, 0);
      }
    }

    sync(state) {
      if (!state) return;
      const next = Object.assign({}, state, { receivedAt: Date.now() });
      const sourceChanged = !!next.videoId && next.videoId !== this.videoId;
      const commandChanged = this.revision === null || Number(next.revision) !== this.revision;
      this.state = next;
      if (Number.isSafeInteger(Number(next.revision))) {
        if (this.revision === null || Number(next.revision) !== this.revision) this.autoplayBlocked = false;
        this.revision = Number(next.revision);
      }
      if (this.ready && (sourceChanged || commandChanged)) this.applyState(true);
      else this.applyVolume();
    }

    serverNow() {
      if (!this.state) return Date.now();
      const serverTime = Number(this.state.serverTime) || Date.now();
      return Date.now() + (serverTime - (this.state.receivedAt || Date.now()));
    }

    expectedPosition() {
      if (!this.state) return 0;
      const rate = Number(this.state.rate) || 1;
      if (!this.state.playing || this.state.countdown > 0) return Math.max(0, Number(this.state.position) || 0);
      const now = this.serverNow();
      const scheduledAt = Number(this.state.at) || now;
      return Math.max(0, Number(this.state.position) || 0) + Math.max(0, now - scheduledAt) / 1000 * rate;
    }

    applyVolume() {
      if (!this.ready || !this.player) return;
      const a = this.localAudio;
      const volume = a.muted ? 0 : Math.round(Math.max(0, Math.min(1, a.volume)) * (a.ducking ? 30 : 100));
      try { this.player.setVolume(volume); } catch (_) {}
    }

    applyState(force) {
      if (!this.ready || !this.player || !this.state || !this.state.videoId || !force) return;
      const s = this.state;
      const id = s.videoId;
      const target = this.expectedPosition();
      const sourceChanged = id !== this.videoId;
      clearTimeout(this.startTimer);
      this.videoId = id;

      if (sourceChanged) {
        if (s.stopped) this.player.cueVideoById({ videoId: id, startSeconds: 0 });
        else if (s.countdown > 0 || !s.playing) this.player.cueVideoById({ videoId: id, startSeconds: target });
        else this.player.loadVideoById({ videoId: id, startSeconds: target });
      } else if (s.stopped || !s.playing) {
        this.player.pauseVideo();
        if (Math.abs(this.getCurrentTime() - target) > 1) this.player.seekTo(target, true);
      } else if (s.countdown > 0) {
        this.player.seekTo(target, true);
        this.scheduleStart(s);
      } else if (s.playing) {
        this.player.seekTo(target, true);
        this.player.playVideo();
      } else {
        this.player.pauseVideo();
        this.player.seekTo(target, true);
      }
      this.applyRate();
      this.applyVolume();
      if (sourceChanged && s.countdown > 0) this.scheduleStart(s);
    }

    scheduleStart(state) {
      const delay = Math.max(0, (Number(state.at) || this.serverNow()) - this.serverNow());
      clearTimeout(this.startTimer);
      this.startTimer = setTimeout(() => {
        if (this.destroyed || !this.state || this.state.videoId !== state.videoId || !this.state.playing) return;
        try {
          const startPosition = this.expectedPosition();
          const syncedNow = this.serverNow();
          this.state.countdown = 0;
          this.state.position = startPosition;
          this.state.at = syncedNow;
          this.state.serverTime = syncedNow;
          this.state.receivedAt = Date.now();
          this.player.seekTo(startPosition, true);
          this.player.playVideo();
          this.applyVolume();
        } catch (_) {}
      }, delay + 50);
    }

    applyRate() {
      if (!this.ready || !this.player || !this.state) return;
      const desired = Number(this.state.rate) || 1;
      try {
        const available = this.player.getAvailablePlaybackRates() || [1];
        if (available.includes(desired)) this.player.setPlaybackRate(desired);
        else if (desired !== 1 && this.callbacks.onRateUnavailable) this.callbacks.onRateUnavailable(desired);
      } catch (_) {}
    }

    playFromGesture() {
      if (!this.ready || !this.player || !this.state || !this.state.playing || this.state.stopped) return false;
      try {
        this.autoplayBlocked = false;
        this.player.seekTo(this.expectedPosition(), true);
        this.player.playVideo();
        return true;
      } catch (_) { return false; }
    }

    enforceOwnerState() {
      if (!this.ready || !this.player || !this.state || !this.state.videoId || this.autoplayBlocked) return;
      if (Number(this.state.countdown) > 0) return;
      try {
        const YT = global.YT;
        const actual = this.player.getPlayerState();
        const expected = this.expectedPosition();
        if (this.state.stopped || !this.state.playing) {
          if (actual === YT.PlayerState.PLAYING) this.player.pauseVideo();
          if (!this.state.playing && !this.state.stopped && Math.abs(this.getCurrentTime() - expected) > 2.5) this.player.seekTo(expected, true);
          return;
        }
        if (actual === YT.PlayerState.PAUSED && this.state.playing) {
          this.player.seekTo(expected, true);
          this.player.playVideo();
        } else if (actual === YT.PlayerState.PLAYING && Math.abs(this.getCurrentTime() - expected) > 3.5) {
          this.player.seekTo(expected, true);
        }
      } catch (_) {}
    }

    getCurrentTime() {
      try { return this.ready && this.player ? Number(this.player.getCurrentTime()) || 0 : 0; }
      catch (_) { return 0; }
    }

    getDuration() {
      try { return this.ready && this.player ? Number(this.player.getDuration()) || 0 : 0; }
      catch (_) { return 0; }
    }

    getAvailablePlaybackRates() {
      try { return this.ready && this.player ? (this.player.getAvailablePlaybackRates() || [1]) : [1]; }
      catch (_) { return [1]; }
    }

    setLocalAudio(volume, muted, ducking) {
      this.localAudio = {
        volume: Math.max(0, Math.min(1, Number(volume))),
        muted: !!muted,
        ducking: !!ducking
      };
      this.applyVolume();
    }

    destroy() {
      this.destroyed = true;
      clearTimeout(this.startTimer);
      clearInterval(this.guardTimer);
      try { this.player && this.player.destroy(); } catch (_) {}
      this.player = null;
      this.ready = false;
    }
  }

  global.CenimaYouTube = { Player: CenimaYouTubePlayer, errors };
})(window);
