/* SPDX-License-Identifier: GPL-3.0-only */
// Observe playback failures without changing requests, responses, or media bytes.
(() => {
  'use strict';
  if (location.hostname !== 'music.youtube.com' || window !== window.top || window.__reveraYtmPlaybackErrors) return;
  let revision = 0;
  let failure = null;
  const track = () => {
    try {
      return sessionStorage.getItem('mspWant') || document.querySelector('#movie_player')?.getVideoData?.()?.video_id || null;
    } catch (_) { return null; }
  };
  const report = (videoId, code, requestRevision) => {
    if (!videoId || requestRevision !== revision || track() !== videoId) return;
    failure = { videoId, code };
    window.dispatchEvent(new CustomEvent('revera-ytm-playback-error'));
  };
  window.__reveraYtmPlaybackErrors = Object.freeze({
    reset: () => { revision++; failure = null; },
    forTrack: id => failure?.videoId === id ? failure.code : null,
  });
  const isMedia = input => {
    try {
      const u = new URL(typeof input === 'string' ? input : input.url || String(input), location.href);
      return (u.hostname === 'googlevideo.com' || u.hostname.endsWith('.googlevideo.com')) && u.pathname === '/videoplayback';
    } catch (_) { return false; }
  };
  const inspect = async (response, videoId, requestRevision) => {
    // SABR may return HTTP 200 with a short UMP error instead of any media.
    // Let YouTube retry individual HTTP/network failures on another CDN itself.
    if (!response.ok) return;
    if (!(response.headers.get('content-type') || '').includes('application/vnd.yt-ump')) return;
    let reader;
    let timer;
    try {
      reader = response.clone().body?.getReader();
      if (!reader) return;
      const expired = new Promise(resolve => { timer = setTimeout(() => resolve(null), 2000); });
      const decoder = new TextDecoder();
      let text = '';
      let remaining = 8192;
      while (remaining > 0) {
        const part = await Promise.race([reader.read(), expired]);
        if (!part || part.done) break;
        const bytes = part.value.subarray(0, remaining);
        remaining -= bytes.length;
        text += decoder.decode(bytes, { stream: true });
        if (text.includes('cabr.send_sabr_error')) {
          report(videoId, 'SABR_STREAM_REJECTED', requestRevision);
          break;
        }
      }
    } catch (_) { /* Diagnostics must never break playback. */ }
    finally {
      clearTimeout(timer);
      // Do not await tee cancellation: the original response may still be streaming.
      if (reader) reader.cancel().catch(() => {});
    }
  };
  const fetch = window.fetch;
  if (typeof fetch === 'function') window.fetch = new Proxy(fetch, {
    apply(target, thisArg, args) {
      if (!isMedia(args[0])) return Reflect.apply(target, thisArg, args);
      const videoId = track();
      const requestRevision = revision;
      return Reflect.apply(target, thisArg, args).then(response => {
        void inspect(response, videoId, requestRevision);
        return response;
      });
    },
  });
})();
