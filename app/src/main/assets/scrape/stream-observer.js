/* Host-owned document-start observer. Runs inside real frame ancestry, observes
 * existing player activity, and never clicks ads, replays verify, or bypasses DRM. */
(function () {
  'use strict';
  var bridge = window.FreepiScrapeBridge;
  if (!bridge || window.__freepiObserverInstalled) return;
  window.__freepiObserverInstalled = true;
  var id = window.__freepiRequestId, deadline = window.__freepiDeadline;
  var maxDepth = window.__freepiMaxDepth, depth = 0, trusted = false;
  var media = new Map(), tracks = new Map(), pending = [];
  function absolute(raw) {
    try { var u = new URL(raw, location.href); if (!raw || !/^https?:$/.test(u.protocol) || u.username || u.password) return null; u.hash = ''; return u.href; } catch (_) { return null; }
  }
  function clean(raw) { return absolute(raw); }
  var entry = clean(window.__freepiRequestUrl), provider = clean(window.__freepiProviderUrl);
  var here = clean(location.href);
  function selectedUrl(raw) {
    try {
      var actual = new URL(raw, location.href), expected = new URL(entry);
      // LK21 appends its player version to the selected data-url.
      actual.searchParams.delete('v'); expected.searchParams.delete('v');
      actual.hash = ''; expected.hash = '';
      return actual.href === expected.href;
    } catch (_) { return false; }
  }
  var selectedProvider = false;
  function selectProvider() {
    if (window !== window.top || trusted || selectedProvider) return;
    var current = document.querySelector('iframe#main-player');
    if (current && selectedUrl(current.src)) { selectedProvider = true; return; }
    var control = Array.from(document.querySelectorAll('a[data-server][data-url]')).find(function (a) { return selectedUrl(a.getAttribute('data-url')); });
    if (control) { selectedProvider = true; control.click(); }
  }
  function state(stage, value) { if (trusted) bridge.playerState(id, stage, value, here); }
  function blocked() {
    return Array.from(document.querySelectorAll('#overlay, #uyeouyeo.visible')).some(function (e) {
      var s = getComputedStyle(e); return s.display !== 'none' && s.visibility !== 'hidden' && e.getClientRects().length > 0;
    });
  }
  function trust(level) {
    if (trusted || level > maxDepth) return;
    trusted = true; depth = level;
    bridge.playerPage(id, here); state('PLAYER_INITIALIZATION', 'waiting_for_player');
    pending.splice(0).forEach(function (v) { collect(v, 0, false); });
  }
  // The catalog only authorizes the selected provider iframe. Descendants must
  // be player frames, not arbitrary popups or advertising links.
  function child(event) {
    return Array.from(document.querySelectorAll('iframe')).find(function (f) { return f.contentWindow === event.source; });
  }
  addEventListener('message', function (event) {
    var data = event.data;
    if (!data || data.freepiObserver !== id) return;
    if (data.kind === 'hello') {
      var frame = child(event); if (!frame) return;
      var selected = selectedUrl(frame.getAttribute('src')) && selectedUrl(data.url);
      var player = frame.matches('#video-iframe, #main-player, #player iframe, .player iframe, #vstr iframe, iframe[allowfullscreen], iframe[allow*=fullscreen]');
      if ((window === window.top && selected) || (trusted && player)) event.source.postMessage({ freepiObserver: id, kind: 'trust', depth: trusted ? depth + 1 : 1 }, event.origin);
    } else if (data.kind === 'trust' && event.source === window.parent && window !== window.top && Number.isInteger(data.depth)) trust(data.depth);
  });
  if (window === window.top && (here === entry || here === provider)) trust(0);
  function add(raw, type) {
    var url = absolute(raw); if (!url) return;
    var path = new URL(url).pathname;
    if (/\.(?:ts|m4s|aac|m4a|vtt|srt|ttml)$/i.test(path)) return;
    if (/\.(?:m3u8|mpd|mp4|webm|mov|m4v)$/i.test(path) || /^(?:video\/|application\/(?:x-mpegurl|vnd\.apple\.mpegurl|dash\+xml)|hls$|dash$|mp4$|webm$)/i.test(type || '')) {
      if (media.size < 100) media.set(url, { url: url, type: type || '', pageUrl: here });
    }
  }
  function collect(node, level, trackContext) {
    if (!node || typeof node !== 'object' || level > 12 || blocked()) return;
    if (Array.isArray(node)) { node.slice(0, 200).forEach(function (v) { collect(v, level + 1, trackContext); }); return; }
    if (node.drm || (node.fileUrl && node.status && node.status !== 'success')) return;
    var raw = node.fileUrl || node.file || node.src || node.url;
    var url = typeof raw === 'string' && absolute(raw);
    if (url) {
      if (trackContext || /^(?:captions|subtitles)$/.test(node.kind || '')) {
        if (tracks.size < 100) tracks.set(url, { url: url, label: node.label || node.lanName || 'Subtitle', language: node.srclang || node.language || node.lan || '' });
      } else add(url, node.type || (node.fileUrl ? 'hls' : ''));
    }
    Object.keys(node).slice(0, 100).forEach(function (key) { if (node[key] && typeof node[key] === 'object') collect(node[key], level + 1, trackContext || /^(?:tracks|captions|subtitles)$/.test(key)); });
  }
  function response(raw, url, status) {
    if (status < 200 || status >= 300 || typeof raw !== 'string' || raw.length > 1048576) return;
    try {
      var data = JSON.parse(raw);
      if (!trusted) { if (pending.length < 8) pending.push(data); return; }
      collect(data, 0, false);
      if (/\/verify\//.test(url)) bridge.metadataResponse(id, url, status, media.size);
    } catch (_) { /* HTML, binary and opaque provider initialization are not metadata. */ }
  }
  // Observe original responses. Never call a verification URL for a second time.
  var fetch = window.fetch;
  if (fetch) window.fetch = function () {
    return fetch.apply(this, arguments).then(function (r) {
      var type = r.headers.get('content-type') || '';
      if (/json/i.test(type)) r.clone().text().then(function (text) { response(text, r.url, r.status); }).catch(function () {});
      return r;
    });
  };
  var open = XMLHttpRequest.prototype.open, send = XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.open = function () { this.__freepiResponseUrl = String(arguments[1]); return open.apply(this, arguments); };
  XMLHttpRequest.prototype.send = function () {
    this.addEventListener('load', function () {
      try { var text = this.responseType === 'json' ? JSON.stringify(this.response) : (!this.responseType || this.responseType === 'text') ? this.responseText : null; response(text, this.responseURL || this.__freepiResponseUrl, this.status); } catch (_) {}
    });
    return send.apply(this, arguments);
  };
  function scan() {
    if (!trusted) { if (window !== window.top) parent.postMessage({ freepiObserver: id, kind: 'hello', url: here }, '*'); else selectProvider(); return; }
    if (blocked()) { state('PLAYER_INITIALIZATION', 'interaction_required'); return; }
    document.querySelectorAll('video[src],video source[src]').forEach(function (v) { add(v.currentSrc || v.src, v.type); });
    document.querySelectorAll('video track[src]').forEach(function (t) { if (!t.kind || /^(?:captions|subtitles)$/.test(t.kind)) tracks.set(t.src, { url: t.src, label: t.label || 'Subtitle', language: t.srclang || '' }); });
    try { if (typeof window.jwplayer === 'function') { var player = window.jwplayer(); if (player && typeof player.getPlaylist === 'function') collect(player.getPlaylist(), 0, false); } } catch (_) {}
    if (media.size) {
      state('PLAYER_METADATA', 'ready');
      bridge.postMessage(id, JSON.stringify({ schema: 'freepi.stream.v1', ok: true, source: { requestedUrl: entry, finalUrl: here }, data: { pageUrl: here, depth: depth, media: Array.from(media.values()), subtitles: Array.from(tracks.values()) } }));
    }
  }
  var timer = setInterval(function () { if (Date.now() > deadline) { clearInterval(timer); return; } scan(); }, 500);
  addEventListener('pagehide', function () { clearInterval(timer); }, { once: true });
})();
