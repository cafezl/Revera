// Runs ytm-page.js (path in argv[2]) in a stand-in of music.youtube.com and prints what it did as JSON.
// The stand-in's player has the IFrame Player API methods the script uses; nothing real is loaded.
// argv[3] 'inapp': the web app's element is there and opens a song by its own navigation.
'use strict';
const fs = require('fs');
const vm = require('vm');

const posted = [];
const assigned = [];
const storage = new Map();
const media = { volume: 1, listeners: {}, addEventListener(t, f) { (this.listeners[t] = this.listeners[t] || []).push(f); } };
const player = {
  classList: { list: new Set(), contains(c) { return this.list.has(c); } },
  events: {},
  addEventListener(t, f) { this.events[t] = f; },
  removeEventListener(t, f) { if (this.events[t] === f) delete this.events[t]; },
  st: 1, video: 'vidOTHER001', time: 12.5, dur: 200,
  getPlayerState() { return this.st; },
  getVideoData() { return { video_id: this.video }; },
  getCurrentTime() { return this.time; },
  getDuration() { return this.dur; },
  pauseVideo() { this.st = 2; posted.push({ type: 'harness', did: 'pause' }); },
  playVideo() { this.st = 1; posted.push({ type: 'harness', did: 'play' }); },
  seekTo(s, allow) { this.time = s; posted.push({ type: 'harness', did: 'seek', s, allow }); },
  setPlaybackQualityRange(lo, hi) { quality.push(lo + '-' + hi + ' ' + this.video); },
};
const quality = [];
const inApp = ['inapp', 'audible'].includes(process.argv[3]);
const navigated = [];
// The web app's element: a 'yt-navigate' event to a watch endpoint plays that song, no page load.
const app = {
  dispatchEvent(e) {
    const id = e.detail && e.detail.endpoint && e.detail.endpoint.watchEndpoint && e.detail.endpoint.watchEndpoint.videoId;
    navigated.push(e.type + ' ' + id);
    if (e.type === 'yt-navigate' && id) { player.video = id; player.st = 1; }
    return true;
  },
};
const listened = [];
const timers = [];
const timeouts = new Map();
let timeoutId = 0;
const window = {
  addEventListener() {},
  __mspPageGen: 3,
  __mspHostPost: (s) => posted.push(JSON.parse(s)),
  ytcfg: { get: (k) => ({ LOGGED_IN: true, INNERTUBE_CLIENT_VERSION: '1.2.3', HL: 'de', GL: 'CH' })[k] },
  sessionStorage: { getItem: (k) => (storage.has(k) ? storage.get(k) : null), setItem: (k, v) => storage.set(k, String(v)), removeItem: (k) => storage.delete(k) },
  location: { assign: (u) => assigned.push(u) },
};
const document = {
  querySelector: (s) => (s === '#movie_player' ? player : s === 'ytmusic-app' && inApp ? app : null),
  querySelectorAll: (s) => (s === 'video, audio' ? [media] : []),
  addEventListener: (t, f, capture) => listened.push(t + (capture ? ' capture' : '')),
};
class CustomEvent { constructor(type, init) { this.type = type; this.detail = init && init.detail; } }
const context = {
  window, document, JSON, Math, Number, String, Promise, Date,
  setInterval: (f) => { timers.push(f); return timers.length; },
  clearInterval: (id) => { timers[id - 1] = null; },
  setTimeout: (f, delay) => {
    const id = ++timeoutId;
    if (!delay || delay === 4000) f(); else timeouts.set(id, f);
    return id;
  },
  clearTimeout: id => timeouts.delete(id),
  encodeURIComponent, CustomEvent,
};
vm.createContext(context);
// The script reads window.* globals both ways: as window.x and as bare names.
Object.assign(context, { sessionStorage: window.sessionStorage, location: window.location });
const src = fs.readFileSync(process.argv[2], 'utf8');
const run = () => {
  timers.forEach((f) => f && f());
  const due = [...timeouts.values()];
  timeouts.clear();
  due.forEach(f => f());
};

