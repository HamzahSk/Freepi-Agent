import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import vm from 'node:vm';

const source = await readFile(new URL('../assets/app.js', import.meta.url), 'utf8');
const html = await readFile(new URL('../index.html', import.meta.url), 'utf8');
const repo = 'HamzahSk/Freepi-Agent';
const prefix = `https://github.com/${repo}/releases/download/`;

// Minimal DOM exercises the shipped script, including async loading and language changes.
class Element {
  constructor(tag = 'div', content = '') {
    this.tagName = tag.toUpperCase();
    this.dataset = {};
    this.children = [];
    this.attributes = {};
    this.listeners = {};
    this.textContent = content;
    this.hidden = false;
  }
  append(...children) { this.children.push(...children); }
  replaceChildren(...children) { this.children = children; }
  setAttribute(key, value) { this.attributes[key] = value; }
  getAttribute(key) { return this.attributes[key]; }
  addEventListener(event, fn) { this.listeners[event] = fn; }
  querySelectorAll(selector) {
    const all = this.children.flatMap((child) => [child, ...child.querySelectorAll('*')]);
    return selector === 'details[open]' ? all.filter((item) => item.tagName === 'DETAILS' && item.open) : all;
  }
}
function asset(tag, name, extra = {}) {
  return { name, size: 21053720, state: 'uploaded', browser_download_url: `${prefix}${encodeURIComponent(tag)}/${name}`, ...extra };
}
function release(tag, variants = ['universal'], extra = {}) {
  return {
    tag_name: tag, draft: false, prerelease: false, published_at: '2026-12-09T10:49:59Z',
    body: '### Fixed\n\n- Playback recovered.\n\n### Downloads\n\nGenerated download metadata.',
    assets: variants.map((abi) => asset(tag, `moviro-${tag}-${abi}.apk`)), ...extra,
  };
}
function storage(values = {}) {
  const map = new Map(Object.entries(values));
  return { getItem: (key) => map.get(key) ?? null, setItem: (key, value) => map.set(key, value) };
}
function mount(fetch, cached = {}) {
  const selectors = new Map();
  for (const selector of ['#lang-toggle', '#year', '[data-releases]', '[data-release-status]', '[data-release-retry]',
    '[data-release-fallback]', '[data-checksum-row]', '[data-checksums]']) selectors.set(selector, [new Element()]);
  for (const selector of ['[data-download]', '[data-version]', '[data-apk-size]']) selectors.set(selector, [new Element(), new Element()]);
  selectors.set('[data-en], [data-en-label]', []);
  const document = {
    documentElement: { lang: 'id' }, createElement: (tag) => new Element(tag),
    querySelector: (selector) => selectors.get(selector)?.[0],
    querySelectorAll: (selector) => selectors.get(selector) || [],
  };
  const sessionStorage = storage(cached);
  vm.runInNewContext(source, { document, sessionStorage, localStorage: storage(), fetch, AbortController, setTimeout, clearTimeout, URL, Intl });
  return {
    document, sessionStorage, get: (selector) => document.querySelector(selector),
    cards: () => document.querySelector('[data-releases]').children,
    async settle() { for (let i = 0; i < 15; i++) await new Promise(setImmediate); },
  };
}
const response = (data) => ({ ok: true, json: async () => data });
const descendants = (element) => element.querySelectorAll('*');
const visibleText = (element) => [element, ...descendants(element)].map((item) => item.textContent).join('\n');

