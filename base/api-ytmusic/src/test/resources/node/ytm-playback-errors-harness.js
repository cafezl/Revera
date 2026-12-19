'use strict';
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const source = fs.readFileSync(process.argv[2], 'utf8');
let video = 'vidAAAAAAA1';
let response;
let resolveFetch;
let fetchError;
const posted = [];
const window = {
  fetch: async () => {
    if (fetchError) throw fetchError;
    if (resolveFetch) return new Promise(resolve => { resolveFetch = resolve; });
    return response;
  },
  dispatchEvent: e => posted.push(e.type),
};
window.top = window;
const context = {
  window, location: { hostname: 'music.youtube.com', href: 'https://music.youtube.com/watch' },
  sessionStorage: { getItem: () => video }, document: { querySelector: () => null },
  URL, Proxy, Reflect, Object, Promise, TextDecoder, setTimeout, clearTimeout,
  CustomEvent: class { constructor(type) { this.type = type; } },
};
vm.runInNewContext(source, context);
const diagnostic = window.__reveraYtmPlaybackErrors;
const url = 'https://media.googlevideo.com/videoplayback';
const settle = () => new Promise(resolve => setTimeout(resolve, 25));
(async () => {
  const payload = new Uint8Array([44, 29, 10, 20, ...Buffer.from('cabr.send_sabr_error'), 16, 1, 24, 0, 32, 0, 40]);
  response = new Response(payload, { headers: { 'content-type': 'application/vnd.yt-ump' } });
  const original = response;
  const received = await window.fetch(url);
  assert.equal(received, original, 'the player receives the original response');
  assert.deepEqual(new Uint8Array(await received.arrayBuffer()), payload, 'media bytes are unchanged');
  await settle();
  assert.equal(diagnostic.forTrack(video), 'SABR_STREAM_REJECTED');
  assert.deepEqual(posted, ['revera-ytm-playback-error']);
  assert.equal(diagnostic.forTrack('vidBBBBBBB2'), null, 'failure is scoped to its track');
  diagnostic.reset();
  assert.equal(diagnostic.forTrack(video), null, 'manual retry clears a previous failure');

  // A slow response from an earlier attempt must not poison the new track or retry.
  resolveFetch = true;
  const pending = window.fetch(url);
  diagnostic.reset();
  resolveFetch(new Response(payload, { headers: { 'content-type': 'application/vnd.yt-ump' } }));
  resolveFetch = null;
  await pending; await settle();
  assert.equal(diagnostic.forTrack(video), null);

  response = new Response('valid media', { headers: { 'content-type': 'application/vnd.yt-ump' } });
  await window.fetch(url); await settle();
  assert.equal(diagnostic.forTrack(video), null);
  response = new Response('cabr.send_sabr_error', { status: 503 });
  await window.fetch(url); await settle();
  assert.equal(diagnostic.forTrack(video), null, 'ordinary CDN failures remain retryable');
  fetchError = new DOMException('cancelled', 'AbortError');
  await assert.rejects(window.fetch(url), error => error === fetchError);
  assert.equal(diagnostic.forTrack(video), null, 'cancellation is not a playback error');
  console.log('playback error diagnostics passed');
})().catch(error => { console.error(error); process.exitCode = 1; });