(async () => {
  if (process.argv[3] === 'inactivity') {
    const assert = require('assert/strict');
    let clicks = 0;
    const dialog = { opened: true };
    const button = { disabled: false, getAttribute: () => null, click() { clicks++; dialog.opened = false; } };
    const prompt = { closest: () => dialog, querySelector: () => button };
    const query = document.querySelector;
    document.querySelector = s => s === 'ytmusic-you-there-renderer' ? prompt : query(s);
    vm.runInContext(src, context); run();
    const page = window.MyspotiPage;
    await page.call(70, 'want', { videoId: player.video });
    run(); assert.equal(clicks, 0, 'no playback request');
    await page.call(71, 'resume', {});
    assert.equal(clicks, 1, 'confirm the observed inactivity dialog');
    run(); assert.equal(clicks, 1, 'closed dialog is not confirmed again');
    player.st = 2; dialog.opened = true; run();
    assert.equal(clicks, 2, 'new inactivity pause is confirmed');
    assert.equal(player.st, 1, 'confirmation explicitly restarts paused media');
    dialog.opened = true;
    await page.call(72, 'pause', {});
    run(); assert.equal(clicks, 2, 'explicit pause wins');
    dialog.opened = false;
    await page.call(73, 'resume', {});
    player.st = 2; run();
    assert.equal(player.st, 2, 'ordinary external pause stays paused');
    dialog.opened = true;
    player.video = 'vidUNASKED1'; run();
    assert.equal(clicks, 2, 'unrequested song cannot resume');
    player.video = storage.get('mspWant');
    button.disabled = true; run();
    assert.equal(clicks, 2, 'disabled confirmation stays untouched');
    button.disabled = false;
    await page.call(74, 'want', { videoId: null });
    run(); assert.equal(clicks, 2, 'stopped playback stays stopped');
    console.log(JSON.stringify({ passed: true })); return;
  }
  if (process.argv[3] === 'clock') {
    vm.runInContext(src, context); run();
    const page = window.MyspotiPage;
    await page.call(60, 'audio', { audible: true });
    player.video = 'vidAAAAAAA1'; player.st = 1;
    await page.call(61, 'want', { videoId: player.video });
    Object.assign(media, { currentTime: 42, readyState: 4, paused: false, seeking: false });
    player.time = 35; // YouTube's public clock is behind its actual media element.
    const read = async () => {
      await page.call(62, 'state', {});
      return posted.filter(m => m.type === 'result' && m.id === 62).at(-1).value;
    };
    const playing = await read();
    media.readyState = 2;
    const stalled = await read();
    media.readyState = 4; media.seeking = true;
    const seeking = await read();
    media.seeking = false; media.paused = true;
    const paused = await read();
    console.log(JSON.stringify({ playing, stalled, seeking, paused })); return;
  }
  if (process.argv[3] === 'loading') {
    vm.runInContext(src, context); run();
    player.video = 'vidAAAAAAA1';
    await window.MyspotiPage.call(50, 'want', { videoId: player.video });
    const states = [];
    for (const st of [-1, 5, 3, 2, 0, 1]) {
      player.st = st; player.events.onStateChange();
      const s = posted.filter(m => m.type === 'state').at(-1).state;
      states.push({ input: st, paused: s.paused, buffering: s.buffering, ended: s.ended });
    }
    console.log(JSON.stringify({ states })); return;
  }
  if (process.argv[3] === 'controls') {
    vm.runInContext(src, context); run();
    const page = window.MyspotiPage;
    player.video = 'vidAAAAAAA1';
    await page.call(40, 'want', { videoId: player.video });
    await page.call(41, 'resume', {});
    const resumed = posted.filter(m => m.type === 'state').at(-1).state.paused === false;
    // YouTube changes its own state after the media event: no interval is run here.
    player.st = 2;
    player.events.onStateChange();
    const externalPause = posted.filter(m => m.type === 'state').at(-1).state.paused === true;
    player.st = 1;
    player.events.onStateChange();
    const externalResume = posted.filter(m => m.type === 'state').at(-1).state.paused === false;
    await page.call(42, 'pause', {});
    const paused = posted.filter(m => m.type === 'state').at(-1).state.paused === true;
    console.log(JSON.stringify({ resumed, externalPause, externalResume, paused }));
    return;
  }
  if (process.argv[3] === 'audible') {
    vm.runInContext(src, context); run();
    const page = window.MyspotiPage;
    await page.call(20, 'audio', { audible: true });
    await page.call(21, 'open', { videoId: 'vidBBBBBBB2' }); run();
    const audibleVolume = media.volume;
    const audibleFlag = window.__mspAudible;
    const storedAudio = storage.get('mspAudible');
    player.st = 0; run();
    const ended = posted.some(m => m.type === 'state' && m.state.ended);
    await page.call(22, 'audio', { audible: false });
    console.log(JSON.stringify({ audibleVolume, audibleFlag, storedAudio, ended, silentVolume: media.volume, silentFlag: window.__mspAudible }));
    return;
  }
  if (inApp) {
    vm.runInContext(src, context);
    run();
    const opened = await context.window.MyspotiPage.call(1, 'open', { videoId: 'vidBBBBBBB2' });
    run();
    console.log(JSON.stringify({ posted, assigned, navigated, quality, listened }));
    return;
  }
  vm.runInContext(src, context);
  run(); // ready, first state; the unasked song playing is paused
  const page = context.window.MyspotiPage;
  await page.call(1, 'open', { videoId: 'vidAAAAAAA1' });
  // The new page: the asked song is kept in sessionStorage across the load.
  player.video = 'vidAAAAAAA1'; player.st = 1;
  await page.call(2, 'seek', { ms: 42000 });
  await page.call(3, 'state', {});
  run();
  player.classList.list.add('ad-showing'); player.video = 'vidADVERT01'; player.st = 1;
  run(); // an ad is left to play
  await page.call(4, 'nope', {});
  await page.call(5, 'want', { videoId: null });
  player.classList.list.clear(); player.video = 'vidAAAAAAA1'; player.st = 1;
  run(); // nothing asked any more: paused
  // Injected again: no second script, a re-announce only when asked.
  context.window.__mspPageGen = 4;
  context.window.__mspReannounce = true;
  vm.runInContext(src, context);
  console.log(JSON.stringify({ posted, assigned, volume: media.volume, stored: [...storage.entries()] }));
})();