test('all release pages, versions and APK architectures are displayed; primary download is stable', async () => {
  const requests = [];
  const newest = release('v2.10.0', ['arm64-v8a', 'armeabi-v7a', 'universal', 'x86', 'x86_64', 'riscv64']);
  newest.assets.push(asset(newest.tag_name, 'SHA256SUMS.txt'));
  const firstPage = [release('v3.0.0-beta.2', ['arm64-v8a'], { prerelease: true }), ...Array.from({ length: 99 }, () => ({ draft: true }))];
  const app = mount(async (url, options) => {
    requests.push(url);
    assert.equal(options.credentials, 'omit');
    return response(url.endsWith('page=1') ? firstPage : [release('v2.9.0'), newest, release('v1.0.0')]);
  });
  await app.settle();
  assert.equal(requests.length, 2);
  assert.match(requests[1], /per_page=100&page=2$/);
  assert.deepEqual(app.cards().map((card) => card.children[0].children[0].textContent), ['MoviRo v3.0.0-beta.2', 'MoviRo v2.10.0', 'MoviRo v2.9.0', 'MoviRo v1.0.0']);
  const card = app.cards()[1];
  assert.equal(descendants(card).filter((item) => item.className === 'release-apk').length, 6);
  assert.match(visibleText(card), /x86_64/);
  assert.match(visibleText(card), /armeabi-v7a/);
  assert.match(visibleText(card), /riscv64/);
  assert.match(app.get('[data-download]').href, /v2\.10\.0\/.*universal\.apk$/);
  assert.equal(app.get('[data-version]').textContent, 'v2.10.0');
  assert.match(app.get('[data-checksums]').href, /v2\.10\.0\/SHA256SUMS.txt$/);
  assert.match(app.get('[data-release-status]').textContent, /^4 versi/);
  assert.equal(app.get('[data-release-retry]').hidden, true);
});

test('release notes come from body; repository links and executable Markdown/HTML are never inserted', async () => {
  const notes = `### Fixed\n\n- **Real change** in this release.\n\n[Compare changes](https://github.com/${repo}/compare/v1...v2)\n\n**Full Changelog**: https://github.com/${repo}/commits/v2\n\nBy @HamzahSk\n\n<img src=x onerror=alert(1)>\n\n### Downloads\n\nBuild metadata`;
  const app = mount(async () => response([release('v2.0.0', ['universal'], { body: notes })]));
  await app.settle();
  const card = app.cards()[0];
  const content = visibleText(card);
  assert.match(content, /Real change/);
  assert.doesNotMatch(content, /HamzahSk|github\.com|Build metadata/i);
  assert.match(content, /<img src=x onerror=alert\(1\)>/);
  assert.equal(descendants(card).some((item) => item.tagName === 'IMG' || item.tagName === 'SCRIPT'), false);
  assert.equal(descendants(card).filter((item) => item.tagName === 'A').every((item) => item.href.startsWith(prefix)), true);
  assert.doesNotMatch(html, /github\.com\/HamzahSk/i);
});

test('unsafe assets and drafts are rejected without dropping legitimate APKs', async () => {
  const r = release('v2.0.0');
  r.assets.push(asset(r.tag_name, 'bad-arm64-v8a.apk', { browser_download_url: 'https://evil.test/file.apk' }),
    asset(r.tag_name, 'pending-x86.apk', { state: 'new' }),
    asset(r.tag_name, 'wrong-x86.apk', { browser_download_url: `${prefix}v1.0.0/wrong-x86.apk` }));
  const app = mount(async () => response([r, release('v9.0.0', ['universal'], { draft: true })]));
  await app.settle();
  assert.equal(app.cards().length, 1);
  assert.equal(descendants(app.cards()[0]).filter((item) => item.className === 'release-apk').length, 1);
});

test('a stable release with no APK is shown honestly and never silently replaced by an older version', async () => {
  const app = mount(async () => response([release('v2.0.0', []), release('v1.0.0')]));
  await app.settle();
  assert.match(visibleText(app.cards()[0]), /Belum ada APK/);
  assert.equal(app.get('[data-download]').href, '#rilis');
  assert.equal(app.get('[data-version]').textContent, 'v2.0.0');
  assert.equal(app.get('[data-checksum-row]').hidden, true);
});

