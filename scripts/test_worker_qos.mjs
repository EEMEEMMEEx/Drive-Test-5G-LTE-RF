import assert from 'node:assert/strict'
import worker from '../worker/drive-upload.js'

const MOCK_ENV = {
  APP_AUTH_TOKEN: 'test-secret-token-123',
  ASSETS: {
    async fetch() {
      return new Response('asset-ok', { status: 200 })
    },
  },
}

async function runTests() {
  let passed = 0
  const test = async (name, fn) => {
    await fn()
    passed += 1
    console.log(`PASS: ${name}`)
  }

  await test('GET /api/qos/ping rejects missing/invalid auth when APP_AUTH_TOKEN is set', async () => {
    const res1 = await worker.fetch(new Request('https://drivetest-noc.example/api/qos/ping'), MOCK_ENV)
    assert.equal(res1.status, 401)

    const res2 = await worker.fetch(
      new Request('https://drivetest-noc.example/api/qos/ping', {
        headers: { 'x-app-auth': 'wrong-token' },
      }),
      MOCK_ENV,
    )
    assert.equal(res2.status, 401)
  })

  await test('GET and HEAD /api/qos/ping succeed with valid auth and no-store header', async () => {
    const res = await worker.fetch(
      new Request('https://drivetest-noc.example/api/qos/ping', {
        headers: { 'x-app-auth': MOCK_ENV.APP_AUTH_TOKEN },
      }),
      MOCK_ENV,
    )
    assert.equal(res.status, 200)
    assert.match(res.headers.get('cache-control') || '', /no-store/)
    const body = await res.json()
    assert.equal(body.ok, true)
    assert.equal(typeof body.serverTs, 'number')

    const headRes = await worker.fetch(
      new Request('https://drivetest-noc.example/api/qos/ping', {
        method: 'HEAD',
        headers: { 'x-app-auth': MOCK_ENV.APP_AUTH_TOKEN },
      }),
      MOCK_ENV,
    )
    assert.equal(headRes.status, 200)
    assert.equal(await headRes.text(), '')
  })

  await test('GET /api/qos/ping allows unauthenticated access when APP_AUTH_TOKEN is unset', async () => {
    const res = await worker.fetch(
      new Request('https://drivetest-noc.example/api/qos/ping'),
      { ASSETS: MOCK_ENV.ASSETS },
    )
    assert.equal(res.status, 200)
    const body = await res.json()
    assert.equal(body.ok, true)
  })

  await test('POST /api/qos/ping returns 405 Method Not Allowed', async () => {
    const res = await worker.fetch(
      new Request('https://drivetest-noc.example/api/qos/ping', {
        method: 'POST',
        headers: { 'x-app-auth': MOCK_ENV.APP_AUTH_TOKEN },
      }),
      MOCK_ENV,
    )
    assert.equal(res.status, 405)
  })

  await test('GET /api/qos/download streams exact requested byte count and clamps bounds', async () => {
    const resExact = await worker.fetch(
      new Request('https://drivetest-noc.example/api/qos/download?bytes=150000', {
        headers: { 'x-app-auth': MOCK_ENV.APP_AUTH_TOKEN },
      }),
      MOCK_ENV,
    )
    assert.equal(resExact.status, 200)
    assert.equal(resExact.headers.get('content-length'), '150000')
    assert.match(resExact.headers.get('cache-control') || '', /no-store/)
    const bufExact = await resExact.arrayBuffer()
    assert.equal(bufExact.byteLength, 150000)

    const resMin = await worker.fetch(
      new Request('https://drivetest-noc.example/api/qos/download?bytes=10', {
        headers: { 'x-app-auth': MOCK_ENV.APP_AUTH_TOKEN },
      }),
      MOCK_ENV,
    )
    assert.equal(resMin.status, 200)
    assert.equal((await resMin.arrayBuffer()).byteLength, 1024)

    const resMaxHead = await worker.fetch(
      new Request('https://drivetest-noc.example/api/qos/download?bytes=999999999', {
        method: 'HEAD',
        headers: { 'x-app-auth': MOCK_ENV.APP_AUTH_TOKEN },
      }),
      MOCK_ENV,
    )
    assert.equal(resMaxHead.status, 200)
    assert.equal(resMaxHead.headers.get('content-length'), String(16 * 1024 * 1024))
  })

  await test('POST /api/qos/upload drains payload and reports receivedBytes and durationMs', async () => {
    const payload = new Uint8Array(262144)
    payload.fill(0x5a)
    const res = await worker.fetch(
      new Request('https://drivetest-noc.example/api/qos/upload', {
        method: 'POST',
        headers: {
          'x-app-auth': MOCK_ENV.APP_AUTH_TOKEN,
          'content-type': 'application/octet-stream',
        },
        body: payload,
      }),
      MOCK_ENV,
    )
    assert.equal(res.status, 200)
    const body = await res.json()
    assert.equal(body.ok, true)
    assert.equal(body.receivedBytes, 262144)
    assert.ok(typeof body.durationMs === 'number' && body.durationMs >= 1)
  })

  await test('POST /api/qos/upload returns 413 when payload exceeds 16 MB limit', async () => {
    const resHeader = await worker.fetch(
      new Request('https://drivetest-noc.example/api/qos/upload', {
        method: 'POST',
        headers: {
          'x-app-auth': MOCK_ENV.APP_AUTH_TOKEN,
          'content-length': String(16 * 1024 * 1024 + 1),
        },
        body: new Uint8Array(16),
      }),
      MOCK_ENV,
    )
    assert.equal(resHeader.status, 413)

    let chunksSent = 0
    const oversizeStream = new ReadableStream({
      pull(controller) {
        if (chunksSent >= 17) {
          controller.close()
          return
        }
        chunksSent += 1
        controller.enqueue(new Uint8Array(1024 * 1024))
      },
    })
    const resStream = await worker.fetch(
      new Request('https://drivetest-noc.example/api/qos/upload', {
        method: 'POST',
        headers: { 'x-app-auth': MOCK_ENV.APP_AUTH_TOKEN },
        body: oversizeStream,
        duplex: 'half',
      }),
      MOCK_ENV,
    )
    assert.equal(resStream.status, 413)
  })

  await test('Non-API paths still delegate to env.ASSETS', async () => {
    const res = await worker.fetch(new Request('https://drivetest-noc.example/index.html'), MOCK_ENV)
    assert.equal(res.status, 200)
    assert.equal(await res.text(), 'asset-ok')
  })

  console.log(`All ${passed} Worker Active QoS tests passed.`)
}

runTests().catch((err) => {
  console.error(err)
  process.exit(1)
})
