/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 * Adapted from uBlock Origin, Copyright (C) 2019-present Raymond Hill:
 * https://github.com/gorhill/uBlock, commit f8827a4e1e1d8663680582847f5c4808bc6d3a45
 * src/js/resources/{set-constant,json-prune}.js.
 * YouTube Music rules: https://github.com/uBlockOrigin/uAssets,
 * commit e26af4e02e73b46bf6ef51219398ca77232a219d, filters/filters.txt:35-40.
 * Modified for Revera, 2026: a standalone, document-start adapter limited to the
 * music.youtube.com player. No extension APIs, remote scripts or media-host blocking.
 */
(() => {
  'use strict';
  if (location.hostname !== 'music.youtube.com' || window !== window.top) return;
  if (window.__reveraYtmAdBlock) return;

  const parse = JSON.parse;
  const stringify = JSON.stringify;
  const define = Object.defineProperty;
  const own = (o, k) => Object.prototype.hasOwnProperty.call(o, k);
  const fields = ['playerAds', 'adPlacements', 'adSlots'];
  const counts = { pruned: 0, blockedWrites: 0, fetchResponses: 0, xhrResponses: 0 };
  define(window, '__reveraYtmAdBlock', { value: Object.freeze({
    version: 1,
    // Counts only: response bodies, cookies, URLs and account data never leave the page.
    stats: () => ({ ...counts }),
  }) });

  const object = o => o !== null && typeof o === 'object';
  const pruneOne = o => {
    if (!object(o)) return 0;
    let removed = 0;
    for (const field of fields) {
      if (own(o, field) && Reflect.deleteProperty(o, field)) removed++;
    }
    return removed;
  };
  const prune = o => {
    if (!object(o)) return 0;
    let removed = 0;
    const one = item => {
      removed += pruneOne(item);
      if (object(item)) removed += pruneOne(item.playerResponse);
    };
    if (Array.isArray(o)) o.forEach(one); else one(o);
    counts.pruned += removed;
    return removed;
  };

  // uBO's `set`: trap both existing and future assignments, including replacement
  // of the whole initial response during navigation. Metadata and stream URLs stay intact.
  const constant = (owner, field) => {
    if (!object(owner)) return;
    const descriptor = Object.getOwnPropertyDescriptor(owner, field);
    if (descriptor && descriptor.configurable === false) return;
    if (owner[field] !== undefined) counts.pruned++;
    try {
      define(owner, field, {
        configurable: false,
        enumerable: descriptor ? descriptor.enumerable : true,
        get: () => undefined,
        set: value => { if (value !== undefined) counts.blockedWrites++; },
      });
    } catch (_) { /* A frozen response is left as it was. */ }
  };
  const trap = (name, names) => {
    let value = window[name];
    const install = o => { if (object(o)) names.forEach(field => constant(o, field)); };
    install(value);
    try {
      define(window, name, {
        configurable: true,
        enumerable: true,
        get: () => value,
        set: next => { value = next; install(next); },
      });
    } catch (_) { /* Existing nonconfigurable globals can still have their fields trapped. */ }
  };
  trap('ytInitialPlayerResponse', fields);
  trap('playerResponse', ['adPlacements']);

  // uBO's `json-prune`: preserve native parse errors, arguments and the reviver.
  JSON.parse = new Proxy(parse, {
    apply(target, thisArg, args) {
      const result = Reflect.apply(target, thisArg, args);
      prune(result);
      return result;
    },
  });

  // Native Response.json() does not call the page's JSON.parse. Cover that path
  // and XHR too, using uBO's response-pruning mechanism on player endpoints only.
  const playerRequest = input => {
    try {
      const url = new URL(typeof input === 'string' ? input : input.url || String(input), location.href);
      return url.origin === location.origin && (
        /^\/youtubei\/v1\/(player|next|get_watch)$/.test(url.pathname) ||
        ((url.pathname === '/watch' || url.pathname === '/playlist') && url.searchParams.has('pbj'))
      );
    } catch (_) { return false; }
  };
  if (typeof window.fetch === 'function' && typeof Response === 'function') {
    const responseJson = Response.prototype.json;
    window.fetch = new Proxy(window.fetch, {
      apply(target, thisArg, args) {
        const pending = Reflect.apply(target, thisArg, args);
        if (!playerRequest(args[0])) return pending;
        return pending.then(async before => {
          try {
            const data = await Reflect.apply(responseJson, before.clone(), []);
            if (prune(data) === 0) return before;
            const headers = new Headers(before.headers);
            headers.delete('content-length');
            headers.delete('content-encoding');
            const after = new Response(stringify(data), {
              status: before.status, statusText: before.statusText, headers,
            });
            Object.defineProperties(after, {
              ok: { value: before.ok }, redirected: { value: before.redirected },
              type: { value: before.type }, url: { value: before.url },
            });
            counts.fetchResponses++;
            return after;
          } catch (_) { return before; }
        });
      },
    });
  }
  if (typeof window.XMLHttpRequest === 'function') {
    const requests = new WeakMap();
    window.XMLHttpRequest = class extends window.XMLHttpRequest {
      open(method, url, ...args) {
        requests.delete(this);
        if (playerRequest(String(url))) requests.set(this, {});
        return super.open(method, url, ...args);
      }
      get response() {
        const before = super.response;
        const request = requests.get(this);
        if (!request) return before;
        if (request.cached && request.before === before) return request.after;
        let after = before;
        try {
          const data = typeof before === 'string' ? parse(before) : before;
          if (prune(data) !== 0) {
            after = typeof before === 'string' ? stringify(data) : data;
            counts.xhrResponses++;
          }
        } catch (_) { /* Partial, non-JSON or unavailable responses are passed through. */ }
        request.cached = true;
        request.before = before;
        request.after = after;
        return after;
      }
      get responseText() {
        const response = this.response;
        return typeof response === 'string' ? response : super.responseText;
      }
    };
  }
})();
