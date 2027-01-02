import http from 'node:http'
import fs from 'node:fs'
import fsp from 'node:fs/promises'
import path from 'node:path'
import crypto from 'node:crypto'
import { pipeline } from 'node:stream'
import { fileURLToPath } from 'node:url'

const __dirname = path.dirname(fileURLToPath(import.meta.url))

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.mjs': 'application/javascript; charset=utf-8',
  '.wasm': 'application/wasm',
  '.css': 'text/css; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.webp': 'image/webp',
  '.png': 'image/png',
  '.ttf': 'font/ttf',
  '.json': 'application/json; charset=utf-8',
}

const SAFE_HEADERS = {
  'X-Content-Type-Options': 'nosniff',
  'Referrer-Policy': 'strict-origin-when-cross-origin',
}

const FORBIDDEN_ENTRY_KEYS = new Set(['__proto__', 'constructor', 'prototype'])

function parsePositiveInt(val, fallback) {
  if (val === undefined || val === null || val === '') return fallback
  const n = Number(val)
  return Number.isInteger(n) && n > 0 ? n : fallback
}

function sha256Hex(value) {
  return crypto.createHash('sha256').update(String(value), 'utf8').digest('hex')
}

function tokensEqual(a, b) {
  if (typeof a !== 'string' || typeof b !== 'string' || !a || !b) return false
  const ha = crypto.createHash('sha256').update(a, 'utf8').digest()
  const hb = crypto.createHash('sha256').update(b, 'utf8').digest()
  return crypto.timingSafeEqual(ha, hb)
}

function hashesEqual(hexA, hexB) {
  if (typeof hexA !== 'string' || typeof hexB !== 'string' || hexA.length !== 64 || hexB.length !== 64) {
    return false
  }
  const ba = Buffer.from(hexA, 'hex')
  const bb = Buffer.from(hexB, 'hex')
  if (ba.length !== 32 || bb.length !== 32) return false
  return crypto.timingSafeEqual(ba, bb)
}

function isPlainObject(v) {
  return v !== null && typeof v === 'object' && !Array.isArray(v)
}

function esc(s) {
  return String(s ?? '')
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
}

function toAdminRecord(item) {
  const { editTokenHash, editToken, ...rest } = item
  return rest
}

function extractRawPath(reqUrl) {
  const raw = reqUrl || '/'
  if (raw.startsWith('/')) {
    return raw.split('?')[0]
  }
  try {
    return new URL(raw).pathname
  } catch {
    return null
  }
}