test('cached metadata is revalidated; rate limit failure is visible and retry recovers', async () => {
  let fail = true;
  let requests = 0;
  const app = mount(async () => { requests++; return fail ? { ok: false, status: 403 } : response([release('v2.0.0')]); }, {
    'moviro.releases.v3': JSON.stringify({ at: Date.now(), releases: [release('v1.0.0')] }),
  });
  await app.settle();
  assert.equal(requests, 1);
  assert.equal(app.cards().length, 1);
  assert.equal(app.get('[data-release-retry]').hidden, false);
  assert.match(app.get('[data-release-status]').textContent, /belum lengkap atau terbaru/);
  fail = false;
  app.get('[data-release-retry]').listeners.click();
  await app.settle();
  assert.equal(app.get('[data-version]').textContent, 'v2.0.0');
  assert.equal(app.get('[data-release-retry]').hidden, true);
});

test('pagination failure does not claim the list is complete or cache partial results', async () => {
  const app = mount(async (url) => url.endsWith('page=1')
    ? response([release('v2.0.0'), ...Array.from({ length: 99 }, () => ({ draft: true }))])
    : { ok: false, status: 500 });
  await app.settle();
  assert.equal(app.cards().length, 1);
  assert.match(app.get('[data-release-status]').textContent, /belum lengkap atau terbaru/);
  assert.equal(app.sessionStorage.getItem('moviro.releases.v3'), null);
});

test('empty/error states and language switching keep versions, notes and variants coherent', async () => {
  const empty = mount(async () => response([]));
  await empty.settle();
  assert.match(empty.get('[data-release-status]').textContent, /Belum ada versi/);
  const error = mount(async () => { throw new Error('Offline'); });
  await error.settle();
  assert.equal(error.get('[data-download]').href, '#rilis');
  assert.equal(error.get('[data-release-retry]').hidden, false);
  const app = mount(async () => response([release('v2.0.0')]));
  await app.settle();
  app.get('#lang-toggle').listeners.click();
  assert.equal(app.document.documentElement.lang, 'en');
  assert.match(visibleText(app.cards()[0]), /Latest stable|All architectures/);
  assert.match(app.get('[data-release-status]').textContent, /1 released versions/);
  assert.equal(app.get('[data-version]').textContent, 'v2.0.0');
});


test('debug APK is explicit and never selected by the primary public download button', async () => {
  const r = release('v2.1.0', ['debug-universal', 'universal', 'arm64-v8a']);
  const app = mount(async () => response([r]));
  await app.settle();
  assert.match(app.get('[data-download]').href, /v2\.1\.0\/moviro-v2\.1\.0-universal\.apk$/);
  const links = descendants(app.cards()[0]).filter((item) => item.className === 'release-apk');
  assert.equal(links.length, 3);
  assert.match(visibleText(links[2]), /Debug/);
  const debugItem = descendants(app.cards()[0]).find((item) => item.className === 'release-debug');
  assert.ok(debugItem);
  const assetList = descendants(app.cards()[0]).find((item) => item.className === 'release-assets');
  assert.equal(assetList.children.at(-1), debugItem);
  const recommended = descendants(app.cards()[0]).filter((item) => item.className === 'release-recommended');
  assert.equal(recommended.length, 1);
  assert.match(visibleText(recommended[0]), /Direkomendasikan/);
  assert.match(recommended[0].children[0].href, /-universal\.apk$/);
  assert.doesNotMatch(recommended[0].children[0].href, /debug/);
  assert.match(visibleText(links[1]), /kebanyakan perangkat Android modern/);
  app.get('#lang-toggle').listeners.click();
  assert.match(visibleText(app.cards()[0]), /Recommended/);
  assert.match(visibleText(app.cards()[0]), /most modern Android devices/);
  const debugOnly = mount(async () => response([release('v2.2.0', ['debug-universal'])]));
  await debugOnly.settle();
  assert.equal(debugOnly.get('[data-download]').href, '#rilis');
});
