/**
 * SubDL subtitle toolkit — standalone ESM, satu file, tanpa dependency.
 *
 * Fitur:
 *   - cari judul film / TV dari halaman pencarian SubDL
 *   - ambil metadata judul + seluruh daftar subtitle, dikelompokkan per bahasa
 *   - filter bahasa (nama, slug, atau kode), urutkan sesuai bahasa/download/tanggal
 *   - unduh subtitle anonim (zip dari halaman daftar, atau .srt langsung)
 *   - ekstrak .srt dari zip tanpa dependency zip eksternal
 *
 * Transport:
 *   1. HTTP langsung (Node fetch)
 *   2. Chromium lewat Playwright bila terpasang (opsional, untuk Cloudflare)
 *   3. Jina Reader (r.jina.ai) sebagai fallback HTML publik tanpa Chromium
 *
 * Cloudflare di subdl.com memblokir request HTTP biasa dari banyak IP. Toolkit
 * tidak mencoba memecahkan CAPTCHA: bila Chromium tersedia ia memuat halaman
 * seperti browser biasa, dan bila tidak, ia memakai pembaca publik Jina. Unduhan
 * subtitle sendiri berasal dari dl.subdl.com dan bekerja tanpa login/cookie.
 */
import { access, mkdir, open, rm } from 'node:fs/promises';
import path from 'node:path';
import zlib from 'node:zlib';

const SITE_URL = 'https://subdl.com';
const DOWNLOAD_ORIGIN = 'https://dl.subdl.com';
const DEFAULT_READER_ORIGIN = 'https://r.jina.ai/';
const DEFAULT_USER_AGENT =
  'Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) ' +
  'Chrome/131.0.0.0 Safari/537.36';
const DEFAULT_TIMEOUT_MS = 45_000;
const DEFAULT_MAX_DOWNLOAD_BYTES = 64 * 1024 * 1024;
const DEFAULT_MAX_UNCOMPRESSED_BYTES = 128 * 1024 * 1024;
const DEFAULT_MAX_PAGE_BYTES = 4 * 1024 * 1024;
const DEFAULT_SEARCH_LIMIT = 0;
const MAX_SEARCH_QUERY = 160;
const CHALLENGE_PATTERN = /<title>\s*(?:Just a moment|Attention Required|Access denied)|cf-chl-|_cf_chl_opt|id="challenge-error-text"/i;

const LANGUAGE_CODE_OVERRIDES = {
  bengali: 'bn',
  big5code: 'zh-hant',
  big_5_code: 'zh-hant',
  brazilianportuguese: 'pt-br',
  brazilian_portuguese: 'pt-br',
  brazillianportuguese: 'pt-br',
  brazillian_portuguese: 'pt-br',
  burmese: 'my',
  cambodiankhmer: 'km',
  cambodian_khmer: 'km',
  chinesebgcode: 'zh-hans',
  chinese_bg_code: 'zh-hans',
  chinese_bg_code_simplified: 'zh-hans',
  englishgerman: 'en+de',
  english_german: 'en+de',
  farsipersian: 'fa',
  farsi_persian: 'fa',
  malayalam: 'ml',
  norwegian: 'nb',
  ukranian: 'uk',
  ukrainian: 'uk',
};

export class SubdlError extends Error {
  /**
   * @param {string} message
   * @param {{ code?: string, status?: number|null, cause?: unknown, details?: unknown }} [options]
   */
  constructor(message, options = {}) {
    super(message, options.cause ? { cause: options.cause } : undefined);
    this.name = 'SubdlError';
    this.code = options.code ?? 'SUBDL_ERROR';
    this.status = options.status ?? null;
    this.details = options.details ?? null;
  }

  toJSON() {
    return { name: this.name, code: this.code, status: this.status, message: this.message };
  }
}

function badInput(message, details = null) {
  return new SubdlError(message, { code: 'SUBDL_BAD_INPUT', status: 400, details });
}

function parseError(message, details = null) {
  return new SubdlError(message, { code: 'SUBDL_PARSE_ERROR', status: 502, details });
}

function positiveInteger(value, fallback, name, maximum = Number.MAX_SAFE_INTEGER) {
  if (value == null || value === '') return fallback;
  const number = Number(value);
  if (!Number.isInteger(number) || number < 0) throw new TypeError(`${name} harus bilangan bulat non-negatif`);
  return Math.min(number, maximum);
}

function timeoutSignal(parentSignal, timeoutMs, label) {
  const controller = new AbortController();
  let timedOut = false;
  const timer = setTimeout(() => {
    timedOut = true;
    controller.abort(new SubdlError(`Timeout ${timeoutMs}ms saat ${label}`, { code: 'SUBDL_TIMEOUT' }));
  }, timeoutMs);

  const abortFromParent = () => {
    controller.abort(
      parentSignal?.reason instanceof Error
        ? parentSignal.reason
        : new SubdlError('Dibatalkan', { code: 'SUBDL_ABORTED' }),
    );
  };

  if (parentSignal?.aborted) abortFromParent();
  else parentSignal?.addEventListener?.('abort', abortFromParent, { once: true });

  return {
    signal: controller.signal,
    timedOut: () => timedOut,
    cleanup() {
      clearTimeout(timer);
      parentSignal?.removeEventListener?.('abort', abortFromParent);
    },
  };
}

function normalizeQuery(value) {
  if (typeof value !== 'string' || value.trim().length === 0) {
    throw badInput('Kata kunci pencarian SubDL wajib diisi');
  }
  const query = value.trim().replace(/\s+/g, ' ');
  if (query.length > MAX_SEARCH_QUERY) {
    throw badInput(`Kata kunci terlalu panjang (maksimal ${MAX_SEARCH_QUERY} karakter)`);
  }
  return query;
}

function decodeEntities(value) {
  return String(value ?? '')
    .replace(/&#x([0-9a-f]+);/gi, (_, hex) => {
      const code = Number.parseInt(hex, 16);
      return Number.isFinite(code) ? String.fromCodePoint(code) : '';
    })
    .replace(/&#(\d+);/g, (_, dec) => {
      const code = Number(dec);
      return Number.isFinite(code) ? String.fromCodePoint(code) : '';
    })
    .replace(/&nbsp;/gi, ' ')
    .replace(/&quot;/gi, '"')
    .replace(/&#0?39;|&apos;/gi, "'")
    .replace(/&lt;/gi, '<')
    .replace(/&gt;/gi, '>')
    .replace(/&amp;/gi, '&');
}

function stripTags(value) {
  return decodeEntities(
    String(value ?? '')
      .replace(/<script\b[\s\S]*?<\/script>/gi, ' ')
      .replace(/<style\b[\s\S]*?<\/style>/gi, ' ')
      .replace(/<[^>]+>/g, ' '),
  )
    .replace(/\s+/g, ' ')
    .trim();
}

function attrValue(tag, name) {
  const match = String(tag ?? '').match(new RegExp(`\\b${name}="([^"]*)"`, 'i'));
  return match ? decodeEntities(match[1]).trim() : null;
}

function asNumber(value) {
  if (value == null || value === '') return null;
  const number = Number(String(value).replace(/,/g, ''));
  return Number.isFinite(number) ? number : null;
}

function normalizeCode(value) {
  const text = String(value ?? '').trim().toLowerCase();
  if (!/^[a-z]{2,3}(?:[-+][a-z0-9]{2,4})?$/.test(text)) return null;
  return text;
}

