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
  if (!t.id) return null;
  var source;
  try { source = myspoti.spotify.extras.lyrics('spotify:track:' + t.id); }
  catch (e) {
    if (/sign.?in|account|session|unauth|401|403/i.test(String(e))) return {outcome:'sign-in', detail:'Sign in to Spotify to use its lyrics'};
    throw e;
  }
  if (!source || !source.lines || !source.lines.length) return null;
  var result = {provider:source.provider || 'Spotify', synced:source.synced, language:source.language,
    lines:source.lines.map(function(l) { return {time:l.startMs, text:l.text, words:l.words && l.words.map(function(w) { return {time:w.startMs, end:w.startMs, text:w.text}; })}; })};
  if (source.background != null && source.text != null && source.highlight != null)
    result.colors = [source.background, source.text, source.highlight];
  return result;
});
