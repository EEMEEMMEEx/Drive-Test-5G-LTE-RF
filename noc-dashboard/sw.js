/**
 * NOC Dashboard Service Worker — Drive Test LTE/5G v1.20.1 (PWA 2.0)
 *
 * Caching Architecture:
 * - App Shell (`noc-shell-v1.20.1`): Precached static assets + Stale-While-Revalidate
 * - Navigation & `env.js`: Network-First with Navigation Preload & offline fallback
 * - Map Tiles (`noc-tiles-v1`): Cache-First with bounded LRU eviction (max 250 tiles)
 * - Firebase RTDB GET (`noc-api-v1`): Network-First with offline snapshot cache (token stripped from cache key)
 * - CDN (`noc-cdn-v1`): Stale-While-Revalidate for Leaflet & Google Fonts (max 80 entries)
 */

'use strict';

const CACHE_VERSION = 'v1.20.1';
const SHELL_CACHE = `noc-shell-${CACHE_VERSION}`;
const CDN_CACHE = 'noc-cdn-v1';
const TILES_CACHE = 'noc-tiles-v1';
const API_CACHE = 'noc-api-v1';

const MAX_TILE_ENTRIES = 250;
const MAX_CDN_ENTRIES = 80;
const MAX_API_ENTRIES = 40;

const PRECACHE_ASSETS = [
  './',
  './index.html',
  './styles.css',
  './app.js',
  './backup-export.js',
  './cell-sites.js',
  './kmz-export.js',
  './pdf-report.js',
  './rf-heatmap.js',
  './pwa.js',
  './env.js',
  './manifest.webmanifest',
  './offline.html',
  './icons/icon.svg',
  './icons/icon-192.png',
  './icons/icon-512.png',
  './icons/maskable-192.png',
  './icons/maskable-512.png',
  './icons/apple-touch-icon.png',
  './icons/favicon-32.png',
  './icons/favicon-64.png',
  './icons/shortcut-live.png',
  './icons/shortcut-playback.png',
  './icons/shortcut-heatmap.png'
];

const TILE_HOSTS = [
  'tile.openstreetmap.org',
  'basemaps.cartocdn.com',
  'tiles.stadiamaps.com'
];

const CDN_HOSTS = [
  'unpkg.com',
  'fonts.googleapis.com',
  'fonts.gstatic.com'
];

function isTileRequest(url) {
  return TILE_HOSTS.some((host) => url.hostname === host || url.hostname.endsWith(`.${host}`));
}

function isCdnRequest(url) {
  return CDN_HOSTS.some((host) => url.hostname === host || url.hostname.endsWith(`.${host}`));
}

function isFirebaseRtdbRequest(url) {
  return (
    (url.hostname.endsWith('.firebasedatabase.app') || url.hostname.endsWith('.firebaseio.com')) &&
    url.pathname.endsWith('.json')
  );
}

// Strip auth credentials before using a Firebase RTDB URL as a Cache Storage key.
function sanitizeApiCacheKey(url) {
  const clean = new URL(url.href);
  clean.searchParams.delete('auth');
  return clean.href;
}

async function trimCache(cacheName, maxEntries) {
  try {
    const cache = await caches.open(cacheName);
    const keys = await cache.keys();
    if (keys.length <= maxEntries) return;
    const excess = keys.length - maxEntries;
    for (let i = 0; i < excess; i++) {
      await cache.delete(keys[i]);
    }
  } catch (err) {
    // Non-fatal maintenance error
  }
}

async function handleNavigation(event) {
  const cache = await caches.open(SHELL_CACHE);
  try {
    const preloaded = await event.preloadResponse;
    if (preloaded && preloaded.ok) {
      cache.put('./index.html', preloaded.clone()).catch(() => {});
      return preloaded;
    }

    const networkResp = await fetch(event.request);
    if (networkResp && networkResp.ok) {
      cache.put('./index.html', networkResp.clone()).catch(() => {});
    }
    return networkResp;
  } catch (err) {
    const cachedApp = (await cache.match('./index.html')) || (await cache.match('./'));
    if (cachedApp) return cachedApp;
    const offlinePage = await cache.match('./offline.html');
    if (offlinePage) return offlinePage;
    return new Response('NOC Dashboard Offline', {
      status: 503,
      headers: { 'Content-Type': 'text/plain; charset=utf-8' }
    });
  }
}

async function networkFirst(request, cacheName, { cacheKey = request, maxEntries = 0, tagCached = false } = {}) {
  const cache = await caches.open(cacheName);
  try {
    const networkResp = await fetch(request);
    if (networkResp && (networkResp.ok || networkResp.type === 'opaque')) {
      cache.put(cacheKey, networkResp.clone()).catch(() => {});
      if (maxEntries > 0) trimCache(cacheName, maxEntries);
    }
    return networkResp;
  } catch (err) {
    const cached = await cache.match(cacheKey);
    if (cached) {
      if (tagCached && cached.type !== 'opaque') {
        const headers = new Headers(cached.headers);
        headers.set('X-NOC-Cache', 'HIT');
        return new Response(cached.body, {
          status: cached.status,
          statusText: cached.statusText,
          headers
        });
      }
      return cached;
    }
    throw err;
  }
}