function languageCode(slug, badge) {
  const override = LANGUAGE_CODE_OVERRIDES[String(slug ?? '').toLowerCase()];
  if (override) return override;
  return normalizeCode(badge);
}

function createCollator() {
  try {
    return new Intl.Collator('en', { sensitivity: 'base', numeric: true });
  } catch {
    return { compare: (a, b) => String(a).localeCompare(String(b)) };
  }
}

const collator = createCollator();

function isoDate(value) {
  const ms = asNumber(value);
  if (!ms) return null;
  const date = new Date(ms);
  return Number.isNaN(date.getTime()) ? null : date.toISOString();
}

function extractYear(value) {
  const match = String(value ?? '').match(/\((\d{4})\)\s*$/);
  return match ? Number(match[1]) : null;
}

function absoluteUrl(href, base = SITE_URL) {
  if (!href) return null;
  try {
    const url = new URL(decodeEntities(href), base);
    return url.href;
  } catch {
    return null;
  }
}

/**
 * Parse URL judul / musim / bahasa SubDL.
 * @param {string} input
 */
export function parseSubdlUrl(input) {
  const raw = typeof input === 'string' ? input.trim() : '';
  if (!raw) throw badInput('URL SubDL wajib diisi');

  let candidate = raw;
  if (/^sd\d+(?:\/|$)/i.test(candidate)) candidate = `${SITE_URL}/subtitle/${candidate}`;

  let url;
  try {
    url = new URL(candidate, SITE_URL);
  } catch {
    throw badInput('URL SubDL tidak valid', { input: raw });
  }

  if (!['http:', 'https:'].includes(url.protocol)) {
    throw badInput('URL SubDL harus memakai HTTP atau HTTPS');
  }
  if (url.hostname.toLowerCase() !== 'subdl.com' && !url.hostname.toLowerCase().endsWith('.subdl.com')) {
    throw badInput('URL harus mengarah ke subdl.com', { hostname: url.hostname });
  }

  const info = url.pathname.match(/^\/s\/info\/([A-Za-z0-9]+)(?:\/([^/]+))?\/?$/i);
  if (info) {
    return {
      kind: 'info',
      n_id: info[1],
      slug: info[2] ? decodeURIComponent(info[2]) : null,
      url: `${SITE_URL}/s/info/${info[1]}${info[2] ? `/${info[2]}` : ''}`,
    };
  }

  const title = url.pathname.match(/^\/subtitle\/(sd\d+)\/([^/]+)(?:\/(.*))?\/?$/i);
  if (!title) {
    throw badInput('URL bukan halaman judul SubDL yang didukung', { pathname: url.pathname });
  }

  const sections = (title[3] || '')
    .split('/')
    .map((part) => decodeURIComponent(part).trim())
    .filter(Boolean);
  const seasonSection = sections.find((part) => /-season$/i.test(part)) ?? null;
  const languageSection = sections.find((part) => !/-season$/i.test(part)) ?? null;

  return {
    kind: 'title',
    sd_id: title[1].toLowerCase(),
    id: Number(title[1].replace(/^sd/i, '')),
    slug: decodeURIComponent(title[2]),
    sections,
    season_section: seasonSection,
    language_section: languageSection,
    url: `${SITE_URL}/subtitle/${title[1].toLowerCase()}/${title[2]}${sections.length ? `/${sections.join('/')}` : ''}`,
  };
}

function tryParseSubdlUrl(input) {
  try {
    return parseSubdlUrl(input);
  } catch {
    return null;
  }
}

function extractJsonLd(html) {
  const nodes = [];
  const pattern = /<script\b[^>]*\btype="application\/ld\+json"[^>]*>([\s\S]*?)<\/script>/gi;
  let match;
  while ((match = pattern.exec(html))) {
    let parsed;
    try {
      parsed = JSON.parse(decodeEntities(match[1]).trim());
    } catch {
      continue;
    }
    const queue = Array.isArray(parsed) ? [...parsed] : [parsed];
    while (queue.length > 0) {
      const node = queue.shift();
      if (!node || typeof node !== 'object') continue;
      if (Array.isArray(node['@graph'])) queue.push(...node['@graph']);
      nodes.push(node);
    }
  }
  return nodes;
}

function nodeTypes(node) {
  const value = node?.['@type'];
  return Array.isArray(value) ? value : value ? [value] : [];
}

function readPageMetadata(html, sourceUrl = null) {
  const nodes = extractJsonLd(html);
  const titleNode = nodes.find((node) =>
    nodeTypes(node).some((type) => ['Movie', 'TVSeries', 'TVEpisode', 'CreativeWork'].includes(type)),
  );

  const h1 = stripTags(html.match(/<h1\b[^>]*>([\s\S]*?)<\/h1>/i)?.[1]);
  const titleText = stripTags(titleNode?.name);
  const published = String(titleNode?.datePublished ?? '');
  const year = published.match(/^(\d{4})/)?.[1] ? Number(published.slice(0, 4)) : extractYear(h1);
  const genre = titleNode?.genre;
  const genres = (Array.isArray(genre) ? genre : genre ? [genre] : [])
    .map((item) => stripTags(item))
    .filter(Boolean);

  const type = nodeTypes(titleNode).includes('TVSeries') ? 'tv' : nodeTypes(titleNode).includes('Movie') ? 'movie' : null;

  return {
    h1,
    title: titleText || h1.replace(/\s*\(\d{4}\)\s*$/, '').replace(/^Download\s+/i, '').replace(/\s+Subtitles?$/i, '').trim() || null,
    year,
    type,
    poster_url:
      absoluteUrl(titleNode?.image) ??
      absoluteUrl(html.match(/<meta\b[^>]*\bproperty="og:image"[^>]*\bcontent="([^"]+)"/i)?.[1]) ??
      absoluteUrl(html.match(/<img\b[^>]*\balt="[^"]*"[^>]*\bsrc="([^"]+)"/i)?.[1]),
    description: stripTags(titleNode?.description) || null,
    genres,
    released: published || null,
    content_rating: titleNode?.contentRating ? stripTags(titleNode.contentRating) : null,
  };
}

function parseSeasonLinks(html, sdId, slug) {
  const seasons = [];
  const seen = new Set();
  const pattern =
    /<a\b[^>]*href="(?:https?:\/\/subdl\.com)?\/subtitle\/(sd\d+)\/([^"/]+)\/([^"/]+-season)"[^>]*>([\s\S]*?)<\/a>/gi;
  let match;
  while ((match = pattern.exec(html))) {
    if (match[1].toLowerCase() !== sdId || match[2] !== slug) continue;
    const section = match[3];
    if (seen.has(section)) continue;
    seen.add(section);
    const label = stripTags(match[4]);
    const number = /Season\s+(\d+)/i.exec(label)?.[1];
    seasons.push({
      number: number ? Number(number) : /special/i.test(section) ? 0 : null,
      label: label || section,
      section,
      url: `${SITE_URL}/subtitle/${sdId}/${slug}/${section}`,
    });
  }
  seasons.sort((a, b) => (a.number ?? 999) - (b.number ?? 999));
  return seasons;
}

function parseLanguageHeader(header) {
  const anchor = header.match(/<a\b[^>]*href="([^"]+)"[^>]*>/i);
  const badgeMatch =
    header.match(/<span\b[^>]*class="[^"]*\bbg-primary\b[^"]*"[^>]*>([\s\S]*?)<\/span>/i) ??
    header.match(/<span\b[^>]*>([\s\S]*?)<\/span>/i);
  return {
    url: absoluteUrl(anchor?.[1]),
    badge: stripTags(badgeMatch?.[1]),
  };
}

