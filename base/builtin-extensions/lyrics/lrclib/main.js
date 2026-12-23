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
  var title = codec('clean', {body:t.title}), artist = t.artist.split(',')[0].trim();
  var query = 'track_name=' + q(title);
  var exact = t.mode === 'exact' || t.mode === 'default' || !t.mode;
  if (exact) {
    var url = 'https://lrclib.net/api/get?' + query + '&artist_name=' + q(artist);
    if (t.album) url += '&album_name=' + q(t.album);
    if (t.durationMs > 0) url += '&duration=' + Math.floor(t.durationMs / 1000);
    var o = json(url);
    if (o && match(t, o.trackName, o.artistName, Number(o.duration || 0) * 1000)) {
      var result = codec('lrclib', {body:JSON.stringify(o)});
      if (result) return result;
    }
    if (t.mode === 'exact') return null;
  }
  if (t.mode !== 'title') query += '&artist_name=' + q(artist);
  var rows = json('https://lrclib.net/api/search?' + query) || [], best = null, score = Infinity;
  for (var i = 0; i < rows.length; i++) {
    var row = rows[i];
    if (!match(t, row.trackName, row.artistName, Number(row.duration || 0) * 1000)) continue;
    var diff = t.durationMs > 0 && row.duration > 0 ? Math.abs(Math.floor(t.durationMs / 1000) - row.duration) : 0;
    var rank = diff + (row.syncedLyrics && row.syncedLyrics.trim() ? 0 : 100000);
    if (rank < score) { best = row; score = rank; }
  }
  return best ? codec('lrclib', {body:JSON.stringify(best)}) : null;
});
