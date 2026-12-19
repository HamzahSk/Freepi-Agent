import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createHandler, releaseMetadata } from '../api/latest.js';
function release(extra = {}) {
  return {
    tag_name: 'v3.22.0', draft: false, prerelease: false,
    body: '### Added\n\n- Daily update check.\n\n### Downloads\n\nBuild metadata.',
    assets: [{ name: 'moviro-v3.22.0-universal.apk', state: 'uploaded',
      browser_download_url: 'https://github.com/HamzahSk/Freepi-Agent/releases/download/v3.22.0/moviro-v3.22.0-universal.apk' }],
    ...extra,
  };
}
function response() {
  return { headers: {}, setHeader(key, value) { this.headers[key] = value; },
    status(code) { this.code = code; return this; }, json(value) { this.body = value; return this; } };
}

test('latest endpoint returns stable version code and changelog without build metadata', () => {
  assert.deepEqual(releaseMetadata(release()), {
    version: '3.22.0', versionCode: 3220099, notes: 'Added\n\n- Daily update check.',
  });
});

test('unpublished, preview, malformed or noninstallable releases cannot trigger an update', () => {
  for (const changes of [{ draft: true }, { prerelease: true }, { tag_name: 'v4.0.0-beta.1' },
    { tag_name: 'v3.100.0' }, { tag_name: 'v99999999.0.0' }, { assets: [] },
    { assets: [{ ...release().assets[0], state: 'new' }] },
    { assets: [{ ...release().assets[0], browser_download_url: 'https://example.com/evil.apk' }] },
    { assets: [{ name: 'moviro-debug-universal.apk', state: 'uploaded',
      browser_download_url: 'https://github.com/HamzahSk/Freepi-Agent/releases/download/v3.22.0/moviro-debug-universal.apk' }] }]) {
    assert.equal(releaseMetadata(release(changes)), null, JSON.stringify(changes));
  }
});

test('notes are plain text, bounded and do not expose repository URLs', () => {
  const metadata = releaseMetadata(release({ body: '### Fixed\n\n**Playback** [details](https://github.com/HamzahSk/Freepi-Agent)\n' + 'x'.repeat(30000) }));
  assert.equal(metadata.notes.length, 24000);
  assert.match(metadata.notes, /^Fixed\n\nPlayback details/);
  assert.doesNotMatch(metadata.notes, /github\.com|HamzahSk/);
});

test('successful responses use shared CDN caching and bounded upstream fetch', async () => {
  const res = response();
  let requests = 0;
  await createHandler(async (url, options) => {
    requests++;
    assert.equal(url, 'https://api.github.com/repos/HamzahSk/Freepi-Agent/releases/latest');
    assert.equal(options.redirect, 'error');
    assert.ok(options.signal);
    return { ok: true, json: async () => release() };
  })({ method: 'GET' }, res);
  assert.equal(requests, 1);
  assert.equal(res.code, 200);
  assert.match(res.headers['Cache-Control'], /s-maxage=3600/);
  assert.equal(res.body.version, '3.22.0');
});

test('failures return cached 503 without fabricated version; non-GET never fetches', async () => {
  for (const fetcher of [async () => { throw new Error('offline'); },
    async () => ({ ok: false }), async () => ({ ok: true, json: async () => release({ assets: [] }) })]) {
    const res = response();
    await createHandler(fetcher)({ method: 'GET' }, res);
    assert.equal(res.code, 503);
    assert.equal(res.body.version, undefined);
    assert.match(res.headers['Cache-Control'], /s-maxage=60/);
  }
  const res = response();
  await createHandler(() => assert.fail('must not fetch'))({ method: 'POST' }, res);
  assert.equal(res.code, 405);
  assert.equal(res.headers.Allow, 'GET');
});