function parseRows(chunk, language, context) {
  const rows = [];
  let currentQuality = null;
  const pattern =
    /<div\b[^>]*\bdata-quality="([^"]*)"[^>]*>|<li\b([^>]*\bdata-n-id="[^"]+"[^>]*)>([\s\S]*?)<\/li>/gi;
  let match;
  while ((match = pattern.exec(chunk))) {
    if (match[1] != null) {
      currentQuality = match[1].trim() || null;
      continue;
    }

    const tag = match[2];
    const body = match[3];
    const nId = attrValue(tag, 'data-n-id');
    if (!nId) continue;

    const titleHtml = body.match(/<h4\b[^>]*>([\s\S]*?)<\/h4>/i)?.[1];
    const releaseName = stripTags(titleHtml) || null;
    const authorTag = body.match(/<a\b([^>]*\bdata-subtitle-author\b[^>]*)>([\s\S]*?)<\/a>/i);
    const downloadAnchor =
      body.match(/<a\b([^>]*\bdata-subtitle-download\b[^>]*)>/i) ?? body.match(/<a\b([^>]*\bhref="https:\/\/dl\.subdl\.com\/[^"]+"[^>]*)>/i);
    const downloadUrl = absoluteUrl(attrValue(downloadAnchor?.[1], 'href'), SITE_URL);
    const episodeFrom = asNumber(attrValue(tag, 'data-episode-from'));
    const episodeTo = asNumber(attrValue(tag, 'data-episode-to'));
    const zipMatch = downloadUrl ? new URL(downloadUrl).pathname.match(/\/(\d+)-(\d+)\.zip$/i) : null;
    const authorName = stripTags(authorTag?.[2]).replace(/^\(|\)$/g, '').trim();
    const fullSeason = attrValue(tag, 'data-full-season') === '1' || (episodeFrom != null && episodeTo != null && episodeTo > episodeFrom);

    rows.push({
      n_id: nId,
      subtitle_id: asNumber(attrValue(tag, 'data-id')),
      file_id: zipMatch ? Number(zipMatch[2]) : null,
      release_name: releaseName,
      language,
      quality: currentQuality,
      downloads: asNumber(attrValue(tag, 'data-downloads')) ?? 0,
      hearing_impaired: attrValue(tag, 'data-hi') === '1',
      forced: attrValue(tag, 'data-forced') === '1',
      ai_translated: attrValue(tag, 'data-ai') === '1' || /\bAI translated\b/i.test(stripTags(body)),
      full_season: Boolean(fullSeason),
      episode: episodeFrom && episodeFrom > 0 ? episodeFrom : null,
      episode_from: episodeFrom && episodeFrom > 0 ? episodeFrom : null,
      episode_to: episodeTo && episodeTo > 0 ? episodeTo : null,
      season: context.seasonNumber ?? null,
      uploaded_at: isoDate(attrValue(tag, 'data-date')),
      author: authorName
        ? {
            name: authorName,
            url: absoluteUrl(authorTag?.[1].match(/\bhref="([^"]+)"/i)?.[1]),
          }
        : null,
      download_url: downloadUrl,
      archive_name: downloadUrl ? path.posix.basename(new URL(downloadUrl).pathname) : null,
      info_url: `${SITE_URL}/s/info/${nId}/${context.slug || 'subtitle'}`,
      translate_url: `${SITE_URL}/?translateSubtitle=${nId}`,
    });
  }
  return rows;
}

/**
 * Parse halaman pencarian SubDL.
 * @param {string} html
 * @param {{ url?: string }} [options]
 */
export function parseSearchPage(html, options = {}) {
  if (typeof html !== 'string' || html.trim().length === 0) {
    throw parseError('HTML halaman pencarian SubDL kosong');
  }

  const totalMatch = html.match(/Matches\s*\(\s*([\d,]+)\s+results?\s*\)/i);
  const total = totalMatch ? asNumber(totalMatch[1]) : null;
  const results = [];
  const seen = new Set();
  const pattern =
    /<a\b[^>]*href="(?:https?:\/\/subdl\.com)?\/subtitle\/(sd\d+)\/([^"/?#]+)"[^>]*>([\s\S]*?)<\/a>/gi;
  let match;
  while ((match = pattern.exec(html))) {
    const inner = match[3];
    const heading = inner.match(/<h3\b[^>]*>([\s\S]*?)<\/h3>/i)?.[1];
    if (!heading) continue;
    if (seen.has(match[1].toLowerCase())) continue;
    seen.add(match[1].toLowerCase());

    const label = stripTags(heading);
    const subtitleCount = asNumber(inner.match(/([\d,]+)\s+subtitles?/i)?.[1]);
    const type =
      inner.match(/\bbg-(movie|tv)Color\b/i)?.[1]?.toLowerCase() ??
      stripTags(inner).match(/\b(movie|tv)\b/i)?.[1]?.toLowerCase() ??
      null;
    const poster = inner.match(/<img\b[^>]*\bsrc="([^"]+)"/i)?.[1];

    results.push({
      sd_id: match[1].toLowerCase(),
      id: Number(match[1].replace(/^sd/i, '')),
      slug: decodeURIComponent(match[2]),
      title: label.replace(/\s*\(\d{4}\)\s*$/, '').trim() || label,
      year: extractYear(label),
      type,
      subtitle_count: subtitleCount,
      url: `${SITE_URL}/subtitle/${match[1].toLowerCase()}/${match[2]}`,
      poster_url: absoluteUrl(poster),
    });
  }

  return {
    query: options.query ?? null,
    url: options.url ?? null,
    total: total ?? results.length,
    returned: results.length,
    results,
  };
}

/**
 * Parse halaman judul / musim / bahasa SubDL menjadi metadata + daftar subtitle.
 * @param {string} html
 * @param {{ url?: string }} [options]
 */
