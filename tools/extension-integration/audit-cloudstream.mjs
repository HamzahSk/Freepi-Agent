// Public registry/bundle transport audit for ExtremeBoyGG/nonton-indo.
// This inspects metadata, file size, SHA-256, ZIP entries and DEX magic.
// It does NOT execute DEX or prove provider accessibility/playback.
import { chromium } from 'playwright-core';
import { createHash } from 'node:crypto';
import { execFileSync } from 'node:child_process';

const repository = 'https://raw.githubusercontent.com/ExtremeBoyGG/nonton-indo/builds/repo.json';
const repositoryPrefix = 'https://raw.githubusercontent.com/ExtremeBoyGG/nonton-indo/';
// Representative bundles: movie/series, anime, donghua, drama, Indonesian anime.
const inspectNames = ['LK21', 'Idlix', 'Anichin', 'Donghub', 'Otakudesu', 'LayarAsia'];

const browser = await chromium.launch({
  executablePath: process.env.CHROMIUM_PATH || '/usr/bin/chromium',
  headless: true,
  args: ['--no-sandbox'],
});
try {
  const page = await browser.newPage();
  const cdp = await page.context().newCDPSession(page);
  const responses = [];
  await cdp.send('Network.enable');
  cdp.on('Network.responseReceived', ({ response }) => {
    if (response.url.startsWith(repositoryPrefix)) {
      responses.push({ path: new URL(response.url).pathname, status: response.status, mimeType: response.mimeType });
    }
  });
  // raw.githubusercontent.com text documents carry a restrictive CSP. Fetch from a
  // controlled empty audit document so that browser CORS and CDP still apply.
  await page.route('https://nonton-audit.invalid/', route =>
    route.fulfill({ contentType: 'text/html', body: '<!doctype html><title>nonton-indo transport audit</title>' }));
  await page.goto('https://nonton-audit.invalid/');

  const fetchBytes = async url => Buffer.from(await page.evaluate(async target => {
    const response = await fetch(target, { signal: AbortSignal.timeout(45000) });
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
    const bytes = await response.arrayBuffer();
    if (bytes.byteLength > 32 * 1024 * 1024) throw new Error('Response too large');
    return Array.from(new Uint8Array(bytes));
  }, url));

  const repo = JSON.parse((await fetchBytes(repository)).toString());
  if (repo.manifestVersion !== 1 || !Array.isArray(repo.pluginLists)) throw new Error('Unsupported repo.json');
  const plugins = [];
  for (const list of repo.pluginLists) {
    if (!list.startsWith('https://')) throw new Error(`Non-HTTPS plugin list: ${list}`);
    plugins.push(...JSON.parse((await fetchBytes(list)).toString()));
  }

  // Every descriptor must be HTTPS, size-bounded and hash-addressed.
  const seen = new Set();
  for (const plugin of plugins) {
    if (!plugin.url?.startsWith('https://')) throw new Error(`Non-HTTPS bundle: ${plugin.internalName}`);
    if (!Number.isInteger(plugin.fileSize) || plugin.fileSize <= 0) throw new Error(`Bad size: ${plugin.internalName}`);
    if (!/^sha256-[a-f0-9]{64}$/.test(plugin.fileHash)) throw new Error(`Bad hash: ${plugin.internalName}`);
    if (plugin.apiVersion !== 1) throw new Error(`Unsupported apiVersion: ${plugin.internalName}`);
    if (seen.has(plugin.internalName)) throw new Error(`Duplicate internalName: ${plugin.internalName}`);
    seen.add(plugin.internalName);
  }

  const inspected = [];
  for (const internalName of inspectNames) {
    const metadata = plugins.find(item => item.internalName === internalName);
    if (!metadata) throw new Error(`Missing ${internalName}`);
    const payload = await fetchBytes(metadata.url);
    const hash = createHash('sha256').update(payload).digest('hex');
    if (payload.length !== metadata.fileSize || metadata.fileHash !== `sha256-${hash}`) {
      throw new Error(`Integrity mismatch: ${internalName}`);
    }
    const archive = JSON.parse(execFileSync('python3', ['-c', `import io,json,sys,zipfile
z=zipfile.ZipFile(io.BytesIO(sys.stdin.buffer.read()))
assert z.getinfo('manifest.json').file_size<=65536
assert z.getinfo('classes.dex').file_size<=32*1024*1024
assert z.read('classes.dex')[:4]==b'dex\\n'
print(json.dumps({'entries':z.namelist(),'manifest':json.loads(z.read('manifest.json'))}))`], { input: payload }).toString());
    if (archive.manifest.version !== metadata.version) throw new Error(`Version mismatch: ${internalName}`);
    inspected.push({
      internalName,
      name: metadata.name,
      version: metadata.version,
      apiVersion: metadata.apiVersion,
      bytes: payload.length,
      sha256: hash,
      tvTypes: metadata.tvTypes || [],
      language: metadata.language || '',
      ...archive,
    });
  }

  // Verify every remaining descriptor's transport + size/hash, not just samples.
  const verified = [];
  for (const metadata of plugins) {
    if (inspectNames.includes(metadata.internalName)) { verified.push(metadata.internalName); continue; }
    const payload = await fetchBytes(metadata.url);
    const hash = createHash('sha256').update(payload).digest('hex');
    if (payload.length !== metadata.fileSize || metadata.fileHash !== `sha256-${hash}`) {
      throw new Error(`Integrity mismatch: ${metadata.internalName}`);
    }
    verified.push(metadata.internalName);
  }

  console.log(JSON.stringify({
    auditedAt: new Date().toISOString(),
    repository,
    repo,
    pluginCount: plugins.length,
    plugins: plugins.map(p => ({
      internalName: p.internalName,
      name: p.name,
      version: p.version,
      apiVersion: p.apiVersion,
      language: p.language || '',
      tvTypes: p.tvTypes || [],
      status: p.status,
      fileSize: p.fileSize,
    })),
    fields: [...new Set(plugins.flatMap(Object.keys))].sort(),
    tvTypes: [...new Set(plugins.flatMap(p => p.tvTypes || []))].sort(),
    languages: [...new Set(plugins.map(p => p.language))].sort(),
    integrityVerified: verified.length,
    inspected,
    cdpResponses: responses,
    dexExecuted: false,
    playbackVerified: false,
  }, null, 2));
} finally {
  await browser.close();
}
