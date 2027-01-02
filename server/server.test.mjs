import test from 'node:test'
import assert from 'node:assert/strict'
import http from 'node:http'
import fsp from 'node:fs/promises'
import os from 'node:os'
import path from 'node:path'
import { createWaitlistServer } from './server.mjs'

async function makeTempEnv() {
  const root = await fsp.mkdtemp(path.join(os.tmpdir(), 'lessphone-waitlist-test-'))
  const siteRoot = path.join(root, 'public')
  const dataDir = path.join(root, 'data')
  await fsp.mkdir(siteRoot, { recursive: true })
  await fsp.mkdir(dataDir, { recursive: true })
  await fsp.writeFile(path.join(siteRoot, 'index.html'), '<h1>LessPhone</h1>', 'utf8')
  return {
    siteRoot,
    dataDir,
    cleanup: () => fsp.rm(root, { recursive: true, force: true }),
  }
}

function postForm(port, reqPath, email, ip) {
  const body = new URLSearchParams({ email }).toString()
  return new Promise((resolve, reject) => {
    const req = http.request(
      {
        host: '127.0.0.1',
        port,
        method: 'POST',
        path: reqPath,
        headers: {
          'Content-Type': 'application/x-www-form-urlencoded',
          'Content-Length': Buffer.byteLength(body),
          'Accept': 'application/json',
          'X-Forwarded-For': ip,
        },
      },
      res => {
        const chunks = []
        res.on('data', c => chunks.push(c))
        res.on('end', () => {
          const text = Buffer.concat(chunks).toString('utf8')
          resolve({ status: res.statusCode, json: JSON.parse(text) })
        })
      }
    )
    req.on('error', reject)
    req.write(body)
    req.end()
  })
}

test('waitlist server rate limits per IP and bounds the tries map size', async () => {
  const env = await makeTempEnv()
  const server = createWaitlistServer({
    siteRoot: env.siteRoot,
    dataDir: env.dataDir,
    perHour: 2,
    maxTriesKeys: 5,
    windowMs: 60_000,
  })
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve))
  const { port } = server.address()

  try {
    // 2 requests from same IP succeed, 3rd returns 429
    const r1 = await postForm(port, '/signup', 'alice@example.com', '198.51.100.1')
    assert.equal(r1.status, 200)
    const r2 = await postForm(port, '/leave', 'alice@example.com', '198.51.100.1')
    assert.equal(r2.status, 200)
    const r3 = await postForm(port, '/signup', 'alice@example.com', '198.51.100.1')
    assert.equal(r3.status, 429)

    // Many distinct IPs never grow tries map past maxTriesKeys=5
    for (let i = 2; i <= 15; i++) {
      const r = await postForm(port, '/signup', `user${i}@example.com`, `198.51.100.${i}`)
      assert.equal(r.status, 200)
      assert.ok(server._tries.size <= 5, `Expected tries.size <= 5, got ${server._tries.size}`)
    }
    assert.equal(server._tries.size, 5)
  } finally {
    await new Promise(resolve => server.close(resolve))
    await env.cleanup()
  }
})

test('waitlist server returns 413 cleanly on oversized POST payloads and creates missing data directory', async () => {
  const env = await makeTempEnv()
  const missingDataDir = path.join(env.dataDir, 'nested', 'missing')
  const server = createWaitlistServer({
    siteRoot: env.siteRoot,
    dataDir: missingDataDir,
    perHour: 10,
  })
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve))
  const { port } = server.address()

  try {
    const oversized = await postForm(port, '/signup', 'a'.repeat(2500) + '@example.com', '198.51.100.50')
    assert.equal(oversized.status, 413)

    const valid = await postForm(port, '/signup', 'new@example.com', '198.51.100.51')
    assert.equal(valid.status, 200)
    await fsp.access(path.join(missingDataDir, 'signups.txt'))
  } finally {
    await new Promise(resolve => server.close(resolve))
    await env.cleanup()
  }
})