export function parseTitlePage(html, options = {}) {
  if (typeof html !== 'string' || html.trim().length === 0) {
    throw parseError('HTML halaman judul SubDL kosong');
  }

  const parsedUrl = options.url ? tryParseSubdlUrl(options.url) : null;
  const metadata = readPageMetadata(html, options.url);
  const seasons = parsedUrl?.kind === 'title' ? parseSeasonLinks(html, parsedUrl.sd_id, parsedUrl.slug) : [];
  const h1 = metadata.h1 || '';
  const seasonHeading = /^Season\s+(\d+)\s+subtitles/i.exec(h1) ?? /^Specials\s+subtitles/i.exec(h1);
  const seasonNumber = seasonHeading
    ? seasonHeading[1]
      ? Number(seasonHeading[1])
      : 0
    : parsedUrl?.season_section
      ? /special/i.test(parsedUrl.season_section)
        ? 0
        : null
      : null;

  const sectionPattern = /<div\b[^>]*\bdata-language-name="[^"]+"[^>]*>/gi;
  const markers = [...html.matchAll(sectionPattern)].map((match) => ({
    index: match.index ?? 0,
    tag: match[0],
  }));

  const languages = [];
  const subtitleMap = new Map();
  const languageBySlug = new Map();

  for (let index = 0; index < markers.length; index += 1) {
    const marker = markers[index];
    const end = markers[index + 1]?.index ?? html.length;
    const chunk = html.slice(marker.index, end);
    const name = attrValue(marker.tag, 'data-language-name');
    const slug = attrValue(marker.tag, 'data-language');
    if (!name || !slug) continue;

    const headerEnd = chunk.indexOf('<div class="mt-2');
    const header = headerEnd > 0 ? chunk.slice(0, headerEnd) : chunk.slice(0, 2000);
    const headerInfo = parseLanguageHeader(header);
    const language = {
      code: languageCode(slug, headerInfo.badge),
      name,
      slug,
      url: headerInfo.url ?? absoluteUrl(`/subtitle/${parsedUrl?.sd_id ?? ''}/${parsedUrl?.slug ?? ''}/${slug}`),
      count: 0,
    };

    const languageKey = slug.toLowerCase();
    if (!languageBySlug.has(languageKey)) {
      languageBySlug.set(languageKey, language);
      languages.push(language);
    }

    const rows = parseRows(chunk, languageBySlug.get(languageKey), {
      slug: parsedUrl?.slug ?? null,
      seasonNumber,
    });
    for (const row of rows) {
      if (subtitleMap.has(row.n_id)) continue;
      subtitleMap.set(row.n_id, row);
      languageBySlug.get(languageKey).count += 1;
    }
  }

  const subtitles = [...subtitleMap.values()];
  languages.sort((a, b) => collator.compare(a.name, b.name));

  return {
    sd_id: parsedUrl?.sd_id ?? null,
    id: parsedUrl?.id ?? null,
    slug: parsedUrl?.slug ?? null,
    url: parsedUrl?.url ?? options.url ?? null,
    type: metadata.type ?? (seasons.length > 0 ? 'tv' : null),
    title: metadata.title,
    year: metadata.year,
    poster_url: metadata.poster_url,
    description: metadata.description,
    genres: metadata.genres,
    released: metadata.released,
    content_rating: metadata.content_rating,
    season:
      parsedUrl?.season_section || seasonNumber != null
        ? {
            number: seasonNumber,
            section: parsedUrl?.season_section ?? null,
            url: parsedUrl?.season_section && parsedUrl ? `${SITE_URL}/subtitle/${parsedUrl.sd_id}/${parsedUrl.slug}/${parsedUrl.season_section}` : null,
          }
        : null,
    seasons,
    languages,
    total_subtitles: subtitles.length,
    total_languages: languages.filter((language) => language.count > 0).length,
    subtitles,
  };
}

/**
 * Parse halaman detail satu subtitle (dipakai untuk mendapat tautan .srt langsung).
 * @param {string} html
 */
export function parseSubtitleInfoPage(html) {
  if (typeof html !== 'string' || html.trim().length === 0) {
    throw parseError('HTML halaman subtitle SubDL kosong');
  }

  const links = [];
  const pattern = /<a\b[^>]*href="(https:\/\/dl\.subdl\.com\/subtitle\/[^"]+)"[^>]*>([\s\S]*?)<\/a>/gi;
  let match;
  while ((match = pattern.exec(html))) {
    const url = decodeEntities(match[1]);
    if (links.some((item) => item.url === url)) continue;
    const pathname = new URL(url).pathname;
    const isArchive = /\.zip$/i.test(pathname) || /^\/subtitle\/\d+-\d+$/i.test(pathname);
    links.push({
      url,
      label: stripTags(match[2]) || null,
      type: isArchive ? 'zip' : 'file',
      file_name: pathname.split('/').pop() || null,
    });
  }

  const nodes = extractJsonLd(html);
  const work = nodes.find((node) => nodeTypes(node).some((type) => ['CreativeWork', 'MediaObject'].includes(type)));
  const about = work?.about;
  const zip = links.find((item) => item.type === 'zip') ?? null;
  const file = links.find((item) => item.type === 'file') ?? null;

  return {
    title: stripTags(work?.name) || stripTags(html.match(/<h1\b[^>]*>([\s\S]*?)<\/h1>/i)?.[1]) || null,
    language: work?.inLanguage ? stripTags(work.inLanguage) : null,
    author: work?.author?.name ? stripTags(work.author.name) : null,
    uploaded_at: work?.dateCreated ?? null,
    downloads: asNumber(work?.interactionStatistic?.userInteractionCount),
    movie: about
      ? {
          title: stripTags(about.name) || null,
          year: about.datePublished ? Number(String(about.datePublished).slice(0, 4)) : null,
          url: absoluteUrl(about.url),
        }
      : null,
    download_url: zip?.url ?? null,
    file_url: file?.url ?? null,
    file_name: file?.file_name && !/^\d+$/.test(file.file_name) ? file.file_name : null,
    links,
  };
}

async function findChromiumExecutable(chromium) {
  const candidates = [
    process.env.CHROMIUM_PATH,
    process.env.CHROME_PATH,
    process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH,
  ].filter(Boolean);

  try {
    const bundled = typeof chromium?.executablePath === 'function' ? chromium.executablePath() : null;
    if (bundled) candidates.push(bundled);
  } catch {
    // playwright-core tidak menyimpan browser; pakai kandidat sistem di bawah.
  }

  candidates.push(
    '/usr/bin/chromium',
    '/usr/bin/chromium-browser',
    '/usr/bin/google-chrome',
    '/usr/bin/google-chrome-stable',
    '/snap/bin/chromium',
    '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
    '/Applications/Chromium.app/Contents/MacOS/Chromium',
    'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe',
    'C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe',
    'C:\\Program Files\\Chromium\\Application\\chrome.exe',
  );

  for (const candidate of candidates) {
    try {
      await access(candidate);
      return candidate;
    } catch {
      // coba kandidat berikutnya
    }
  }
  return null;
}

let chromiumModule;
async function loadChromium() {
  if (chromiumModule !== undefined) return chromiumModule;
  for (const specifier of ['playwright', 'playwright-core']) {
    try {
      const module = await import(specifier);
      if (module?.chromium) {
        chromiumModule = module.chromium;
        return chromiumModule;
      }
    } catch {
      // modul tidak terpasang, coba berikutnya
    }
  }
  chromiumModule = null;
  return null;
}

async function fetchWithChromium(url, options = {}) {
  const chromium = await loadChromium();
  if (!chromium) {
    throw new SubdlError('Chromium/Playwright tidak tersedia', { code: 'SUBDL_BROWSER_MISSING' });
  }

  const executablePath = await findChromiumExecutable(chromium);
  const browser = await chromium.launch({
    headless: true,
    args: ['--no-sandbox', '--disable-dev-shm-usage', '--disable-blink-features=AutomationControlled'],
    ...(executablePath ? { executablePath } : {}),
  });

  try {
    const context = await browser.newContext({
      userAgent: options.userAgent ?? DEFAULT_USER_AGENT,
      viewport: { width: 1366, height: 900 },
      locale: 'en-US',
    });
    const page = await context.newPage();
    const response = await page.goto(url.href, {
      waitUntil: 'domcontentloaded',
      timeout: options.browserTimeoutMs ?? options.timeoutMs ?? DEFAULT_TIMEOUT_MS,
    });
    await page
      .waitForFunction(() => !/Just a moment|Attention Required|Access denied/i.test(document.title), null, {
        timeout: Math.min(options.timeoutMs ?? DEFAULT_TIMEOUT_MS, 30_000),
      })
      .catch(() => {});
    await page.waitForTimeout(800);
    const html = await page.content();
    if (CHALLENGE_PATTERN.test(html) && /Just a moment|Attention Required/i.test(html)) {
      throw new SubdlError('Cloudflare masih menantang halaman di Chromium', { code: 'SUBDL_CHALLENGE' });
    }
    return {
      html,
      status: response?.status() ?? 200,
      url: page.url(),
      provider: 'chromium',
    };
  } finally {
    await browser.close().catch(() => {});
  }
}

