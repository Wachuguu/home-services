// SYS-06: the website opens in Chrome without errors, stays light, and opens again without a connection.
import { spawn } from 'node:child_process';
import { createHash } from 'node:crypto';
import { existsSync, mkdtempSync, readFileSync, readdirSync, rmSync, writeFileSync } from 'node:fs';
import http from 'node:http';
import { tmpdir } from 'node:os';
import { extname, join } from 'node:path';
import { brotliCompressSync, constants } from 'node:zlib';

const root = process.argv[2];
const LIMITS = { readableSeconds: 5, firstDownloadKB: 2.8 * 1024 };
const TYPES = {
  '.html': 'text/html', '.js': 'text/javascript', '.mjs': 'text/javascript', '.json': 'application/json',
  '.wasm': 'application/wasm', '.png': 'image/png', '.jpg': 'image/jpeg',
};
const wait = (ms) => new Promise((done) => setTimeout(done, ms));

// A small web server that works like the real one must: it compresses files, and answers
// "not changed" when the browser already has one. It counts every byte of content it sends,
// including the copy kept for offline use.
let sent = 0;
let counted;
const packed = new Map();
const pack = (file) => {
  if (!packed.has(file)) {
    const raw = readFileSync(file);
    const type = TYPES[extname(file)] ?? 'application/octet-stream';
    const etag = `"${createHash('sha256').update(raw).digest('hex').slice(0, 16)}"`;
    const headers = { 'content-type': type, 'cache-control': 'no-cache', etag };
    if (type.startsWith('image/')) packed.set(file, { body: raw, headers });
    else {
      const body = brotliCompressSync(raw, { params: { [constants.BROTLI_PARAM_QUALITY]: 6 } });
      packed.set(file, { body, headers: { ...headers, 'content-encoding': 'br' } });
    }
  }
  return packed.get(file);
};
const server = http.createServer((request, response) => {
  let path = decodeURIComponent(new URL(request.url, 'http://x').pathname);
  if (path.endsWith('/')) path += 'index.html';
  const file = join(root, path);
  if (path.includes('..') || !existsSync(file)) return response.writeHead(404).end();
  const { body, headers } = pack(file);
  if (request.headers['if-none-match'] === headers.etag) return response.writeHead(304, headers).end();
  if (request.headers.host === counted) sent += body.length;
  if (process.env.VERBOSE) console.log(`      ${Math.round(body.length / 1024)} KB ${path}`);
  response.writeHead(200, headers).end(body);
});
// Compress before Chrome starts, as real hosts do, so that it is not counted as loading time.
for (const entry of readdirSync(root, { recursive: true, withFileTypes: true })) {
  const file = join(entry.parentPath, entry.name);
  const engine = file.includes('canvaskit') && !file.includes(join('canvaskit', 'chromium'));
  if (entry.isFile() && !engine) pack(file);
}
await new Promise((done) => server.listen(0, '127.0.0.1', done));
counted = `127.0.0.1:${server.address().port}`;
const address = `http://${counted}`;
// The slow visit has its own address, so that nothing left over from it is counted or already in the browser.
const slowAddress = `http://localhost:${server.address().port}`;

const profile = mkdtempSync(join(tmpdir(), 'website-check-'));
const chrome = spawn(process.env.CHROME_EXECUTABLE ?? 'google-chrome', [
  '--headless=new', '--no-sandbox', '--remote-debugging-port=0', `--user-data-dir=${profile}`,
  '--window-size=360,740', 'about:blank',
], { stdio: ['ignore', 'ignore', 'pipe'] });

