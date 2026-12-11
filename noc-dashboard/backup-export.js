/**
 * NOC Dashboard Backup & Data Export Engine — Drive Test LTE/5G v1.21.0
 *
 * Read-only backup exporter for Firebase RTDB archived sessions (/fleet/sessions & /fleet/trails).
 * Features:
 * - Strictly HTTP GET read-only requests (never modifies or deletes Firebase records)
 * - Key-based Firebase RTDB pagination for large trails (e.g. 2,059+ points) with automatic fallback
 * - Bounded concurrent batching + cooperative main-thread yields so UI never freezes
 * - Full JSON backup (metadata + all sample points) and RFC-4180 UTF-8 CSV export
 * - AbortController cancellation, partial-failure resilience, and live progress callbacks
 */

(function (global) {
  'use strict';

  const BACKUP_SCHEMA_VERSION = '1.0';
  const DEFAULT_PAGE_SIZE = 1000;
  const DEFAULT_CONCURRENCY = 4;
  const MAX_PAGES_PER_SESSION = 1000; // Safety ceiling: 1,000,000 samples per session
  const SERIALIZE_YIELD_INTERVAL = 500;

  const CSV_COLUMNS = [
    'sessionId',
    'sessionName',
    'vehicleId',
    'sessionStartTime',
    'sessionStartIso',
    'sessionUpdatedAt',
    'sessionUpdatedIso',
    'sessionOperator',
    'sessionRat',
    'sessionAvgRsrp',
    'sessionSampleCount',
    'sampleIndex',
    'timestamp',
    'timestampIso',
    'lat',
    'lon',
    'alt',
    'speedKmh',
    'bearing',
    'accuracyM',
    'cadenceSec',
    'operator',
    'simName',
    'plmn',
    'rat',
    'band',
    'pci',
    'cellId',
    'arfcn',
    'tac',
    'rsrp',
    'rsrq',
    'sinr',
    'cqi',
    'sim2Operator',
    'sim2Name',
    'sim2Plmn',
    'sim2Rat',
    'sim2Band',
    'sim2Pci',
    'sim2CellId',
    'sim2Arfcn',
    'sim2Tac',
    'sim2Rsrp',
    'sim2Rsrq',
    'sim2Sinr',
    'sim2Cqi',
    'pingMs',
    'jitterMs',
    'lossPct',
    'dlMbps',
    'ulMbps'
  ];

  // ---------------------------------------------------------------------------
  // Pure Formatting & Filtering Utilities
  // ---------------------------------------------------------------------------
  function formatRatLabel(rat) {
    if (!rat) return 'N/A';
    const upper = String(rat).toUpperCase().trim();
    if (upper === 'NR_NSA') return '5G NSA';
    if (upper === 'NR_SA') return '5G SA';
    if (upper === 'UNKNOWN') return 'N/A';
    return upper;
  }

  function toIsoOrNull(ts) {
    if (ts === null || ts === undefined || ts === '') return null;
    const n = Number(ts);
    if (!Number.isFinite(n) || n <= 0) return null;
    const d = new Date(n);
    return Number.isNaN(d.getTime()) ? null : d.toISOString();
  }

  function toFiniteNumberOrNull(val) {
    if (val === null || val === undefined || val === '') return null;
    const n = Number(val);
    return Number.isFinite(n) ? n : null;
  }

  /**
   * Generate backup filename following: drive-test-backup_YYYY-MM-DD_HH-mm.<ext>
   */
  function formatBackupFilename(format = 'json', date = new Date(), colorMode = 'rsrp') {
    const d = date instanceof Date && !Number.isNaN(date.getTime()) ? date : new Date();
    const yyyy = String(d.getFullYear());
    const mm = String(d.getMonth() + 1).padStart(2, '0');
    const dd = String(d.getDate()).padStart(2, '0');
    const hh = String(d.getHours()).padStart(2, '0');
    const min = String(d.getMinutes()).padStart(2, '0');
    const rawFmt = String(format).toLowerCase();
    const ext = rawFmt === 'csv' ? 'csv' : rawFmt === 'kmz' ? 'kmz' : rawFmt === 'pdf' ? 'pdf' : 'json';
    const modeClean = String(colorMode || 'rsrp').toLowerCase().trim();
    const modeSuffix = ext === 'kmz' && modeClean && modeClean !== 'rsrp' ? `_${modeClean}` : '';
    return `drive-test-backup_${yyyy}-${mm}-${dd}_${hh}-${min}${modeSuffix}.${ext}`;
  }

  /** Convert a YYYY-MM-DD date-input value to a local-time day boundary. */
  function parseDateInputBoundary(value, endOfDay = false) {
    const parts = /^(\d{4})-(\d{2})-(\d{2})$/.exec(String(value || '').trim());
    if (!parts) return null;
    const ts = endOfDay
      ? new Date(Number(parts[1]), Number(parts[2]) - 1, Number(parts[3]), 23, 59, 59, 999).getTime()
      : new Date(Number(parts[1]), Number(parts[2]) - 1, Number(parts[3]), 0, 0, 0, 0).getTime();
    return Number.isNaN(ts) ? null : ts;
  }

  /**
   * Shared session filter & sort pipeline so the Session Archive UI and Backup Exporter
   * always agree on filtered/sorted results. Date bounds compare raw session start
   * timestamps, never the Buddhist-Era display text.
   */
  function filterAndSortSessions(sessionList, options = {}) {
    const list = Array.isArray(sessionList) ? sessionList : [];
    const query = String(options.query || '').toLowerCase().trim();
    const selectedVehicle = String(options.vehicleId || '').trim();
    const sortMode = String(options.sortMode || 'date-desc').trim();
    const dateFromTs = parseDateInputBoundary(options.dateFrom, false);
    const dateToTs = parseDateInputBoundary(options.dateTo, true);

    const filtered = list.filter((s) => {
      if (!s) return false;
      if (selectedVehicle && (s.vehicleId || 'DT-UNIT') !== selectedVehicle) return false;
      if (dateFromTs !== null || dateToTs !== null) {
        const startTs = Number(s.startTime || s.updatedAt);
        if (!Number.isFinite(startTs) || startTs <= 0) return false;
        if (dateFromTs !== null && startTs < dateFromTs) return false;
        if (dateToTs !== null && startTs > dateToTs) return false;
      }
      if (!query) return true;
      return (
        String(s.sessionName || '').toLowerCase().includes(query) ||
        String(s.sessionId || '').toLowerCase().includes(query) ||
        String(s.vehicleId || '').toLowerCase().includes(query) ||
        String(s.operator || '').toLowerCase().includes(query) ||
        formatRatLabel(s.rat).toLowerCase().includes(query)
      );
    });

    return filtered.slice().sort((a, b) => {
      const timeA = Number(a.updatedAt || a.startTime || 0) || 0;
      const timeB = Number(b.updatedAt || b.startTime || 0) || 0;
      const rsrpA =
        a.avgRsrp !== undefined && a.avgRsrp !== null && !Number.isNaN(Number(a.avgRsrp))
          ? Number(a.avgRsrp)
          : -999;
      const rsrpB =
        b.avgRsrp !== undefined && b.avgRsrp !== null && !Number.isNaN(Number(b.avgRsrp))
          ? Number(b.avgRsrp)
          : -999;
      const ptsA = Number(a.sampleCount) || 0;
      const ptsB = Number(b.sampleCount) || 0;

      switch (sortMode) {
        case 'date-asc':
          return timeA - timeB;
        case 'rsrp-desc':
          return rsrpB - rsrpA;
        case 'rsrp-asc':
          return (rsrpA === -999 ? 999 : rsrpA) - (rsrpB === -999 ? 999 : rsrpB);
        case 'pts-desc':
          return ptsB - ptsA;
        case 'date-desc':
        default:
          return timeB - timeA;
      }
    });
  }

  /**
   * Resolve which sessions belong to a requested export scope: 'all' | 'filtered' | 'selected'.
   */
  function resolveScopedSessions(allSessions, options = {}) {
    const scope = options.scope || 'all';
    const sortMode = options.sortMode || 'date-desc';

    if (scope === 'selected') {
      const targetId = options.selectedSessionId;
      if (!targetId) return [];
      const match = (allSessions || []).find((s) => s && String(s.sessionId) === String(targetId));
      return match ? [match] : [];
    }

    if (scope === 'filtered') {
      return filterAndSortSessions(allSessions, {
        query: options.query || '',
        vehicleId: options.vehicleId || '',
        sortMode,
        dateFrom: options.dateFrom || '',
        dateTo: options.dateTo || ''
      });
    }

    // 'all' still respects the user's chosen sort order
    return filterAndSortSessions(allSessions, {
      query: '',
      vehicleId: '',
      sortMode
    });
  }

  /**
   * Normalize a Firebase trail sample into a clean, consistent backup point record
   * while preserving every RF, Dual-SIM, GPS, and extra vendor field present.
   */
  function normalizeBackupSample(raw, firebaseKey = null) {
    if (!raw || typeof raw !== 'object') return null;

    const ts = toFiniteNumberOrNull(raw.ts ?? raw.timestamp ?? raw.time);
    const lat = toFiniteNumberOrNull(raw.lat ?? raw.latitude);
    const lon = toFiniteNumberOrNull(raw.lon ?? raw.lng ?? raw.longitude);
    const speedKmh = toFiniteNumberOrNull(raw.speed ?? raw.speedKmh);

    const normalized = {
      ...(firebaseKey ? { sampleKey: String(firebaseKey) } : {}),
      ts,
      timestampIso: toIsoOrNull(ts),
      lat,
      lon,
      alt: toFiniteNumberOrNull(raw.alt ?? raw.altitude),
      speedKmh,
      bearing: toFiniteNumberOrNull(raw.bearing),
      accuracyM: toFiniteNumberOrNull(raw.accuracyM ?? raw.accuracyMeters),
      cadenceSec: toFiniteNumberOrNull(raw.cadenceSec),
      operator: raw.operator ?? null,
      simName: raw.simName ?? raw.simDisplayName ?? null,
      plmn: raw.plmn ?? null,
      rat: raw.rat ?? null,
      band: raw.band ?? null,
      pci: raw.pci ?? null,
      cellId: raw.cellId ?? raw.nci ?? raw.eci ?? null,
      arfcn: toFiniteNumberOrNull(raw.arfcn ?? raw.nrArfcn ?? raw.earfcn),
      tac: raw.tac ?? null,
      rsrp: toFiniteNumberOrNull(raw.rsrp),
      rsrq: toFiniteNumberOrNull(raw.rsrq),
      sinr: toFiniteNumberOrNull(raw.sinr),
      cqi: toFiniteNumberOrNull(raw.cqi),
      sim2Operator: raw.sim2Operator ?? null,
      sim2Name: raw.sim2Name ?? null,
      sim2Plmn: raw.sim2Plmn ?? null,
      sim2Rat: raw.sim2Rat ?? null,
      sim2Band: raw.sim2Band ?? null,
      sim2Pci: raw.sim2Pci ?? null,
      sim2CellId: raw.sim2CellId ?? null,
      sim2Arfcn: toFiniteNumberOrNull(raw.sim2Arfcn),
      sim2Tac: raw.sim2Tac ?? null,
      sim2Rsrp: toFiniteNumberOrNull(raw.sim2Rsrp),
      sim2Rsrq: toFiniteNumberOrNull(raw.sim2Rsrq),
      sim2Sinr: toFiniteNumberOrNull(raw.sim2Sinr),
      sim2Cqi: toFiniteNumberOrNull(raw.sim2Cqi),
      pingMs: toFiniteNumberOrNull(raw.pingMs ?? raw.qos?.pingMs),
      jitterMs: toFiniteNumberOrNull(raw.jitterMs ?? raw.qos?.jitterMs),
      lossPct: toFiniteNumberOrNull(raw.lossPct ?? raw.packetLossPct ?? raw.qos?.packetLossPct),
      dlMbps: toFiniteNumberOrNull(raw.dlMbps ?? raw.downloadMbps ?? raw.qos?.downloadMbps),
      ulMbps: toFiniteNumberOrNull(raw.ulMbps ?? raw.uploadMbps ?? raw.qos?.uploadMbps),
      qosAt: toFiniteNumberOrNull(raw.qosAt ?? raw.qos?.measuredAt),
      qosTpAt: toFiniteNumberOrNull(raw.qosTpAt ?? raw.qos?.throughputMeasuredAt)
    };

    return normalized;
  }

  /**
   * Build normalized session metadata block for backup export.
   */
  function normalizeSessionMetadata(session, samples = []) {
    const s = session || {};
    const first = samples[0] || null;
    const last = samples[samples.length - 1] || null;

    const startTime = toFiniteNumberOrNull(s.startTime) ?? (first ? first.ts : null);
    const updatedAt = toFiniteNumberOrNull(s.updatedAt) ?? (last ? last.ts : startTime);

    let avgRsrp = toFiniteNumberOrNull(s.avgRsrp);
    if (avgRsrp === null && samples.length > 0) {
      const rsrps = samples.map((p) => p.rsrp).filter((v) => v !== null);
      if (rsrps.length > 0) {
        avgRsrp = Math.round((rsrps.reduce((acc, v) => acc + v, 0) / rsrps.length) * 10) / 10;
      }
    }

    const rsrps = samples.map((p) => p.rsrp).filter((v) => v !== null);
    const sinrs = samples.map((p) => p.sinr).filter((v) => v !== null);
    const bands = Array.from(new Set(samples.map((p) => p.band).filter(Boolean)));
    const pcis = Array.from(new Set(samples.map((p) => p.pci).filter((v) => v !== null && v !== undefined && v !== '')));
    const cellIds = Array.from(new Set(samples.map((p) => p.cellId).filter((v) => v !== null && v !== undefined && v !== '')));
    const sim2Ops = Array.from(new Set(samples.map((p) => p.sim2Operator).filter(Boolean)));

    const seenPing = new Set();
    const seenTp = new Set();
    const pings = [];
    const dls = [];
    const uls = [];
    for (const p of samples) {
      const pKey = p.qosAt ?? p.ts;
      if (p.pingMs !== null && p.pingMs !== undefined && !seenPing.has(pKey)) {
        seenPing.add(pKey);
        pings.push(p.pingMs);
      }
      const tpKey = p.qosTpAt ?? pKey;
      if ((p.dlMbps !== null && p.dlMbps !== undefined) || (p.ulMbps !== null && p.ulMbps !== undefined)) {
        if (!seenTp.has(tpKey)) {
          seenTp.add(tpKey);
          if (p.dlMbps !== null && p.dlMbps !== undefined) dls.push(p.dlMbps);
          if (p.ulMbps !== null && p.ulMbps !== undefined) uls.push(p.ulMbps);
        }
      }
    }
    const avgPingMs = toFiniteNumberOrNull(s.avgPingMs) ?? (pings.length ? Math.round((pings.reduce((a, b) => a + b, 0) / pings.length) * 10) / 10 : null);
    const avgDlMbps = toFiniteNumberOrNull(s.avgDlMbps) ?? (dls.length ? Math.round((dls.reduce((a, b) => a + b, 0) / dls.length) * 10) / 10 : null);
    const avgUlMbps = toFiniteNumberOrNull(s.avgUlMbps) ?? (uls.length ? Math.round((uls.reduce((a, b) => a + b, 0) / uls.length) * 10) / 10 : null);

    const rat = s.rat || (first && first.rat) || null;
    const operator = s.operator || (first && first.operator) || null;
    const simName = s.simName || (first && first.simName) || null;
    const plmn = s.plmn || (first && first.plmn) || null;

    return {
      sessionId: String(s.sessionId || ''),
      sessionName: s.sessionName || null,
      vehicleId: s.vehicleId || 'DT-UNIT',
      cadence: s.cadence || null,
      isRecording: Boolean(s.isRecording),
      startTime,
      startTimeIso: toIsoOrNull(startTime),
      updatedAt,
      updatedAtIso: toIsoOrNull(updatedAt),
      simInfo: {
        operator,
        simName,
        plmn,
        sim2Operators: sim2Ops
      },
      rfSummary: {
        rat,
        ratLabel: formatRatLabel(rat),
        bands,
        pcis,
        cellIds,
        avgRsrp,
        minRsrp: rsrps.length ? Math.min(...rsrps) : null,
        maxRsrp: rsrps.length ? Math.max(...rsrps) : null,
        avgSinr: sinrs.length
          ? Math.round((sinrs.reduce((acc, v) => acc + v, 0) / sinrs.length) * 10) / 10
          : null
      },
      qosSummary: {
        avgPingMs,
        avgDlMbps,
        avgUlMbps,
        peakDlMbps: dls.length ? Math.round(Math.max(...dls) * 10) / 10 : null,
        peakUlMbps: uls.length ? Math.round(Math.max(...uls) * 10) / 10 : null,
        qosBytesUsed: toFiniteNumberOrNull(s.qosBytesUsed) ?? 0
      },
      reportedSampleCount: Number(s.sampleCount) || 0,
      exportedSampleCount: samples.length
    };
  }

  // ---------------------------------------------------------------------------
  // Cooperative Main-Thread Yield
  // ---------------------------------------------------------------------------
  function yieldToMain() {
    if (typeof global.requestAnimationFrame === 'function') {
      return new Promise((resolve) => {
        // Use setTimeout fallback in case tab is backgrounded (rAF pauses in hidden tabs)
        let settled = false;
        const done = () => {
          if (!settled) {
            settled = true;
            resolve();
          }
        };
        global.requestAnimationFrame(done);
        setTimeout(done, 16);
      });
    }
    return new Promise((resolve) => setTimeout(resolve, 0));
  }

  // ---------------------------------------------------------------------------
  // Read-Only Firebase RTDB Fetcher with Key-Based Pagination
  // ---------------------------------------------------------------------------
  function buildFirebaseUrl(baseUrl, path, queryParams = {}, authToken = '') {
    const cleanBase = String(baseUrl || '').trim().replace(/\/+$/, '').replace(/\.json$/, '');
    const cleanPath = String(path || '').replace(/^\/+/, '');
    const params = [];
    Object.entries(queryParams).forEach(([k, v]) => {
      if (v !== undefined && v !== null && v !== '') {
        params.push(`${encodeURIComponent(k)}=${encodeURIComponent(String(v))}`);
      }
    });
    if (authToken && String(authToken).trim()) {
      params.push(`auth=${encodeURIComponent(String(authToken).trim())}`);
    }
    const qs = params.length ? `?${params.join('&')}` : '';
    return `${cleanBase}/${cleanPath}.json${qs}`;
  }

  function extractSamplesFromTrailPayload(payload) {
    if (!payload) return [];
    const results = [];
    if (Array.isArray(payload)) {
      for (let i = 0; i < payload.length; i += 1) {
        const pt = normalizeBackupSample(payload[i], String(i));
        if (pt) results.push(pt);
      }
    } else if (typeof payload === 'object') {
      const keys = Object.keys(payload);
      for (let i = 0; i < keys.length; i += 1) {
        const k = keys[i];
        const pt = normalizeBackupSample(payload[k], k);
        if (pt) results.push(pt);
      }
    }
    return results;
  }

  async function fetchJsonReadOnly(url, fetchImpl, signal) {
    const response = await fetchImpl(url, {
      method: 'GET',
      signal
    });
    if (!response.ok) {
      const err = new Error(`HTTP ${response.status} ${response.statusText || ''}`.trim());
      err.status = response.status;
      throw err;
    }
    const data = await response.json();
    if (data && typeof data === 'object' && !Array.isArray(data) && typeof data.error === 'string') {
      throw new Error(data.error);
    }
    return data;
  }

  /**
   * Fetch all trail samples for a single session from Firebase RTDB using GET-only requests.
   * Uses key-based pagination (orderBy="$key" + startAt + limitToFirst) for large sessions
   * (e.g. 2,059+ points) and gracefully falls back to a full GET if the node is array-indexed
   * or rejects orderBy queries.
   */
  async function fetchSessionTrailPaginated(sessionMeta, config) {
    const {
      firebaseUrl,
      firebaseToken = '',
      pageSize = DEFAULT_PAGE_SIZE,
      fetchImpl = global.fetch.bind(global),
      signal,
      onPageProgress
    } = config;

    const sessionId = String(sessionMeta.sessionId || '');
    const encodedId = encodeURIComponent(sessionId);
    const trailPath = `fleet/trails/${encodedId}`;
    const expectedCount = Number(sessionMeta.sampleCount) || 0;

    // Small sessions fit in a single GET request without extra pagination round-trips.
    if (expectedCount > 0 && expectedCount <= pageSize) {
      const singleUrl = buildFirebaseUrl(firebaseUrl, trailPath, {}, firebaseToken);
      const data = await fetchJsonReadOnly(singleUrl, fetchImpl, signal);
      const samples = extractSamplesFromTrailPayload(data);
      samples.sort((a, b) => (a.ts || 0) - (b.ts || 0));
      if (onPageProgress) onPageProgress(samples.length);
      return samples;
    }

    // Large or unknown-size sessions: paginate by $key (natively indexed by Firebase RTDB).
    const allSamples = [];
    const seenKeys = new Set();
    let lastKey = null;
    let page = 0;

    try {
      while (page < MAX_PAGES_PER_SESSION) {
        if (signal && signal.aborted) {
          throw new DOMException('Export cancelled', 'AbortError');
        }

        const query = {
          orderBy: '"$key"',
          limitToFirst: lastKey === null ? pageSize : pageSize + 1
        };
        if (lastKey !== null) {
          query.startAt = JSON.stringify(lastKey);
        }

        const pageUrl = buildFirebaseUrl(firebaseUrl, trailPath, query, firebaseToken);
        const pageData = await fetchJsonReadOnly(pageUrl, fetchImpl, signal);

        if (pageData === null || pageData === undefined) {
          break;
        }

        // If Firebase returned a dense JSON array instead of an object map, collect & finish via fallback.
        if (Array.isArray(pageData)) {
          const fullUrl = buildFirebaseUrl(firebaseUrl, trailPath, {}, firebaseToken);
          const fullData = await fetchJsonReadOnly(fullUrl, fetchImpl, signal);
          const fallbackSamples = extractSamplesFromTrailPayload(fullData);
          fallbackSamples.sort((a, b) => (a.ts || 0) - (b.ts || 0));
          if (onPageProgress) onPageProgress(fallbackSamples.length);
          return fallbackSamples;
        }

        const keys = Object.keys(pageData).sort();
        if (keys.length === 0) break;

        let addedOnPage = 0;
        for (let i = 0; i < keys.length; i += 1) {
          const key = keys[i];
          if (seenKeys.has(key)) continue;
          seenKeys.add(key);
          const pt = normalizeBackupSample(pageData[key], key);
          if (pt) {
            allSamples.push(pt);
            addedOnPage += 1;
          }
        }

        const newestKey = keys[keys.length - 1];
        if (onPageProgress) onPageProgress(allSamples.length);

        const reachedEnd =
          keys.length < (lastKey === null ? pageSize : pageSize + 1) ||
          newestKey === lastKey ||
          addedOnPage === 0;

        lastKey = newestKey;
        page += 1;

        if (reachedEnd) break;
        await yieldToMain();
      }
    } catch (err) {
      if (err && err.name === 'AbortError') throw err;
      // Fallback to single GET if server rejected orderBy/startAt (e.g., HTTP 400)
      if (allSamples.length === 0 && err && err.status === 400) {
        const fullUrl = buildFirebaseUrl(firebaseUrl, trailPath, {}, firebaseToken);
        const fullData = await fetchJsonReadOnly(fullUrl, fetchImpl, signal);
        const fallbackSamples = extractSamplesFromTrailPayload(fullData);
        fallbackSamples.sort((a, b) => (a.ts || 0) - (b.ts || 0));
        if (onPageProgress) onPageProgress(fallbackSamples.length);
        return fallbackSamples;
      }
      throw err;
    }

    allSamples.sort((a, b) => (a.ts || 0) - (b.ts || 0));
    return allSamples;
  }

  /**
   * Fetch sessions list from Firebase RTDB (/fleet/sessions.json with fallback to /fleet/trails.json).
   * Strictly read-only GET.
   */
  async function fetchSessionIndex(config) {
    const {
      firebaseUrl,
      firebaseToken = '',
      fetchImpl = global.fetch.bind(global),
      signal
    } = config;

    const sessionsUrl = buildFirebaseUrl(firebaseUrl, 'fleet/sessions', {}, firebaseToken);
    try {
      const data = await fetchJsonReadOnly(sessionsUrl, fetchImpl, signal);
      if (data && typeof data === 'object' && Object.keys(data).length > 0) {
        return Object.entries(data)
          .filter(([, v]) => v && typeof v === 'object')
          .map(([k, v]) => ({
            ...v,
            sessionId: String(v.sessionId || k)
          }));
      }
    } catch (err) {
      if (err && err.name === 'AbortError') throw err;
      // Fall through to trails synthesis fallback
    }

    const trailsUrl = buildFirebaseUrl(firebaseUrl, 'fleet/trails', {}, firebaseToken);
    const trailsData = await fetchJsonReadOnly(trailsUrl, fetchImpl, signal);
    if (!trailsData || typeof trailsData !== 'object') return [];

    const synthesized = [];
    Object.entries(trailsData).forEach(([sessionId, trailVal]) => {
      if (!trailVal) return;
      const pts = Array.isArray(trailVal) ? trailVal.filter(Boolean) : Object.values(trailVal || {});
      if (pts.length === 0) return;
      const firstPt = pts[0] || {};
      const lastPt = pts[pts.length - 1] || {};
      const avgRsrp = Math.round(pts.reduce((sum, p) => sum + (Number(p.rsrp) || -100), 0) / pts.length);
      synthesized.push({
        sessionId: String(sessionId),
        vehicleId: firstPt.vehicleId || 'DT-UNIT',
        startTime: firstPt.ts || firstPt.timestamp || Date.now(),
        updatedAt: lastPt.ts || lastPt.timestamp || Date.now(),
        sampleCount: pts.length,
        operator: firstPt.operator || 'Mobile',
        rat: firstPt.rat || '5G/LTE',
        avgRsrp,
        isRecording: false
      });
    });

    return synthesized;
  }

  // ---------------------------------------------------------------------------
  // Batch Collector (Non-Blocking Bounded Concurrency)
  // ---------------------------------------------------------------------------
  async function collectSessionsData(targetSessions, options = {}) {
    const {
      firebaseUrl,
      firebaseToken = '',
      concurrency = DEFAULT_CONCURRENCY,
      pageSize = DEFAULT_PAGE_SIZE,
      fetchImpl = global.fetch.bind(global),
      localSamplesBySessionId = null,
      signal,
      onProgress
    } = options;

    const totalSessions = targetSessions.length;
    const orderedResults = new Array(totalSessions);
    const failedSessions = [];
    let completedSessions = 0;
    let totalSamplesCollected = 0;
    const inFlightSamples = new Map();

    const emitProgress = (currentSessionId, phase = 'fetching') => {
      if (!onProgress) return;
      let partialInFlight = 0;
      inFlightSamples.forEach((v) => {
        partialInFlight += v;
      });
      onProgress({
        phase,
        completedSessions,
        totalSessions,
        samplesCollected: totalSamplesCollected + partialInFlight,
        failedCount: failedSessions.length,
        currentSessionId
      });
    };

    emitProgress(null, 'fetching');

    let nextIndex = 0;

    async function worker() {
      while (nextIndex < totalSessions) {
        if (signal && signal.aborted) {
          throw new DOMException('Export cancelled', 'AbortError');
        }

        const idx = nextIndex;
        nextIndex += 1;
        const sessionMeta = targetSessions[idx];
        const sessionId = String(sessionMeta.sessionId || '');

        emitProgress(sessionId, 'fetching');

        try {
          let samples;
          if (
            localSamplesBySessionId &&
            typeof localSamplesBySessionId.has === 'function' &&
            localSamplesBySessionId.has(sessionId)
          ) {
            const rawLocal = localSamplesBySessionId.get(sessionId) || [];
            samples = rawLocal
              .map((pt, i) => normalizeBackupSample(pt, String(i)))
              .filter(Boolean)
              .sort((a, b) => (a.ts || 0) - (b.ts || 0));
          } else {
            samples = await fetchSessionTrailPaginated(sessionMeta, {
              firebaseUrl,
              firebaseToken,
              pageSize,
              fetchImpl,
              signal,
              onPageProgress: (count) => {
                inFlightSamples.set(sessionId, count);
                emitProgress(sessionId, 'fetching');
              }
            });
          }

          inFlightSamples.delete(sessionId);
          totalSamplesCollected += samples.length;
          orderedResults[idx] = {
            metadata: normalizeSessionMetadata(sessionMeta, samples),
            samples
          };
        } catch (err) {
          inFlightSamples.delete(sessionId);
          if (err && err.name === 'AbortError') throw err;
          failedSessions.push({
            sessionId,
            vehicleId: sessionMeta.vehicleId || 'DT-UNIT',
            error: err && err.message ? err.message : 'Unknown fetch error'
          });
          orderedResults[idx] = null;
        }

        completedSessions += 1;
        emitProgress(sessionId, 'fetching');
        await yieldToMain();
      }
    }

    const workerCount = Math.max(1, Math.min(concurrency, totalSessions || 1));
    const workers = [];
    for (let i = 0; i < workerCount; i += 1) {
      workers.push(worker());
    }
    await Promise.all(workers);

    return {
      sessions: orderedResults.filter(Boolean),
      failedSessions,
      totalSamples: totalSamplesCollected
    };
  }

  // ---------------------------------------------------------------------------
  // Non-Blocking Chunked Serializers (JSON & CSV)
  // ---------------------------------------------------------------------------
  function escapeCsvField(value) {
    if (value === null || value === undefined) return '';
    const str = String(value);
    if (str.includes('"') || str.includes(',') || str.includes('\n') || str.includes('\r')) {
      return `"${str.replace(/"/g, '""')}"`;
    }
    return str;
  }

  /**
   * Serialize collected backup payload into JSON text chunks without blocking the UI thread.
   */
  async function buildJsonBackupParts(collection, context = {}) {
    const exportedAt = context.exportedAt instanceof Date ? context.exportedAt : new Date();
    const headerMeta = {
      schemaVersion: BACKUP_SCHEMA_VERSION,
      format: 'drive-test-noc-backup-json',
      consoleVersion: context.consoleVersion || '1.21.0',
      readOnly: true,
      exportedAt: exportedAt.getTime(),
      exportedAtIso: exportedAt.toISOString(),
      source: {
        type: 'firebase-rtdb',
        url: context.firebaseUrl || null
      },
      exportOptions: {
        scope: context.scope || 'all',
        filters: {
          vehicleId: context.vehicleId || null,
          searchQuery: context.query || null,
          sortMode: context.sortMode || 'date-desc',
          selectedSessionId: context.selectedSessionId || null
        }
      },
      summary: {
        requestedSessionCount: context.requestedSessionCount ?? collection.sessions.length + collection.failedSessions.length,
        exportedSessionCount: collection.sessions.length,
        failedSessionCount: collection.failedSessions.length,
        totalSamples: collection.totalSamples
      },
      failedSessions: collection.failedSessions
    };

    const parts = [];
    parts.push('{\n  "backupMetadata": ');
    parts.push(JSON.stringify(headerMeta, null, 2).replace(/\n/g, '\n  '));
    parts.push(',\n  "sessions": [\n');

    for (let i = 0; i < collection.sessions.length; i += 1) {
      if (context.signal && context.signal.aborted) {
        throw new DOMException('Export cancelled', 'AbortError');
      }
      const entry = collection.sessions[i];
      const prefix = i === 0 ? '    ' : ',\n    ';
      parts.push(prefix);
      parts.push(JSON.stringify(entry));
      if (i % 10 === 9) {
        await yieldToMain();
      }
    }

    parts.push('\n  ]\n}\n');
    return parts;
  }

  /**
   * Serialize collected backup payload into RFC-4180 UTF-8 CSV chunks (with BOM for Excel).
   * Emits one metadata-only row for 0-point sessions so no archived session is silently omitted.
   */
  async function buildCsvBackupParts(collection, context = {}) {
    const parts = ['\uFEFF', `${CSV_COLUMNS.join(',')}\r\n`];
    let rowBuffer = [];
    let rowsProcessed = 0;

    const flushRows = () => {
      if (rowBuffer.length > 0) {
        parts.push(rowBuffer.join(''));
        rowBuffer = [];
      }
    };

    for (let sIdx = 0; sIdx < collection.sessions.length; sIdx += 1) {
      if (context.signal && context.signal.aborted) {
        throw new DOMException('Export cancelled', 'AbortError');
      }

      const { metadata: m, samples } = collection.sessions[sIdx];
      const sessionPrefix = [
        escapeCsvField(m.sessionId),
        escapeCsvField(m.sessionName),
        escapeCsvField(m.vehicleId),
        escapeCsvField(m.startTime),
        escapeCsvField(m.startTimeIso),
        escapeCsvField(m.updatedAt),
        escapeCsvField(m.updatedAtIso),
        escapeCsvField(m.simInfo ? m.simInfo.operator : ''),
        escapeCsvField(m.rfSummary ? m.rfSummary.rat : ''),
        escapeCsvField(m.rfSummary ? m.rfSummary.avgRsrp : ''),
        escapeCsvField(m.exportedSampleCount)
      ].join(',');

      if (!samples || samples.length === 0) {
        const emptySampleCols = new Array(CSV_COLUMNS.length - 11).fill('').join(',');
        rowBuffer.push(`${sessionPrefix},${emptySampleCols}\r\n`);
        rowsProcessed += 1;
        continue;
      }

      for (let pIdx = 0; pIdx < samples.length; pIdx += 1) {
        const p = samples[pIdx];
        const row = [
          sessionPrefix,
          escapeCsvField(pIdx + 1),
          escapeCsvField(p.ts),
          escapeCsvField(p.timestampIso),
          escapeCsvField(p.lat),
          escapeCsvField(p.lon),
          escapeCsvField(p.alt),
          escapeCsvField(p.speedKmh),
          escapeCsvField(p.bearing),
          escapeCsvField(p.accuracyM),
          escapeCsvField(p.cadenceSec),
          escapeCsvField(p.operator),
          escapeCsvField(p.simName),
          escapeCsvField(p.plmn),
          escapeCsvField(p.rat),
          escapeCsvField(p.band),
          escapeCsvField(p.pci),
          escapeCsvField(p.cellId),
          escapeCsvField(p.arfcn),
          escapeCsvField(p.tac),
          escapeCsvField(p.rsrp),
          escapeCsvField(p.rsrq),
          escapeCsvField(p.sinr),
          escapeCsvField(p.cqi),
          escapeCsvField(p.sim2Operator),
          escapeCsvField(p.sim2Name),
          escapeCsvField(p.sim2Plmn),
          escapeCsvField(p.sim2Rat),
          escapeCsvField(p.sim2Band),
          escapeCsvField(p.sim2Pci),
          escapeCsvField(p.sim2CellId),
          escapeCsvField(p.sim2Arfcn),
          escapeCsvField(p.sim2Tac),
          escapeCsvField(p.sim2Rsrp),
          escapeCsvField(p.sim2Rsrq),
          escapeCsvField(p.sim2Sinr),
          escapeCsvField(p.sim2Cqi),
          escapeCsvField(p.pingMs),
          escapeCsvField(p.jitterMs),
          escapeCsvField(p.lossPct),
          escapeCsvField(p.dlMbps),
          escapeCsvField(p.ulMbps)
        ].join(',');

        rowBuffer.push(`${row}\r\n`);
        rowsProcessed += 1;

        if (rowsProcessed % SERIALIZE_YIELD_INTERVAL === 0) {
          flushRows();
          await yieldToMain();
        }
      }
    }

    flushRows();
    return parts;
  }

  /**
   * Trigger a browser file download from Blob parts and revoke the object URL afterwards.
   */
  function triggerBlobDownload(parts, mimeType, filename) {
    const blob = new Blob(parts, { type: mimeType });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = filename;
    a.style.display = 'none';
    document.body.appendChild(a);
    a.click();
    setTimeout(() => {
      try {
        document.body.removeChild(a);
      } catch {
        // Ignore if already detached
      }
      URL.revokeObjectURL(url);
    }, 1000);
    return { sizeBytes: blob.size, filename };
  }

  /**
   * High-level end-to-end export orchestrator.
   * Returns { filename, sizeBytes, exportedSessions, failedSessions, totalSamples, parts, mimeType }.
   */
  async function runBackupExport(options = {}) {
    const rawFmt = String(options.format || 'json').toLowerCase();
    const format = rawFmt === 'csv' ? 'csv' : rawFmt === 'kmz' ? 'kmz' : rawFmt === 'pdf' ? 'pdf' : 'json';
    const colorMode = String(options.colorMode || 'rsrp').toLowerCase();
    const exportedAt = options.exportedAt instanceof Date ? options.exportedAt : new Date();
    const filename = formatBackupFilename(format, exportedAt, colorMode);
    const targetSessions = Array.isArray(options.sessions) ? options.sessions : [];

    if (targetSessions.length === 0) {
      const err = new Error('No archived sessions available to export for the selected scope.');
      err.code = 'EMPTY_SCOPE';
      throw err;
    }

    const collection = await collectSessionsData(targetSessions, {
      firebaseUrl: options.firebaseUrl,
      firebaseToken: options.firebaseToken,
      concurrency: options.concurrency || DEFAULT_CONCURRENCY,
      pageSize: options.pageSize || DEFAULT_PAGE_SIZE,
      fetchImpl: options.fetchImpl,
      localSamplesBySessionId: options.localSamplesBySessionId,
      signal: options.signal,
      onProgress: options.onProgress
    });

    if (collection.sessions.length === 0) {
      const firstErr = collection.failedSessions[0]?.error || 'Unable to fetch session data from Firebase.';
      const err = new Error(`All ${targetSessions.length} session fetch(es) failed: ${firstErr}`);
      err.code = 'ALL_FAILED';
      err.failedSessions = collection.failedSessions;
      throw err;
    }

    if (options.onProgress) {
      options.onProgress({
        phase: 'serializing',
        completedSessions: targetSessions.length,
        totalSessions: targetSessions.length,
        samplesCollected: collection.totalSamples,
        failedCount: collection.failedSessions.length,
        currentSessionId: null
      });
    }
    await yieldToMain();

    const serializerContext = {
      exportedAt,
      consoleVersion: options.consoleVersion || '1.21.0',
      firebaseUrl: options.firebaseUrl,
      scope: options.scope || 'all',
      vehicleId: options.vehicleId || null,
      query: options.query || null,
      sortMode: options.sortMode || 'date-desc',
      selectedSessionId: options.selectedSessionId || null,
      requestedSessionCount: targetSessions.length,
      colorMode,
      cellSites: Array.isArray(options.cellSites) ? options.cellSites : [],
      cellSitesApi: options.cellSitesApi || global.NOCCellSites || null,
      signal: options.signal
    };

    if (format === 'pdf') {
      const pdfApi = options.pdfApi || global.NOCPdfReport;
      if (!pdfApi || typeof pdfApi.openPrintablePdfReport !== 'function') {
        throw new Error('PDF report module (pdf-report.js) is not loaded.');
      }
      const report =
        options.triggerDownload === false
          ? { model: pdfApi.computeReportModel(collection, serializerContext), html: pdfApi.buildPrintableReportHtml(pdfApi.computeReportModel(collection, serializerContext)) }
          : pdfApi.openPrintablePdfReport(collection, serializerContext);
      return {
        format: 'pdf',
        filename,
        mimeType: 'text/html;charset=utf-8',
        sizeBytes: report.html.length,
        requestedSessions: targetSessions.length,
        exportedSessions: collection.sessions.length,
        failedSessions: collection.failedSessions,
        totalSamples: collection.totalSamples,
        parts: [report.html],
        reportModel: report.model
      };
    }

    let mimeType = 'application/json;charset=utf-8';
    let parts;
    if (format === 'kmz') {
      const kmzApi = options.kmzApi || global.NOCKmzExport;
      if (!kmzApi || typeof kmzApi.buildKmzArchive !== 'function') {
        throw new Error('KMZ exporter module (kmz-export.js) is not loaded.');
      }
      mimeType = 'application/vnd.google-earth.kmz';
      const archive = await kmzApi.buildKmzArchive(collection, serializerContext);
      parts = [archive.zipBytes];
    } else if (format === 'csv') {
      mimeType = 'text/csv;charset=utf-8';
      parts = await buildCsvBackupParts(collection, serializerContext);
    } else {
      parts = await buildJsonBackupParts(collection, serializerContext);
    }

    let sizeBytes = parts.reduce(
      (sum, p) => sum + (typeof p === 'string' ? p.length : (p && p.byteLength) || 0),
      0
    );
    if (options.triggerDownload !== false && typeof document !== 'undefined' && typeof Blob !== 'undefined') {
      const dl = triggerBlobDownload(parts, mimeType, filename);
      sizeBytes = dl.sizeBytes;
    }

    return {
      format,
      filename,
      mimeType,
      sizeBytes,
      requestedSessions: targetSessions.length,
      exportedSessions: collection.sessions.length,
      failedSessions: collection.failedSessions,
      totalSamples: collection.totalSamples,
      parts
    };
  }

  const api = {
    BACKUP_SCHEMA_VERSION,
    DEFAULT_PAGE_SIZE,
    DEFAULT_CONCURRENCY,
    CSV_COLUMNS,
    formatBackupFilename,
    filterAndSortSessions,
    resolveScopedSessions,
    normalizeBackupSample,
    normalizeSessionMetadata,
    escapeCsvField,
    fetchSessionIndex,
    fetchSessionTrailPaginated,
    collectSessionsData,
    buildJsonBackupParts,
    buildCsvBackupParts,
    triggerBlobDownload,
    runBackupExport
  };

  global.NOCBackup = api;
  if (typeof module !== 'undefined' && module.exports) {
    module.exports = api;
  }
})(typeof window !== 'undefined' ? window : globalThis);
