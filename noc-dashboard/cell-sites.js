/**
 * Cell Site / Sector Overlay & RF Serving-Cell Diagnostics (v1.18.0)
 * Pure JS (UMD: window.NOCCellSites + CommonJS for Node tests).
 * Supports flexible CSV tower imports, geodesic sector wedges,
 * serving-cell matching by PCI, and Overshooting / Swap-Sector detection.
 */
(function initCellSites(global) {
  'use strict';

  const EARTH_RADIUS_M = 6371000;
  const DEG_TO_RAD = Math.PI / 180;
  const RAD_TO_DEG = 180 / Math.PI;
  const STORAGE_KEY = 'noc_cell_sites_v1';

  const HEADER_ALIASES = {
    siteName: ['site_name', 'sitename', 'site', 'name', 'cell_name', 'cellname', 'cell', 'sector_name', 'sector', 'enodeb_name', 'gnodeb_name'],
    lat: ['lat', 'latitude', 'site_lat', 'y'],
    lon: ['lon', 'lng', 'long', 'longitude', 'site_lon', 'site_lng', 'x'],
    azimuth: ['azimuth', 'az', 'bearing', 'dir', 'direction', 'ant_azimuth', 'ant_dir', 'antenna_azimuth'],
    pci: ['pci', 'psc', 'phycellid', 'phys_cell_id', 'physical_cell_id'],
    beamwidth: ['beamwidth', 'hbw', 'beam_width', 'h_beamwidth', 'ant_beamwidth'],
    radiusM: ['radius_m', 'radius', 'sector_radius', 'range_m', 'beam_radius'],
    band: ['band', 'freq_band', 'lte_band', 'nr_band', 'frequency'],
    operator: ['operator', 'carrier', 'plmn', 'network', 'provider']
  };

  function escapeXml(str) {
    return String(str ?? '')
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&apos;');
  }

  function parseCsvLine(line) {
    const out = [];
    let cur = '';
    let inQuotes = false;
    for (let i = 0; i < line.length; i++) {
      const ch = line[i];
      if (inQuotes) {
        if (ch === '"' && line[i + 1] === '"') {
          cur += '"';
          i++;
        } else if (ch === '"') {
          inQuotes = false;
        } else {
          cur += ch;
        }
      } else if (ch === '"') {
        inQuotes = true;
      } else if (ch === ',') {
        out.push(cur.trim());
        cur = '';
      } else {
        cur += ch;
      }
    }
    out.push(cur.trim());
    return out;
  }

  function normalizeHeader(h) {
    return String(h || '')
      .replace(/^\uFEFF/, '')
      .trim()
      .toLowerCase()
      .replace(/[\s-]+/g, '_');
  }

  function findColumnIndex(headers, aliases) {
    for (const alias of aliases) {
      const idx = headers.indexOf(alias);
      if (idx !== -1) return idx;
    }
    return -1;
  }

  function toNum(val) {
    if (val === null || val === undefined || val === '') return null;
    const n = Number(String(val).trim());
    return Number.isFinite(n) ? n : null;
  }

  /**
   * Parse a CSV string into normalized cell site sector records.
   * Returns { sites, skipped, errors }.
   */
  function parseCellSiteCsv(csvText) {
    const rawLines = String(csvText || '')
      .replace(/\r\n/g, '\n')
      .replace(/\r/g, '\n')
      .split('\n')
      .filter((l) => l.trim().length > 0);

    if (rawLines.length < 2) {
      return { sites: [], skipped: 0, errors: ['CSV must include a header row and at least one site row.'] };
    }

    const headers = parseCsvLine(rawLines[0]).map(normalizeHeader);
    const col = {
      siteName: findColumnIndex(headers, HEADER_ALIASES.siteName),
      lat: findColumnIndex(headers, HEADER_ALIASES.lat),
      lon: findColumnIndex(headers, HEADER_ALIASES.lon),
      azimuth: findColumnIndex(headers, HEADER_ALIASES.azimuth),
      pci: findColumnIndex(headers, HEADER_ALIASES.pci),
      beamwidth: findColumnIndex(headers, HEADER_ALIASES.beamwidth),
      radiusM: findColumnIndex(headers, HEADER_ALIASES.radiusM),
      band: findColumnIndex(headers, HEADER_ALIASES.band),
      operator: findColumnIndex(headers, HEADER_ALIASES.operator)
    };

    const errors = [];
    if (col.lat === -1 || col.lon === -1) {
      errors.push('Missing required latitude/longitude columns (lat, lon).');
      return { sites: [], skipped: rawLines.length - 1, errors };
    }

    const sites = [];
    let skipped = 0;

    for (let r = 1; r < rawLines.length; r++) {
      const fields = parseCsvLine(rawLines[r]);
      const lat = toNum(fields[col.lat]);
      const lon = toNum(fields[col.lon]);
      if (lat === null || lon === null || lat < -90 || lat > 90 || lon < -180 || lon > 180) {
        skipped++;
        continue;
      }
      const rawAz = col.azimuth !== -1 ? toNum(fields[col.azimuth]) : 0;
      const azimuth = rawAz === null ? 0 : ((rawAz % 360) + 360) % 360;
      const pciVal = col.pci !== -1 ? toNum(fields[col.pci]) : null;
      const pci = pciVal !== null ? Math.round(pciVal) : null;
      const rawBw = col.beamwidth !== -1 ? toNum(fields[col.beamwidth]) : 65;
      const beamwidth = rawBw !== null && rawBw >= 5 && rawBw <= 360 ? rawBw : 65;
      const rawRad = col.radiusM !== -1 ? toNum(fields[col.radiusM]) : 400;
      const radiusM = rawRad !== null && rawRad >= 50 && rawRad <= 10000 ? rawRad : 400;
      const siteName =
        (col.siteName !== -1 ? fields[col.siteName] : '') ||
        `Site_${r}${pci !== null ? `_PCI${pci}` : ''}`;

      sites.push({
        id: `${siteName}_${pci ?? 'x'}_${azimuth}_${r}`,
        siteName,
        lat,
        lon,
        azimuth,
        pci,
        beamwidth,
        radiusM,
        band: col.band !== -1 ? String(fields[col.band] || '').trim() : '',
        operator: col.operator !== -1 ? String(fields[col.operator] || '').trim() : ''
      });
    }

    return { sites, skipped, errors };
  }

  function haversineDistanceMeters(lat1, lon1, lat2, lon2) {
    const dLat = (lat2 - lat1) * DEG_TO_RAD;
    const dLon = (lon2 - lon1) * DEG_TO_RAD;
    const a =
      Math.sin(dLat / 2) * Math.sin(dLat / 2) +
      Math.cos(lat1 * DEG_TO_RAD) * Math.cos(lat2 * DEG_TO_RAD) *
      Math.sin(dLon / 2) * Math.sin(dLon / 2);
    return 2 * EARTH_RADIUS_M * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0, 1 - a)));
  }

  function bearingDegrees(lat1, lon1, lat2, lon2) {
    const phi1 = lat1 * DEG_TO_RAD;
    const phi2 = lat2 * DEG_TO_RAD;
    const dLam = (lon2 - lon1) * DEG_TO_RAD;
    const y = Math.sin(dLam) * Math.cos(phi2);
    const x = Math.cos(phi1) * Math.sin(phi2) - Math.sin(phi1) * Math.cos(phi2) * Math.cos(dLam);
    return ((Math.atan2(y, x) * RAD_TO_DEG) + 360) % 360;
  }

  function angularDeltaDegrees(a, b) {
    const diff = Math.abs((((a - b) % 360) + 360) % 360);
    return diff > 180 ? 360 - diff : diff;
  }

  function destinationPoint(lat, lon, bearingDeg, distanceMeters) {
    const angDist = distanceMeters / EARTH_RADIUS_M;
    const brng = bearingDeg * DEG_TO_RAD;
    const lat1 = lat * DEG_TO_RAD;
    const lon1 = lon * DEG_TO_RAD;

    const sinLat2 = Math.sin(lat1) * Math.cos(angDist) + Math.cos(lat1) * Math.sin(angDist) * Math.cos(brng);
    const lat2 = Math.asin(Math.max(-1, Math.min(1, sinLat2)));
    const lon2 =
      lon1 +
      Math.atan2(
        Math.sin(brng) * Math.sin(angDist) * Math.cos(lat1),
        Math.cos(angDist) - Math.sin(lat1) * Math.sin(lat2)
      );
    return [lat2 * RAD_TO_DEG, lon2 * RAD_TO_DEG];
  }

  /**
   * Build closed [lat, lon] polygon coordinates for a sector wedge (or circle for omni 360°).
   */
  function buildSectorPolygonCoords(site, steps = 12) {
    const bw = Number(site.beamwidth) || 65;
    const radius = Number(site.radiusM) || 400;
    const coords = [];
    if (bw >= 359) {
      const n = Math.max(steps * 2, 24);
      for (let i = 0; i <= n; i++) {
        coords.push(destinationPoint(site.lat, site.lon, (360 * i) / n, radius));
      }
      return coords;
    }

    const startDeg = site.azimuth - bw / 2;
    coords.push([site.lat, site.lon]);
    for (let i = 0; i <= steps; i++) {
      const deg = startDeg + (bw * i) / steps;
      coords.push(destinationPoint(site.lat, site.lon, deg, radius));
    }
    coords.push([site.lat, site.lon]);
    return coords;
  }

  /**
   * Match a sample (with lat, lon, pci) to the nearest PCI-matching cell site
   * and flag potential Overshooting (> overshootMeters) or Swap Sector / Back-Lobe (> 90° off azimuth).
   */
  function matchSampleToSite(sample, sites, options = {}) {
    if (!sample || !Array.isArray(sites) || sites.length === 0) return null;
    const pci = sample.pci !== null && sample.pci !== undefined ? Number(sample.pci) : null;
    if (pci === null || !Number.isFinite(pci) || pci <= 0) return null;

    const maxDist = options.maxDistanceM ?? 25000;
    const overshootM = options.overshootMeters ?? 3000;
    const swapMinDistM = options.swapMinDistanceM ?? 150;
    const swapAngleDeg = options.swapAngleDeg ?? 90;

    let bestSite = null;
    let bestDist = Infinity;

    for (const site of sites) {
      if (site.pci !== pci) continue;
      const d = haversineDistanceMeters(site.lat, site.lon, sample.lat, sample.lon);
      if (d <= maxDist && d < bestDist) {
        bestDist = d;
        bestSite = site;
      }
    }
    if (!bestSite) return null;

    const bearing = bearingDegrees(bestSite.lat, bestSite.lon, sample.lat, sample.lon);
    const angleDiff = bestSite.beamwidth >= 359 ? 0 : angularDeltaDegrees(bearing, bestSite.azimuth);

    let status = 'normal';
    if (bestDist > swapMinDistM && angleDiff > swapAngleDeg) {
      status = 'swap';
    } else if (bestDist > overshootM) {
      status = 'overshoot';
    }

    return {
      site: bestSite,
      sampleLat: sample.lat,
      sampleLon: sample.lon,
      pci,
      rsrp: sample.rsrp ?? null,
      simIndex: sample.simIndex ?? 1,
      distanceMeters: bestDist,
      bearingDeg: bearing,
      angleDiffDeg: angleDiff,
      status
    };
  }

  /**
   * Analyze serving-cell links across a list of samples. Keeps all swap/overshoot links
   * and strides normal links when sample volume exceeds maxLinks.
   */
  function analyzeServingLinks(samples, sites, options = {}) {
    const summary = { matched: 0, normal: 0, overshoot: 0, swap: 0 };
    if (!Array.isArray(samples) || !Array.isArray(sites) || sites.length === 0) {
      return { links: [], summary };
    }

    const maxLinks = options.maxLinks ?? 1500;
    const anomalies = [];
    const normals = [];

    for (const s of samples) {
      const m = matchSampleToSite(s, sites, options);
      if (!m) continue;
      summary.matched++;
      summary[m.status]++;
      if (m.status === 'normal') {
        normals.push(m);
      } else {
        anomalies.push(m);
      }
    }

    const normalBudget = Math.max(0, maxLinks - anomalies.length);
    let keptNormals = normals;
    if (normals.length > normalBudget && normalBudget > 0) {
      const stride = Math.ceil(normals.length / normalBudget);
      keptNormals = normals.filter((_, idx) => idx % stride === 0);
    } else if (normalBudget === 0) {
      keptNormals = [];
    }

    return { links: anomalies.concat(keptNormals), summary };
  }

  function buildCellSitesKmlStylesXml() {
    return (
      '  <Style id="cell_sector_poly"><LineStyle><color>fff8bd38</color><width>2</width></LineStyle>' +
      '<PolyStyle><color>40f8bd38</color></PolyStyle></Style>\n' +
      '  <Style id="cell_tower_pin"><IconStyle><color>fff8bd38</color><scale>0.85</scale>' +
      '<Icon><href>http://maps.google.com/mapfiles/kml/shapes/triangle.png</href></Icon></IconStyle>' +
      '<LabelStyle><scale>0.75</scale></LabelStyle></Style>\n' +
      '  <Style id="serving_line_normal"><LineStyle><color>9981b910</color><width>1.5</width></LineStyle></Style>\n' +
      '  <Style id="serving_line_overshoot"><LineStyle><color>cc1673f9</color><width>2.5</width></LineStyle></Style>\n' +
      '  <Style id="serving_line_swap"><LineStyle><color>ee4444ef</color><width>3</width></LineStyle></Style>\n'
    );
  }

  function buildCellSitesKmlXml(sites, servingLinks = [], summary = null) {
    if (!Array.isArray(sites) || sites.length === 0) return '';
    const parts = [];
    parts.push('  <Folder>\n    <name>Cell Sites &amp; Sectors (' + sites.length + ')</name>\n');
    for (const site of sites) {
      const ring = buildSectorPolygonCoords(site, 12)
        .map(([lat, lon]) => `${lon.toFixed(6)},${lat.toFixed(6)},0`)
        .join(' ');
      const desc =
        `Site: ${escapeXml(site.siteName)}<br/>PCI: ${site.pci ?? 'N/A'} | Azimuth: ${site.azimuth}° | ` +
        `Beamwidth: ${site.beamwidth}° | Band: ${escapeXml(site.band || 'N/A')} | Operator: ${escapeXml(site.operator || 'N/A')}`;
      parts.push(
        `    <Placemark><name>${escapeXml(site.siteName)} (PCI:${site.pci ?? '-'} · ${site.azimuth}°)</name>` +
        `<description><![CDATA[${desc}]]></description><styleUrl>#cell_sector_poly</styleUrl>` +
        `<Polygon><tessellate>1</tessellate><altitudeMode>clampToGround</altitudeMode>` +
        `<outerBoundaryIs><LinearRing><coordinates>${ring}</coordinates></LinearRing></outerBoundaryIs></Polygon></Placemark>\n`
      );
      parts.push(
        `    <Placemark><name>${escapeXml(site.siteName)}</name>` +
        `<description><![CDATA[${desc}]]></description><styleUrl>#cell_tower_pin</styleUrl>` +
        `<Point><coordinates>${site.lon.toFixed(6)},${site.lat.toFixed(6)},0</coordinates></Point></Placemark>\n`
      );
    }
    parts.push('  </Folder>\n');

    if (Array.isArray(servingLinks) && servingLinks.length > 0) {
      const labelSuffix = summary
        ? ` (${summary.matched} matched · ${summary.overshoot} overshoot · ${summary.swap} swap)`
        : ` (${servingLinks.length})`;
      parts.push(`  <Folder>\n    <name>Serving Cell Links${escapeXml(labelSuffix)}</name>\n    <visibility>0</visibility>\n`);
      for (const link of servingLinks) {
        const styleId =
          link.status === 'swap'
            ? 'serving_line_swap'
            : link.status === 'overshoot'
              ? 'serving_line_overshoot'
              : 'serving_line_normal';
        const distKm = (link.distanceMeters / 1000).toFixed(2);
        const tag = link.status === 'swap' ? 'SWAP/BACK-LOBE' : link.status === 'overshoot' ? 'OVERSHOOT' : 'SERVING';
        parts.push(
          `    <Placemark><name>${tag}: ${escapeXml(link.site.siteName)} PCI:${link.pci} (${distKm} km, Δ${Math.round(link.angleDiffDeg)}°)</name>` +
          `<visibility>0</visibility><styleUrl>#${styleId}</styleUrl>` +
          `<LineString><tessellate>1</tessellate><altitudeMode>clampToGround</altitudeMode><coordinates>` +
          `${link.site.lon.toFixed(6)},${link.site.lat.toFixed(6)},0 ${link.sampleLon.toFixed(6)},${link.sampleLat.toFixed(6)},0` +
          `</coordinates></LineString></Placemark>\n`
        );
      }
      parts.push('  </Folder>\n');
    }

    return parts.join('');
  }

  function buildCellSitesCloudPayload(sites, source = 'NOC Dashboard v1.20.1', updatedAt = Date.now()) {
    const clean = (Array.isArray(sites) ? sites : []).map((s) => ({
      siteName: String(s.siteName || 'Site'),
      lat: Number(s.lat),
      lon: Number(s.lon),
      azimuth: Number(s.azimuth || 0),
      pci: s.pci !== null && s.pci !== undefined ? Math.round(Number(s.pci)) : null,
      beamwidth: Number(s.beamwidth || 65),
      radiusM: Number(s.radiusM || 400),
      band: String(s.band || ''),
      operator: String(s.operator || '')
    }));
    return {
      updatedAt: Number(updatedAt) || Date.now(),
      source: String(source || 'NOC Dashboard'),
      count: clean.length,
      sites: clean
    };
  }

  function parseCellSitesCloudPayload(raw) {
    if (!raw || typeof raw !== 'object') return null;
    const updatedAt = Number(raw.updatedAt) || 0;
    const source = String(raw.source || 'Cloud');
    const rawList = Array.isArray(raw.sites) ? raw.sites : [];
    const sites = [];
    for (let i = 0; i < rawList.length; i++) {
      const o = rawList[i];
      if (!o || typeof o !== 'object') continue;
      const lat = toNum(o.lat ?? o.latitude);
      const lon = toNum(o.lon ?? o.longitude);
      if (lat === null || lon === null) continue;
      const pciNum = toNum(o.pci);
      const azNum = toNum(o.azimuth);
      const bwNum = toNum(o.beamwidth);
      const radNum = toNum(o.radiusM ?? o.radiusMeters);
      const siteName = String(o.siteName || `Site_${i + 1}`);
      const azimuth = azNum === null ? 0 : ((azNum % 360) + 360) % 360;
      const pci = pciNum !== null ? Math.round(pciNum) : null;
      sites.push({
        id: `${siteName}_${pci ?? 'x'}_${azimuth}_${i}`,
        siteName,
        lat,
        lon,
        azimuth,
        pci,
        beamwidth: bwNum !== null && bwNum >= 5 && bwNum <= 360 ? bwNum : 65,
        radiusM: radNum !== null && radNum >= 50 && radNum <= 10000 ? radNum : 400,
        band: String(o.band || ''),
        operator: String(o.operator || '')
      });
    }
    return { updatedAt, source, sites };
  }

  function buildFirebaseCellSitesUrl(firebaseUrl, token = '') {
    const cleanUrl = String(firebaseUrl || '').trim().replace(/\/+$/, '');
    if (!cleanUrl) return null;
    const cleanToken = String(token || '').trim();
    const auth = cleanToken ? `?auth=${encodeURIComponent(cleanToken)}` : '';
    return `${cleanUrl}/fleet/cellSites.json${auth}`;
  }

  async function fetchCellSitesFromFirebase(firebaseUrl, token = '', fetchImpl = null) {
    const url = buildFirebaseCellSitesUrl(firebaseUrl, token);
    const fetcher = fetchImpl || (typeof fetch === 'function' ? fetch : null);
    if (!url || !fetcher) return null;
    const resp = await fetcher(url, { method: 'GET', headers: { Accept: 'application/json' } });
    if (!resp.ok) return null;
    const json = await resp.json();
    return parseCellSitesCloudPayload(json);
  }

  async function pushCellSitesToFirebase(firebaseUrl, token = '', sites = [], source = 'NOC Dashboard v1.20.1', fetchImpl = null) {
    const url = buildFirebaseCellSitesUrl(firebaseUrl, token);
    const fetcher = fetchImpl || (typeof fetch === 'function' ? fetch : null);
    if (!url || !fetcher) return { ok: false, updatedAt: Date.now() };
    const payload = buildCellSitesCloudPayload(sites, source);
    const resp = await fetcher(url, {
      method: 'PUT',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(payload)
    });
    return { ok: resp.ok, updatedAt: payload.updatedAt, payload };
  }

  function loadStoredCellSitesState() {
    try {
      if (typeof localStorage === 'undefined') return { sites: [], updatedAt: 0 };
      const raw = localStorage.getItem(STORAGE_KEY);
      if (!raw) return { sites: [], updatedAt: 0 };
      const parsed = JSON.parse(raw);
      if (Array.isArray(parsed)) return { sites: parsed, updatedAt: 0 };
      if (parsed && Array.isArray(parsed.sites)) {
        return { sites: parsed.sites, updatedAt: Number(parsed.updatedAt) || 0 };
      }
      return { sites: [], updatedAt: 0 };
    } catch {
      return { sites: [], updatedAt: 0 };
    }
  }

  function loadStoredCellSites() {
    return loadStoredCellSitesState().sites;
  }

  function saveStoredCellSites(sites, updatedAt = Date.now()) {
    try {
      if (typeof localStorage === 'undefined') return;
      localStorage.setItem(
        STORAGE_KEY,
        JSON.stringify({ updatedAt: Number(updatedAt) || Date.now(), sites: Array.isArray(sites) ? sites : [] })
      );
    } catch {
      // Ignore storage quota errors
    }
  }

  const api = {
    STORAGE_KEY,
    parseCellSiteCsv,
    haversineDistanceMeters,
    bearingDegrees,
    angularDeltaDegrees,
    destinationPoint,
    buildSectorPolygonCoords,
    matchSampleToSite,
    analyzeServingLinks,
    buildCellSitesKmlStylesXml,
    buildCellSitesKmlXml,
    buildCellSitesCloudPayload,
    parseCellSitesCloudPayload,
    fetchCellSitesFromFirebase,
    pushCellSitesToFirebase,
    loadStoredCellSitesState,
    loadStoredCellSites,
    saveStoredCellSites
  };

  global.NOCCellSites = api;
  if (typeof module !== 'undefined' && module.exports) {
    module.exports = api;
  }
})(typeof window !== 'undefined' ? window : globalThis);