function isChallenge(response, body) {
  return response.status === 403 || response.status === 429 || response.status === 503 || CHALLENGE_PATTERN.test(body);
}

async function fetchDirect(url, options = {}) {
  const fetchImpl = options.fetchImpl ?? globalThis.fetch;
  if (typeof fetchImpl !== 'function') throw new TypeError('fetch tidak tersedia di runtime ini');
  const timeoutMs = positiveInteger(options.timeoutMs, DEFAULT_TIMEOUT_MS, 'timeoutMs') || DEFAULT_TIMEOUT_MS;
  const lease = timeoutSignal(options.signal, timeoutMs, `mengambil ${url.pathname}`);

  try {
    const response = await fetchImpl(url.href, {
      method: 'GET',
      headers: {
        accept: 'text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8',
        'accept-language': 'en-US,en;q=0.9',
        'user-agent': options.userAgent ?? DEFAULT_USER_AGENT,
        referer: `${SITE_URL}/`,
        ...(options.headers ?? {}),
      },
      redirect: 'follow',
      signal: lease.signal,
    });
    const body = (await readBounded(response, options.maxPageBytes ?? DEFAULT_MAX_PAGE_BYTES)).toString('utf8');

    if (!response.ok) {
      const error = isChallenge(response, body)
        ? new SubdlError(`SubDL menolak request langsung (HTTP ${response.status})`, {
            code: 'SUBDL_CHALLENGE',
            status: response.status,
          })
        : new SubdlError(`SubDL mengembalikan HTTP ${response.status}`, {
            code: response.status === 404 ? 'SUBDL_NOT_FOUND' : 'SUBDL_HTTP_ERROR',
            status: response.status,
            details: body.slice(0, 300) || null,
          });
      throw error;
    }
    if (CHALLENGE_PATTERN.test(body)) {
      throw new SubdlError('SubDL menampilkan halaman challenge Cloudflare', {
        code: 'SUBDL_CHALLENGE',
        status: response.status,
      });
    }

    return {
      html: body,
      status: response.status,
      url: response.url || url.href,
      provider: 'http',
    };
  } catch (error) {
    if (lease.timedOut()) {
      throw new SubdlError(`Timeout ${timeoutMs}ms saat mengambil ${url.pathname}`, {
        code: 'SUBDL_TIMEOUT',
        cause: error,
      });
    }
    throw error;
  } finally {
    lease.cleanup();
  }
}

function readerHeaders(options = {}) {
  const apiKey = options.jinaApiKey ?? process.env.JINA_API_KEY;
  return {
    accept: 'text/html,text/plain;q=0.9,*/*;q=0.5',
    'user-agent': options.userAgent ?? DEFAULT_USER_AGENT,
    'x-return-format': 'html',
    ...(apiKey ? { authorization: `Bearer ${apiKey}` } : {}),
    ...(options.readerHeaders ?? {}),
  };
}

async function fetchReaderHtml(url, options = {}) {
  const fetchImpl = options.fetchImpl ?? globalThis.fetch;
  const readerOrigin = options.readerOrigin ?? DEFAULT_READER_ORIGIN;
  if (!readerOrigin.endsWith('/')) throw new TypeError('readerOrigin harus diakhiri "/"');
  const readerUrl = `${readerOrigin}${url.href}`;
  const timeoutMs = positiveInteger(options.readerTimeoutMs ?? options.timeoutMs, DEFAULT_TIMEOUT_MS, 'timeoutMs') || DEFAULT_TIMEOUT_MS;
  const lease = timeoutSignal(options.signal, timeoutMs, 'mengambil halaman lewat Jina Reader');

  try {
    const response = await fetchImpl(readerUrl, {
      method: 'GET',
      headers: readerHeaders(options),
      redirect: 'follow',
      signal: lease.signal,
    });
    const text = (await readBounded(response, options.maxPageBytes ?? DEFAULT_MAX_PAGE_BYTES)).toString('utf8');
    if (!response.ok) {
      throw new SubdlError(`Jina Reader mengembalikan HTTP ${response.status}`, {
        code: 'SUBDL_READER_ERROR',
        status: response.status,
        details: text.slice(0, 300) || null,
      });
    }

    const start = text.search(/<!doctype|<html/i);
    const html = start >= 0 ? text.slice(start) : text;
    if (!html.trim() || CHALLENGE_PATTERN.test(html)) {
      throw new SubdlError('Jina Reader tidak mengembalikan HTML SubDL yang valid', {
        code: 'SUBDL_CHALLENGE',
        status: response.status,
      });
    }

    return { html, status: response.status, url: url.href, provider: 'r.jina.ai' };
  } catch (error) {
    if (lease.timedOut()) {
      throw new SubdlError(`Timeout ${timeoutMs}ms saat mengambil lewat Jina Reader`, {
        code: 'SUBDL_TIMEOUT',
        cause: error,
      });
    }
    throw error;
  } finally {
    lease.cleanup();
  }
}

async function fetchPage(target, options = {}) {
  const url = target instanceof URL ? target : new URL(String(target), SITE_URL);
  const browserMode = options.browser ?? 'auto';
  const attempts = [];

  if (browserMode !== 'always') {
    try {
      return await fetchDirect(url, options);
    } catch (error) {
      attempts.push(error);
      if (error?.code !== 'SUBDL_CHALLENGE') throw error;
    }
  }

  if (browserMode !== 'never') {
    try {
      return await fetchWithChromium(url, options);
    } catch (error) {
      attempts.push(error);
    }
  }

  if (options.reader !== false) {
    try {
      return await fetchReaderHtml(url, options);
    } catch (error) {
      attempts.push(error);
    }
  }

  const last = attempts[attempts.length - 1];
  throw new SubdlError(
    'Halaman SubDL tidak bisa diambil. Pasang Playwright/Chromium atau aktifkan fallback Jina Reader.',
    {
      code: last?.code ?? 'SUBDL_CHALLENGE',
      status: last?.status ?? 403,
      details: attempts.map((error) => ({ code: error?.code ?? null, message: error?.message ?? String(error) })),
    },
  );
}

function envelope(result, message) {
  return { status: 200, success: true, message, source: 'subdl', result };
}

function normalizeLanguageFilters(options = {}) {
  const raw = options.languages ?? options.language;
  if (raw == null || raw === '') return [];
  const values = Array.isArray(raw) ? raw : String(raw).split(',');
  return values
    .map((value) => String(value).trim().toLowerCase())
    .filter(Boolean)
    .flatMap((value) => (value === 'pt-br' || value === 'pt_br' ? [value, 'pt-br', 'brazillian-portuguese', 'brazilian-portuguese'] : [value]));
}

function languageMatcher(options = {}) {
  const filters = normalizeLanguageFilters(options);
  if (filters.length === 0) return null;
  return (language) => {
    const values = [language?.name, language?.slug, language?.code]
      .filter(Boolean)
      .map((value) => String(value).toLowerCase());
    return values.some((value) => filters.includes(value));
  };
}

