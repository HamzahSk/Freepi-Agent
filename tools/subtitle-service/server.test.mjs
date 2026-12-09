import { once } from 'node:events';
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { deflateRawSync } from 'node:zlib';
import { readZipEntries } from '../../subdl-toolkit.js';
import { createSubtitleService } from './server.mjs';

const validSubRip = Buffer.from('1\n00:00:01,000 --> 00:00:02,000\nSubtitle fixture.\n');

function zip(name, data, declaredSize = data.length) {
  const filename = Buffer.from(name);
  const compressed = deflateRawSync(data);
  const local = Buffer.alloc(30);
  local.writeUInt32LE(0x04034b50);
  local.writeUInt16LE(8, 8);
  local.writeUInt32LE(compressed.length, 18);
  local.writeUInt32LE(declaredSize, 22);
  local.writeUInt16LE(filename.length, 26);
  const central = Buffer.alloc(46);
  central.writeUInt32LE(0x02014b50);
  central.writeUInt16LE(8, 10);
  central.writeUInt32LE(compressed.length, 20);
  central.writeUInt32LE(declaredSize, 24);
  central.writeUInt16LE(filename.length, 28);
  const end = Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50);
  end.writeUInt16LE(1, 8);
  end.writeUInt16LE(1, 10);
  end.writeUInt32LE(central.length + filename.length, 12);
  end.writeUInt32LE(local.length + filename.length + compressed.length, 16);
  return Buffer.concat([local, filename, compressed, central, filename, end]);
}

function listing() {
  return '<h1>Season 2 subtitles</h1><div data-language-name="Indonesian" data-language="indonesian"><span>ID</span>' +
    '<li data-n-id="Fixture12" data-episode-from="2" data-episode-to="2"><h4>Release 2</h4></li>' +
    '<li data-n-id="Fixture13" data-episode-from="3" data-episode-to="3"><h4>Release 3</h4></li></div>' +
    '<div data-language-name="English" data-language="english"><span>EN</span>' +
    '<li data-n-id="Fixture22" data-episode-from="2" data-episode-to="2"><h4>English release</h4></li></div>';
}

async function withService(fetchImpl, action, token = '') {
  const server = createSubtitleService({ fetchImpl, token });
  server.listen(0, '127.0.0.1');
  await once(server, 'listening');
  try { await action(`http://127.0.0.1:${server.address().port}/v1/subtitles`); }
  finally { await new Promise((resolve) => server.close(resolve)); }
}

test('real toolkit searches titles and the selected season and only downloads the chosen result', async () => {
  const paths = [];
  const upstream = async (input) => {
    const url = new URL(input);
    paths.push(url.pathname);
    assert.equal(url.protocol, 'https:');
    switch (url.pathname) {
      case '/search/Fixture': return new Response('<a href="/subtitle/sd2/fixture"><h3>Fixture (2026)</h3>tv</a>');
      case '/subtitle/sd2/fixture': return new Response('<a href="/subtitle/sd2/fixture/second-season">Season 2</a>');
      case '/subtitle/sd2/fixture/second-season': return new Response(listing());
      case '/s/info/Fixture12': return new Response('<a href="https://dl.subdl.com/subtitle/2-3.zip">ZIP</a>');
      case '/subtitle/2-3.zip': return new Response(zip('tracks/fixture.srt', validSubRip), { headers: { 'content-type': 'application/zip' } });
      default: throw new Error('Unexpected upstream request');
    }
  };
  await withService(upstream, async (base) => {
    assert.equal((await fetch(`${base}/search?title=Fixture`)).status, 401);
    const headers = { authorization: 'Bearer fixture-only' };
    const search = await fetch(`${base}/search?title=Fixture&year=2026&season=2&episode=2&language=id`, { headers });
    assert.equal(search.status, 200);
    assert.deepEqual(await search.json(), { results: [{ id: 'Fixture12', title: 'Release 2', languageCode: 'id', season: 2, episode: 2 }] });
    assert.deepEqual(paths, ['/search/Fixture', '/subtitle/sd2/fixture', '/subtitle/sd2/fixture/second-season']);
    const selected = await fetch(`${base}/Fixture12.srt`, { headers });
    assert.equal(selected.status, 200);
    assert.match(selected.headers.get('content-type'), /^application\/x-subrip/);
    assert.deepEqual(Buffer.from(await selected.arrayBuffer()), validSubRip);
  }, 'fixture-only');
});

test('archive extraction rejects unsafe paths and enforces actual inflated size', () => {
  assert.deepEqual(readZipEntries(zip('dir/fixture.srt', validSubRip))[0].data, validSubRip);
  for (const name of ['../bad.srt', 'safe/../../bad.srt', '..\\bad.srt', '/bad.srt', 'C:\\bad.srt', 'file\0.srt']) {
    assert.throws(() => readZipEntries(zip(name, validSubRip)), /tidak aman/);
  }
  assert.throws(() => readZipEntries(zip('file.srt', Buffer.alloc(2048), 8), { maxUncompressedBytes: 64 }));
  assert.throws(() => readZipEntries(zip('file.srt', validSubRip), { maxUncompressedBytes: 8 }), { code: 'SUBDL_TOO_LARGE' });
});

test('download refuses upstream redirects, unknown-size oversized responses, and invalid types', async () => {
  let mode = 'redirect';
  let reads = 0;
  let cancelled = false;
  await withService(async (input) => {
    const url = new URL(input);
    assert.ok(url.hostname === 'subdl.com' || url.hostname === 'dl.subdl.com');
    if (url.pathname.startsWith('/s/info/')) return new Response('<a href="https://dl.subdl.com/subtitle/example.srt">SRT</a>');
    if (mode === 'redirect') return new Response(null, { status: 302, headers: { location: 'http://other.test/file.srt' } });
    if (mode === 'html') return new Response(validSubRip, { headers: { 'content-type': 'text/html' } });
    return new Response(new ReadableStream({
      pull(controller) { reads++; controller.enqueue(Buffer.alloc(1024 * 1024)); },
      cancel() { cancelled = true; },
    }));
  }, async (base) => {
    for (const failure of ['redirect', 'html', 'oversized']) {
      mode = failure;
      const response = await fetch(`${base}/Fixture12.srt`);
      assert.equal(response.status, 502);
      assert.deepEqual(await response.json(), { error: 'subtitle_unavailable' });
    }
    assert.ok(cancelled && reads <= 4);
    const invalid = await fetch(`${base}/search?title=Fixture&episode=-1`);
    assert.equal(invalid.status, 400);
  });
});
