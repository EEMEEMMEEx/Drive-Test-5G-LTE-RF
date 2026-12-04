// Cloudflare Worker: server-side Google Drive upload proxy + Active QoS test endpoints.
// The Google credential (refresh token) lives only in Worker secrets; the Android app never holds one.
// Secrets: GOOGLE_CLIENT_ID, GOOGLE_CLIENT_SECRET, GOOGLE_REFRESH_TOKEN, APP_AUTH_TOKEN, GDRIVE_FOLDER_ID (optional)

const DRIVE_UPLOAD_URL = 'https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id'
const TOKEN_URL = 'https://oauth2.googleapis.com/token'
const UPLOAD_PATH = '/api/drive-upload'
const QOS_PING_PATH = '/api/qos/ping'
const QOS_DOWNLOAD_PATH = '/api/qos/download'
const QOS_UPLOAD_PATH = '/api/qos/upload'

const QOS_MIN_BYTES = 1024
const QOS_DEFAULT_DOWNLOAD_BYTES = 2 * 1024 * 1024 // 2 MB
const QOS_MAX_BYTES = 16 * 1024 * 1024 // 16 MB
const QOS_CHUNK_BYTES = 64 * 1024 // 64 KB

const QOS_CHUNK_TEMPLATE = (() => {
  const buf = new Uint8Array(QOS_CHUNK_BYTES)
  let x = 0x9e3779b9
  for (let i = 0; i < buf.length; i += 1) {
    x = (Math.imul(x ^ (x >>> 15), 0x85ebca6b) + i) >>> 0
    buf[i] = x & 0xff
  }
  return buf
})()

function jsonResponse(body, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      'content-type': 'application/json; charset=utf-8',
      ...extraHeaders,
    },
  })
}

function qosNoStoreHeaders(extraHeaders = {}) {
  return {
    'cache-control': 'no-store, no-cache, must-revalidate',
    pragma: 'no-cache',
    ...extraHeaders,
  }
}

function verifyOptionalQosAuth(request, env) {
  if (!env || !env.APP_AUTH_TOKEN) return null
  const given = request.headers.get('x-app-auth') || ''
  if (!constantTimeEqual(given, env.APP_AUTH_TOKEN)) {
    return jsonResponse({ error: 'unauthorized' }, 401, qosNoStoreHeaders())
  }
  return null
}

function parseQosDownloadBytes(rawParam) {
  if (rawParam == null || rawParam === '') return QOS_DEFAULT_DOWNLOAD_BYTES
  const parsed = Number.parseInt(String(rawParam), 10)
  if (!Number.isFinite(parsed) || parsed <= 0) return QOS_DEFAULT_DOWNLOAD_BYTES
  return Math.min(QOS_MAX_BYTES, Math.max(QOS_MIN_BYTES, parsed))
}

function handleQosPing(request, env) {
  if (request.method !== 'GET' && request.method !== 'HEAD') {
    return jsonResponse({ error: 'method not allowed' }, 405, qosNoStoreHeaders())
  }
  const authErr = verifyOptionalQosAuth(request, env)
  if (authErr) return authErr

  const headers = qosNoStoreHeaders({ 'content-type': 'application/json; charset=utf-8' })
  if (request.method === 'HEAD') {
    return new Response(null, { status: 200, headers })
  }
  return jsonResponse({ ok: true, serverTs: Date.now() }, 200, qosNoStoreHeaders())
}

function handleQosDownload(request, env, url) {
  if (request.method !== 'GET' && request.method !== 'HEAD') {
    return jsonResponse({ error: 'method not allowed' }, 405, qosNoStoreHeaders())
  }
  const authErr = verifyOptionalQosAuth(request, env)
  if (authErr) return authErr

  const totalBytes = parseQosDownloadBytes(url.searchParams.get('bytes'))
  const headers = qosNoStoreHeaders({
    'content-type': 'application/octet-stream',
    'content-length': String(totalBytes),
    'content-encoding': 'identity',
    'x-qos-bytes': String(totalBytes),
  })

  if (request.method === 'HEAD') {
    return new Response(null, { status: 200, headers })
  }

  let remaining = totalBytes
  const stream = new ReadableStream({
    pull(controller) {
      if (remaining <= 0) {
        controller.close()
        return
      }
      const nextLen = Math.min(QOS_CHUNK_BYTES, remaining)
      remaining -= nextLen
      if (nextLen === QOS_CHUNK_BYTES) {
        controller.enqueue(QOS_CHUNK_TEMPLATE)
      } else {
        controller.enqueue(QOS_CHUNK_TEMPLATE.subarray(0, nextLen))
      }
    },
  })

  return new Response(stream, { status: 200, headers })
}