function sortSubtitles(rows, sort = 'language') {
  const mode = String(sort || 'language').toLowerCase();
  const byLanguage = (a, b) =>
    collator.compare(a.language?.name ?? '', b.language?.name ?? '') ||
    collator.compare(a.language?.code ?? '', b.language?.code ?? '');
  const byDownloads = (a, b) => (b.downloads ?? 0) - (a.downloads ?? 0);
  const byDate = (a, b) => String(b.uploaded_at ?? '').localeCompare(String(a.uploaded_at ?? ''));
  const byRelease = (a, b) => collator.compare(a.release_name ?? '', b.release_name ?? '');
  const byEpisode = (a, b) => (a.episode_from ?? 0) - (b.episode_from ?? 0) || byDownloads(a, b);

  const comparators = {
    language: (a, b) => byLanguage(a, b) || byDownloads(a, b) || byRelease(a, b),
    downloads: (a, b) => byDownloads(a, b) || byLanguage(a, b) || byRelease(a, b),
    date: (a, b) => byDate(a, b) || byLanguage(a, b),
    recent: (a, b) => byDate(a, b) || byLanguage(a, b),
    episode: (a, b) => (a.season ?? 0) - (b.season ?? 0) || byEpisode(a, b) || byLanguage(a, b),
    release: (a, b) => byRelease(a, b) || byLanguage(a, b),
  };

  return [...rows].sort(comparators[mode] ?? comparators.language);
}

function applyTitleOptions(result, options = {}) {
  const matcher = languageMatcher(options);
  let subtitles = [...result.subtitles];

  if (matcher) subtitles = subtitles.filter((row) => matcher(row.language));

  subtitles = sortSubtitles(subtitles, options.sort ?? 'language');

  const languageCounts = new Map();
  for (const row of subtitles) {
    const key = row.language.slug;
    languageCounts.set(key, (languageCounts.get(key) ?? 0) + 1);
  }
  const languages = result.languages
    .map((language) => ({ ...language, count: languageCounts.get(language.slug) ?? 0 }))
    .filter((language) => language.count > 0)
    .sort((a, b) => collator.compare(a.name, b.name));

  const limit = positiveInteger(options.limit, 0, 'limit');
  const totalBeforeLimit = subtitles.length;
  if (limit > 0) subtitles = subtitles.slice(0, limit);

  return {
    ...result,
    languages,
    total_subtitles: result.total_subtitles,
    total_languages: languages.length,
    returned_subtitles: subtitles.length,
    subtitles,
    filters: {
      languages: normalizeLanguageFilters(options),
      sort: options.sort ?? 'language',
      limit: limit || null,
      total_before_limit: totalBeforeLimit,
    },
  };
}

/**
 * Cari judul film/TV di SubDL.
 * @param {string} query
 * @param {object} [options]
 */
export async function searchSubdl(query, options = {}) {
  const normalizedQuery = normalizeQuery(query);
  const url = new URL(`/search/${encodeURIComponent(normalizedQuery)}`, SITE_URL);
  const page = await fetchPage(url, options);
  const parsed = parseSearchPage(page.html, { url: page.url, query: normalizedQuery });
  const limit = positiveInteger(options.limit, DEFAULT_SEARCH_LIMIT, 'limit');
  const results = limit > 0 ? parsed.results.slice(0, limit) : parsed.results;

  return envelope(
    {
      mode: 'search',
      query: normalizedQuery,
      url: page.url,
      provider: page.provider,
      total: parsed.total,
      returned: results.length,
      results,
    },
    `Pencarian SubDL selesai (${results.length} judul)`,
  );
}

/**
 * Ambil metadata dan seluruh subtitle sebuah judul/musim.
 * @param {string} input URL judul SubDL
 * @param {object} [options]
 */
export async function getSubdlTitle(input, options = {}) {
  const parsedUrl = parseSubdlUrl(input);
  if (parsedUrl.kind !== 'title') {
    throw badInput('Gunakan URL halaman judul /subtitle/sd... untuk mengambil daftar subtitle');
  }

  const page = await fetchPage(new URL(parsedUrl.url), options);
  const parsed = parseTitlePage(page.html, { url: page.url || parsedUrl.url });
  const result = applyTitleOptions(
    {
      ...parsed,
      mode: 'subtitles',
      url: parsedUrl.url,
      provider: page.provider,
      page_url: page.url,
    },
    options,
  );

  return envelope(result, `Subtitle SubDL berhasil diambil (${result.returned_subtitles} baris, ${result.total_languages} bahasa)`);
}

function parseZipEntries(buffer, options = {}) {
  const maxUncompressedBytes = positiveInteger(
    options.maxUncompressedBytes,
    DEFAULT_MAX_UNCOMPRESSED_BYTES,
    'maxUncompressedBytes',
  ) || DEFAULT_MAX_UNCOMPRESSED_BYTES;
  const buf = Buffer.isBuffer(buffer) ? buffer : Buffer.from(buffer);
  if (buf.length < 22) throw parseError('Berkas ZIP terlalu kecil');

  let eocd = -1;
  for (let index = buf.length - 22; index >= Math.max(0, buf.length - 65_557); index -= 1) {
    if (buf.readUInt32LE(index) === 0x06054b50 && index + 22 + buf.readUInt16LE(index + 20) === buf.length) {
      eocd = index;
      break;
    }
  }
  if (eocd < 0) throw parseError('Struktur ZIP tidak ditemukan');

  const entriesCount = buf.readUInt16LE(eocd + 10);
  const centralSize = buf.readUInt32LE(eocd + 12);
  const centralOffset = buf.readUInt32LE(eocd + 16);
  const centralEnd = centralOffset + centralSize;
  const maxEntries = positiveInteger(options.maxEntries, 1024, 'maxEntries', 1024);
  if (entriesCount > maxEntries || centralEnd > eocd || buf.readUInt32LE(eocd + 4) !== 0 ||
      buf.readUInt16LE(eocd + 8) !== entriesCount) throw parseError('Central directory ZIP di luar batas');
  const entries = [];
  let position = centralOffset;
  let totalUncompressed = 0;

  for (let index = 0; index < entriesCount; index += 1) {
    if (position + 46 > centralEnd || buf.readUInt32LE(position) !== 0x02014b50) {
      throw parseError('Central directory ZIP rusak');
    }
    const flags = buf.readUInt16LE(position + 8);
    const method = buf.readUInt16LE(position + 10);
    const compressedSize = buf.readUInt32LE(position + 20);
    const uncompressedSize = buf.readUInt32LE(position + 24);
    const nameLength = buf.readUInt16LE(position + 28);
    const extraLength = buf.readUInt16LE(position + 30);
    const commentLength = buf.readUInt16LE(position + 32);
    const fileMode = buf.readUInt32LE(position + 38) >>> 16;
    const localOffset = buf.readUInt32LE(position + 42);
    const nameStart = position + 46;

    if (nameStart + nameLength + extraLength + commentLength > centralEnd) throw parseError('Entri ZIP melewati batas berkas');
    const rawName = buf.subarray(nameStart, nameStart + nameLength);
    const name = rawName.toString(flags & 0x800 ? 'utf8' : 'latin1').replaceAll('\\', '/');
    if (!name || name.startsWith('/') || /[:\x00-\x1f\x7f]/.test(name) ||
        name.split('/').some((part) => part === '..' || part === '.') ||
        (fileMode & 0xf000) === 0xa000 || (flags & 1) !== 0) throw parseError('Entri ZIP tidak aman');
    totalUncompressed += uncompressedSize;
    if (totalUncompressed > maxUncompressedBytes) {
      throw new SubdlError(`Isi ZIP melebihi batas ${maxUncompressedBytes} byte`, { code: 'SUBDL_TOO_LARGE' });
    }

    if (localOffset + 30 > centralOffset || buf.readUInt32LE(localOffset) !== 0x04034b50) {
      throw parseError(`Local header ZIP tidak valid untuk ${name || 'entri'}`);
    }
    const localNameLength = buf.readUInt16LE(localOffset + 26);
    const localExtraLength = buf.readUInt16LE(localOffset + 28);
    const dataStart = localOffset + 30 + localNameLength + localExtraLength;
    const dataEnd = dataStart + compressedSize;
    if (dataEnd > centralOffset || !rawName.equals(buf.subarray(localOffset + 30, localOffset + 30 + localNameLength))) {
      throw parseError(`Data ZIP melewati batas berkas untuk ${name || 'entri'}`);
    }

    const raw = buf.subarray(dataStart, dataEnd);
    let data;
    if (method === 0 && compressedSize === uncompressedSize) data = raw;
    else if (method === 8) data = zlib.inflateRawSync(raw, { maxOutputLength: Math.max(1, uncompressedSize) });
    else {
      throw new SubdlError(`Metode kompresi ZIP ${method} tidak didukung`, { code: 'SUBDL_UNSUPPORTED_ZIP' });
    }
    if (data.length !== uncompressedSize) throw parseError('Ukuran entri ZIP tidak sesuai');

    entries.push({
      name,
      size: data.length,
      compressed_size: compressedSize,
      method,
      data,
    });
    position += 46 + nameLength + extraLength + commentLength;
  }

  return entries;
}

