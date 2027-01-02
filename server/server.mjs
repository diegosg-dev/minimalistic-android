// The website, and the list of people who want to know when the app is out.
// No packages: files are read once at the start, addresses are kept in one text file.
import http from 'node:http';
import fs from 'node:fs';
import fsp from 'node:fs/promises';
import path from 'node:path';
import { createHash } from 'node:crypto';
import { fileURLToPath } from 'node:url';

const MOST = 100_000, PER_HOUR = 20, HOUR_MS = 3600_000, MAX_TRIES_KEYS = 10_000, MAX_BODY_BYTES = 2000;
const TYPES = { html: 'text/html; charset=utf-8', css: 'text/css; charset=utf-8', js: 'text/javascript; charset=utf-8', svg: 'image/svg+xml', webp: 'image/webp', jpg: 'image/jpeg', woff2: 'font/woff2', txt: 'text/plain; charset=utf-8' };
const SAFE = { 'x-content-type-options': 'nosniff', 'referrer-policy': 'strict-origin-when-cross-origin' };

const valid = e => e.length <= 254 && /^[^\s@<>"',;:\\()[\]]+@[a-z0-9-]+(\.[a-z0-9-]+)*\.[a-z][a-z0-9-]+$/.test(e);
const read = req => new Promise((done, fail) => {
  const chunks = [];
  let total = 0, settled = false;
  const finish = (err, val) => { if (settled) return; settled = true; err ? fail(err) : done(val); };
  req.on('data', chunk => {
    if (settled) return;
    total += chunk.length;
    if (total > MAX_BODY_BYTES) {
      const err = new Error('too long');
      err.statusCode = 413;
      req.pause();
      finish(err);
      return;
    }
    chunks.push(chunk);
  }).on('end', () => finish(null, Buffer.concat(chunks).toString('utf8')))
    .on('error', err => finish(err))
    .on('close', () => { if (!settled && !req.complete) finish(new Error('aborted')); });
});

export function createWaitlistServer(options = {}) {
  const ROOT = options.siteRoot ?? process.env.SITE_ROOT ?? '/public';
  const DATA = options.dataDir ?? process.env.DATA_DIR ?? '/app/data';
  const LIST = path.join(DATA, 'signups.txt'); // one per line: date, tab, address
  const perHour = options.perHour ?? PER_HOUR;
  const maxTriesKeys = options.maxTriesKeys ?? MAX_TRIES_KEYS;
  const windowMs = options.windowMs ?? HOUR_MS;

  const files = new Map();
  for (const f of fs.readdirSync(ROOT, { recursive: true, withFileTypes: true })) {
    if (!f.isFile()) continue;
    const full = path.join(f.parentPath, f.name), url = '/' + path.relative(ROOT, full), body = fs.readFileSync(full);
    const file = { body, type: TYPES[f.name.split('.').pop()] || 'application/octet-stream', tag: `"${createHash('sha256').update(body).digest('hex').slice(0, 20)}"` };
    files.set(url, file);
    if (url.endsWith('/index.html')) files.set(url.slice(0, -10), file);
  }

  const people = new Map(); // address -> date
  if (fs.existsSync(LIST)) for (const line of fs.readFileSync(LIST, 'utf8').split(/\r?\n/)) { const [date, email] = line.split('\t'); if (email) people.set(email, date); }
  const row = (email, date) => `${date}\t${email}\n`;
  let writeQueue = Promise.resolve();
  const enqueueWrite = fn => {
    const run = writeQueue.then(async () => {
      await fsp.mkdir(DATA, { recursive: true });
      return fn();
    });
    writeQueue = run.catch(() => {});
    return run;
  };
  const add = email => enqueueWrite(async () => {
    if (people.has(email)) return;
    const date = new Date().toISOString().slice(0, 10);
    await fsp.appendFile(LIST, row(email, date), { mode: 0o600 });
    people.set(email, date);
  });
  const remove = email => enqueueWrite(async () => {
    if (!people.has(email)) return;
    const rest = [...people].filter(([e]) => e !== email);
    await fsp.writeFile(LIST + '.new', rest.map(([e, d]) => row(e, d)).join(''), { mode: 0o600 });
    await fsp.rename(LIST + '.new', LIST);
    people.delete(email);
  });

  // Addresses of visitors are only counted in memory, for an hour. They are never written down.
  const tries = new Map(); // ip -> { n, resetAt }
  const sweepTimer = setInterval(() => {
    const now = Date.now();
    for (const [k, v] of tries) if (now >= v.resetAt) tries.delete(k);
  }, windowMs);
  sweepTimer.unref();

  const tooMany = req => {
    const now = Date.now();
    const raw = req.headers['x-forwarded-for'];
    const forwarded = Array.isArray(raw) ? raw.join(',') : (raw || '');
    const candidate = forwarded.split(',').pop().trim();
    const who = (candidate || req.socket?.remoteAddress || 'unknown').slice(0, 128);
    let entry = tries.get(who);
    if (entry && now >= entry.resetAt) { tries.delete(who); entry = undefined; }
    if (!entry) {
      if (tries.size >= maxTriesKeys) {
        for (const [k, v] of tries) if (now >= v.resetAt) tries.delete(k);
        while (tries.size >= maxTriesKeys) {
          const oldest = tries.keys().next().value;
          if (oldest === undefined) break;
          tries.delete(oldest);
        }
      }
      entry = { n: 0, resetAt: now + windowMs };
      tries.set(who, entry);
    }
    entry.n += 1;
    return entry.n > perHour;
  };

  async function answer(req, res, action) {
    const json = (req.headers.accept || '').includes('application/json');
    const say = (code, text, extra = {}) => {
      res.writeHead(code, { ...SAFE, 'cache-control': 'no-store', 'content-type': json ? 'application/json' : TYPES.html, ...extra });
      res.end(json ? JSON.stringify({ ok: code < 300, text }) : `<!DOCTYPE html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>LessPhone</title><link rel="stylesheet" href="/styles.css"><body class="policy"><main><h1>${text}</h1><p><a href="/">Back to LessPhone</a></p></main></body></html>`);
    };
    let rawBody;
    try {
      rawBody = await read(req);
    } catch (err) {
      if (err?.statusCode === 413) {
        tooMany(req);
        return say(413, 'That request was too long.', { connection: 'close' });
      }
      throw err;
    }
    const form = new URLSearchParams(rawBody), email = (form.get('email') || '').trim().toLowerCase();
    if (tooMany(req)) return say(429, 'Too many tries. Please come back in an hour.');
    if (!valid(email)) return say(400, 'That address doesn’t look right.');
    // The answer is the same whether or not an address was on the list, so nobody can look others up.
    if (action === '/leave') { await remove(email); return say(200, 'That address is not on the list any more.'); }
    if (form.get('website')) return say(200, 'You’re on the list.'); // a field people don't see: only robots fill it in
    if (people.size >= MOST) return say(503, 'The list is full right now.');
    await add(email); say(200, 'You’re on the list.');
  }

  const server = http.createServer((req, res) => {
    const url = req.url.split('?')[0];
    if (req.method === 'POST' && (url === '/signup' || url === '/leave')) {
      answer(req, res, url).catch(e => { console.error(url, e.code || e.message); if (!res.headersSent) { res.writeHead(500, SAFE); res.end(); } });
      return;
    }
    if (req.method !== 'GET' && req.method !== 'HEAD') {
      const allow = (url === '/signup' || url === '/leave') ? 'POST' : 'GET, HEAD';
      res.writeHead(405, { ...SAFE, allow });
      return res.end();
    }
    const file = files.get(url);
    if (!file) {
      if (files.has(url + '/')) { res.writeHead(301, { location: url.replace(/^\/+/, '/') + '/' }); return res.end(); }
      res.writeHead(404, { ...SAFE, 'content-type': TYPES.txt }); return res.end('Not found');
    }
    const head = { ...SAFE, etag: file.tag, 'cache-control': 'no-cache' };
    // the proxy marks an etag when it compresses the file
    if ((req.headers['if-none-match'] || '').includes(file.tag.slice(1, -1))) { res.writeHead(304, head); return res.end(); }
    res.writeHead(200, { ...head, 'content-type': file.type, 'content-length': file.body.length });
    res.end(req.method === 'HEAD' ? undefined : file.body);
  });

  server.on('close', () => clearInterval(sweepTimer));
  server._tries = tries;
  server._people = people;
  server._dataDir = DATA;
  return server;
}

const isMain = process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);
if (isMain) {
  const PORT = +process.env.PORT || 8080;
  const server = createWaitlistServer();
  server.listen(PORT, () => {
    try { fs.accessSync(server._dataDir, fs.constants.W_OK); console.log(`ready on ${PORT}, ${server._people.size} on the list`); }
    catch { console.error(`ready on ${PORT}, but ${server._dataDir} cannot be written: sign-ups will fail`); }
  });
  let shuttingDown = false;
  const shutdown = () => {
    if (shuttingDown) return;
    shuttingDown = true;
    server.close(() => process.exit(0));
    setTimeout(() => process.exit(0), 5000).unref();
  };
  process.on('SIGTERM', shutdown);
  process.on('SIGINT', shutdown);
}