async function handleQosUpload(request, env) {
  if (request.method !== 'POST') {
    return jsonResponse({ error: 'method not allowed' }, 405, qosNoStoreHeaders())
  }
  const authErr = verifyOptionalQosAuth(request, env)
  if (authErr) return authErr

  const contentLengthHeader = request.headers.get('content-length')
  if (contentLengthHeader != null && contentLengthHeader !== '') {
    const declared = Number.parseInt(contentLengthHeader, 10)
    if (Number.isFinite(declared) && declared > QOS_MAX_BYTES) {
      return jsonResponse(
        { error: 'payload too large', maxBytes: QOS_MAX_BYTES },
        413,
        qosNoStoreHeaders(),
      )
    }
  }

  const startedAt = Date.now()
  let receivedBytes = 0

  if (request.body) {
    const reader = request.body.getReader()
    try {
      while (true) {
        const { done, value } = await reader.read()
        if (done) break
        if (value) {
          receivedBytes += value.byteLength
          if (receivedBytes > QOS_MAX_BYTES) {
            try {
              await reader.cancel()
            } catch {
              // ignore cancel error
            }
            return jsonResponse(
              { error: 'payload too large', maxBytes: QOS_MAX_BYTES },
              413,
              qosNoStoreHeaders(),
            )
          }
        }
      }
    } finally {
      reader.releaseLock()
    }
  }

  const durationMs = Math.max(1, Date.now() - startedAt)
  return jsonResponse(
    {
      ok: true,
      receivedBytes,
      durationMs,
      serverTs: Date.now(),
    },
    200,
    qosNoStoreHeaders(),
  )
}

function constantTimeEqual(a, b) {
  const enc = new TextEncoder()
  const left = enc.encode(a)
  const right = enc.encode(b)
  if (left.length !== right.length) return false
  let diff = 0
  for (let i = 0; i < left.length; i += 1) diff |= left[i] ^ right[i]
  return diff === 0
}

async function getAccessToken(env) {
  const body = new URLSearchParams({
    client_id: env.GOOGLE_CLIENT_ID,
    client_secret: env.GOOGLE_CLIENT_SECRET,
    refresh_token: env.GOOGLE_REFRESH_TOKEN,
    grant_type: 'refresh_token',
  })
  const res = await fetch(TOKEN_URL, {
    method: 'POST',
    headers: { 'content-type': 'application/x-www-form-urlencoded' },
    body,
  })
  if (!res.ok) throw new Error(`token exchange failed (HTTP ${res.status})`)
  const data = await res.json()
  if (!data.access_token) throw new Error('token exchange returned no access_token')
  return data.access_token
}

async function uploadFile(request, env) {
  const form = await request.formData()
  const file = form.get('file')
  if (!file || typeof file === 'string') return jsonResponse({ error: 'file part required' }, 400)

  const name = (form.get('name') || file.name || 'upload.bin').toString()
  const mimeType = file.type || 'application/octet-stream'
  const folderId = (form.get('folderId') || env.GDRIVE_FOLDER_ID || '').toString()

  const accessToken = await getAccessToken(env)
  const boundary = `dt_${crypto.randomUUID()}`
  const metadata = JSON.stringify({
    name,
    ...(folderId ? { parents: [folderId] } : {}),
  })
  const head =
    `--${boundary}\r\n` +
    'Content-Type: application/json; charset=UTF-8\r\n\r\n' +
    `${metadata}\r\n` +
    `--${boundary}\r\n` +
    `Content-Type: ${mimeType}\r\n\r\n`
  const tail = `\r\n--${boundary}--\r\n`
  const payload = new Blob([head, await file.arrayBuffer(), tail])

  const res = await fetch(DRIVE_UPLOAD_URL, {
    method: 'POST',
    headers: {
      authorization: `Bearer ${accessToken}`,
      'content-type': `multipart/related; boundary=${boundary}`,
    },
    body: payload,
  })

  const text = await res.text()
  if (!res.ok) return jsonResponse({ error: 'drive upload failed', detail: text }, 502)

  let id = ''
  try {
    id = JSON.parse(text).id || ''
  } catch {
    id = ''
  }
  return jsonResponse({ id })
}

async function serveDashboardAsset(request, env, pathname) {
  const response = await env.ASSETS.fetch(request)
  if (pathname === '/sw.js') {
    const headers = new Headers(response.headers)
    headers.set('content-type', 'application/javascript; charset=utf-8')
    headers.set('cache-control', 'no-cache, no-store, must-revalidate')
    headers.set('service-worker-allowed', '/')
    return new Response(response.body, {
      status: response.status,
      statusText: response.statusText,
      headers,
    })
  }
  if (pathname.endsWith('.webmanifest')) {
    const headers = new Headers(response.headers)
    headers.set('content-type', 'application/manifest+json; charset=utf-8')
    headers.set('cache-control', 'public, max-age=3600')
    return new Response(response.body, {
      status: response.status,
      statusText: response.statusText,
      headers,
    })
  }
  return response
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url)

    if (url.pathname === QOS_PING_PATH) return handleQosPing(request, env)
    if (url.pathname === QOS_DOWNLOAD_PATH) return handleQosDownload(request, env, url)
    if (url.pathname === QOS_UPLOAD_PATH) return handleQosUpload(request, env)

    if (url.pathname !== UPLOAD_PATH) return serveDashboardAsset(request, env, url.pathname)

    if (request.method !== 'POST') return jsonResponse({ error: 'method not allowed' }, 405)
    if (!env.APP_AUTH_TOKEN || !env.GOOGLE_REFRESH_TOKEN || !env.GOOGLE_CLIENT_ID) {
      return jsonResponse({ error: 'server not configured' }, 500)
    }

    const given = request.headers.get('x-app-auth') || ''
    if (!constantTimeEqual(given, env.APP_AUTH_TOKEN)) {
      return jsonResponse({ error: 'unauthorized' }, 401)
    }

    try {
      return await uploadFile(request, env)
    } catch (err) {
      return jsonResponse({ error: 'upload failed', detail: String(err && err.message ? err.message : err) }, 502)
    }
  },
}