/**
 * Baca isi ZIP subtitle (stored/deflate) tanpa dependency eksternal.
 * @param {Buffer|Uint8Array} buffer
 * @param {{ maxUncompressedBytes?: number, maxEntries?: number }} [options]
 */
export function readZipEntries(buffer, options = {}) {
  return parseZipEntries(buffer, options);
}

function chooseSubtitleEntry(entries, wanted = null) {
  const candidates = entries.filter(
    (entry) =>
      !/^__MACOSX\//i.test(entry.name) &&
      /\.(?:srt|ass|ssa|vtt|sub)$/i.test(entry.name),
  );
  if (candidates.length === 0) return null;
  if (wanted) {
    const needle = String(wanted).toLowerCase();
    const match = candidates.find((entry) => entry.name.toLowerCase().includes(needle));
    if (match) return match;
  }
  return candidates.find((entry) => /\.srt$/i.test(entry.name)) ?? candidates[0];
}

function fileNameFromDisposition(value) {
  if (!value) return null;
  const utf8 = value.match(/filename\*=UTF-8''([^;]+)/i)?.[1];
  if (utf8) {
    try {
      return decodeURIComponent(utf8.trim());
    } catch {
      return utf8.trim();
    }
  }
  return value.match(/filename="?([^";]+)"?/i)?.[1]?.trim() ?? null;
}

async function readBounded(response, maxBytes) {
  const declared = Number(response.headers?.get?.('content-length'));
  const tooLarge = () => new SubdlError(`Respons melebihi batas ${maxBytes} byte`, { code: 'SUBDL_TOO_LARGE' });
  if (declared > maxBytes) {
    await response.body?.cancel?.();
    throw tooLarge();
  }
  if (!response.body) return Buffer.alloc(0);
  const reader = response.body.getReader();
  const chunks = [];
  let size = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      size += value.byteLength;
      if (size > maxBytes) {
        await reader.cancel();
        throw tooLarge();
      }
      chunks.push(value);
    }
  } finally {
    reader.releaseLock();
  }
  return Buffer.concat(chunks, size);
}

async function fetchBinary(url, options = {}) {
  const fetchImpl = options.fetchImpl ?? globalThis.fetch;
  if (typeof fetchImpl !== 'function') throw new TypeError('fetch tidak tersedia di runtime ini');
  const maxBytes = positiveInteger(
    options.maxDownloadBytes ?? options.maxBytes,
    DEFAULT_MAX_DOWNLOAD_BYTES,
    'maxDownloadBytes',
  ) || DEFAULT_MAX_DOWNLOAD_BYTES;
  const timeoutMs = positiveInteger(options.downloadTimeoutMs ?? options.timeoutMs, 120_000, 'timeoutMs');
  const lease = timeoutSignal(options.signal, timeoutMs, 'mengunduh subtitle');

  try {
    const response = await fetchImpl(url, {
      method: 'GET',
      headers: {
        accept: 'application/zip,application/octet-stream,application/x-subrip,*/*;q=0.5',
        'user-agent': options.userAgent ?? DEFAULT_USER_AGENT,
        referer: options.referer ?? `${SITE_URL}/`,
        ...(options.headers ?? {}),
      },
      redirect: 'follow',
      signal: lease.signal,
    });

    const contentType = String(response.headers?.get?.('content-type') ?? '').toLowerCase();
    if (!response.ok) {
      await response.body?.cancel?.();
      throw new SubdlError(`Unduhan subtitle mengembalikan HTTP ${response.status}`, {
        code: 'SUBDL_BAD_DOWNLOAD',
        status: response.status,
      });
    }
    if (/text\/html|application\/json/i.test(contentType)) {
      await response.body?.cancel?.();
      throw new SubdlError(`Unduhan subtitle mengembalikan ${contentType}, bukan berkas`, {
        code: 'SUBDL_BAD_DOWNLOAD',
        status: response.status,
      });
    }

    const buffer = await readBounded(response, maxBytes);

    return {
      buffer,
      contentType,
      fileName: fileNameFromDisposition(response.headers?.get?.('content-disposition')),
      status: response.status,
    };
  } catch (error) {
    if (lease.timedOut()) {
      throw new SubdlError(`Timeout ${timeoutMs}ms saat mengunduh subtitle`, {
        code: 'SUBDL_TIMEOUT',
        cause: error,
      });
    }
    throw error;
  } finally {
    lease.cleanup();
  }
}

async function resolveDownloadTarget(input, options = {}) {
  if (input && typeof input === 'object') {
    if (input.download_url || input.file_url) {
      return {
        download_url: input.download_url ?? null,
        file_url: input.file_url ?? null,
        file_name: input.file_name ?? input.release_name ?? null,
        n_id: input.n_id ?? null,
        title: input.title ?? input.release_name ?? null,
        language: input.language ?? null,
      };
    }
    if (input.n_id) return resolveDownloadTarget(input.n_id, { ...options, slug: input.slug ?? options.slug });
  }

  const raw = typeof input === 'string' ? input.trim() : '';
  if (!raw) throw badInput('Masukkan n_id, URL info, atau URL unduhan subtitle');

  let direct;
  try {
    direct = new URL(raw);
  } catch {
    direct = null;
  }

  if (direct && ['http:', 'https:'].includes(direct.protocol)) {
    if (direct.hostname === 'dl.subdl.com') {
      return {
        download_url: /\.zip$/i.test(direct.pathname) ? direct.href : null,
        file_url: /\.zip$/i.test(direct.pathname) ? null : direct.href,
        file_name: path.posix.basename(direct.pathname),
        n_id: null,
        title: null,
        language: null,
      };
    }

    const parsed = parseSubdlUrl(direct.href);
    if (parsed.kind === 'info') return resolveDownloadTarget(parsed.n_id, { ...options, slug: parsed.slug });
    throw badInput('URL harus halaman /s/info/ SubDL atau berkas dari dl.subdl.com');
  }

  const nId = raw.match(/^[A-Za-z0-9]{8,14}$/)?.[0] ?? options.n_id;
  if (!nId) throw badInput('n_id subtitle SubDL tidak valid');

  const infoUrl = `${SITE_URL}/s/info/${nId}${options.slug ? `/${options.slug}` : ''}`;
  const page = await fetchPage(new URL(infoUrl), options);
  const parsed = parseSubtitleInfoPage(page.html);
  return {
    download_url: parsed.download_url,
    file_url: parsed.file_url,
    file_name: parsed.file_name,
    n_id: nId,
    title: parsed.movie?.title ?? parsed.title,
    release_name: parsed.title,
    language: parsed.language,
    author: parsed.author,
    uploaded_at: parsed.uploaded_at,
    provider: page.provider,
    info_url: infoUrl,
  };
}

