/**
 * NOC Dashboard PWA 2.0 Runtime Controller — Drive Test LTE/5G v1.17.0
 *
 * Provides:
 * 1. Service Worker registration, periodic update checks, and user-controlled reload prompt
 * 2. Installable PWA flow (beforeinstallprompt, standalone/WCO detection, iOS guidance)
 * 3. Desktop Window Controls Overlay (WCO) geometry sync
 * 4. Screen Wake Lock API (with visibilitychange re-acquisition) for NOC wallboards/tablets
 * 5. App Badging API mirroring active RF anomalies count
 * 6. Launch Queue API (focus-existing shortcuts + .json File Handler) & URL deep-link parsing
 * 7. Online/Offline status resilience & toast notifications
 */

(function (global) {
  'use strict';

  const PWA_VERSION = '1.17.0';
  const WAKE_LOCK_STORAGE_KEY = 'noc.pwa.wakeLockEnabled';
  const UPDATE_CHECK_INTERVAL_MS = 30 * 60 * 1000;

  const pwaState = {
    initialized: false,
    hooks: {},
    deferredPrompt: null,
    registration: null,
    waitingWorker: null,
    reloadingForSw: false,
    wakeLockSentinel: null,
    wakeLockDesired: false,
    toastTimer: null
  };

  // ---------------------------------------------------------------------------
  // Pure Helpers (Safe for isolated verification without DOM/browser)
  // ---------------------------------------------------------------------------
  function parseLaunchParams(urlLike) {
    const result = {
      mode: null,
      heatmap: null,
      sessionId: null,
      vehicleId: null,
      source: null
    };
    if (!urlLike) return result;

    let searchParams;
    try {
      const parsed = new URL(urlLike, 'https://noc.local/');
      searchParams = parsed.searchParams;
    } catch {
      return result;
    }

    const rawMode = (searchParams.get('mode') || '').trim().toUpperCase();
    if (rawMode === 'LIVE' || rawMode === 'PLAYBACK') {
      result.mode = rawMode;
    }

    const rawHeatmap = (searchParams.get('heatmap') || '').trim().toLowerCase();
    if (rawHeatmap === '1' || rawHeatmap === 'true' || rawHeatmap === 'on') {
      result.heatmap = true;
    } else if (rawHeatmap === '0' || rawHeatmap === 'false' || rawHeatmap === 'off') {
      result.heatmap = false;
    }

    const rawSession = (searchParams.get('session') || '').trim();
    if (rawSession) {
      // Support protocol handler values such as "web+drivetest://session_123" or "web+drivetest:session_123"
      result.sessionId = rawSession
        .replace(/^web[+ ]drivetest:\/\//i, '')
        .replace(/^web[+ ]drivetest:/i, '')
        .replace(/^\/+|\/+$/g, '');
      if (result.sessionId && !result.mode) {
        result.mode = 'PLAYBACK';
      }
    }

    const rawVehicle = (searchParams.get('vehicle') || '').trim();
    if (rawVehicle) {
      result.vehicleId = rawVehicle;
    }

    const rawSource = (searchParams.get('source') || '').trim();
    if (rawSource) {
      result.source = rawSource;
    }

    return result;
  }

  function normalizeSamplePoint(raw) {
    if (!raw || typeof raw !== 'object') return null;

    // GeoJSON Feature support
    if (raw.type === 'Feature' && raw.geometry && raw.geometry.type === 'Point' && Array.isArray(raw.geometry.coordinates)) {
      const [lon, lat] = raw.geometry.coordinates;
      const props = raw.properties && typeof raw.properties === 'object' ? raw.properties : {};
      return normalizeSamplePoint({ ...props, lat, lon });
    }

    const lat = Number(raw.lat ?? raw.latitude);
    const lon = Number(raw.lon ?? raw.lng ?? raw.longitude);
    if (!Number.isFinite(lat) || !Number.isFinite(lon)) return null;
    if (lat < -90 || lat > 90 || lon < -180 || lon > 180 || (lat === 0 && lon === 0)) return null;

    const rsrpVal = raw.rsrp !== undefined && raw.rsrp !== null && raw.rsrp !== '' ? Number(raw.rsrp) : null;
    const sinrVal = raw.sinr !== undefined && raw.sinr !== null && raw.sinr !== '' ? Number(raw.sinr) : null;
    const tsVal = Number(raw.ts ?? raw.timestamp ?? raw.time ?? 0);

    return {
      ...raw,
      lat,
      lon,
      rsrp: Number.isFinite(rsrpVal) ? rsrpVal : raw.rsrp,
      sinr: Number.isFinite(sinrVal) ? sinrVal : raw.sinr,
      ts: Number.isFinite(tsVal) && tsVal > 0 ? tsVal : Date.now()
    };
  }

  function extractPointsFromJson(parsed, fallbackName = 'local-session') {
    const baseName = String(fallbackName || 'local-session').replace(/\.json$/i, '');
    let rawList = [];
    let meta = {};

    if (Array.isArray(parsed)) {
      rawList = parsed;
    } else if (parsed && typeof parsed === 'object') {
      if (parsed.type === 'FeatureCollection' && Array.isArray(parsed.features)) {
        rawList = parsed.features;
        meta = parsed.metadata || {};
      } else if (Array.isArray(parsed.sessions)) {
        // NOC Full Backup JSON format: { backupMetadata, sessions: [{ metadata, samples }] }
        const firstWithSamples =
          parsed.sessions.find((s) => s && Array.isArray(s.samples) && s.samples.length > 0) ||
          parsed.sessions[0] ||
          null;
        if (firstWithSamples) {
          rawList = Array.isArray(firstWithSamples.samples) ? firstWithSamples.samples : [];
          const m = firstWithSamples.metadata || firstWithSamples;
          meta = {
            sessionId: m.sessionId || baseName,
            vehicleId: m.vehicleId || 'BACKUP-JSON',
            operator: (m.simInfo && m.simInfo.operator) || m.operator || 'Backup',
            rat: (m.rfSummary && m.rfSummary.rat) || m.rat || '5G/LTE'
          };
        }
      } else if (Array.isArray(parsed.samples)) {
        rawList = parsed.samples;
        meta = parsed.meta || parsed.session || parsed;
      } else if (Array.isArray(parsed.trail)) {
        rawList = parsed.trail;
        meta = parsed.meta || parsed.session || parsed;
      } else if (Array.isArray(parsed.points)) {
        rawList = parsed.points;
        meta = parsed.meta || parsed.session || parsed;
      } else if (Array.isArray(parsed.records)) {
        rawList = parsed.records;
        meta = parsed.meta || parsed.session || parsed;
      } else {
        // Firebase object map: { key: { lat, lon, ... } } or { sessionId: [ ... ] }
        const values = Object.values(parsed).filter(Boolean);
        if (values.length > 0 && values[0] && typeof values[0] === 'object' && ('lat' in values[0] || 'latitude' in values[0])) {
          rawList = values;
        } else if (values.length > 0 && Array.isArray(values[0])) {
          rawList = values[0];
        }
      }
    }

    const samples = rawList
      .map(normalizeSamplePoint)
      .filter(Boolean)
      .sort((a, b) => (a.ts || 0) - (b.ts || 0));

    const first = samples[0] || {};
    const vehicleId = String(meta.vehicleId || first.vehicleId || 'LOCAL-JSON');
    const sessionId = String(meta.sessionId || baseName);

    return {
      sessionId,
      vehicleId,
      operator: String(meta.operator || first.operator || 'Imported'),
      rat: String(meta.rat || first.rat || '5G/LTE'),
      samples
    };
  }

  // ---------------------------------------------------------------------------
  // Display Mode & Platform Detection
  // ---------------------------------------------------------------------------
  function getDisplayMode() {
    if (typeof window === 'undefined' || !window.matchMedia) return 'browser';
    if (window.matchMedia('(display-mode: window-controls-overlay)').matches) return 'window-controls-overlay';
    if (window.matchMedia('(display-mode: standalone)').matches || window.navigator.standalone === true) return 'standalone';
    if (window.matchMedia('(display-mode: minimal-ui)').matches) return 'minimal-ui';
    return 'browser';
  }

  function isStandalone() {
    const mode = getDisplayMode();
    return mode === 'standalone' || mode === 'window-controls-overlay' || mode === 'minimal-ui';
  }

  function isIosSafari() {
    if (typeof navigator === 'undefined') return false;
    const ua = navigator.userAgent || '';
    const isIos = /iPad|iPhone|iPod/.test(ua) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
    const isWebKit = /WebKit/.test(ua) && !/CriOS|FxiOS|EdgiOS/.test(ua);
    return isIos && isWebKit;
  }

  function syncDisplayModeAttributes() {
    if (typeof document === 'undefined') return;
    const mode = getDisplayMode();
    document.documentElement.dataset.displayMode = mode;
    document.body.dataset.displayMode = mode;
    updateInstallButtonVisibility();
  }

  // ---------------------------------------------------------------------------
  // Toast & Update Banner UI
  // ---------------------------------------------------------------------------
  function showToast(message, variant = 'info', durationMs = 4200) {
    if (typeof document === 'undefined') return;
    const toastEl = document.getElementById('pwa-toast');
    const msgEl = document.getElementById('pwa-toast-message');
    if (!toastEl || !msgEl) return;

    msgEl.textContent = message;
    toastEl.dataset.variant = variant;
    toastEl.hidden = false;
    toastEl.classList.add('visible');

    if (pwaState.toastTimer) clearTimeout(pwaState.toastTimer);
    if (durationMs > 0) {
      pwaState.toastTimer = setTimeout(() => {
        toastEl.classList.remove('visible');
        setTimeout(() => {
          if (!toastEl.classList.contains('visible')) toastEl.hidden = true;
        }, 220);
      }, durationMs);
    }
  }

  function showUpdateBanner(worker) {
    pwaState.waitingWorker = worker;
    if (typeof document === 'undefined') return;
    const banner = document.getElementById('pwa-update-banner');
    if (banner) {
      banner.hidden = false;
      banner.classList.add('visible');
    }
  }

  function hideUpdateBanner() {
    if (typeof document === 'undefined') return;
    const banner = document.getElementById('pwa-update-banner');
    if (banner) {
      banner.classList.remove('visible');
      banner.hidden = true;
    }
  }

  function applyUpdate() {
    if (pwaState.waitingWorker) {
      pwaState.waitingWorker.postMessage({ type: 'SKIP_WAITING' });
    } else {
      window.location.reload();
    }
  }

  // ---------------------------------------------------------------------------
  // Install Prompt Flow
  // ---------------------------------------------------------------------------
  function updateInstallButtonVisibility() {
    if (typeof document === 'undefined') return;
    const btn = document.getElementById('btn-pwa-install');
    if (!btn) return;
    const canInstall = !isStandalone() && (Boolean(pwaState.deferredPrompt) || isIosSafari());
    btn.hidden = !canInstall;
  }

  async function promptInstall() {
    if (pwaState.deferredPrompt) {
      const promptEvent = pwaState.deferredPrompt;
      pwaState.deferredPrompt = null;
      updateInstallButtonVisibility();
      try {
        await promptEvent.prompt();
        const choice = await promptEvent.userChoice;
        if (choice && choice.outcome === 'accepted') {
          showToast('Installing NOC Fleet PWA...', 'success');
        }
      } catch (err) {
        console.warn('PWA install prompt error:', err);
      }
      return;
    }

    if (isIosSafari() && !isStandalone()) {
      showToast('On iOS Safari: tap Share, then choose "Add to Home Screen".', 'info', 6500);
    }
  }

  // ---------------------------------------------------------------------------
  // Desktop Window Controls Overlay (WCO)
  // ---------------------------------------------------------------------------
  function initWindowControlsOverlay() {
    if (typeof navigator === 'undefined' || !('windowControlsOverlay' in navigator)) return;
    const wco = navigator.windowControlsOverlay;

    const syncGeometry = () => {
      const visible = Boolean(wco.visible);
      document.documentElement.dataset.wco = visible ? 'true' : 'false';
      if (visible && typeof wco.getTitlebarAreaRect === 'function') {
        const rect = wco.getTitlebarAreaRect();
        document.documentElement.style.setProperty('--wco-left', `${Math.max(0, rect.x)}px`);
        document.documentElement.style.setProperty('--wco-right', `${Math.max(0, window.innerWidth - (rect.x + rect.width))}px`);
        document.documentElement.style.setProperty('--wco-height', `${Math.max(40, rect.height)}px`);
      } else {
        document.documentElement.style.removeProperty('--wco-left');
        document.documentElement.style.removeProperty('--wco-right');
        document.documentElement.style.removeProperty('--wco-height');
      }
      syncDisplayModeAttributes();
    };

    syncGeometry();
    wco.addEventListener('geometrychange', syncGeometry);
  }

  // ---------------------------------------------------------------------------
  // Screen Wake Lock API
  // ---------------------------------------------------------------------------
  function updateWakeLockButton() {
    if (typeof document === 'undefined') return;
    const btn = document.getElementById('btn-pwa-wakelock');
    if (!btn) return;
    const supported = typeof navigator !== 'undefined' && 'wakeLock' in navigator;
    btn.hidden = !supported;
    if (!supported) return;

    const active = Boolean(pwaState.wakeLockSentinel && !pwaState.wakeLockSentinel.released);
    btn.classList.toggle('active', active);
    btn.setAttribute('aria-pressed', active ? 'true' : 'false');
    btn.title = active
      ? 'Screen Wake Lock active (display stays awake)'
      : 'Keep screen awake for live NOC monitoring';
  }

  async function requestWakeLock(silent = false) {
    if (typeof navigator === 'undefined' || !('wakeLock' in navigator)) return false;
    if (document.visibilityState !== 'visible') return false;
    try {
      if (pwaState.wakeLockSentinel && !pwaState.wakeLockSentinel.released) {
        updateWakeLockButton();
        return true;
      }
      const sentinel = await navigator.wakeLock.request('screen');
      pwaState.wakeLockSentinel = sentinel;
      sentinel.addEventListener('release', () => {
        if (pwaState.wakeLockSentinel === sentinel) {
          pwaState.wakeLockSentinel = null;
        }
        updateWakeLockButton();
      });
      updateWakeLockButton();
      if (!silent) showToast('Screen Wake Lock active — display will stay awake', 'success', 3200);
      return true;
    } catch (err) {
      updateWakeLockButton();
      if (!silent) showToast('Wake Lock could not be acquired on this device', 'warn', 3600);
      return false;
    }
  }

  async function releaseWakeLock(silent = false) {
    if (pwaState.wakeLockSentinel) {
      try {
        await pwaState.wakeLockSentinel.release();
      } catch {
        // Already released
      }
      pwaState.wakeLockSentinel = null;
    }
    updateWakeLockButton();
    if (!silent) showToast('Screen Wake Lock released', 'info', 2600);
  }

  async function toggleWakeLock() {
    const active = Boolean(pwaState.wakeLockSentinel && !pwaState.wakeLockSentinel.released);
    if (active) {
      pwaState.wakeLockDesired = false;
      try { localStorage.setItem(WAKE_LOCK_STORAGE_KEY, '0'); } catch {}
      await releaseWakeLock(false);
    } else {
      pwaState.wakeLockDesired = true;
      try { localStorage.setItem(WAKE_LOCK_STORAGE_KEY, '1'); } catch {}
      await requestWakeLock(false);
    }
  }

  // ---------------------------------------------------------------------------
  // App Badging API
  // ---------------------------------------------------------------------------
  function setAnomalyBadge(count) {
    if (typeof navigator === 'undefined') return;
    const n = Number(count) || 0;
    try {
      if (n > 0 && typeof navigator.setAppBadge === 'function') {
        navigator.setAppBadge(n).catch(() => {});
      } else if (typeof navigator.clearAppBadge === 'function') {
        navigator.clearAppBadge().catch(() => {});
      }
    } catch {
      // Unsupported context
    }
  }

  // ---------------------------------------------------------------------------
  // Launch Params, Launch Queue & Local JSON File Handler
  // ---------------------------------------------------------------------------
  function applyLaunchIntent(urlLike) {
    const intent = parseLaunchParams(urlLike);
    const { hooks } = pwaState;

    if (intent.mode && typeof hooks.setMode === 'function') {
      hooks.setMode(intent.mode);
    }
    if (intent.heatmap !== null && typeof hooks.toggleHeatmap === 'function') {
      hooks.toggleHeatmap(intent.heatmap);
    }
    if (intent.sessionId && typeof hooks.loadSession === 'function') {
      setTimeout(() => hooks.loadSession(intent.sessionId), 250);
    }
    if (intent.vehicleId && typeof hooks.selectVehicle === 'function') {
      setTimeout(() => hooks.selectVehicle(intent.vehicleId), 500);
    }
  }

  async function handleOpenedJsonFile(file) {
    if (!file) return;
    try {
      const text = await file.text();
      const parsed = JSON.parse(text);
      const extracted = extractPointsFromJson(parsed, file.name);
      if (!extracted.samples || extracted.samples.length === 0) {
        showToast(`No valid GPS/RF samples found in ${file.name}`, 'warn', 5000);
        return;
      }
      if (typeof pwaState.hooks.loadLocalSessionFile === 'function') {
        pwaState.hooks.loadLocalSessionFile(extracted);
        showToast(`Loaded ${extracted.samples.length.toLocaleString('en-US')} samples from ${file.name}`, 'success', 4200);
      }
    } catch (err) {
      console.error('Failed to parse opened drive-test JSON:', err);
      showToast(`Failed to read ${file.name}: invalid JSON format`, 'warn', 5000);
    }
  }

  function initLaunchQueue() {
    if (typeof window === 'undefined' || !('launchQueue' in window) || !window.launchQueue) return;
    window.launchQueue.setConsumer(async (launchParams) => {
      if (launchParams.targetURL) {
        applyLaunchIntent(launchParams.targetURL);
      }
      if (Array.isArray(launchParams.files) && launchParams.files.length > 0) {
        for (const handle of launchParams.files) {
          try {
            const file = await handle.getFile();
            await handleOpenedJsonFile(file);
            break; // Load the first selected session file into playback
          } catch (err) {
            console.warn('LaunchQueue file access failed:', err);
          }
        }
      }
    });
  }

  function initJsonDragAndDrop() {
    if (typeof document === 'undefined') return;
    const workspace = document.getElementById('noc-workspace');
    if (!workspace) return;

    workspace.addEventListener('dragover', (e) => {
      if (e.dataTransfer && Array.from(e.dataTransfer.types || []).includes('Files')) {
        e.preventDefault();
        workspace.classList.add('drop-active');
      }
    });
    workspace.addEventListener('dragleave', (e) => {
      if (e.target === workspace) {
        workspace.classList.remove('drop-active');
      }
    });
    workspace.addEventListener('drop', (e) => {
      workspace.classList.remove('drop-active');
      const files = e.dataTransfer && e.dataTransfer.files;
      if (!files || files.length === 0) return;
      const jsonFile = Array.from(files).find((f) => f.name.toLowerCase().endsWith('.json') || f.type === 'application/json');
      if (!jsonFile) return;
      e.preventDefault();
      handleOpenedJsonFile(jsonFile);
    });
  }

  // ---------------------------------------------------------------------------
  // Service Worker Registration
  // ---------------------------------------------------------------------------
  function canRegisterServiceWorker() {
    if (typeof window === 'undefined' || !('serviceWorker' in navigator)) return false;
    const proto = window.location.protocol;
    const host = window.location.hostname;
    return proto === 'https:' || host === 'localhost' || host === '127.0.0.1' || host === '[::1]';
  }

  async function registerServiceWorker() {
    if (!canRegisterServiceWorker()) return null;
    try {
      const reg = await navigator.serviceWorker.register('./sw.js', {
        scope: './',
        updateViaCache: 'none'
      });
      pwaState.registration = reg;

      if (reg.waiting && navigator.serviceWorker.controller) {
        showUpdateBanner(reg.waiting);
      }

      reg.addEventListener('updatefound', () => {
        const installing = reg.installing;
        if (!installing) return;
        installing.addEventListener('statechange', () => {
          if (installing.state === 'installed' && navigator.serviceWorker.controller) {
            showUpdateBanner(installing);
          }
        });
      });

      navigator.serviceWorker.addEventListener('controllerchange', () => {
        if (pwaState.reloadingForSw) return;
        pwaState.reloadingForSw = true;
        window.location.reload();
      });

      // Periodic & visibility-driven SW update checks
      setInterval(() => {
        if (navigator.onLine) reg.update().catch(() => {});
      }, UPDATE_CHECK_INTERVAL_MS);

      return reg;
    } catch (err) {
      console.warn('Service Worker registration skipped:', err);
      return null;
    }
  }

  // ---------------------------------------------------------------------------
  // Network Connectivity Monitoring
  // ---------------------------------------------------------------------------
  function initNetworkMonitoring() {
    if (typeof window === 'undefined') return;
    const syncNetworkUi = (notify) => {
      const online = navigator.onLine !== false;
      document.documentElement.dataset.network = online ? 'online' : 'offline';
      const badge = document.getElementById('pwa-offline-pill');
      if (badge) badge.hidden = online;

      if (typeof pwaState.hooks.onNetworkChange === 'function') {
        pwaState.hooks.onNetworkChange(online);
      }
      if (notify) {
        showToast(
          online ? 'Back online — resuming live Firebase telemetry' : 'Offline mode — showing cached NOC shell & snapshots',
          online ? 'success' : 'warn',
          online ? 3200 : 5000
        );
      }
    };

    window.addEventListener('online', () => syncNetworkUi(true));
    window.addEventListener('offline', () => syncNetworkUi(true));
    syncNetworkUi(false);
  }

  // ---------------------------------------------------------------------------
  // Public Init
  // ---------------------------------------------------------------------------
  function init(hooks = {}) {
    pwaState.hooks = hooks || {};
    if (pwaState.initialized) return;
    pwaState.initialized = true;

    syncDisplayModeAttributes();
    initWindowControlsOverlay();
    initNetworkMonitoring();
    initLaunchQueue();
    initJsonDragAndDrop();

    // Wire UI buttons
    const installBtn = document.getElementById('btn-pwa-install');
    if (installBtn) {
      installBtn.addEventListener('click', promptInstall);
    }

    const wakeBtn = document.getElementById('btn-pwa-wakelock');
    if (wakeBtn) {
      wakeBtn.addEventListener('click', toggleWakeLock);
    }

    const updateReloadBtn = document.getElementById('btn-pwa-update-reload');
    if (updateReloadBtn) {
      updateReloadBtn.addEventListener('click', applyUpdate);
    }

    const updateDismissBtn = document.getElementById('btn-pwa-update-dismiss');
    if (updateDismissBtn) {
      updateDismissBtn.addEventListener('click', hideUpdateBanner);
    }

    // Install prompt lifecycle
    window.addEventListener('beforeinstallprompt', (e) => {
      e.preventDefault();
      pwaState.deferredPrompt = e;
      updateInstallButtonVisibility();
    });

    window.addEventListener('appinstalled', () => {
      pwaState.deferredPrompt = null;
      syncDisplayModeAttributes();
      showToast('NOC Fleet installed as standalone PWA', 'success', 4000);
    });

    // React to display-mode transitions
    ['window-controls-overlay', 'standalone', 'minimal-ui'].forEach((mode) => {
      const mq = window.matchMedia && window.matchMedia(`(display-mode: ${mode})`);
      if (mq && typeof mq.addEventListener === 'function') {
        mq.addEventListener('change', syncDisplayModeAttributes);
      }
    });

    // Restore saved Wake Lock preference & re-acquire on visibility change
    try {
      pwaState.wakeLockDesired = localStorage.getItem(WAKE_LOCK_STORAGE_KEY) === '1';
    } catch {
      pwaState.wakeLockDesired = false;
    }
    updateWakeLockButton();
    if (pwaState.wakeLockDesired) {
      requestWakeLock(true);
    }

    document.addEventListener('visibilitychange', () => {
      if (document.visibilityState === 'visible') {
        if (pwaState.wakeLockDesired) requestWakeLock(true);
        if (pwaState.registration && navigator.onLine) {
          pwaState.registration.update().catch(() => {});
        }
      }
    });

    // Apply URL deep-links / manifest shortcut parameters
    if (window.location && window.location.search) {
      applyLaunchIntent(window.location.href);
    }

    // Register Service Worker after load so initial map paint stays fast
    if (document.readyState === 'complete') {
      registerServiceWorker();
    } else {
      window.addEventListener('load', registerServiceWorker, { once: true });
    }
  }

  global.NOCPwa = {
    version: PWA_VERSION,
    init,
    promptInstall,
    applyUpdate,
    toggleWakeLock,
    setAnomalyBadge,
    isStandalone,
    getDisplayMode,
    isOnline: () => (typeof navigator === 'undefined' ? true : navigator.onLine !== false),
    showToast,
    parseLaunchParams,
    extractPointsFromJson
  };
})(typeof window !== 'undefined' ? window : globalThis);