const failures = [];
const expect = (ok, text) => {
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${text}`);
  if (!ok) failures.push(text);
};

try {
  const browser = await new Promise((found, failed) => {
    let output = '';
    chrome.on('error', failed);
    chrome.on('exit', () => failed(new Error(`Chrome stopped: ${output}`)));
    chrome.stderr.on('data', (data) => {
      output += data;
      const match = output.match(/ws:\/\/([^/]+)/);
      if (match) found(match[1]);
    });
  });
  const pages = await (await fetch(`http://${browser}/json`)).json();
  const socket = new WebSocket(pages.find((page) => page.type === 'page').webSocketDebuggerUrl);
  await new Promise((done) => { socket.onopen = done; });

  let id = 0;
  const waiting = new Map();
  let errors = [];
  let outside = [];
  socket.onmessage = ({ data }) => {
    const { id: answered, method, params, result } = JSON.parse(data);
    if (answered) return waiting.get(answered)?.(result);
    if (method === 'Network.requestWillBeSent' && /^http/.test(params.request.url)
      && !params.request.url.startsWith(address)) outside.push(params.request.url);
    if (method === 'Runtime.exceptionThrown') {
      errors.push(params.exceptionDetails.exception?.description ?? params.exceptionDetails.text);
    }
    if (method === 'Runtime.consoleAPICalled' && params.type === 'error') {
      errors.push(params.args.map((arg) => arg.value ?? arg.description).join(' '));
    }
    if (method === 'Log.entryAdded' && params.entry.level === 'error') {
      errors.push(`${params.entry.text} ${params.entry.url ?? ''}`);
    }
  };
  const send = (method, params = {}) => new Promise((done) => {
    waiting.set(++id, done);
    socket.send(JSON.stringify({ id, method, params }));
  });
  const read = async (expression) =>
    (await send('Runtime.evaluate', { expression, awaitPromise: true })).result?.value;
  const until = async (expression, seconds) => {
    for (const end = Date.now() + seconds * 1000; Date.now() < end; await wait(200)) {
      const value = await read(expression);
      if (value) return value;
    }
    return null;
  };
  const network = (kbit, latency) => send('Network.emulateNetworkConditions', {
    offline: false, latency, downloadThroughput: kbit ? kbit * 125 : -1, uploadThroughput: kbit ? kbit * 125 : -1,
  });

  for (const part of ['Network', 'Runtime', 'Page', 'Log']) await send(`${part}.enable`);
  await send('Page.addScriptToEvaluateOnNewDocument', {
    source: "window.addEventListener('flutter-first-frame', () => { window.drawn = true; })",
  });

  // 1. Slow 3G: is there something to read soon?
  await network(400, 400);
  await send('Page.navigate', { url: `${slowAddress}/` });
  const readable = await until(
    "performance.getEntriesByName('first-contentful-paint')[0]?.startTime", 15);
  expect(readable !== null && readable / 1000 <= LIMITS.readableSeconds,
    `readable first page on slow 3G: ${readable === null ? 'never' : (readable / 1000).toFixed(1) + ' s'} (limit ${LIMITS.readableSeconds} s)`);

  // 2. First visit at full speed: does the app open, and how much does it download?
  await send('Page.navigate', { url: 'about:blank' });
  await send('Network.clearBrowserCache');
  await send('Storage.clearDataForOrigin', { origin: address, storageTypes: 'all' });
  await network(0, 0);
  [sent, errors, outside] = [0, [], []];
  await send('Page.navigate', { url: `${address}/` });
  expect(await until('window.drawn', 40), 'the app opens in Chrome');
  await wait(2000);
  expect(outside.length === 0, `requests to other companies: ${outside.length ? outside.join(', ') : 'none'}`);
  expect(errors.length === 0, `errors in Chrome: ${errors.length ? errors.join(' | ').slice(0, 800) : 'none'}`);
  if (process.env.SCREENSHOT) {
    const { data } = await send('Page.captureScreenshot');
    writeFileSync(process.env.SCREENSHOT, Buffer.from(data, 'base64'));
  }

  // 3. Switch the server off completely, and open the website again.
  expect(await until('navigator.serviceWorker.ready.then((r) => r.active?.state === "activated")', 30),
    'the app is kept for offline use');
  const size = Math.round(sent / 1024);
  expect(size > 0 && size <= LIMITS.firstDownloadKB,
    `first download, with the offline copy: ${size} KB (limit ${Math.round(LIMITS.firstDownloadKB)} KB)`);
  await send('Page.navigate', { url: 'about:blank' });
  server.closeAllConnections();
  await new Promise((done) => server.close(done));
  errors = [];
  await send('Page.navigate', { url: `${address}/` });
  expect(await until('window.drawn', 40), 'the app opens again with the server switched off');
} finally {
  chrome.removeAllListeners('exit');
  const stopped = new Promise((done) => chrome.on('exit', done));
  chrome.kill();
  await Promise.race([stopped, wait(5000)]);
  server.closeAllConnections();
  server.close();
  rmSync(profile, { recursive: true, force: true, maxRetries: 5, retryDelay: 200 });
}
process.exit(failures.length ? 1 : 0);