function renderFeedbackPage(items, nonce = '') {
  const cards = items.length
    ? items.map(item => {
        const entries = Object.entries(item.entries || {})
        const rows = entries.map(([topic, text]) =>
          `<div class="entry"><h3>${esc(topic)}</h3><p>${esc(text)}</p></div>`
        ).join('')
        const meta = [
          item.updatedAt ? new Date(item.updatedAt).toLocaleString('en-US', { dateStyle: 'medium', timeStyle: 'short' }) : '',
          item.appVersion
            ? `Version: ${item.appVersion}${item.buildSha ? ` (${item.buildSha})` : ''}`
            : (item.buildSha ? `Build: ${item.buildSha}` : ''),
          item.engine ? `Engine: ${item.engine}` : '',
          item.screen ? `Screen: ${item.screen}` : '',
          item.submitted ? 'Submitted' : 'Auto-saved draft',
        ].filter(Boolean).join(' · ')
        return `<article class="card">
          <div class="head">
            <div>
              <h2>${esc(item.tester || 'Anonymous tester')}</h2>
              <div class="meta">${esc(meta)}</div>
            </div>
            <button class="del" data-del="${esc(item.id)}" title="Delete">Delete</button>
          </div>
          ${rows || '<p class="empty">No notes yet.</p>'}
          <details class="ua"><summary>Device info</summary><pre>${esc(item.userAgent || 'Unknown')}</pre></details>
        </article>`
      }).join('')
    : '<p class="empty">No feedback saved yet. Notes written on the design test page will appear here automatically.</p>'

  return `<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="robots" content="noindex,nofollow">
<title>LessPhone · Stored Feedback</title>
<style>
:root{color-scheme:light;--bg:#f5f5f7;--card:#fff;--ink:#111;--soft:#63666f;--line:#dedfe3}
*{box-sizing:border-box}
body{margin:0;background:var(--bg);color:var(--ink);font:16px/1.5 -apple-system,BlinkMacSystemFont,system-ui,sans-serif;padding:28px 18px 60px}
main{max-width:760px;margin:auto}
header{display:flex;flex-wrap:wrap;gap:12px;align-items:center;justify-content:space-between;margin-bottom:24px}
h1{font-size:28px;margin:0}
.actions{display:flex;gap:8px}
a.btn,button{font:inherit;font-size:14px;font-weight:500;padding:8px 14px;border-radius:999px;border:1px solid var(--line);background:var(--card);color:var(--ink);text-decoration:none;cursor:pointer}
.card{background:var(--card);border:1px solid var(--line);border-radius:18px;padding:20px;margin-bottom:16px}
.head{display:flex;gap:12px;justify-content:space-between;align-items:flex-start;margin-bottom:14px;padding-bottom:12px;border-bottom:1px solid var(--line)}
.head h2{margin:0;font-size:20px}
.meta{color:var(--soft);font-size:13px;margin-top:2px}
.entry{margin:12px 0}
.entry h3{font-size:15px;margin:0 0 4px;color:var(--soft);font-weight:600}
.entry p{margin:0;white-space:pre-wrap}
.empty{color:var(--soft)}
.ua{margin-top:14px;font-size:13px;color:var(--soft)}
.ua pre{white-space:pre-wrap;overflow-wrap:anywhere;margin:6px 0 0;font-size:12px}
.del{color:#b42318;border-color:#f3c6c2}
</style>
</head>
<body>
<main>
  <header>
    <h1>LessPhone Feedback (${items.length})</h1>
    <div class="actions">
      <a class="btn" href="/">Back to test</a>
      <a class="btn" href="/api/feedback" download="lessphone-feedback.json">Download JSON</a>
    </div>
  </header>
  ${cards}
</main>
<script${nonce ? ` nonce="${esc(nonce)}"` : ''}>
document.addEventListener('click', async e => {
  const id = e.target.dataset?.del
  if (!id || !confirm('Delete this feedback entry?')) return
  const r = await fetch('/api/feedback/' + encodeURIComponent(id), {
    method: 'DELETE',
    credentials: 'same-origin',
  })
  if (r.ok) location.reload()
  else alert('Could not delete entry (HTTP ' + r.status + ')')
})
</script>
</body>
</html>`
}