async function writeFileExclusive(outputPath, data) {
  const resolved = path.resolve(outputPath);
  await mkdir(path.dirname(resolved), { recursive: true });
  const handle = await open(resolved, 'wx').catch((error) => {
    if (error.code === 'EEXIST') {
      throw new SubdlError(`Berkas ${outputPath} sudah ada`, { code: 'SUBDL_FILE_EXISTS', cause: error });
    }
    throw error;
  });
  try {
    await handle.writeFile(data);
    await handle.close();
  } catch (error) {
    await handle.close().catch(() => {});
    await rm(resolved, { force: true });
    throw error;
  }
  return resolved;
}

/**
 * Unduh satu subtitle (zip atau .srt langsung) dan tulis ke disk.
 * Ekstensi `.zip` menyimpan arsip; `.srt`/`.ass`/`.vtt` mengekstrak berkas.
 *
 * @param {string|object} input n_id, URL /s/info/, URL dl.subdl.com, atau baris hasil scraper
 * @param {string} outputPath
 * @param {object} [options]
 */
export async function downloadSubdlSubtitle(input, outputPath, options = {}) {
  if (typeof outputPath !== 'string' || outputPath.trim().length === 0) {
    throw badInput('outputPath wajib diisi untuk mengunduh subtitle');
  }

  const target = await resolveDownloadTarget(input, options);
  const wantsArchive = /\.zip$/i.test(outputPath);
  const wantsText = /\.(?:srt|ass|ssa|vtt|sub)$/i.test(outputPath) || options.extract === true;
  if (!wantsArchive && !wantsText) {
    throw badInput('outputPath harus berakhiran .zip atau .srt/.ass/.vtt');
  }

  const chosenUrl = wantsArchive
    ? target.download_url ?? target.file_url
    : target.file_url ?? target.download_url;
  if (!chosenUrl) throw new SubdlError('Subtitle ini tidak menyediakan tautan unduhan publik', { code: 'SUBDL_NO_DOWNLOAD' });

  const downloaded = await fetchBinary(chosenUrl, {
    ...options,
    referer: options.referer ?? target.info_url ?? `${SITE_URL}/`,
  });

  const looksLikeZip =
    downloaded.buffer.length >= 4 &&
    downloaded.buffer[0] === 0x50 &&
    downloaded.buffer[1] === 0x4b &&
    downloaded.buffer[2] === 0x03 &&
    downloaded.buffer[3] === 0x04;
  const isZip = /zip/i.test(downloaded.contentType) || looksLikeZip;
  let data = downloaded.buffer;
  let contentType = downloaded.contentType || 'application/octet-stream';
  let extracted = false;
  let entries = null;
  let selectedFile = null;

  if (wantsText && isZip) {
    entries = parseZipEntries(downloaded.buffer, options);
    selectedFile = chooseSubtitleEntry(entries, options.file);
    if (!selectedFile) {
      throw new SubdlError('ZIP subtitle tidak berisi berkas .srt/.ass/.vtt', { code: 'SUBDL_EMPTY_ARCHIVE' });
    }
    data = selectedFile.data;
    contentType = /\.ass|\.ssa$/i.test(selectedFile.name) ? 'text/x-ssa' : 'application/x-subrip';
    extracted = true;
  } else if (wantsArchive && isZip) {
    entries = parseZipEntries(downloaded.buffer, options);
  }

  const resolvedPath = await writeFileExclusive(outputPath, data);
  const files = entries?.map((entry) => ({
    name: entry.name,
    size: entry.size,
    compressed_size: entry.compressed_size,
  })) ?? null;

  return envelope(
    {
      mode: 'download',
      provider: target.provider ?? 'http',
      n_id: target.n_id ?? null,
      title: target.title ?? null,
      release_name: target.release_name ?? null,
      language: target.language ?? null,
      author: target.author ?? null,
      uploaded_at: target.uploaded_at ?? null,
      download_url: chosenUrl,
      file_name: selectedFile?.name ?? downloaded.fileName ?? target.file_name ?? path.basename(resolvedPath),
      extracted,
      files,
      file: {
        path: resolvedPath,
        bytes: data.length,
        content_type: contentType,
      },
    },
    extracted ? 'Subtitle berhasil diunduh dan diekstrak' : 'Subtitle berhasil diunduh',
  );
}

/**
 * Entry point seragam.
 *
 *   await subdlToolkit('inception');
 *   await subdlToolkit('https://subdl.com/subtitle/sd2922/inception', { language: 'indonesian' });
 *   await subdlToolkit('https://subdl.com/subtitle/sd1300025/game-of-thrones/first-season');
 *   await subdlToolkit('DqJUXdVbeo', { mode: 'download', outputPath: 'out/inception.srt' });
 *
 * @param {string|object} input
 * @param {object} [options]
 */
export async function subdlToolkit(input, options = {}) {
  const mode = String(options.mode ?? options.action ?? '').toLowerCase();
  if (mode && !['search', 'subtitles', 'title', 'download', 'auto'].includes(mode)) {
    throw badInput('mode harus search, subtitles, download, atau auto');
  }

  if (input && typeof input === 'object') {
    if (options.outputPath || options.downloadPath || mode === 'download') {
      return downloadSubdlSubtitle(input, options.outputPath ?? options.downloadPath, options);
    }
    if (input.sd_id || input.url) return getSubdlTitle(input.url ?? input.sd_id, options);
    if (input.query) return searchSubdl(input.query, options);
    throw badInput('Objek input harus berisi url, sd_id, n_id/download_url, atau query');
  }

  const outputPath = options.outputPath ?? options.downloadPath;
  if (mode === 'download' || (outputPath && mode !== 'search' && mode !== 'subtitles' && mode !== 'title')) {
    return downloadSubdlSubtitle(input, outputPath, options);
  }

  const parsed = tryParseSubdlUrl(input);
  if (parsed?.kind === 'info') {
    if (outputPath) return downloadSubdlSubtitle(parsed.n_id, outputPath, options);
    const target = await resolveDownloadTarget(parsed.n_id, { ...options, slug: parsed.slug });
    return envelope(
      {
        mode: 'subtitle',
        provider: target.provider ?? 'http',
        ...target,
      },
      'Detail subtitle SubDL berhasil diambil',
    );
  }
  if (parsed?.kind === 'title') return getSubdlTitle(parsed.url, options);
  if (mode === 'subtitles' || mode === 'title') {
    throw badInput('Mode subtitles membutuhkan URL judul SubDL');
  }
  return searchSubdl(input, options);
}

export default subdlToolkit;