async function staleWhileRevalidate(request, cacheName, maxEntries = 0) {
  const cache = await caches.open(cacheName);
  const cached = await cache.match(request);

  const networkPromise = fetch(request)
    .then((resp) => {
      if (resp && (resp.ok || resp.type === 'opaque')) {
        cache.put(request, resp.clone()).catch(() => {});
        if (maxEntries > 0) trimCache(cacheName, maxEntries);
      }
      return resp;
    })
    .catch(() => null);

  if (cached) return cached;
  const fresh = await networkPromise;
  if (fresh) return fresh;
  return new Response('', { status: 504, statusText: 'Gateway Timeout' });
}

async function cacheFirstTiles(request) {
  const cache = await caches.open(TILES_CACHE);
  const cached = await cache.match(request);
  if (cached) return cached;

  try {
    const networkResp = await fetch(request);
    if (networkResp && (networkResp.ok || networkResp.type === 'opaque')) {
      cache.put(request, networkResp.clone()).catch(() => {});
      trimCache(TILES_CACHE, MAX_TILE_ENTRIES);
    }
    return networkResp;
  } catch (err) {
    return new Response('', { status: 504, statusText: 'Tile Unavailable Offline' });
  }
}

self.addEventListener('install', (event) => {
  event.waitUntil(
    (async () => {
      const cache = await caches.open(SHELL_CACHE);
      await Promise.allSettled(
        PRECACHE_ASSETS.map(async (assetUrl) => {
          const req = new Request(assetUrl, { cache: 'reload' });
          const resp = await fetch(req);
          if (resp.ok) {
            await cache.put(assetUrl, resp);
          }
        })
      );
      // Activate immediately only on initial install; upgrades wait for user confirmation via SKIP_WAITING.
      if (!self.registration.active) {
        await self.skipWaiting();
      }
    })()
  );
});

self.addEventListener('activate', (event) => {
  event.waitUntil(
    (async () => {
      if (self.registration.navigationPreload) {
        try {
          await self.registration.navigationPreload.enable();
        } catch (err) {
          // Ignore if navigation preload is not permitted
        }
      }

      const keep = new Set([SHELL_CACHE, CDN_CACHE, TILES_CACHE, API_CACHE]);
      const keys = await caches.keys();
      await Promise.all(
        keys
          .filter((key) => !keep.has(key))
          .map((key) => caches.delete(key))
      );

      await self.clients.claim();
    })()
  );
});

self.addEventListener('fetch', (event) => {
  const { request } = event;
  if (request.method !== 'GET') return;

  let url;
  try {
    url = new URL(request.url);
  } catch {
    return;
  }

  if (url.protocol !== 'http:' && url.protocol !== 'https:') return;

  // Never cache server-side Worker API routes (e.g., /api/drive-upload)
  if (url.origin === self.location.origin && url.pathname.startsWith('/api/')) return;

  if (request.mode === 'navigate') {
    event.respondWith(handleNavigation(event));
    return;
  }

  if (url.origin === self.location.origin) {
    // Keep env.js fresh whenever online so Firebase target changes propagate immediately.
    if (url.pathname.endsWith('/env.js')) {
      event.respondWith(networkFirst(request, SHELL_CACHE));
      return;
    }
    event.respondWith(staleWhileRevalidate(request, SHELL_CACHE));
    return;
  }

  if (isFirebaseRtdbRequest(url)) {
    // Bypass snapshot cache for paginated backup export slices so large exports never evict offline snapshots.
    if (url.searchParams.has('orderBy') || url.searchParams.has('limitToFirst')) {
      return;
    }
    event.respondWith(
      networkFirst(request, API_CACHE, {
        cacheKey: sanitizeApiCacheKey(url),
        maxEntries: MAX_API_ENTRIES,
        tagCached: true
      })
    );
    return;
  }

  if (isTileRequest(url)) {
    event.respondWith(cacheFirstTiles(request));
    return;
  }

  if (isCdnRequest(url)) {
    event.respondWith(staleWhileRevalidate(request, CDN_CACHE, MAX_CDN_ENTRIES));
  }
});

self.addEventListener('message', (event) => {
  const msg = event.data;
  if (!msg || typeof msg !== 'object') return;

  if (msg.type === 'SKIP_WAITING') {
    self.skipWaiting();
    return;
  }

  if (msg.type === 'GET_SW_STATUS') {
    const replyTarget = event.ports && event.ports[0] ? event.ports[0] : event.source;
    if (!replyTarget) return;
    event.waitUntil(
      (async () => {
        const count = async (name) => {
          try {
            const c = await caches.open(name);
            return (await c.keys()).length;
          } catch {
            return 0;
          }
        };
        replyTarget.postMessage({
          type: 'SW_STATUS',
          version: CACHE_VERSION,
          caches: {
            shell: await count(SHELL_CACHE),
            tiles: await count(TILES_CACHE),
            api: await count(API_CACHE),
            cdn: await count(CDN_CACHE)
          }
        });
      })()
    );
    return;
  }

  if (msg.type === 'CLEAR_RUNTIME_CACHES') {
    const replyTarget = event.ports && event.ports[0] ? event.ports[0] : event.source;
    event.waitUntil(
      Promise.all([caches.delete(TILES_CACHE), caches.delete(API_CACHE)]).then(() => {
        if (replyTarget) replyTarget.postMessage({ type: 'CACHES_CLEARED', ok: true });
      })
    );
  }
});
