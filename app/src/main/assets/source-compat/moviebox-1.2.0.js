/* Compatibility for the audited MovieBox 1.2.0 module only. Keep the upstream
 * bundle/hash intact. Observe its existing requests; never execute website JS.
 * Remove this adapter when upstream carries these fixes. */
(function (global) {
  'use strict';
  var source = global.MovieSources.moviebox;
  var runtime = global.FreepiRuntime;
  var pages = new Map();
  var transport = runtime.fetch;
  var origin = 'https://movieboxhd.net';
  function fail(code, message) { var e = new Error(message); e.code = code; return e; }
  function http(value, base) { return runtime.absolute(value, base || origin); }
  // Nuxt's flattened devalue payload is data, not executable JavaScript.
  // Only the JSON/reactivity tags present in public MovieBox pages are needed.
  function nuxt(raw) {
    var values = JSON.parse(raw), cache = new Map();
    if (!Array.isArray(values)) throw fail('MALFORMED', 'Invalid Nuxt data');
    function value(index, depth) {
      if (depth > 80) throw fail('MALFORMED', 'Nuxt data nesting limit');
      if (index === -1 || index === -2) return undefined;
      if (index === -3) return NaN;
      if (index === -4) return Infinity;
      if (index === -5) return -Infinity;
      if (index === -6) return -0;
      if (!Number.isInteger(index) || index < 0 || index >= values.length) throw fail('MALFORMED', 'Invalid Nuxt reference');
      if (cache.has(index)) return cache.get(index);
      var node = values[index], out;
      if (!node || typeof node !== 'object') return node;
      if (Array.isArray(node) && typeof node[0] === 'string') {
        if (node[0] === 'Set') {
          out = new Set(); cache.set(index, out);
          node.slice(1).forEach(function (ref) { out.add(value(ref, depth + 1)); });
          return out;
        }
        if (!/^(?:Reactive|ShallowReactive|Ref|ShallowRef|NuxtError)$/.test(node[0])) throw fail('MALFORMED', 'Unsupported Nuxt data tag');
        out = value(node[1], depth + 1); cache.set(index, out); return out;
      }
      out = Array.isArray(node) ? [] : Object.create(null); cache.set(index, out);
      Object.keys(node).forEach(function (key) { if (key !== '__proto__' && key !== 'constructor' && key !== 'prototype') out[key] = value(node[key], depth + 1); });
      return out;
    }
    return value(0, 0);
  }
  function rememberPage(body, url) {
    var doc = new DOMParser().parseFromString(body, 'text/html');
    var script = doc.querySelector('script#__NUXT_DATA__');
    if (!script) return;
    var state = nuxt(script.textContent);
    Object.values(state.data || {}).forEach(function (entry) {
      var data = entry && entry.data;
      if (data && data.subject && data.subject.subjectId) pages.set(String(data.subject.subjectId), { data: data, url: url });
    });
  }
  runtime.fetch = function (url, options) {
    return transport(url, options).then(function (response) {
      if (response.ok && new URL(url).origin === origin && new URL(url).pathname.indexOf('/moviedetail/') === 0) {
        var read = response.text;
        response.text = function () { return read.call(response).then(function (body) { rememberPage(body, String(url)); return body; }); };
      }
      return response;
    });
  };
  var originalDetail = source.detail;
  source.detail = async function (args) {
    var result = await originalDetail(args);
    var detail = result.data, entry = pages.get(String(detail.subjectId));
    if (!entry) return result;
    var page = entry.data, subject = page.subject;
    var people = (page.stars || []).concat(subject.staffList || []);
    detail.cast = Array.from(new Set(people.filter(function (p) { return Number(p.staffType) === 1; }).map(function (p) { return p.name; }).filter(Boolean)));
    detail.directors = Array.from(new Set(people.filter(function (p) { return Number(p.staffType) === 2 || /^director$/i.test(p.character || ''); }).map(function (p) { return p.name; }).filter(Boolean)));
    if (!(Number(subject.duration) > 0)) detail.durationText = null;
    if (Number(subject.subjectType) === 1) {
      detail.seasons = [];
      detail.sources.forEach(function (s) { s.season = 0; s.episode = 0; });
    }
    detail.seasons = (detail.seasons || []).filter(function (s) { return s.number > 0 && s.episodes.length; });
    detail.access = { isForbid: page.isForbid === true, adUnlockRequired: page.adUnlockRequired === true, strategy: page.accessStrategy || null };
    return result;
  };
  // Canonical episode envelope, with episode identity retained for playback.
  source.episodes = async function (args) { var result = await source.detail(args); return { schema: 'freepi.episodes.v1', ok: true, data: { seasons: result.data.seasons } }; };
  source.stream = async function (args) {
    var detail = (await source.detail(args)).data;
    var entry = pages.get(String(detail.subjectId));
    if (!entry) throw fail('PLAYER_METADATA', 'MovieBox playback metadata is unavailable');
    var page = entry.data, strategy = page.accessStrategy || page.subject.accessStrategy;
    // A strategy object alone (including ruleType=0) does not mean access denied.
    // Account/VIP/ad restrictions must remain in force; no native-token fallback.
    if (page.isForbid === true || page.adUnlockRequired === true || (strategy && Number(strategy.requiredVipLevel) > 0)) throw fail('ACCESS_BLOCKED', 'MovieBox requires unlock or authorized account playback for this title.');
    var route = /^moviebox:(\d+)(?::s(\d+):e(\d+))?$/.exec(String(args.url));
    var isMovie = Number(page.subject.subjectType) === 1;
    var season = !isMovie && route ? Number(route[2]) || 0 : 0, episode = !isMovie && route ? Number(route[3]) || 0 : 0;
    if (Number(page.subject.subjectType) !== 1 && (!season || !episode)) throw fail('PLAYER_METADATA', 'Select an episode before playback.');
    var query = new URLSearchParams({ subjectId: detail.subjectId, se: String(season), ep: String(episode), detailPath: detail.detailPath, streamSignType: '1' });
    var response = await runtime.fetch('https://h5-api.aoneroom.com/wefeed-h5api-bff/subject/play?' + query, { headers: { accept: 'application/json', referer: entry.url, 'x-request-lang': 'en', 'x-client-info': '{"timezone":"UTC"}' } });
    if (!response.ok) throw fail(response.status === 401 || response.status === 403 ? 'ACCESS_BLOCKED' : 'NETWORK', 'MovieBox playback returned HTTP ' + response.status);
    var payload = await response.json();
    if (Number(payload.code) !== 0 || !payload.data) throw fail('API_RESPONSE', 'MovieBox did not return playback data');
    var data = payload.data;
    var media = (data.streams || []).concat(data.dash || []).filter(function (s) { return !s.drm && http(s.url); }).map(function (s) {
      var headers = { Referer: entry.url, Origin: origin };
      if (s.signCookie) headers.Cookie = String(s.signCookie);
      return { url: http(s.url), type: s.format || '', mimeType: '', quality: String(s.resolutions || ''), headers: headers };
    });
    if (!media.length) throw fail('ACCESS_BLOCKED', 'MovieBox did not expose an authorized playable stream.');
    var subtitles = (data.captions || data.extCaptions || []).filter(function (s) { return http(s.url); }).map(function (s) { return { url: http(s.url), label: s.lanName || s.label || s.language || 'Subtitle', language: s.lan || s.language || '' }; });
    return { schema: 'freepi.stream.v1', ok: true, data: { pageUrl: entry.url, media: media, subtitles: subtitles } };
  };
})(globalThis);
