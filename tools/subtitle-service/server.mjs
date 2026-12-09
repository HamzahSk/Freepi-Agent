import { createServer } from 'node:http';
import { mkdtemp, readFile, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';
import { timingSafeEqual } from 'node:crypto';
import * as subdl from '../../subdl-toolkit.js';

const MAX_SUBTITLE_BYTES = 1024 * 1024;
const MAX_RESULTS = 50;
const SUBTITLE_ID = /^[A-Za-z0-9]{8,14}$/;
const LANGUAGE = /^[a-z]{2,8}(?:-[a-z0-9]{1,8}){0,3}$/i;
const SUBRIP_START = /^[ \t\r\n]*\d{1,8}[ \t]*\r?\n[ \t]*\d{1,3}:\d{2}:\d{2},\d{3}[ \t]*-->[ \t]*\d{1,3}:\d{2}:\d{2},\d{3}/;

class BadRequest extends Error {}

function integer(params, key, min, max) {
  const value = params.get(key);
  if (value == null) return null;
  if (!/^\d{1,4}$/.test(value) || Number(value) < min || Number(value) > max) throw new BadRequest();
  return Number(value);
}

function queryFrom(params) {
  const title = params.get('title')?.trim();
  const language = params.get('language');
  if (!title || title.length > 160 || (language != null && !['id', 'en'].includes(language))) throw new BadRequest();
  return {
    title, language,
    year: integer(params, 'year', 1870, 2199),
    season: integer(params, 'season', 0, 999),
    episode: integer(params, 'episode', 0, 9999),
  };
}

function restrictedFetch(fetchImpl, reader) {
  const allowed = new Set(['subdl.com', 'dl.subdl.com', ...(reader ? ['r.jina.ai'] : [])]);
  return async (input, options) => {
    let url = new URL(input);
    for (let hop = 0; hop <= 2; hop++) {
      if (url.protocol !== 'https:' || url.port || url.username || url.password || !allowed.has(url.hostname)) {
        throw new Error('Invalid upstream URL');
      }
      const response = await fetchImpl(url.href, { ...options, redirect: 'manual' });
      if (![301, 302, 303, 307, 308].includes(response.status)) return response;
      const destination = response.headers.get('location');
      await response.body?.cancel();
      if (!destination) break;
      const next = new URL(destination, url);
      if (next.origin !== url.origin) throw new Error('Cross-origin upstream redirect');
      url = next;
    }
    throw new Error('Invalid upstream redirect');
  };
}

async function findSubtitles(toolkit, query, options) {
  const matches = (await toolkit.searchSubdl(query.title, { ...options, limit: 8 })).result.results;
  const normalized = (value) => value.toLowerCase().replace(/[^\p{L}\p{N}]/gu, '');
  const score = (match) => 2 * Number(query.year != null && match.year === query.year) +
    Number(normalized(match.title) === normalized(query.title));
  const episodic = query.season != null || query.episode != null;
  const titles = matches.filter((match) => !episodic || match.type !== 'movie')
    .sort((left, right) => score(right) - score(left)).slice(0, 3);
  const rows = new Map();
  const listOptions = { ...options, language: query.language ?? undefined, sort: 'downloads' };
  let failed = 0;
  for (const match of titles) {
    try {
      let listing = (await toolkit.getSubdlTitle(match.url, listOptions)).result;
      if (query.season != null && listing.season?.number !== query.season) {
        const seasonUrl = listing.seasons.find((item) => item.number === query.season)?.url;
        if (!seasonUrl) continue;
        listing = (await toolkit.getSubdlTitle(seasonUrl, listOptions)).result;
      }
      for (const row of listing.subtitles) {
        const languageCode = row.language?.code;
        if (typeof row.n_id !== 'string' || !SUBTITLE_ID.test(row.n_id) || !languageCode || !LANGUAGE.test(languageCode) ||
            (query.language && languageCode.toLowerCase() !== query.language)) continue;
        if (query.episode != null && (row.full_season || row.episode !== query.episode)) continue;
        if (rows.has(row.n_id)) continue;
        rows.set(row.n_id, {
          id: row.n_id, title: (row.release_name || listing.title || match.title).slice(0, 240),
          languageCode, season: row.season ?? listing.season?.number ?? null, episode: row.episode ?? null,
        });
        if (rows.size >= MAX_RESULTS) return [...rows.values()];
      }
    } catch (error) {
      options.signal.throwIfAborted();
      failed++;
      if (failed === titles.length) throw error;
    }
  }
  return [...rows.values()];
}

async function subtitleBytes(toolkit, id, options) {
  const directory = await mkdtemp(join(tmpdir(), 'moviro-subtitle-'));
  try {
    const output = join(directory, 'subtitle.srt');
    await toolkit.downloadSubdlSubtitle(id, output, {
      ...options, maxDownloadBytes: 2 * MAX_SUBTITLE_BYTES, maxUncompressedBytes: 4 * MAX_SUBTITLE_BYTES, maxEntries: 128,
    });
    const data = await readFile(output);
    let text;
    try { text = new TextDecoder('utf-8', { fatal: true }).decode(data); }
    catch { text = new TextDecoder('windows-1252').decode(data); }
    const normalized = Buffer.from(text);
    if (normalized.length > MAX_SUBTITLE_BYTES || text.includes('\0') || !SUBRIP_START.test(text.slice(0, 4096))) {
      throw new Error('Invalid SubRip subtitle');
    }
    return normalized;
  } finally {
    await rm(directory, { recursive: true, force: true });
  }
}

function respond(response, status, type, body) {
  if (response.destroyed) return;
  response.writeHead(status, { 'content-type': type, 'cache-control': 'no-store', 'x-content-type-options': 'nosniff' });
  response.end(body);
}

function json(response, status, body) {
  respond(response, status, 'application/json; charset=utf-8', JSON.stringify(body));
}

export function createSubtitleService({ toolkit = subdl, fetchImpl = globalThis.fetch, reader = false, token = '' } = {}) {
  const upstream = restrictedFetch(fetchImpl, reader);
  const expected = token ? Buffer.from(`Bearer ${token}`) : null;
  let active = 0;
  return createServer({ headersTimeout: 5000, requestTimeout: 5000, maxHeaderSize: 8192 }, async (request, response) => {
    if (expected) {
      const actual = Buffer.from(request.headers.authorization ?? '');
      if (actual.length !== expected.length || !timingSafeEqual(actual, expected)) return json(response, 401, { error: 'unauthorized' });
    }
    if (request.method !== 'GET') return json(response, 405, { error: 'method_not_allowed' });
    const url = URL.parse(request.url, 'http://localhost');
    if (!url || url.origin !== 'http://localhost') return json(response, 400, { error: 'invalid_query' });
    const file = /^\/v1\/subtitles\/([A-Za-z0-9]{8,14})\.srt$/.exec(url.pathname);
    if (url.pathname !== '/v1/subtitles/search' && !file) return json(response, 404, { error: 'not_found' });
    if (active >= 4) return json(response, 503, { error: 'busy' });
    active++;
    const client = new AbortController();
    response.once('close', () => { if (!response.writableFinished) client.abort(); });
    const signal = AbortSignal.any([client.signal, AbortSignal.timeout(19_000)]);
    const options = { signal, fetchImpl: upstream, reader, browser: 'never', timeoutMs: 6000, downloadTimeoutMs: 10_000 };
    try {
      if (file) {
        const data = await subtitleBytes(toolkit, file[1], options);
        signal.throwIfAborted();
        respond(response, 200, 'application/x-subrip; charset=utf-8', data);
      } else {
        const results = await findSubtitles(toolkit, queryFrom(url.searchParams), options);
        signal.throwIfAborted();
        json(response, 200, { results });
      }
    } catch (error) {
      if (client.signal.aborted) return;
      if (error instanceof BadRequest) json(response, 400, { error: 'invalid_query' });
      else if (signal.aborted) json(response, 504, { error: 'upstream_timeout' });
      else json(response, 502, { error: 'subtitle_unavailable' });
    } finally {
      active--;
    }
  });
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const port = Number(process.env.SUBTITLE_SERVICE_PORT ?? 8090);
  if (!Number.isInteger(port) || port < 1 || port > 65535) throw new Error('Invalid subtitle service port');
  createSubtitleService({ token: process.env.SUBTITLE_SERVICE_TOKEN, reader: process.env.SUBDL_READER === '1' })
    .listen(port, '127.0.0.1');
}
