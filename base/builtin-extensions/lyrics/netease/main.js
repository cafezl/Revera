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
  var search = json('https://music.163.com/api/search/get?s=' + q(title + ' ' + artist) + '&type=1&limit=6', 6000);
  var songs = search && search.result && search.result.songs || [];
  for (var i = 0; i < songs.length; i++) {
    var s = songs[i], name = s.artists && s.artists[0] && s.artists[0].name || '';
    if (!match(t, s.name, name, s.duration)) continue;
    var words = t.mode !== 'line';
    var body = get('https://music.163.com/api/song/' + (words ? 'lyric/v1' : 'lyric') + '?id=' + q(s.id) + '&lv=-1&yv=-1&tv=-1&rv=-1', 6000);
    var result = body ? codec('netease', {body:body, words:words}) : null;
    if (words && (!result || !result.lines.some(function(l) { return l.words && l.words.length; }))) {
      var ttml = get('https://raw.githubusercontent.com/amll-dev/amll-ttml-db/main/ncm-lyrics/' + q(s.id) + '.ttml');
      if (ttml) { var amll = answer(codec('ttml', {body:ttml}), 'AMLL TTML DB'); if (amll) return amll; }
    }
    if (result) return result;
  }
  return null;
});
