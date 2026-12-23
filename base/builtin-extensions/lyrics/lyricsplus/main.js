// SPDX-License-Identifier: GPL-3.0-only
// Revera lyrics providers, derived from Myspoti (https://github.com/kota-zo/myspoti).
'use strict';
function provide(handler) {
  myspoti.provide('lyrics', function(t) {
    try { return handler(t); }
    catch (e) {
      if (e.httpStatus) return {outcome:e.httpStatus === 429 ? 'rate-limited' : 'server-down', retryAfterMs:30000, detail:String(e)};
      throw e;
    }
  });
}
function codec(op, input) { return myspoti.lyrics.codec(op, input); }
function q(value) { return encodeURIComponent(String(value)); }
function get(url, timeout) {
  for (var n = 0; n < 6; n++) {
    var r = myspoti.http.get(url, {timeout: timeout || 5000});
    if (r.ok) return r.body;
    if (r.status === 429 || r.status >= 500) { var failure = new Error('HTTP ' + r.status); failure.httpStatus = r.status; throw failure; }
    if ([301,302,303,307,308].indexOf(r.status) < 0) return null;
    var location = null;
    Object.keys(r.headers).forEach(function(k) { if (k.toLowerCase() === 'location') location = r.headers[k]; });
    if (!location) return null;
    url = codec('resolveUrl', {base: url, body: location});
    // The sandbox checks each redirected URL against this package's granted hosts.
  }
  throw new Error('Too many redirects');
}
function json(url, timeout) { var body = get(url, timeout); return body ? JSON.parse(body) : null; }
function match(track, title, artist, duration, kind) {
  return codec(kind || 'match', {track:track, title:title || '', artist:artist || '', durationMs:duration || 0});
}
function answer(result, provider) { if (result) result.provider = provider; return result; }
provide(function(t) {
  var bases = ['https://lyricsplus.binimum.org','https://lyricsplus.prjktla.my.id'];
  var query = '?title=' + q(t.title) + '&artist=' + q(t.artist) + '&source=apple,lyricsplus,musixmatch-word,qq,deezer,musixmatch';
  if (t.durationMs > 0) query += '&duration=' + Math.floor(t.durationMs / 1000);
  var failure = null;
  for (var i = 0; i < bases.length; i++) {
    try {
      var body = get(bases[i] + '/v2/lyrics/get' + query);
      if (!body) continue;
      var o = JSON.parse(body), m = o.metadata;
      if (m && !match(t, m.title, m.artist, codec('clock', {body:String(m.totalDuration || '')}), 'sameSong')) return null;
      var found = codec('lyricsplus', {body:body});
      if (found) return found;
    } catch (e) { failure = e; }
  }
  if (failure) throw failure;
  return null;
});
