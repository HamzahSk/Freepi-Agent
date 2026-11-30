// Public registry/bundle transport audit. Does NOT execute DEX or prove playback.
import { chromium } from 'playwright-core';
import { createHash } from 'node:crypto';
import { execFileSync } from 'node:child_process';

const repository = 'https://raw.githubusercontent.com/NivinCNC/CNCVerse-Cloud-Stream-Extension/refs/heads/builds/CNC.json';
const browser = await chromium.launch({ executablePath: process.env.CHROMIUM_PATH || '/usr/bin/chromium', headless: true, args: ['--no-sandbox'] });
try {
  const page = await browser.newPage();
  const cdp = await page.context().newCDPSession(page);
  const responses = [];
  await cdp.send('Network.enable');
  cdp.on('Network.responseReceived', ({ response }) => {
    if (response.url.startsWith('https://raw.githubusercontent.com/NivinCNC/CNCVerse-Cloud-Stream-Extension/')) {
      responses.push({ path: new URL(response.url).pathname, status: response.status, mimeType: response.mimeType });
    }
  });
  // raw.githubusercontent.com text documents carry a restrictive CSP. Fetch from a
  // controlled empty audit document so that browser CORS and CDP still apply.
  await page.route('https://cnc-audit.invalid/', route => route.fulfill({ contentType: 'text/html', body: '<!doctype html><title>CNC transport audit</title>' }));
  await page.goto('https://cnc-audit.invalid/');
  const fetchBytes = async url => Buffer.from(await page.evaluate(async url => {
    const response = await fetch(url, { signal: AbortSignal.timeout(45000) });
    if (!response.ok) throw new Error(`HTTP ${response.status}`);
    const bytes = await response.arrayBuffer();
    if (bytes.byteLength > 32 * 1024 * 1024) throw new Error('Response too large');
    return Array.from(new Uint8Array(bytes));
  }, url));
  const repo = JSON.parse((await fetchBytes(repository)).toString());
  if (repo.manifestVersion !== 1 || !Array.isArray(repo.pluginLists)) throw new Error('Unsupported repo');
  const plugins = [];
  for (const list of repo.pluginLists) plugins.push(...JSON.parse((await fetchBytes(list)).toString()));
  const bundles = [];
  for (const internalName of ['MovieBoxProvider', 'CNC Verse', 'CastleTvProvider', 'ClownIPTVProvider']) {
    const metadata = plugins.find(item => item.internalName === internalName);
    if (!metadata) throw new Error(`Missing ${internalName}`);
    const bytes = await fetchBytes(new URL(metadata.url).href);
    const hash = createHash('sha256').update(bytes).digest('hex');
    if (bytes.length !== metadata.fileSize || `sha256-${hash}` !== metadata.fileHash) throw new Error(`Integrity mismatch: ${internalName}`);
    const archive = JSON.parse(execFileSync('python3', ['-c', `import io,json,sys,zipfile
z=zipfile.ZipFile(io.BytesIO(sys.stdin.buffer.read()))
assert z.getinfo('manifest.json').file_size<=65536
assert z.getinfo('classes.dex').file_size<=32*1024*1024
assert z.read('classes.dex')[:4]==b'dex\\n'
print(json.dumps({'entries':z.namelist(),'manifest':json.loads(z.read('manifest.json'))}))`], { input: bytes }).toString());
    if (archive.manifest.version !== metadata.version) throw new Error(`Version mismatch: ${internalName}`);
    bundles.push({ internalName, version: metadata.version, bytes: bytes.length, sha256: hash, ...archive });
  }
  console.log(JSON.stringify({ auditedAt: new Date().toISOString(), repo, pluginCount: plugins.length,
    fields: [...new Set(plugins.flatMap(Object.keys))].sort(),
    tvTypes: [...new Set(plugins.flatMap(p => p.tvTypes || []))].sort(),
    languages: [...new Set(plugins.map(p => p.language))].sort(), bundles, cdpResponses: responses,
    playbackVerified: false }, null, 2));
} finally { await browser.close(); }