export function createServer(options = {}) {
  const PUBLIC_DIR = path.resolve(options.publicDir ?? process.env.PUBLIC_DIR ?? path.join(__dirname, 'public'))
  const DATA_DIR = path.resolve(options.dataDir ?? process.env.DATA_DIR ?? '/data')
  const DB_FILE = path.join(DATA_DIR, 'feedback.json')
  const ADMIN_TOKEN = String(options.adminToken ?? process.env.FEEDBACK_ADMIN_TOKEN ?? '').trim()
  const MAX_ENTRIES = parsePositiveInt(options.maxEntries ?? process.env.FEEDBACK_MAX_ENTRIES, 500)
  const MAX_BODY_BYTES = parsePositiveInt(options.maxBodyBytes, 65536)
  const MAX_ENTRY_KEYS = parsePositiveInt(options.maxEntryKeys, 30)
  const MAX_TESTER_CHARS = parsePositiveInt(options.maxTesterChars, 120)
  const MAX_TOPIC_CHARS = parsePositiveInt(options.maxTopicChars, 120)
  const MAX_NOTE_CHARS = parsePositiveInt(options.maxNoteChars, 8000)
  const MAX_META_CHARS = parsePositiveInt(options.maxMetaChars, 64)
  const MAX_TOTAL_ENTRY_CHARS = parsePositiveInt(options.maxTotalEntryChars, 32000)
  const createReadStream = options.createReadStream ?? fs.createReadStream
  const EDIT_RATE_LIMIT_MAX = parsePositiveInt(
    options.editRateLimitMax ?? options.rateLimitMax ?? process.env.FEEDBACK_EDIT_RATE_MAX ?? process.env.FEEDBACK_RATE_MAX,
    120
  )
  const CREATE_RATE_LIMIT_MAX = parsePositiveInt(
    options.createRateLimitMax ?? process.env.FEEDBACK_CREATE_RATE_MAX,
    Math.min(15, EDIT_RATE_LIMIT_MAX)
  )
  const ADMIN_RATE_LIMIT_MAX = parsePositiveInt(
    options.adminRateLimitMax ?? process.env.FEEDBACK_ADMIN_RATE_MAX,
    20
  )
  const RATE_LIMIT_WINDOW_MS = parsePositiveInt(options.rateLimitWindowMs ?? process.env.FEEDBACK_RATE_WINDOW_MS, 15 * 60 * 1000)
  const RATE_LIMIT_MAX_KEYS = parsePositiveInt(options.rateLimitMaxKeys ?? process.env.FEEDBACK_RATE_MAX_KEYS, 10000)

  const createRateLimits = new Map()
  const editRateLimits = new Map()
  const adminRateLimits = new Map()
  const sweepTimer = setInterval(() => {
    const now = Date.now()
    for (const map of [createRateLimits, editRateLimits, adminRateLimits]) {
      for (const [k, v] of map) {
        if (now >= v.resetAt) map.delete(k)
      }
    }
  }, Math.min(RATE_LIMIT_WINDOW_MS, 5 * 60 * 1000))
  sweepTimer.unref()

  async function ensureDataDir() {
    await fsp.mkdir(DATA_DIR, { recursive: true })
  }

  async function readFeedback() {
    let raw
    try {
      raw = await fsp.readFile(DB_FILE, 'utf8')
    } catch (err) {
      if (err && err.code === 'ENOENT') return []
      const storageErr = new Error(`Failed to read feedback storage: ${err?.message || err}`)
      storageErr.statusCode = 503
      storageErr.cause = err
      throw storageErr
    }
    let data
    try {
      data = JSON.parse(raw)
    } catch (err) {
      const parseErr = new Error('Feedback storage contains malformed JSON')
      parseErr.statusCode = 500
      parseErr.cause = err
      throw parseErr
    }
    if (!Array.isArray(data)) {
      const shapeErr = new Error('Feedback storage root must be a JSON array')
      shapeErr.statusCode = 500
      throw shapeErr
    }
    return data
  }

  async function writeFeedbackFile(list) {
    await ensureDataDir()
    const tmp = DB_FILE + '.tmp'
    await fsp.writeFile(tmp, JSON.stringify(list, null, 2), { encoding: 'utf8', mode: 0o600 })
    await fsp.rename(tmp, DB_FILE)
  }

  let mutationQueue = Promise.resolve()
  function mutateFeedback(fn) {
    const run = mutationQueue.then(async () => {
      const list = await readFeedback()
      const outcome = await fn(list)
      if (outcome?.write) {
        await writeFeedbackFile(outcome.list ?? list)
      }
      return outcome?.value
    })
    mutationQueue = run.catch(() => {})
    return run
  }

  function readBody(req) {
    return new Promise((resolve, reject) => {
      const chunks = []
      let total = 0
      let settled = false
      const done = (err, val) => {
        if (settled) return
        settled = true
        if (err) reject(err)
        else resolve(val)
      }
      req.on('data', chunk => {
        if (settled) return
        total += chunk.length
        if (total > MAX_BODY_BYTES) {
          const err = new Error('Body too large')
          err.statusCode = 413
          req.pause()
          done(err)
          return
        }
        chunks.push(chunk)
      })
      req.on('end', () => done(null, Buffer.concat(chunks).toString('utf8')))
      req.on('error', err => done(err))
      req.on('close', () => {
        if (!settled && !req.complete) done(new Error('Request aborted'))
      })
    })
  }

  function sendJson(res, status, data, extraHeaders = {}) {
    const body = JSON.stringify(data)
    res.writeHead(status, {
      ...SAFE_HEADERS,
      'Content-Type': 'application/json; charset=utf-8',
      'Cache-Control': 'no-store',
      ...extraHeaders,
    })
    res.end(body)
  }

  function getClientIp(req) {
    const raw = req.headers['x-forwarded-for']
    const forwarded = Array.isArray(raw) ? raw.join(',') : (raw || '')
    const candidate = forwarded.split(',').pop().trim()
    return (candidate || req.socket?.remoteAddress || 'unknown').slice(0, 128)
  }

  function isRateLimited(map, req, max) {
    const now = Date.now()
    const key = getClientIp(req)
    const entry = map.get(key)
    if (!entry) return { limited: false, retryAfterSec: 0 }
    if (now >= entry.resetAt) {
      map.delete(key)
      return { limited: false, retryAfterSec: 0 }
    }
    if (entry.count >= max) {
      return {
        limited: true,
        retryAfterSec: Math.max(1, Math.ceil((entry.resetAt - now) / 1000)),
      }
    }
    return { limited: false, retryAfterSec: 0 }
  }

  function checkRateLimit(map, req, max) {
    const now = Date.now()
    const key = getClientIp(req)
    let entry = map.get(key)
    if (entry && now >= entry.resetAt) {
      map.delete(key)
      entry = undefined
    }
    if (!entry) {
      if (map.size >= RATE_LIMIT_MAX_KEYS) {
        for (const [k, v] of map) {
          if (now >= v.resetAt) map.delete(k)
        }
        while (map.size >= RATE_LIMIT_MAX_KEYS) {
          const oldestKey = map.keys().next().value
          if (oldestKey === undefined) break
          map.delete(oldestKey)
        }
      }
      entry = { count: 0, resetAt: now + RATE_LIMIT_WINDOW_MS }
      map.set(key, entry)
    }
    entry.count += 1
    if (entry.count > max) {
      return {
        allowed: false,
        retryAfterSec: Math.max(1, Math.ceil((entry.resetAt - now) / 1000)),
      }
    }
    return { allowed: true, retryAfterSec: 0 }
  }

  function checkAdminAuth(req) {
    if (!ADMIN_TOKEN) return { ok: false, status: 503 }
    const header = req.headers.authorization
    if (typeof header !== 'string' || !header) return { ok: false, status: 401 }

    if (/^Bearer\s+/i.test(header)) {
      const token = header.replace(/^Bearer\s+/i, '').trim()
      if (tokensEqual(token, ADMIN_TOKEN)) return { ok: true }
      return { ok: false, status: 401 }
    }

    if (/^Basic\s+/i.test(header)) {
      const encoded = header.replace(/^Basic\s+/i, '').trim()
      let decoded = ''
      try {
        decoded = Buffer.from(encoded, 'base64').toString('utf8')
      } catch {
        return { ok: false, status: 401 }
      }
      const sep = decoded.indexOf(':')
      if (sep < 0) return { ok: false, status: 401 }
      const password = decoded.slice(sep + 1)
      if (tokensEqual(password, ADMIN_TOKEN)) return { ok: true }
      return { ok: false, status: 401 }
    }

    return { ok: false, status: 401 }
  }

  function requireAdmin(req, res, { isHtml = false } = {}) {
    if (!ADMIN_TOKEN) {
      if (isHtml) {
        res.writeHead(503, {
          ...SAFE_HEADERS,
          'Content-Type': 'text/plain; charset=utf-8',
          'Cache-Control': 'no-store',
          'Vary': 'Authorization',
        })
        res.end(req.method === 'HEAD' ? undefined : 'Feedback admin access is not configured.')
      } else {
        sendJson(res, 503, { error: 'Feedback admin access is not configured' }, { Vary: 'Authorization' })
      }
      return false
    }

    const sendRateLimited = retryAfterSec => {
      const headers = { 'Retry-After': String(retryAfterSec), Vary: 'Authorization' }
      if (isHtml) {
        res.writeHead(429, {
          ...SAFE_HEADERS,
          ...headers,
          'Content-Type': 'text/plain; charset=utf-8',
          'Cache-Control': 'no-store',
        })
        res.end(req.method === 'HEAD' ? undefined : 'Too many failed authentication attempts.')
      } else {
        sendJson(res, 429, { error: 'Too many failed authentication attempts' }, headers)
      }
    }

    const locked = isRateLimited(adminRateLimits, req, ADMIN_RATE_LIMIT_MAX)
    if (locked.limited) {
      sendRateLimited(locked.retryAfterSec)
      return false
    }

    const auth = checkAdminAuth(req)
    if (auth.ok) return true

    const rl = checkRateLimit(adminRateLimits, req, ADMIN_RATE_LIMIT_MAX)
    if (!rl.allowed) {
      sendRateLimited(rl.retryAfterSec)
      return false
    }

    const challengeHeaders = {
      'WWW-Authenticate': 'Basic realm="LessPhone Feedback Admin", charset="UTF-8"',
      'Vary': 'Authorization',
    }
    if (isHtml) {
      res.writeHead(401, {
        ...SAFE_HEADERS,
        ...challengeHeaders,
        'Content-Type': 'text/plain; charset=utf-8',
        'Cache-Control': 'no-store',
      })
      res.end(req.method === 'HEAD' ? undefined : 'Authentication required.')
    } else {
      sendJson(res, 401, { error: 'Unauthorized' }, challengeHeaders)
    }
    return false
  }

  function parseSubmission(raw) {
    let body
    try {
      body = JSON.parse(raw || '{}')
    } catch {
      return { ok: false, error: 'Invalid JSON body' }
    }
    if (!isPlainObject(body)) {
      return { ok: false, error: 'Request body must be a JSON object' }
    }

    for (const field of ['id', 'editToken', 'tester', 'engine', 'screen', 'appVersion', 'buildSha']) {
      if (body[field] !== undefined && body[field] !== null && typeof body[field] !== 'string') {
        return { ok: false, error: `Invalid ${field}` }
      }
    }
    if (body.submitted !== undefined && typeof body.submitted !== 'boolean') {
      return { ok: false, error: 'Invalid submitted flag' }
    }
    if (body.entries !== undefined && !isPlainObject(body.entries)) {
      return { ok: false, error: 'Invalid entries' }
    }

    const id = typeof body.id === 'string' ? body.id.trim() : ''
    const editToken = typeof body.editToken === 'string' ? body.editToken.trim() : ''
    if (id.length > 128) return { ok: false, status: 400, error: 'Invalid id: too long' }
    if (editToken.length > 128) return { ok: false, status: 400, error: 'Invalid editToken: too long' }

    const tester = typeof body.tester === 'string' ? body.tester.trim() : ''
    if (tester.length > MAX_TESTER_CHARS) {
      return { ok: false, status: 400, error: `Name is too long (max ${MAX_TESTER_CHARS} characters).` }
    }

    const metaFields = {}
    for (const field of ['engine', 'screen', 'appVersion', 'buildSha']) {
      const val = typeof body[field] === 'string' ? body[field].trim() : ''
      if (val.length > MAX_META_CHARS) {
        return { ok: false, status: 400, error: `Invalid ${field}: too long (max ${MAX_META_CHARS} characters).` }
      }
      metaFields[field] = val
    }

    const entries = {}
    if (body.entries) {
      const pairs = Object.entries(body.entries)
      if (pairs.length > MAX_ENTRY_KEYS) {
        return { ok: false, status: 400, error: 'Too many feedback entries' }
      }
      let totalChars = 0
      for (const [k, v] of pairs) {
        if (typeof v !== 'string') {
          return { ok: false, status: 400, error: 'Entry values must be strings' }
        }
        const key = k.trim()
        if (!key || FORBIDDEN_ENTRY_KEYS.has(key)) continue
        if (key.length > MAX_TOPIC_CHARS) {
          return { ok: false, status: 400, error: `Topic name is too long (max ${MAX_TOPIC_CHARS} characters).` }
        }
        const val = v.trim()
        if (!val) continue
        if (val.length > MAX_NOTE_CHARS) {
          return {
            ok: false,
            status: 400,
            error: `Note for "${key}" is too long (max ${MAX_NOTE_CHARS} characters).`,
          }
        }
        totalChars += key.length + val.length
        if (totalChars > MAX_TOTAL_ENTRY_CHARS) {
          return {
            ok: false,
            status: 413,
            error: `Total notes exceed the ${MAX_TOTAL_ENTRY_CHARS}-character limit.`,
          }
        }
        entries[key] = val
      }
    }

    return {
      ok: true,
      data: {
        id,
        editToken,
        hasTester: body.tester !== undefined,
        tester,
        hasEngine: body.engine !== undefined,
        engine: metaFields.engine,
        hasScreen: body.screen !== undefined,
        screen: metaFields.screen,
        hasAppVersion: body.appVersion !== undefined,
        appVersion: metaFields.appVersion,
        hasBuildSha: body.buildSha !== undefined,
        buildSha: metaFields.buildSha,
        hasEntries: body.entries !== undefined,
        submitted: Boolean(body.submitted),
        entries,
      },
    }
  }

  async function serveStatic(req, res, rawPath) {
    let decoded
    try {
      decoded = decodeURIComponent(rawPath)
    } catch {
      res.writeHead(400, SAFE_HEADERS)
      return res.end('Bad request')
    }
    if (decoded.includes('\0') || decoded.includes('\\')) {
      res.writeHead(403, SAFE_HEADERS)
      return res.end('Forbidden')
    }

    const candidate = decoded === '/' ? '/index.html' : decoded
    const filePath = path.resolve(PUBLIC_DIR, '.' + (candidate.startsWith('/') ? candidate : '/' + candidate))
    if (filePath !== PUBLIC_DIR && !filePath.startsWith(PUBLIC_DIR + path.sep)) {
      res.writeHead(403, SAFE_HEADERS)
      return res.end('Forbidden')
    }

    let target = filePath
    try {
      const st = await fsp.stat(target)
      if (st.isDirectory()) target = path.join(target, 'index.html')
    } catch {
      res.writeHead(404, SAFE_HEADERS)
      return res.end('Not found')
    }

    let realPublicDir
    let realTarget
    try {
      realPublicDir = await fsp.realpath(PUBLIC_DIR)
      realTarget = await fsp.realpath(target)
    } catch {
      res.writeHead(404, SAFE_HEADERS)
      return res.end('Not found')
    }
    if (realTarget !== realPublicDir && !realTarget.startsWith(realPublicDir + path.sep)) {
      res.writeHead(403, SAFE_HEADERS)
      return res.end('Forbidden')
    }

    let stat
    try {
      stat = await fsp.stat(realTarget)
      if (!stat.isFile()) {
        res.writeHead(404, SAFE_HEADERS)
        return res.end('Not found')
      }
    } catch {
      res.writeHead(404, SAFE_HEADERS)
      return res.end('Not found')
    }

    const ext = path.extname(realTarget).toLowerCase()
    const contentType = MIME[ext] || 'application/octet-stream'
    const acceptsGzip = (req.headers['accept-encoding'] || '').includes('gzip')
    const gzPath = realTarget + '.gz'
    let useGz = false
    if (acceptsGzip) {
      try {
        const realGz = await fsp.realpath(gzPath)
        if (realGz.startsWith(realPublicDir + path.sep)) {
          const gzStat = await fsp.stat(realGz)
          if (gzStat.isFile()) {
            useGz = true
            stat = gzStat
          }
        }
      } catch {}
    }

    const sendPath = useGz ? gzPath : realTarget
    const isVolatile = ext === '.html' || ext === '.js' || ext === '.mjs' || ext === '.css'
    const etag = `"${stat.size.toString(16)}-${Math.floor(stat.mtimeMs).toString(16)}${useGz ? '-gz' : ''}"`
    const headers = {
      ...SAFE_HEADERS,
      'Content-Type': contentType,
      'Vary': 'Accept-Encoding',
      'ETag': etag,
      'Last-Modified': stat.mtime.toUTCString(),
      'Cache-Control': isVolatile ? 'no-cache' : 'public, max-age=3600',
    }
    if (useGz) headers['Content-Encoding'] = 'gzip'

    const inm = req.headers['if-none-match']
    if (typeof inm === 'string' && inm.split(',').some(t => t.trim().replace(/^W\//, '') === etag)) {
      res.writeHead(304, headers)
      return res.end()
    }

    headers['Content-Length'] = stat.size
    res.writeHead(200, headers)
    if (req.method === 'HEAD') return res.end()
    const stream = createReadStream(sendPath)
    pipeline(stream, res, err => {
      if (err && err.code !== 'ERR_STREAM_PREMATURE_CLOSE' && err.code !== 'EPIPE' && err.code !== 'ECONNRESET') {
        console.error('Static file stream error:', err)
      }
    })
  }

  const server = http.createServer(async (req, res) => {
    try {
      const p = extractRawPath(req.url)
      if (!p) {
        return sendJson(res, 400, { error: 'Bad request' })
      }

      if (p === '/api/feedback' && req.method === 'GET') {
        if (!requireAdmin(req, res)) return
        const list = await readFeedback()
        return sendJson(res, 200, list.map(toAdminRecord), { Vary: 'Authorization' })
      }

      if (p === '/api/feedback' && req.method === 'POST') {
        let raw
        try {
          raw = await readBody(req)
        } catch (err) {
          if (err?.statusCode === 413) {
            const rl = checkRateLimit(editRateLimits, req, EDIT_RATE_LIMIT_MAX)
            if (!rl.allowed) {
              return sendJson(
                res,
                429,
                { error: 'Too many requests. Please try again shortly.' },
                { 'Retry-After': String(rl.retryAfterSec), Connection: 'close' }
              )
            }
            return sendJson(res, 413, { error: 'Payload too large' }, { Connection: 'close' })
          }
          throw err
        }

        const parsed = parseSubmission(raw)
        if (!parsed.ok) {
          const rl = checkRateLimit(editRateLimits, req, EDIT_RATE_LIMIT_MAX)
          if (!rl.allowed) {
            return sendJson(
              res,
              429,
              { error: 'Too many requests. Please try again shortly.' },
              { 'Retry-After': String(rl.retryAfterSec) }
            )
          }
          return sendJson(res, parsed.status || 400, { error: parsed.error })
        }

        const input = parsed.data
        if (!input.id && Object.keys(input.entries).length === 0 && !input.tester) {
          const rl = checkRateLimit(createRateLimits, req, CREATE_RATE_LIMIT_MAX)
          if (!rl.allowed) {
            return sendJson(
              res,
              429,
              { error: 'Too many requests. Please try again shortly.' },
              { 'Retry-After': String(rl.retryAfterSec) }
            )
          }
          return sendJson(res, 400, { error: 'Feedback submission must include at least one note or tester name.' })
        }

        const rl = input.id
          ? checkRateLimit(editRateLimits, req, EDIT_RATE_LIMIT_MAX)
          : checkRateLimit(createRateLimits, req, CREATE_RATE_LIMIT_MAX)
        if (!rl.allowed) {
          return sendJson(
            res,
            429,
            { error: 'Too many requests. Please try again shortly.' },
            { 'Retry-After': String(rl.retryAfterSec) }
          )
        }

        const now = new Date().toISOString()
        const userAgent = String(req.headers['user-agent'] || '').slice(0, 400)

        const result = await mutateFeedback(list => {
          if (input.id) {
            const existingIndex = list.findIndex(x => x.id === input.id)
            if (existingIndex < 0) {
              return { write: false, value: { status: 403, body: { error: 'Forbidden' } } }
            }
            const prev = list[existingIndex]
            if (!prev.editTokenHash || !input.editToken || !hashesEqual(prev.editTokenHash, sha256Hex(input.editToken))) {
              return { write: false, value: { status: 403, body: { error: 'Forbidden' } } }
            }
            const nextEntries = input.hasEntries ? input.entries : (isPlainObject(prev.entries) ? prev.entries : {})
            const record = {
              id: prev.id,
              editTokenHash: prev.editTokenHash,
              tester: input.hasTester ? input.tester : String(prev.tester || ''),
              createdAt: prev.createdAt || now,
              updatedAt: now,
              userAgent,
              engine: input.hasEngine ? input.engine : String(prev.engine || ''),
              screen: input.hasScreen ? input.screen : String(prev.screen || ''),
              appVersion: input.hasAppVersion ? input.appVersion : String(prev.appVersion || ''),
              buildSha: input.hasBuildSha ? input.buildSha : String(prev.buildSha || ''),
              submitted: Boolean(input.submitted || prev.submitted),
              entries: nextEntries,
            }
            list.splice(existingIndex, 1)
            list.unshift(record)
            return {
              write: true,
              value: {
                status: 200,
                body: { ok: true, id: record.id, updatedAt: now, count: Object.keys(nextEntries).length },
              },
            }
          }

          if (list.length >= MAX_ENTRIES) {
            return { write: false, value: { status: 503, body: { error: 'Feedback storage is full' } } }
          }

          const newId = crypto.randomUUID()
          const newEditToken = crypto.randomBytes(24).toString('base64url')
          const record = {
            id: newId,
            editTokenHash: sha256Hex(newEditToken),
            tester: input.tester,
            createdAt: now,
            updatedAt: now,
            userAgent,
            engine: input.engine,
            screen: input.screen,
            appVersion: input.appVersion,
            buildSha: input.buildSha,
            submitted: input.submitted,
            entries: input.entries,
          }
          list.unshift(record)
          return {
            write: true,
            value: {
              status: 201,
              body: {
                ok: true,
                id: newId,
                editToken: newEditToken,
                updatedAt: now,
                count: Object.keys(input.entries).length,
              },
            },
          }
        })

        return sendJson(res, result.status, result.body)
      }

      if (p.startsWith('/api/feedback/') && req.method === 'DELETE') {
        const rawEditToken = req.headers['x-edit-token']
        const editToken = typeof rawEditToken === 'string' ? rawEditToken.trim() : ''

        if (editToken) {
          const rl = checkRateLimit(editRateLimits, req, EDIT_RATE_LIMIT_MAX)
          if (!rl.allowed) {
            return sendJson(
              res,
              429,
              { error: 'Too many requests. Please try again shortly.' },
              { 'Retry-After': String(rl.retryAfterSec) }
            )
          }
          if (editToken.length > 128) {
            return sendJson(res, 400, { error: 'Invalid edit token' })
          }
          let id
          try {
            id = decodeURIComponent(p.slice('/api/feedback/'.length))
          } catch {
            return sendJson(res, 400, { error: 'Invalid feedback id' })
          }
          if (!id) {
            return sendJson(res, 400, { error: 'Missing feedback id' })
          }
          const outcome = await mutateFeedback(list => {
            const idx = list.findIndex(x => x.id === id)
            if (idx < 0) {
              return { write: false, value: { status: 403, body: { error: 'Forbidden' } } }
            }
            const prev = list[idx]
            if (!prev.editTokenHash || !hashesEqual(prev.editTokenHash, sha256Hex(editToken))) {
              return { write: false, value: { status: 403, body: { error: 'Forbidden' } } }
            }
            const next = list.slice(0, idx).concat(list.slice(idx + 1))
            return { write: true, list: next, value: { status: 200, body: { ok: true, deleted: true } } }
          })
          return sendJson(res, outcome.status, outcome.body)
        }

        if (!requireAdmin(req, res)) return
        let id
        try {
          id = decodeURIComponent(p.slice('/api/feedback/'.length))
        } catch {
          return sendJson(res, 400, { error: 'Invalid feedback id' }, { Vary: 'Authorization' })
        }
        if (!id) {
          return sendJson(res, 400, { error: 'Missing feedback id' }, { Vary: 'Authorization' })
        }
        const deleted = await mutateFeedback(list => {
          const next = list.filter(x => x.id !== id)
          if (next.length === list.length) {
            return { write: false, value: false }
          }
          return { write: true, list: next, value: true }
        })
        if (!deleted) {
          return sendJson(res, 404, { error: 'Not found' }, { Vary: 'Authorization' })
        }
        return sendJson(res, 200, { ok: true }, { Vary: 'Authorization' })
      }

      if (p === '/feedback' && (req.method === 'GET' || req.method === 'HEAD')) {
        if (!requireAdmin(req, res, { isHtml: true })) return
        const list = await readFeedback()
        const nonce = crypto.randomBytes(16).toString('base64')
        const html = renderFeedbackPage(list.map(toAdminRecord), nonce)
        res.writeHead(200, {
          ...SAFE_HEADERS,
          'Content-Type': 'text/html; charset=utf-8',
          'Cache-Control': 'no-store',
          'Vary': 'Authorization',
          'X-Frame-Options': 'DENY',
          'Content-Security-Policy': `default-src 'none'; style-src 'unsafe-inline'; script-src 'nonce-${nonce}'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'`,
        })
        return res.end(req.method === 'HEAD' ? undefined : html)
      }

      if (req.method === 'GET' || req.method === 'HEAD') {
        return await serveStatic(req, res, p)
      }

      res.writeHead(405, SAFE_HEADERS)
      res.end('Method not allowed')
    } catch (err) {
      console.error(err)
      if (!res.headersSent) {
        const status = err?.statusCode === 503 ? 503 : 500
        const msg = status === 503 ? 'Feedback storage unavailable' : 'Internal server error'
        sendJson(res, status, { error: msg })
      }
    }
  })

  server.on('close', () => {
    clearInterval(sweepTimer)
  })
  server._rateLimits = createRateLimits
  server._editRateLimits = editRateLimits

  ensureDataDir().catch(() => {})
  return server
}

const isMain = process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)
if (isMain) {
  const PORT = Number(process.env.PORT || 8080)
  const PUBLIC_DIR = path.resolve(process.env.PUBLIC_DIR || path.join(__dirname, 'public'))
  const DATA_DIR = path.resolve(process.env.DATA_DIR || '/data')
  const server = createServer({ publicDir: PUBLIC_DIR, dataDir: DATA_DIR })
  server.listen(PORT, '0.0.0.0', () => {
    const authConfigured = Boolean((process.env.FEEDBACK_ADMIN_TOKEN || '').trim())
    console.log(
      `LessPhone beta server listening on :${PORT} (public=${PUBLIC_DIR}, data=${DATA_DIR}, adminAuth=${authConfigured ? 'enabled' : 'disabled/fail-closed'})`
    )
  })
  let shuttingDown = false
  const shutdown = () => {
    if (shuttingDown) return
    shuttingDown = true
    server.close(() => process.exit(0))
    setTimeout(() => process.exit(0), 5000).unref()
  }
  process.on('SIGTERM', shutdown)
  process.on('SIGINT', shutdown)
}
