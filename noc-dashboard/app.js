/**
 * NOC Live Fleet Telemetry & GIS Dashboard — Drive Test LTE/5G v1.21.0
 * Features:
 * 1. 100% Real-Time Live Fleet Telemetry & Multi-SIM RF Inspector + Active QoS
 * 2. Historical Session Playback with Timeline Scrubber & Marker Animation
 * 3. Multi-Vehicle Coverage Heatmap (IDW Spatial Interpolation - RSRP & SINR)
 * 4. PWA 2.0 (Offline Shell & Snapshots, WCO, Wake Lock, Badging, File Handlers)
 * 5. Read-Only Archive Backup Export (JSON, CSV, 7-Mode Browser KMZ & A4 Vector PDF Report)
 * 6. Shared Cell Site / Sector Overlay (Firebase RTDB Sync + Overshooting & Swap Diagnostics)
 */

const NOC_VERSION = '1.21.0';

// ---------------------------------------------------------------------------
// Color Palettes & Thresholds
// ---------------------------------------------------------------------------
const COLORS = {
  tier1: '#10b981', // >= -85 dBm (Excellent)
  tier2: '#22c55e', // -85 to -95 dBm (Good)
  tier3: '#eab308', // -95 to -105 dBm (Fair)
  tier4: '#f97316', // -105 to -115 dBm (Poor)
  tier5: '#ef4444'  // < -115 dBm (Coverage Hole)
};

// ---------------------------------------------------------------------------
// Safe DOM helpers — untrusted telemetry is NEVER interpolated into HTML.
// All dynamic text goes through textContent; only trusted static SVG markup
// uses trustedHtml(). Event handling is delegated (see DOMContentLoaded).
// ---------------------------------------------------------------------------
function makeEl(tag, options = {}) {
  const node = document.createElement(tag);
  if (options.className) node.className = options.className;
  if (options.text !== undefined && options.text !== null) node.textContent = String(options.text);
  if (options.attrs) {
    Object.keys(options.attrs).forEach((key) => {
      const value = options.attrs[key];
      if (value !== undefined && value !== null) node.setAttribute(key, String(value));
    });
  }
  if (options.trustedHtml) node.innerHTML = options.trustedHtml;
  return node;
}

const TRUSTED_ICONS = {
  radar: '<svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="#38bdf8" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4.93 4.93a10 10 0 0 1 14.14 0"/><path d="M7.76 7.76a6 6 0 0 1 8.48 0"/><circle cx="12" cy="12" r="2"/><path d="M12 14v8"/></svg>',
  warning: '<svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="#ef4444" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><circle cx="12" cy="12" r="10"/><line x1="12" y1="8" x2="12" y2="12"/><line x1="12" y1="16" x2="12.01" y2="16"/></svg>'
};

/** Replace all children of `parent` with `nodes` (no HTML parsing of data). */
function replaceChildrenSafe(parent, nodes) {
  if (!parent) return;
  parent.replaceChildren(...nodes);
}

function getRsrpColor(rsrp) {
  if (rsrp === null || rsrp === undefined || isNaN(rsrp)) return '#94a3b8';
  const val = Number(rsrp);
  if (val >= -85) return COLORS.tier1;
  if (val >= -95) return COLORS.tier2;
  if (val >= -105) return COLORS.tier3;
  if (val >= -115) return COLORS.tier4;
  return COLORS.tier5;
}

function getSinrColor(sinr) {
  if (sinr === null || sinr === undefined || isNaN(sinr)) return '#94a3b8';
  const val = Number(sinr);
  if (val >= 20) return COLORS.tier1;
  if (val >= 13) return COLORS.tier2;
  if (val >= 5)  return COLORS.tier3;
  if (val >= 0)  return COLORS.tier4;
  return COLORS.tier5;
}

function calculateBearing(lat1, lon1, lat2, lon2) {
  const toRad = (deg) => (deg * Math.PI) / 180;
  const toDeg = (rad) => (rad * 180) / Math.PI;
  const dLon = toRad(lon2 - lon1);
  const y = Math.sin(dLon) * Math.cos(toRad(lat2));
  const x = Math.cos(toRad(lat1)) * Math.sin(toRad(lat2)) - Math.sin(toRad(lat1)) * Math.cos(toRad(lat2)) * Math.cos(dLon);
  return (toDeg(Math.atan2(y, x)) + 360) % 360;
}

// ---------------------------------------------------------------------------
// Global NOC State
// ---------------------------------------------------------------------------
const state = {
  mode: 'LIVE', // 'LIVE' | 'PLAYBACK'
  vehicles: new Map(), // vehicleId -> { data, marker, polyline, trail: [], rfPoints: [] }
  selectedVehicleId: null,
  alerts: [],
  totalSamples: 0,
  firebaseUrl: '',
  firebaseToken: '',
  pollTimer: null,

  // Historical Session Playback
  playback: {
    sessions: new Map(), // sessionId -> metadata
    currentSessionId: null,
    samples: [], // array of { lat, lon, rsrp, sinr, pci, rat, speed, ts, ... }
    currentIndex: 0,
    isPlaying: false,
    speed: 1, // 1, 2, 5
    playTimer: null,
    marker: null,
    fullPolyline: null,
    playedCasing: null,
    playedPolyline: null
  },

  // Multi-Vehicle Coverage Heatmap
  heatmap: {
    enabled: false,
    metric: 'RSRP', // 'RSRP' | 'SINR'
    opacity: 0.52,
    layer: null
  },

  // Read-Only Archive Backup Export
  backup: {
    isExporting: false,
    isHydrating: false,
    scope: 'all', // 'all' | 'filtered' | 'selected'
    lastFormat: 'json',
    kmzColorMode: 'rsrp',
    abortController: null,
    isPopoverOpen: false,
    activeTriggerEl: null,
    localSamplesBySessionId: new Map()
  },
  cellSites: {
    sites: [],
    updatedAt: 0,
    showSectors: true,
    showServingLinks: true,
    sectorLayer: null,
    servingLayer: null
  }
};

// ---------------------------------------------------------------------------
// Formatting Helpers (Consistent Dates, RAT Labels, Numbers)
// ---------------------------------------------------------------------------
const SHORT_MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

function formatSessionDate(ts) {
  if (!ts) return '—';
  const d = new Date(Number(ts));
  if (isNaN(d.getTime())) return '—';
  const day = String(d.getDate()).padStart(2, '0');
  const mon = SHORT_MONTHS[d.getMonth()];
  const beYear = d.getFullYear() + 543;
  const hh = String(d.getHours()).padStart(2, '0');
  const mm = String(d.getMinutes()).padStart(2, '0');
  return `${day} ${mon} ${beYear} · ${hh}:${mm}`;
}

function formatTime24(ts, includeSeconds = true) {
  if (!ts) return includeSeconds ? '--:--:--' : '--:--';
  const d = new Date(Number(ts));
  if (isNaN(d.getTime())) return includeSeconds ? '--:--:--' : '--:--';
  const hh = String(d.getHours()).padStart(2, '0');
  const mm = String(d.getMinutes()).padStart(2, '0');
  if (!includeSeconds) return `${hh}:${mm}`;
  const ss = String(d.getSeconds()).padStart(2, '0');
  return `${hh}:${mm}:${ss}`;
}

function formatRatLabel(rat) {
  if (!rat) return 'N/A';
  const upper = String(rat).toUpperCase().trim();
  if (upper === 'NR_NSA') return '5G NSA';
  if (upper === 'NR_SA') return '5G SA';
  if (upper === 'UNKNOWN') return 'N/A';
  return upper;
}

function formatCount(n) {
  const num = Number(n);
  if (isNaN(num)) return '0';
  return num.toLocaleString('en-US');
}

// ---------------------------------------------------------------------------
// Leaflet Map Initialization
// ---------------------------------------------------------------------------
let map;
function initMap() {
  map = L.map('map', {
    center: [13.7563, 100.5018], // Bangkok Center
    zoom: 12,
    zoomControl: false
  });

  // Position dark-themed zoom control on bottom-right so top toolbar never overlaps it
  L.control.zoom({ position: 'bottomright' }).addTo(map);

  // OpenStreetMap with Dark NOC Styling
  L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
    attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors',
    maxZoom: 19,
    className: 'dark-noc-tile'
  }).addTo(map);

  initHeatmapLayer();
}

// ---------------------------------------------------------------------------
// Coverage Heatmap Layer Setup
// ---------------------------------------------------------------------------
function initHeatmapLayer() {
  if (state.heatmap.layer) return;

  const LayerClass = (typeof RfHeatmapLayer !== 'undefined')
    ? RfHeatmapLayer
    : (window.L && window.L.RfHeatmapLayer ? window.L.RfHeatmapLayer : null);

  if (LayerClass) {
    state.heatmap.layer = new LayerClass({
      radius: 52,
      cellSize: 5,
      power: 2,
      opacity: state.heatmap.opacity,
      metric: state.heatmap.metric,
      visible: state.heatmap.enabled
    });
    state.heatmap.layer.addTo(map);
  }
}

function setHeatmapOpacity(percent) {
  const clamped = Math.max(15, Math.min(95, Number(percent) || 52));
  state.heatmap.opacity = clamped / 100;
  const valEl = document.getElementById('heatmap-opacity-val');
  if (valEl) valEl.textContent = `${clamped}%`;
  if (state.heatmap.layer) {
    state.heatmap.layer.setOptions({ opacity: state.heatmap.opacity });
  }
}

function updateHeatmapData() {
  if (!state.heatmap.layer) {
    initHeatmapLayer();
  }
  if (!state.heatmap.layer) return;

  let points = [];
  if (state.mode === 'LIVE') {
    state.vehicles.forEach((entry) => {
      if (entry.rfPoints && entry.rfPoints.length > 0) {
        points.push(...entry.rfPoints);
      } else if (entry.data && entry.data.lat && entry.data.lon) {
        points.push({
          lat: entry.data.lat,
          lon: entry.data.lon,
          rsrp: entry.data.rsrp,
          sinr: entry.data.sinr
        });
      }
    });
  } else if (state.mode === 'PLAYBACK') {
    points = state.playback.samples.map(p => ({
      lat: p.lat,
      lon: p.lon,
      rsrp: p.rsrp,
      sinr: p.sinr
    }));
  }

  state.heatmap.layer.setMetric(state.heatmap.metric);
  state.heatmap.layer.setData(points);
  refreshCellSiteServingLinks();
}

// ---------------------------------------------------------------------------
// Cell Site / Sector Overlay & Serving Link Rendering
// ---------------------------------------------------------------------------
function ensureCellSiteLayers() {
  if (!map) return;
  if (!state.cellSites.sectorLayer) {
    state.cellSites.sectorLayer = L.layerGroup().addTo(map);
  }
  if (!state.cellSites.servingLayer) {
    state.cellSites.servingLayer = L.layerGroup().addTo(map);
  }
}

function updateCellSiteToolbarUI() {
  const count = state.cellSites.sites.length;
  const label = document.getElementById('cell-sites-btn-label');
  const btnLinks = document.getElementById('btn-toggle-serving-links');
  const btnClear = document.getElementById('btn-clear-cell-sites');
  if (label) {
    label.textContent = count > 0 ? `SITES (${count})` : 'CELL SITES';
  }
  if (btnLinks) {
    btnLinks.hidden = count === 0;
    btnLinks.classList.toggle('active', state.cellSites.showServingLinks);
  }
  if (btnClear) {
    btnClear.hidden = count === 0;
  }
}

function renderCellSiteSectors() {
  if (!window.NOCCellSites || !map) return;
  ensureCellSiteLayers();
  state.cellSites.sectorLayer.clearLayers();
  if (!state.cellSites.showSectors || state.cellSites.sites.length === 0) return;

  for (const site of state.cellSites.sites) {
    const coords = window.NOCCellSites.buildSectorPolygonCoords(site, 12);
    const poly = L.polygon(coords, {
      color: '#38bdf8',
      weight: 1.5,
      fillColor: '#38bdf8',
      fillOpacity: 0.18
    });
    // DOM-built popup: imported CSV site names are untrusted text, never HTML.
    const popupNode = makeEl('div');
    popupNode.appendChild(makeEl('strong', { text: site.siteName ?? 'N/A' }));
    popupNode.appendChild(makeEl('br'));
    popupNode.appendChild(makeEl('span', {
      text: `PCI: ${site.pci ?? 'N/A'} · Azimuth: ${site.azimuth}° (${site.beamwidth}°)`
    }));
    popupNode.appendChild(makeEl('br'));
    popupNode.appendChild(makeEl('span', {
      text: `Band: ${site.band || 'N/A'} · Operator: ${site.operator || 'N/A'}`
    }));
    poly.bindPopup(popupNode);
    poly.addTo(state.cellSites.sectorLayer);

    L.circleMarker([site.lat, site.lon], {
      radius: 4,
      color: '#e0f2fe',
      weight: 1.5,
      fillColor: '#0284c7',
      fillOpacity: 0.95
    })
      .bindPopup(popupHtml)
      .addTo(state.cellSites.sectorLayer);
  }
}

function collectActiveSamplesForServingLinks() {
  const samples = [];
  if (state.mode === 'PLAYBACK' && Array.isArray(state.playback.samples)) {
    for (const p of state.playback.samples) {
      if (p.lat == null || p.lon == null) continue;
      if (p.pci != null) samples.push({ lat: p.lat, lon: p.lon, pci: p.pci, rsrp: p.rsrp, simIndex: 1 });
      if (p.sim2Pci != null) samples.push({ lat: p.lat, lon: p.lon, pci: p.sim2Pci, rsrp: p.sim2Rsrp, simIndex: 2 });
    }
  } else {
    state.vehicles.forEach((entry) => {
      const d = entry.data;
      if (!d || d.lat == null || d.lon == null) return;
      if (d.pci != null) samples.push({ lat: d.lat, lon: d.lon, pci: d.pci, rsrp: d.rsrp, simIndex: 1 });
      if (d.sim2Pci != null) samples.push({ lat: d.lat, lon: d.lon, pci: d.sim2Pci, rsrp: d.sim2Rsrp, simIndex: 2 });
    });
  }
  return samples;
}

function refreshCellSiteServingLinks() {
  if (!window.NOCCellSites || !map) return;
  ensureCellSiteLayers();
  state.cellSites.servingLayer.clearLayers();
  if (!state.cellSites.showServingLinks || state.cellSites.sites.length === 0) return;

  const samples = collectActiveSamplesForServingLinks();
  if (samples.length === 0) return;

  const { links } = window.NOCCellSites.analyzeServingLinks(samples, state.cellSites.sites, { maxLinks: 600 });
  for (const link of links) {
    const color =
      link.status === 'swap' ? '#ef4444' : link.status === 'overshoot' ? '#f97316' : '#10b981';
    const weight = link.status === 'normal' ? 1.2 : 2.2;
    const opacity = link.status === 'normal' ? 0.45 : 0.85;
    const distKm = (link.distanceMeters / 1000).toFixed(2);
    const badge = link.status === 'swap' ? 'SWAP / BACK-LOBE' : link.status === 'overshoot' ? 'OVERSHOOTING' : 'NORMAL';
    L.polyline(
      [
        [link.site.lat, link.site.lon],
        [link.sampleLat, link.sampleLon]
      ],
      { color, weight, opacity, dashArray: link.status === 'normal' ? '4 4' : null }
    )
      .bindPopup(
        `<strong>${badge}</strong><br/>Site: ${link.site.siteName} (PCI ${link.pci})<br/>Distance: ${distKm} km · Offset: Δ${Math.round(link.angleDiffDeg)}°`
      )
      .addTo(state.cellSites.servingLayer);
  }
}

async function syncCellSitesFromCloud() {
  if (!window.NOCCellSites || !state.firebaseUrl) return;
  try {
    const cloud = await window.NOCCellSites.fetchCellSitesFromFirebase(state.firebaseUrl, state.firebaseToken);
    if (!cloud) return;
    if (cloud.updatedAt > state.cellSites.updatedAt || (state.cellSites.sites.length === 0 && cloud.sites.length > 0)) {
      state.cellSites.sites = cloud.sites;
      state.cellSites.updatedAt = cloud.updatedAt;
      window.NOCCellSites.saveStoredCellSites(cloud.sites, cloud.updatedAt);
      updateCellSiteToolbarUI();
      renderCellSiteSectors();
      refreshCellSiteServingLinks();
    }
  } catch (err) {
    console.warn('Cell sites cloud sync warning:', err);
  }
}

function setupCellSiteControls() {
  if (!window.NOCCellSites) return;
  const input = document.getElementById('cell-sites-file-input');
  const btnImport = document.getElementById('btn-import-cell-sites');
  const btnLinks = document.getElementById('btn-toggle-serving-links');
  const btnClear = document.getElementById('btn-clear-cell-sites');

  const stored = window.NOCCellSites.loadStoredCellSitesState();
  state.cellSites.sites = stored.sites;
  state.cellSites.updatedAt = stored.updatedAt;
  updateCellSiteToolbarUI();
  if (state.cellSites.sites.length > 0) {
    renderCellSiteSectors();
    refreshCellSiteServingLinks();
  }

  if (btnImport && input) {
    btnImport.addEventListener('click', () => input.click());
    input.addEventListener('change', async (e) => {
      const file = e.target.files && e.target.files[0];
      if (!file) return;
      try {
        const text = await file.text();
        const parsed = window.NOCCellSites.parseCellSiteCsv(text);
        if (parsed.errors.length > 0 || parsed.sites.length === 0) {
          showNocToast(parsed.errors[0] || 'No valid cell sites found in CSV.', 'error', 5000);
          return;
        }
        const now = Date.now();
        state.cellSites.sites = parsed.sites;
        state.cellSites.updatedAt = now;
        window.NOCCellSites.saveStoredCellSites(parsed.sites, now);
        updateCellSiteToolbarUI();
        renderCellSiteSectors();
        refreshCellSiteServingLinks();
        const bounds = L.latLngBounds(parsed.sites.map((s) => [s.lat, s.lon]));
        if (map && bounds.isValid()) map.fitBounds(bounds, { padding: [50, 50], maxZoom: 14 });

        let syncNote = '';
        if (state.firebaseUrl) {
          const pushed = await window.NOCCellSites.pushCellSitesToFirebase(
            state.firebaseUrl,
            state.firebaseToken,
            parsed.sites,
            `NOC Dashboard v${NOC_VERSION}`
          );
          if (pushed.ok) {
            state.cellSites.updatedAt = pushed.updatedAt;
            window.NOCCellSites.saveStoredCellSites(parsed.sites, pushed.updatedAt);
            syncNote = ' · synced to Cloud';
          }
        }
        showNocToast(`Loaded ${parsed.sites.length} cell site sectors (${parsed.skipped} skipped)${syncNote}.`, 'success', 4500);
      } catch (err) {
        showNocToast(`Failed to import CSV: ${err.message}`, 'error', 5000);
      } finally {
        input.value = '';
      }
    });
  }

  if (btnLinks) {
    btnLinks.addEventListener('click', () => {
      state.cellSites.showServingLinks = !state.cellSites.showServingLinks;
      updateCellSiteToolbarUI();
      refreshCellSiteServingLinks();
    });
  }

  if (btnClear) {
    btnClear.addEventListener('click', async () => {
      const now = Date.now();
      state.cellSites.sites = [];
      state.cellSites.updatedAt = now;
      window.NOCCellSites.saveStoredCellSites([], now);
      updateCellSiteToolbarUI();
      renderCellSiteSectors();
      refreshCellSiteServingLinks();
      if (state.firebaseUrl) {
        await window.NOCCellSites.pushCellSitesToFirebase(
          state.firebaseUrl,
          state.firebaseToken,
          [],
          `NOC Dashboard v${NOC_VERSION} (Cleared)`
        ).catch(() => {});
      }
      showNocToast('Cleared cell site overlay & synced.', 'info', 3000);
    });
  }
}

function toggleHeatmap(forcedState) {
  state.heatmap.enabled = (forcedState !== undefined) ? Boolean(forcedState) : !state.heatmap.enabled;

  const btn = document.getElementById('btn-toggle-heatmap');
  const label = document.getElementById('heatmap-btn-label');
  const metricSelector = document.getElementById('heatmap-metric-selector');

  if (state.heatmap.enabled) {
    btn.classList.add('active');
    btn.setAttribute('aria-pressed', 'true');
    label.textContent = 'HEATMAP: ON';
    metricSelector.style.display = 'flex';

    if (!state.heatmap.layer) initHeatmapLayer();
    if (state.heatmap.layer) {
      state.heatmap.layer.setVisible(true);
      updateHeatmapData();
    }
  } else {
    btn.classList.remove('active');
    btn.setAttribute('aria-pressed', 'false');
    label.textContent = 'HEATMAP: OFF';
    metricSelector.style.display = 'none';

    if (state.heatmap.layer) {
      state.heatmap.layer.setVisible(false);
    }
  }

  updateLegendForMetric();
}

function setHeatmapMetric(metric) {
  const m = String(metric).toUpperCase();
  if (m !== 'RSRP' && m !== 'SINR') return;

  state.heatmap.metric = m;

  document.querySelectorAll('.metric-pill').forEach(btn => {
    const active = btn.getAttribute('data-metric') === m;
    btn.classList.toggle('active', active);
    btn.setAttribute('aria-pressed', active ? 'true' : 'false');
  });

  if (state.heatmap.layer) {
    state.heatmap.layer.setMetric(m);
  }

  updateLegendForMetric();
}

function updateLegendForMetric() {
  const titleEl = document.getElementById('legend-title');
  const scaleEl = document.getElementById('legend-scale');
  if (!titleEl || !scaleEl) return;

  if (state.heatmap.enabled && state.heatmap.metric === 'SINR') {
    titleEl.textContent = 'SINR SIGNAL TIERS (3GPP)';
    scaleEl.innerHTML = `
      <div class="scale-item"><span class="tier-pill bg-tier1">T1</span><span class="tier-range">&ge; 20 dB</span><span class="tier-name">Excellent</span></div>
      <div class="scale-item"><span class="tier-pill bg-tier2">T2</span><span class="tier-range">13 to 20 dB</span><span class="tier-name">Good</span></div>
      <div class="scale-item"><span class="tier-pill bg-tier3">T3</span><span class="tier-range">5 to 13 dB</span><span class="tier-name">Fair</span></div>
      <div class="scale-item"><span class="tier-pill bg-tier4">T4</span><span class="tier-range">0 to 5 dB</span><span class="tier-name">Poor</span></div>
      <div class="scale-item"><span class="tier-pill bg-tier5">T5</span><span class="tier-range">&lt; 0 dB</span><span class="tier-name">Interf.</span></div>
    `;
  } else {
    titleEl.textContent = 'RSRP SIGNAL TIERS (3GPP / ITU-R)';
    scaleEl.innerHTML = `
      <div class="scale-item"><span class="tier-pill bg-tier1">T1</span><span class="tier-range">&ge; -85 dBm</span><span class="tier-name">Excellent</span></div>
      <div class="scale-item"><span class="tier-pill bg-tier2">T2</span><span class="tier-range">-85 to -95 dBm</span><span class="tier-name">Good</span></div>
      <div class="scale-item"><span class="tier-pill bg-tier3">T3</span><span class="tier-range">-95 to -105 dBm</span><span class="tier-name">Fair</span></div>
      <div class="scale-item"><span class="tier-pill bg-tier4">T4</span><span class="tier-range">-105 to -115 dBm</span><span class="tier-name">Poor</span></div>
      <div class="scale-item"><span class="tier-pill bg-tier5">T5</span><span class="tier-range">&lt; -115 dBm</span><span class="tier-name">Hole</span></div>
    `;
  }
}

// ---------------------------------------------------------------------------
// Vehicle Marker Icon Factories
// ---------------------------------------------------------------------------
function createVehicleIcon(vehicleId, bearing = 0, alertState = 'NORMAL') {
  const isAlert = alertState === 'COVERAGE_HOLE' || alertState === 'INTERFERENCE';
  const glowColor = isAlert ? '#ef4444' : '#38bdf8';
  const safeBearing = Number.isFinite(Number(bearing)) ? Number(bearing) : 0;

  // DOM-built marker: vehicleId is text, never HTML/JS source (XSS-safe).
  const root = makeEl('div', {
    className: 'custom-vehicle-marker',
    trustedHtml: '<svg width="26" height="26" viewBox="0 0 24 24" stroke="#ffffff" stroke-width="1.8" stroke-linejoin="round" aria-hidden="true"><path d="M12 2L4.5 20.29l.71.71L12 18l6.79 3 .71-.71z"/></svg>'
  });
  root.style.transform = `rotate(${safeBearing}deg)`;
  const svg = root.querySelector('svg');
  if (svg) svg.setAttribute('fill', glowColor);

  const halo = makeEl('div', { className: 'vehicle-halo' });
  halo.style.boxShadow = `0 0 14px ${glowColor}`;
  halo.style.borderColor = glowColor;
  root.prepend(halo);

  const tag = makeEl('div', { className: 'vehicle-marker-tag', text: vehicleId });
  tag.style.transform = `rotate(${-safeBearing}deg)`;
  tag.style.borderColor = glowColor;
  root.appendChild(tag);

  return L.divIcon({
    html: root,
    className: 'leaflet-vehicle-icon',
    iconSize: [34, 34],
    iconAnchor: [17, 17]
  });
}

function createPlaybackMarkerIcon(label = 'PLAYBACK', bearing = 0, rsrp = -85) {
  const color = getRsrpColor(rsrp);
  const safeBearing = Number.isFinite(Number(bearing)) ? Number(bearing) : 0;

  const root = makeEl('div', {
    className: 'custom-playback-marker',
    trustedHtml: '<svg width="26" height="26" viewBox="0 0 24 24" stroke="#ffffff" stroke-width="1.8" stroke-linejoin="round" aria-hidden="true"><path d="M12 2L4.5 20.29l.71.71L12 18l6.79 3 .71-.71z"/></svg>'
  });
  root.style.transform = `rotate(${safeBearing}deg)`;
  const svg = root.querySelector('svg');
  if (svg) svg.setAttribute('fill', color);

  const halo = makeEl('div', { className: 'playback-marker-halo' });
  halo.style.borderColor = color;
  halo.style.boxShadow = `0 0 18px ${color}`;
  root.prepend(halo);

  const tag = makeEl('div', { className: 'playback-marker-tag', text: label });
  tag.style.transform = `rotate(${-safeBearing}deg)`;
  tag.style.borderColor = color;
  root.appendChild(tag);

  return L.divIcon({
    html: root,
    className: 'leaflet-vehicle-icon',
    iconSize: [34, 34],
    iconAnchor: [17, 17]
  });
}

// ---------------------------------------------------------------------------
// Live Fleet Telemetry Management
// ---------------------------------------------------------------------------
function updateVehicle(data) {
  const vId = data.vehicleId;
  if (!vId) return;

  state.totalSamples++;
  document.getElementById('kpi-sample-count').textContent = state.totalSamples.toLocaleString();

  let entry = state.vehicles.get(vId);
  const latLng = [data.lat, data.lon];
  const rfPoint = {
    lat: data.lat,
    lon: data.lon,
    rsrp: data.rsrp,
    sinr: data.sinr
  };

  if (!entry) {
    const marker = L.marker(latLng, {
      icon: createVehicleIcon(vId, data.bearing || 0, data.alertState)
    });

    if (state.mode === 'LIVE') {
      marker.addTo(map);
    }

    marker.on('click', () => selectVehicle(vId));

    const polyline = L.polyline([], {
      color: getRsrpColor(data.rsrp),
      weight: 4,
      opacity: 0.85
    });

    if (state.mode === 'LIVE') {
      polyline.addTo(map);
    }

    entry = {
      data: data,
      marker: marker,
      polyline: polyline,
      trail: [latLng],
      rfPoints: [rfPoint]
    };
    state.vehicles.set(vId, entry);

    if (!state.selectedVehicleId && state.mode === 'LIVE') {
      selectVehicle(vId);
    }
  } else {
    entry.data = data;
    entry.marker.setLatLng(latLng);
    entry.marker.setIcon(createVehicleIcon(vId, data.bearing || 0, data.alertState));

    entry.trail.push(latLng);
    entry.rfPoints.push(rfPoint);
    if (entry.trail.length > 500) entry.trail.shift();
    if (entry.rfPoints.length > 500) entry.rfPoints.shift();

    entry.polyline.setLatLngs(entry.trail);
    entry.polyline.setStyle({ color: getRsrpColor(data.rsrp) });
  }

  // Anomaly Alerts
  if (data.alertState === 'COVERAGE_HOLE') {
    addAlert({
      type: 'COVERAGE_HOLE',
      title: `Coverage Hole Detected (${data.rsrp} dBm)`,
      desc: `${vId} (${data.vehicleName || 'Field Unit'}) RSRP dropped below -110 dBm at PCI ${data.pci || 'N/A'}`,
      vehicleId: vId,
      lat: data.lat,
      lon: data.lon,
      time: new Date()
    });
  } else if (data.alertState === 'INTERFERENCE') {
    addAlert({
      type: 'INTERFERENCE',
      title: `High Interference Area (SINR ${Number(data.sinr || 0).toFixed(1)} dB)`,
      desc: `${vId} Strong RSRP (${data.rsrp} dBm) but poor SINR, potential pilot pollution / cross-feeder`,
      vehicleId: vId,
      lat: data.lat,
      lon: data.lon,
      time: new Date()
    });
  }

  renderVehicleRoster();

  if (state.mode === 'LIVE' && state.selectedVehicleId === vId) {
    renderInspector(data);
  }

  if (state.mode === 'LIVE' && state.heatmap.enabled) {
    updateHeatmapData();
  }
}

function renderVehicleRoster() {
  const listEl = document.getElementById('vehicle-list');
  const countEl = document.getElementById('roster-badge');
  const kpiActive = document.getElementById('kpi-active-count');
  const mobFleetCount = document.getElementById('mobile-fleet-count');

  if (state.mode === 'LIVE') {
    countEl.textContent = `${state.vehicles.size} ACTIVE`;
    kpiActive.textContent = state.vehicles.size;
    if (mobFleetCount) mobFleetCount.textContent = state.vehicles.size;
  }

  if (state.vehicles.size === 0) {
    listEl.innerHTML = `
      <div class="empty-state">
        <svg width="28" height="28" viewBox="0 0 24 24" fill="none" stroke="#38bdf8" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" style="margin-bottom: 8px;">
          <path d="M4.93 4.93a10 10 0 0 1 14.14 0"/>
          <path d="M7.76 7.76a6 6 0 0 1 8.48 0"/>
          <circle cx="12" cy="12" r="2"/>
          <path d="M12 14v8"/>
        </svg>
        <div style="font-weight: 700; color: #38bdf8; margin-bottom: 4px; font-size: 12px; letter-spacing: 0.5px;">WAITING FOR FIELD VEHICLES</div>
        <div style="font-size: 11px; color: #94a3b8; line-height: 1.5;">
          เชื่อมต่อฐานข้อมูลสำเร็จ!<br>
          กำลังรอรับข้อมูลจากรถทดสอบภาคสนาม...<br>
          เปิดแอปมือถือแล้วกดปุ่ม <b>START</b> เพื่อเริ่มสตรีมสด
        </div>
      </div>
    `;
    return;
  }

  const cards = [];
  state.vehicles.forEach((entry, vId) => {
    const d = entry.data || {};
    const isSelected = state.selectedVehicleId === vId;
    const rsrpColor = getRsrpColor(d.rsrp);

    const card = makeEl('div', {
      className: `vehicle-card${isSelected ? ' selected' : ''}`,
      attrs: {
        'data-vehicle-id': vId,
        role: 'button',
        tabindex: '0',
        'aria-label': `Select vehicle ${d.vehicleId || vId}`
      }
    });
    const top = makeEl('div', { className: 'veh-top' });
    top.appendChild(makeEl('span', { className: 'veh-id', text: d.vehicleId || vId }));
    top.appendChild(makeEl('span', { className: 'veh-status status-recording', text: '● STREAMING' }));
    card.appendChild(top);
    card.appendChild(makeEl('div', {
      className: 'veh-name',
      text: `${d.operator || 'Field Unit'} • ${d.rat || '5G/LTE'}`
    }));

    const metrics = makeEl('div', { className: 'veh-metrics-row' });
    const addMetric = (label, value, cls) => {
      const item = makeEl('div', { className: 'veh-metrics-item' });
      item.appendChild(makeEl('span', { className: 'lbl', text: label }));
      const valEl = makeEl('span', { className: `val${cls ? ` ${cls}` : ''}`, text: value });
      if (cls === 'rsrp-value') valEl.style.color = rsrpColor;
      item.appendChild(valEl);
      metrics.appendChild(item);
    };
    addMetric('RAT / BAND', `${d.rat || 'LTE'} ${d.band || ''}`.trim(), 'text-cyan');
    addMetric('RSRP', d.rsrp !== undefined ? `${d.rsrp} dBm` : '—', 'rsrp-value');
    addMetric('SPEED', `${Math.round(d.speedKmh || 0)} km/h`, '');
    card.appendChild(metrics);
    cards.push(card);
  });

  replaceChildrenSafe(listEl, cards);
}

function selectVehicle(vehicleId) {
  state.selectedVehicleId = vehicleId;
  renderVehicleRoster();

  const entry = state.vehicles.get(vehicleId);
  if (entry) {
    renderInspector(entry.data);
    map.panTo([entry.data.lat, entry.data.lon]);

    if (window.innerWidth <= 1024 && window.switchMobileTab) {
      window.switchMobileTab('map');
    }
  }
}

function removeVehicle(vId) {
  const entry = state.vehicles.get(vId);
  if (!entry) return;
  if (entry.marker) map.removeLayer(entry.marker);
  if (entry.polyline) map.removeLayer(entry.polyline);
  state.vehicles.delete(vId);

  if (state.selectedVehicleId === vId) {
    state.selectedVehicleId = null;
    const remaining = Array.from(state.vehicles.keys());
    if (remaining.length > 0) {
      selectVehicle(remaining[0]);
    } else {
      document.getElementById('inspector-vehicle-badge').textContent = 'NO ACTIVE FLEET';
      resetInspector();
    }
  }
}

function clearFleet() {
  state.vehicles.forEach(entry => {
    if (entry.marker) map.removeLayer(entry.marker);
    if (entry.polyline) map.removeLayer(entry.polyline);
  });
  state.vehicles.clear();
  state.selectedVehicleId = null;
  state.alerts = [];
  document.getElementById('kpi-active-count').textContent = '0';
  document.getElementById('kpi-alert-count').textContent = '0';
  document.getElementById('alerts-count-badge').textContent = '0 ALERTS';
  document.getElementById('inspector-vehicle-badge').textContent = 'WAITING FOR DATA';
  document.getElementById('alerts-feed').innerHTML = '<div class="empty-state">No active anomalies detected in current fleet route.</div>';
  const mobDrawer = document.getElementById('mobile-bottom-drawer');
  if (mobDrawer) mobDrawer.classList.remove('visible');
  const mobFleetCount = document.getElementById('mobile-fleet-count');
  if (mobFleetCount) mobFleetCount.textContent = '0';
  renderVehicleRoster();
  resetInspector();
  if (state.heatmap.enabled) updateHeatmapData();
  if (window.NOCPwa && typeof window.NOCPwa.setAnomalyBadge === 'function') {
    window.NOCPwa.setAnomalyBadge(0);
  }
}

// ---------------------------------------------------------------------------
// Dual-SIM Telemetry Inspector Rendering
// ---------------------------------------------------------------------------
function renderInspector(d) {
  if (!d) {
    resetInspector();
    return;
  }

  const vBadge = document.getElementById('inspector-vehicle-badge');
  if (state.mode === 'PLAYBACK') {
    const label = `PLAYBACK • ${d.vehicleId || 'DT-UNIT'}`;
    vBadge.textContent = label;
    vBadge.title = label;
    vBadge.className = 'badge badge-amber';
  } else {
    const label = `${d.vehicleId} • ${d.vehicleName || 'Vehicle'}`;
    vBadge.textContent = label;
    vBadge.title = label;
    vBadge.className = 'badge badge-cyan';
  }

  // SIM 1 (Primary)
  const sim1OpText = d.operator || 'Primary SIM';
  const sim1RatText = d.rat ? `${formatRatLabel(d.rat)} (${d.band || '—'})` : '—';
  const sim1PciText = `${d.pci || '—'} / ${d.cellId || '—'}`;
  const sim1OpEl = document.getElementById('sim1-op');
  const sim1RatEl = document.getElementById('sim1-rat');
  const sim1PciEl = document.getElementById('sim1-pci');
  sim1OpEl.textContent = sim1OpText; sim1OpEl.title = sim1OpText;
  sim1RatEl.textContent = sim1RatText; sim1RatEl.title = sim1RatText;
  sim1PciEl.textContent = sim1PciText; sim1PciEl.title = sim1PciText;

  if (d.rsrp !== undefined && d.rsrp !== null && !isNaN(d.rsrp)) {
    const rsrp1 = Number(d.rsrp);
    document.getElementById('sim1-rsrp').textContent = `${rsrp1} dBm`;
    document.getElementById('sim1-rsrp').style.color = getRsrpColor(rsrp1);
    const rsrpPercent1 = Math.max(5, Math.min(100, Math.round(((rsrp1 + 140) / 100) * 100)));
    const bar1 = document.getElementById('sim1-rsrp-bar');
    bar1.style.width = `${rsrpPercent1}%`;
    bar1.style.backgroundColor = getRsrpColor(rsrp1);
    if (bar1.parentElement) bar1.parentElement.setAttribute('aria-valuenow', String(Math.round(rsrp1)));
  } else {
    document.getElementById('sim1-rsrp').textContent = '— dBm';
    document.getElementById('sim1-rsrp').style.color = '#94a3b8';
    const bar1 = document.getElementById('sim1-rsrp-bar');
    bar1.style.width = '0%';
    if (bar1.parentElement) bar1.parentElement.setAttribute('aria-valuenow', '0');
  }

  if (d.sinr !== undefined && d.sinr !== null && !isNaN(d.sinr)) {
    const sinr1 = Number(d.sinr);
    document.getElementById('sim1-sinr').textContent = `${sinr1.toFixed(1)} dB`;
    const sinrPercent1 = Math.max(5, Math.min(100, Math.round(((sinr1 + 10) / 40) * 100)));
    const sinrBar1 = document.getElementById('sim1-sinr-bar');
    sinrBar1.style.width = `${sinrPercent1}%`;
    if (sinrBar1.parentElement) sinrBar1.parentElement.setAttribute('aria-valuenow', String(Math.round(sinr1)));
  } else {
    document.getElementById('sim1-sinr').textContent = '— dB';
    const sinrBar1 = document.getElementById('sim1-sinr-bar');
    sinrBar1.style.width = '0%';
    if (sinrBar1.parentElement) sinrBar1.parentElement.setAttribute('aria-valuenow', '0');
  }

  // SIM 2 (Secondary / Benchmark)
  const sim2Col = document.getElementById('sim2-column');
  const deltaBox = document.getElementById('delta-box');
  const deltaEl = document.getElementById('delta-val');

  if (d.sim2Rsrp !== undefined && d.sim2Rsrp !== null && !isNaN(d.sim2Rsrp)) {
    if (sim2Col) sim2Col.classList.remove('sim-column--disabled');
    const sim2Rsrp = Math.round(Number(d.sim2Rsrp));
    const sim2OpText = d.sim2Operator || 'SIM 2 (Secondary)';
    const sim2RatText = d.sim2Rat
      ? `${formatRatLabel(d.sim2Rat)} (${d.sim2Band || '—'})`
      : (d.sim2Band ? `LTE (${d.sim2Band})` : '—');
    const sim2PciText = `${d.sim2Pci || '—'}`;

    const sim2OpEl = document.getElementById('sim2-op');
    const sim2RatEl = document.getElementById('sim2-rat');
    const sim2PciEl = document.getElementById('sim2-pci');
    sim2OpEl.textContent = sim2OpText; sim2OpEl.title = sim2OpText;
    sim2RatEl.textContent = sim2RatText; sim2RatEl.title = sim2RatText;
    sim2PciEl.textContent = sim2PciText; sim2PciEl.title = sim2PciText;

    document.getElementById('sim2-rsrp').textContent = `${sim2Rsrp} dBm`;
    document.getElementById('sim2-rsrp').style.color = getRsrpColor(sim2Rsrp);
    const rsrpPercent2 = Math.max(5, Math.min(100, Math.round(((sim2Rsrp + 140) / 100) * 100)));
    const bar2 = document.getElementById('sim2-rsrp-bar');
    bar2.style.width = `${rsrpPercent2}%`;
    bar2.style.backgroundColor = getRsrpColor(sim2Rsrp);

    if (d.sim2Sinr !== undefined && d.sim2Sinr !== null && !isNaN(d.sim2Sinr)) {
      const sim2Sinr = Number(d.sim2Sinr);
      document.getElementById('sim2-sinr').textContent = `${sim2Sinr.toFixed(1)} dB`;
      const sinrPercent2 = Math.max(5, Math.min(100, Math.round(((sim2Sinr + 10) / 40) * 100)));
      document.getElementById('sim2-sinr-bar').style.width = `${sinrPercent2}%`;
    } else {
      document.getElementById('sim2-sinr').textContent = '— dB';
      document.getElementById('sim2-sinr-bar').style.width = '0%';
    }

    // Delta
    if (d.rsrp !== undefined && d.rsrp !== null && !isNaN(d.rsrp)) {
      const delta = Number(d.rsrp) - sim2Rsrp;
      if (delta >= 0) {
        const msg = `SIM 1 +${delta.toFixed(1)} dB`;
        deltaEl.textContent = msg;
        deltaEl.title = `SIM 1 dominant by +${delta.toFixed(1)} dB over SIM 2`;
        deltaEl.className = 'delta-value text-emerald';
        if (deltaBox) deltaBox.className = 'delta-box';
      } else {
        const msg = `SIM 2 +${Math.abs(delta).toFixed(1)} dB`;
        deltaEl.textContent = msg;
        deltaEl.title = `SIM 2 dominant by +${Math.abs(delta).toFixed(1)} dB over SIM 1`;
        deltaEl.className = 'delta-value text-amber';
        if (deltaBox) deltaBox.className = 'delta-box delta-box--amber';
      }
    }
  } else {
    if (sim2Col) sim2Col.classList.add('sim-column--disabled');
    const sim2OpEl = document.getElementById('sim2-op');
    const sim2RatEl = document.getElementById('sim2-rat');
    const sim2PciEl = document.getElementById('sim2-pci');
    sim2OpEl.textContent = 'N/A'; sim2OpEl.title = 'SIM 2 inactive (Single SIM capture)';
    sim2RatEl.textContent = '—'; sim2RatEl.title = 'Not available in Single SIM mode';
    sim2PciEl.textContent = '—'; sim2PciEl.title = 'Not available in Single SIM mode';
    document.getElementById('sim2-rsrp').textContent = '—';
    document.getElementById('sim2-rsrp').style.color = '';
    document.getElementById('sim2-rsrp-bar').style.width = '0%';
    document.getElementById('sim2-sinr').textContent = '—';
    document.getElementById('sim2-sinr-bar').style.width = '0%';

    deltaEl.textContent = 'Single SIM · No Benchmark';
    deltaEl.title = 'Single SIM Mode — no secondary benchmark SIM recorded';
    deltaEl.className = 'delta-value text-slate';
    if (deltaBox) deltaBox.className = 'delta-box delta-box--neutral';
  }

  // Active QoS / Throughput Strip
  const qosStrip = document.getElementById('qos-strip');
  const qosStatusEl = document.getElementById('qos-strip-status');
  const qosDlEl = document.getElementById('qos-dl');
  const qosUlEl = document.getElementById('qos-ul');
  const qosPingEl = document.getElementById('qos-ping');
  const qosJitLossEl = document.getElementById('qos-jitter-loss');
  if (qosStrip && qosDlEl && qosUlEl && qosPingEl && qosJitLossEl) {
    const dl = d.dlMbps ?? d.downloadMbps ?? d.qos?.downloadMbps;
    const ul = d.ulMbps ?? d.uploadMbps ?? d.qos?.uploadMbps;
    const ping = d.pingMs ?? d.qos?.pingMs;
    const jit = d.jitterMs ?? d.qos?.jitterMs;
    const loss = d.lossPct ?? d.packetLossPct ?? d.qos?.packetLossPct;
    const hasQos = [dl, ul, ping, jit, loss].some((v) => v !== undefined && v !== null && !Number.isNaN(Number(v)));

    if (hasQos) {
      qosStrip.classList.remove('qos-strip--inactive');
      if (qosStatusEl) qosStatusEl.textContent = state.mode === 'PLAYBACK' ? 'RECORDED' : 'LIVE';
      if (dl !== undefined && dl !== null && !Number.isNaN(Number(dl))) {
        const dlNum = Number(dl);
        qosDlEl.textContent = `${dlNum.toFixed(1)} Mbps`;
        qosDlEl.style.color = dlNum >= 100 ? '#10b981' : dlNum >= 50 ? '#22c55e' : dlNum >= 20 ? '#eab308' : dlNum >= 5 ? '#f97316' : '#ef4444';
      } else {
        qosDlEl.textContent = '—';
        qosDlEl.style.color = '';
      }
      if (ul !== undefined && ul !== null && !Number.isNaN(Number(ul))) {
        qosUlEl.textContent = `${Number(ul).toFixed(1)} Mbps`;
        qosUlEl.style.color = '#38bdf8';
      } else {
        qosUlEl.textContent = '—';
        qosUlEl.style.color = '';
      }
      if (ping !== undefined && ping !== null && !Number.isNaN(Number(ping))) {
        const pNum = Number(ping);
        qosPingEl.textContent = `${pNum.toFixed(1)} ms`;
        qosPingEl.style.color = pNum <= 20 ? '#10b981' : pNum <= 40 ? '#22c55e' : pNum <= 80 ? '#eab308' : pNum <= 150 ? '#f97316' : '#ef4444';
      } else {
        qosPingEl.textContent = '—';
        qosPingEl.style.color = '';
      }
      const jitStr = jit !== undefined && jit !== null && !Number.isNaN(Number(jit)) ? `${Number(jit).toFixed(1)}ms` : '—';
      const lossStr = loss !== undefined && loss !== null && !Number.isNaN(Number(loss)) ? `${Number(loss).toFixed(0)}%` : '—';
      qosJitLossEl.textContent = `${jitStr} / ${lossStr}`;
    } else {
      qosStrip.classList.add('qos-strip--inactive');
      if (qosStatusEl) qosStatusEl.textContent = 'IDLE';
      qosDlEl.textContent = '—'; qosDlEl.style.color = '';
      qosUlEl.textContent = '—'; qosUlEl.style.color = '';
      qosPingEl.textContent = '—'; qosPingEl.style.color = '';
      qosJitLossEl.textContent = '—';
    }
  }

  // Update Mobile Floating Bottom Drawer
  const mobDrawer = document.getElementById('mobile-bottom-drawer');
  if (mobDrawer) {
    mobDrawer.classList.add('visible');
    const idEl = document.getElementById('mob-drawer-id');
    const opEl = document.getElementById('mob-drawer-op');
    const ratEl = document.getElementById('mob-drawer-rat');
    const rsrpEl = document.getElementById('mob-drawer-rsrp');
    const sinrEl = document.getElementById('mob-drawer-sinr');
    const speedEl = document.getElementById('mob-drawer-speed');

    if (idEl) idEl.textContent = d.vehicleId || 'DT-UNIT';
    if (opEl) opEl.textContent = d.operator || 'Primary SIM';
    if (ratEl) ratEl.textContent = `${d.rat || '—'} ${d.band || ''}`.trim() || '—';
    if (rsrpEl) {
      if (d.rsrp !== undefined && d.rsrp !== null && !isNaN(d.rsrp)) {
        rsrpEl.textContent = `${d.rsrp} dBm`;
        rsrpEl.style.color = getRsrpColor(Number(d.rsrp));
      } else {
        rsrpEl.textContent = '— dBm';
        rsrpEl.style.color = '#94a3b8';
      }
    }
    if (sinrEl) {
      if (d.sinr !== undefined && d.sinr !== null && !isNaN(d.sinr)) {
        sinrEl.textContent = `${Number(d.sinr).toFixed(1)} dB`;
      } else {
        sinrEl.textContent = '— dB';
      }
    }
    if (speedEl) {
      speedEl.textContent = `${Math.round(d.speedKmh || d.speed || 0)} km/h`;
    }
  }
}

function resetInspector() {
  const vBadge = document.getElementById('inspector-vehicle-badge');
  if (vBadge) {
    vBadge.textContent = 'NO VEHICLE';
    vBadge.title = 'No vehicle selected';
    vBadge.className = 'badge badge-cyan';
  }

  document.getElementById('sim1-op').textContent = '—';
  document.getElementById('sim1-rat').textContent = '—';
  document.getElementById('sim1-pci').textContent = '—';
  document.getElementById('sim1-rsrp').textContent = '— dBm';
  document.getElementById('sim1-rsrp').style.color = '#94a3b8';
  document.getElementById('sim1-rsrp-bar').style.width = '0%';
  document.getElementById('sim1-sinr').textContent = '— dB';
  document.getElementById('sim1-sinr-bar').style.width = '0%';

  const sim2Col = document.getElementById('sim2-column');
  if (sim2Col) sim2Col.classList.add('sim-column--disabled');
  document.getElementById('sim2-op').textContent = 'N/A';
  document.getElementById('sim2-rat').textContent = '—';
  document.getElementById('sim2-pci').textContent = '—';
  document.getElementById('sim2-rsrp').textContent = '—';
  document.getElementById('sim2-rsrp').style.color = '';
  document.getElementById('sim2-rsrp-bar').style.width = '0%';
  document.getElementById('sim2-sinr').textContent = '—';
  document.getElementById('sim2-sinr-bar').style.width = '0%';

  const deltaBox = document.getElementById('delta-box');
  if (deltaBox) deltaBox.className = 'delta-box delta-box--neutral';
  const deltaEl = document.getElementById('delta-val');
  deltaEl.textContent = '—';
  deltaEl.title = 'No active benchmark comparison';
  deltaEl.className = 'delta-value text-slate';

  const qosStrip = document.getElementById('qos-strip');
  if (qosStrip) qosStrip.classList.add('qos-strip--inactive');
  const qosStatusEl = document.getElementById('qos-strip-status');
  if (qosStatusEl) qosStatusEl.textContent = 'IDLE';
  ['qos-dl', 'qos-ul', 'qos-ping', 'qos-jitter-loss'].forEach((id) => {
    const el = document.getElementById(id);
    if (el) {
      el.textContent = '—';
      el.style.color = '';
    }
  });

  const mobDrawer = document.getElementById('mobile-bottom-drawer');
  if (mobDrawer && state.vehicles.size === 0 && state.mode === 'LIVE') {
    mobDrawer.classList.remove('visible');
  }
}

// ---------------------------------------------------------------------------
// Anomaly Alert Feed
// ---------------------------------------------------------------------------
function addAlert(alert) {
  const isDuplicate = state.alerts.some(a =>
    a.vehicleId === alert.vehicleId &&
    a.type === alert.type &&
    (alert.time - a.time) < 15000
  );
  if (isDuplicate) return;

  state.alerts.unshift(alert);
  if (state.alerts.length > 50) state.alerts.pop();

  document.getElementById('kpi-alert-count').textContent = state.alerts.length;
  document.getElementById('alerts-count-badge').textContent = `${state.alerts.length} ALERTS`;
  if (window.NOCPwa && typeof window.NOCPwa.setAnomalyBadge === 'function') {
    window.NOCPwa.setAnomalyBadge(state.alerts.length);
  }

  renderAlerts();
}

function renderAlerts() {
  const feed = document.getElementById('alerts-feed');
  if (!feed) return;

  // Announce only the count transition, not the full re-rendered list.
  const live = document.getElementById('alerts-live-status');
  if (live) {
    live.textContent = state.alerts.length === 0
      ? 'No active RF anomalies.'
      : `${state.alerts.length} active RF anomalies.`;
  }

  if (state.alerts.length === 0) {
    replaceChildrenSafe(feed, [makeEl('div', {
      className: 'empty-state',
      text: 'No active anomalies detected in current fleet route.'
    })]);
    return;
  }

  const items = state.alerts.slice(0, 15).map((a) => {
    const isWarn = a.type === 'INTERFERENCE';
    const item = makeEl('div', {
      className: `alert-item${isWarn ? ' alert-warning' : ''}`,
      attrs: {
        'data-lat': a.lat,
        'data-lon': a.lon,
        role: 'button',
        tabindex: '0',
        'aria-label': `${a.title}. Activate to fly to the coordinates.`
      }
    });
    const top = makeEl('div', { className: 'alert-top' });
    top.appendChild(makeEl('span', { className: `alert-title${isWarn ? ' warn' : ''}`, text: a.title }));
    top.appendChild(makeEl('span', { className: 'alert-time', text: a.time.toLocaleTimeString() }));
    item.appendChild(top);
    item.appendChild(makeEl('div', { className: 'alert-desc', text: a.desc }));
    return item;
  });

  replaceChildrenSafe(feed, items);
}

function flyToCoords(lat, lon) {
  map.flyTo([lat, lon], 16, { duration: 1.2 });
}

// ---------------------------------------------------------------------------
// Historical Session Playback
// ---------------------------------------------------------------------------
function fetchSessions() {
  const cleanUrl = state.firebaseUrl;
  if (!cleanUrl) return;

  const container = document.getElementById('session-list');
  if (container && state.playback.sessions.size === 0) {
    container.innerHTML = `
      <div class="session-loading-skeleton" aria-busy="true" aria-label="Loading sessions">
        <div class="skeleton-card"></div>
        <div class="skeleton-card"></div>
        <div class="skeleton-card"></div>
      </div>
    `;
  }

  const authParam = state.firebaseToken ? `?auth=${state.firebaseToken.trim()}` : '';

  // 1. First attempt: /fleet/sessions.json
  fetch(`${cleanUrl}/fleet/sessions.json${authParam}`)
    .then(res => res.json())
    .then(data => {
      if (data && typeof data === 'object' && Object.keys(data).length > 0) {
        populateSessions(data);
      } else {
        // 2. Fallback: query /fleet/trails.json
        fetchSessionsFromTrails(cleanUrl, authParam);
      }
    })
    .catch(err => {
      console.warn('Sessions endpoint fetch error, falling back to trails:', err);
      fetchSessionsFromTrails(cleanUrl, authParam);
    });
}

function fetchSessionsFromTrails(cleanUrl, authParam) {
  fetch(`${cleanUrl}/fleet/trails.json${authParam}`)
    .then(res => res.json())
    .then(trailsData => {
      if (!trailsData || typeof trailsData !== 'object') {
        renderSessionsArchive([]);
        return;
      }

      const synthesized = {};
      Object.entries(trailsData).forEach(([sessionId, trailVal]) => {
        if (!trailVal) return;
        const pts = Array.isArray(trailVal) ? trailVal.filter(Boolean) : Object.values(trailVal || {});
        if (pts.length === 0) return;

        const firstPt = pts[0] || {};
        const lastPt = pts[pts.length - 1] || {};
        const avgRsrp = Math.round(pts.reduce((sum, p) => sum + (Number(p.rsrp) || -100), 0) / pts.length);

        synthesized[sessionId] = {
          sessionId: sessionId,
          vehicleId: firstPt.vehicleId || 'DT-UNIT',
          startTime: firstPt.ts || firstPt.timestamp || Date.now(),
          updatedAt: lastPt.ts || lastPt.timestamp || Date.now(),
          sampleCount: pts.length,
          operator: firstPt.operator || 'Mobile',
          rat: firstPt.rat || '5G/LTE',
          avgRsrp: avgRsrp,
          isRecording: false
        };
      });

      populateSessions(synthesized);
    })
    .catch(e => {
      console.error('Failed to load sessions fallback:', e);
      renderSessionsArchive([]);
    });
}

function populateSessions(sessionsObj) {
  state.playback.sessions.clear();

  Object.values(sessionsObj).forEach(s => {
    if (s && s.sessionId) {
      state.playback.sessions.set(s.sessionId, s);
    }
  });

  const sortedList = Array.from(state.playback.sessions.values()).sort((a, b) => {
    const timeA = a.updatedAt || a.startTime || 0;
    const timeB = b.updatedAt || b.startTime || 0;
    return timeB - timeA;
  });

  populateVehicleFilterOptions(sortedList);
  renderSessionsArchive(sortedList);
  populateSessionDropdown(sortedList);
}

function populateVehicleFilterOptions(sessionList) {
  const filterEl = document.getElementById('session-filter-vehicle');
  if (!filterEl) return;

  const currentVal = filterEl.value;
  const vehicles = Array.from(new Set(sessionList.map(s => s.vehicleId || 'DT-UNIT'))).sort();
  filterEl.innerHTML = '<option value="">All Vehicles</option>';
  vehicles.forEach(v => {
    const opt = document.createElement('option');
    opt.value = v;
    opt.textContent = v;
    filterEl.appendChild(opt);
  });
  if (currentVal && vehicles.includes(currentVal)) {
    filterEl.value = currentVal;
  }
}

// Session start-date range filter (stored values are CE calendar dates from <input type="date">)
const SESSION_DATE_FILTER_KEY = 'noc.sessionDateFilter.v1';
const DATE_INPUT_RE = /^\d{4}-\d{2}-\d{2}$/;

function getSessionDateRange() {
  return {
    from: document.getElementById('session-date-from')?.value || '',
    to: document.getElementById('session-date-to')?.value || ''
  };
}

function restoreSessionDateRange() {
  let saved = { from: '', to: '' };
  try {
    const parsed = JSON.parse(localStorage.getItem(SESSION_DATE_FILTER_KEY) || 'null');
    if (parsed && typeof parsed === 'object') saved = parsed;
  } catch { /* ignore malformed stored preferences */ }
  const fromEl = document.getElementById('session-date-from');
  const toEl = document.getElementById('session-date-to');
  if (fromEl) fromEl.value = DATE_INPUT_RE.test(saved.from || '') ? saved.from : '';
  if (toEl) toEl.value = DATE_INPUT_RE.test(saved.to || '') ? saved.to : '';
}

function saveSessionDateRange() {
  const { from, to } = getSessionDateRange();
  try {
    localStorage.setItem(SESSION_DATE_FILTER_KEY, JSON.stringify({ from, to }));
  } catch { /* storage may be unavailable */ }
}

function formatDateInputValue(date) {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

function applySessionDateRange(from, to) {
  const fromEl = document.getElementById('session-date-from');
  const toEl = document.getElementById('session-date-to');
  if (fromEl) fromEl.value = from || '';
  if (toEl) toEl.value = to || '';
  saveSessionDateRange();
  renderSessionsArchive(Array.from(state.playback.sessions.values()));
}

function resetSessionFilters() {
  const searchEl = document.getElementById('session-search-input');
  const clearBtn = document.getElementById('btn-clear-session-search');
  const vehEl = document.getElementById('session-filter-vehicle');
  const sortEl = document.getElementById('session-sort-select');
  if (searchEl) searchEl.value = '';
  if (clearBtn) clearBtn.style.display = 'none';
  if (vehEl) vehEl.value = '';
  if (sortEl) sortEl.value = 'date-desc';
  const fromEl = document.getElementById('session-date-from');
  const toEl = document.getElementById('session-date-to');
  if (fromEl) fromEl.value = '';
  if (toEl) toEl.value = '';
  saveSessionDateRange();
  renderSessionsArchive(Array.from(state.playback.sessions.values()));
}

function renderSessionsArchive(sessionList) {
  const container = document.getElementById('session-list');
  const badge = document.getElementById('roster-badge');
  const summaryEl = document.getElementById('session-filter-summary');

  if (state.mode === 'PLAYBACK') {
    badge.textContent = `${sessionList.length} SESSIONS`;
    const mobCount = document.getElementById('mobile-fleet-count');
    if (mobCount) mobCount.textContent = sessionList.length;
  }

  if (sessionList.length === 0) {
    if (summaryEl) summaryEl.textContent = '';
    container.innerHTML = `
      <div class="empty-state">
        <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="#94a3b8" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" class="empty-state-icon" aria-hidden="true">
          <circle cx="12" cy="12" r="10"/><polyline points="12 6 12 12 16 14"/>
        </svg>
        <div class="empty-state-title">NO RECORDED SESSIONS</div>
        <div class="empty-state-desc">ยังไม่พบประวัติเซสชันใน Firebase</div>
      </div>
    `;
    return;
  }

  const escapeHtml = (str) => String(str || '').replace(/[&<>"']/g, c => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
  }[c]));

  const query = (document.getElementById('session-search-input')?.value || '').toLowerCase().trim();
  const clearBtn = document.getElementById('btn-clear-session-search');
  if (clearBtn) clearBtn.style.display = query ? 'inline-flex' : 'none';

  const selectedVeh = document.getElementById('session-filter-vehicle')?.value || '';
  const sortMode = document.getElementById('session-sort-select')?.value || 'date-desc';
  const { from: dateFrom, to: dateTo } = getSessionDateRange();
  const hasDateFilter = Boolean(dateFrom || dateTo);

  const filtered = (window.NOCBackup && typeof window.NOCBackup.filterAndSortSessions === 'function')
    ? window.NOCBackup.filterAndSortSessions(sessionList, { query, vehicleId: selectedVeh, sortMode, dateFrom, dateTo })
    : sessionList.filter(s => {
        if (selectedVeh && (s.vehicleId || 'DT-UNIT') !== selectedVeh) return false;
        if (hasDateFilter) {
          const ts = Number(s.startTime || s.updatedAt);
          if (!Number.isFinite(ts) || ts <= 0) return false;
          if (dateFrom && ts < new Date(`${dateFrom}T00:00:00`).getTime()) return false;
          if (dateTo && ts > new Date(`${dateTo}T23:59:59.999`).getTime()) return false;
        }
        if (!query) return true;
        return (s.sessionName || '').toLowerCase().includes(query) ||
          (s.sessionId || '').toLowerCase().includes(query) ||
          (s.vehicleId || '').toLowerCase().includes(query) ||
          (s.operator || '').toLowerCase().includes(query) ||
          formatRatLabel(s.rat).toLowerCase().includes(query);
      }).slice().sort((a, b) => {
        const timeA = a.updatedAt || a.startTime || 0;
        const timeB = b.updatedAt || b.startTime || 0;
        const rsrpA = (a.avgRsrp !== undefined && a.avgRsrp !== null && !isNaN(a.avgRsrp)) ? Number(a.avgRsrp) : -999;
        const rsrpB = (b.avgRsrp !== undefined && b.avgRsrp !== null && !isNaN(b.avgRsrp)) ? Number(b.avgRsrp) : -999;
        const ptsA = Number(a.sampleCount) || 0;
        const ptsB = Number(b.sampleCount) || 0;

        switch (sortMode) {
          case 'date-asc': return timeA - timeB;
          case 'rsrp-desc': return rsrpB - rsrpA;
          case 'rsrp-asc': return (rsrpA === -999 ? 999 : rsrpA) - (rsrpB === -999 ? 999 : rsrpB);
          case 'pts-desc': return ptsB - ptsA;
          case 'date-desc':
          default: return timeB - timeA;
        }
      });

  if (state.backup && state.backup.isPopoverOpen && typeof refreshBackupPopoverUI === 'function') {
    refreshBackupPopoverUI();
  }

  if (summaryEl) {
    if (query || selectedVeh || hasDateFilter) {
      summaryEl.textContent = `${filtered.length} / ${sessionList.length} sessions`;
    } else {
      summaryEl.textContent = `${sessionList.length} sessions archived`;
    }
  }

  if (filtered.length === 0) {
    const empty = makeEl('div', { className: 'empty-state' });
    empty.appendChild(makeEl('div', { className: 'empty-state-title', text: 'NO MATCHING SESSIONS' }));
    empty.appendChild(makeEl('div', {
      className: 'empty-state-desc',
      text: 'No sessions match your current search, vehicle, or date filter.'
    }));
    empty.appendChild(makeEl('button', {
      className: 'btn-reset-filters',
      attrs: { type: 'button', 'data-action': 'reset-filters' },
      text: 'Reset Filters'
    }));
    replaceChildrenSafe(container, [empty]);
    return;
  }

  const cards = filtered.map((s) => {
    const isSelected = state.playback.currentSessionId === s.sessionId;
    const rawTs = s.startTime || s.updatedAt;
    const dateStr = formatSessionDate(rawTs);
    const fullIso = rawTs ? new Date(Number(rawTs)).toLocaleString('en-GB', { dateStyle: 'medium', timeStyle: 'medium' }) : '';
    const hasRsrp = s.avgRsrp !== undefined && s.avgRsrp !== null && !isNaN(s.avgRsrp);
    const rsrpVal = hasRsrp ? `${Number(s.avgRsrp).toFixed(1)} dBm` : '—';
    const rsrpColor = hasRsrp ? getRsrpColor(s.avgRsrp) : '#94a3b8';
    const vehLabel = String(s.vehicleId || 'DT-UNIT');
    const displayLabel = String(s.sessionName || s.sessionId || '');
    const ratLabel = String(formatRatLabel(s.rat));
    const cleanOp = String(s.operator || 'SIM 1').replace(/\s*\(SIM\s*\d+\)\s*$/i, (m) =>
      /^SIM\s*\d+:/i.test(String(s.operator || '')) ? '' : m
    );

    const card = makeEl('div', {
      className: `session-card${isSelected ? ' selected' : ''}`,
      attrs: {
        'data-session-id': s.sessionId,
        role: 'option',
        tabindex: '0',
        'aria-selected': isSelected ? 'true' : 'false',
        'aria-label': `${displayLabel}, ${vehLabel}, ${rsrpVal}`
      }
    });

    const top = makeEl('div', { className: 'session-card-top' });
    top.appendChild(makeEl('span', { className: 'session-id', attrs: { title: vehLabel }, text: vehLabel }));
    top.appendChild(makeEl('span', { className: 'session-badge', text: `${formatCount(s.sampleCount || 0)} PTS` }));
    card.appendChild(top);

    const meta = makeEl('div', { className: 'session-meta-row' });
    meta.appendChild(makeEl('span', { className: 'session-subname', attrs: { title: displayLabel }, text: displayLabel }));
    meta.appendChild(makeEl('span', { className: 'session-date', attrs: { title: fullIso }, text: dateStr }));
    card.appendChild(meta);

    const chips = makeEl('div', { className: 'session-metrics-chips' });
    chips.appendChild(makeEl('span', { className: 'session-chip session-chip--rat', text: ratLabel }));
    const rsrpChip = makeEl('span', { className: 'session-chip', text: `RSRP ${rsrpVal}` });
    rsrpChip.style.color = rsrpColor;
    const dot = makeEl('span', { className: 'session-chip-dot' });
    dot.style.background = rsrpColor;
    rsrpChip.prepend(dot);
    chips.appendChild(rsrpChip);
    chips.appendChild(makeEl('span', { className: 'session-chip session-chip--sim', attrs: { title: cleanOp }, text: cleanOp }));
    card.appendChild(chips);

    return card;
  });

  replaceChildrenSafe(container, cards);
}

function populateSessionDropdown(sessionList) {
  const select = document.getElementById('playback-session-select');
  if (!select) return;

  const currentVal = select.value;
  select.innerHTML = '<option value="">-- Choose Session --</option>';

  sessionList.forEach(s => {
    const timeStr = formatTime24(s.startTime || s.updatedAt, false);
    const opt = document.createElement('option');
    opt.value = s.sessionId;
    opt.textContent = `${s.vehicleId || 'DT'} · ${timeStr} · ${formatCount(s.sampleCount || 0)}`;
    opt.title = `${s.vehicleId || 'DT-UNIT'} • ${s.sessionName || s.sessionId} (${formatCount(s.sampleCount || 0)} pts)`;
    select.appendChild(opt);
  });

  if (currentVal && state.playback.sessions.has(currentVal)) {
    select.value = currentVal;
  }
}

function applyPlaybackSamples(sessionId, points, sessionMeta = {}) {
  const sessionNameEl = document.getElementById('scrubber-session-name');
  state.playback.currentSessionId = sessionId;
  state.playback.samples = points;
  state.playback.currentIndex = 0;

  const sessionTitle = `${sessionMeta.vehicleId || 'DT-UNIT'} • ${sessionId}`;
  sessionNameEl.textContent = sessionTitle;
  sessionNameEl.title = `${sessionTitle} (${formatCount(points.length)} pts)`;

  // Setup Scrubber Slider
  const scrubber = document.getElementById('playback-scrubber');
  scrubber.min = 0;
  scrubber.max = Math.max(0, points.length - 1);
  scrubber.value = 0;
  scrubber.style.setProperty('--progress', '0%');
  scrubber.disabled = false;

  // Draw Full Route Background Polyline + High-Contrast Casing
  if (state.playback.fullPolyline) {
    map.removeLayer(state.playback.fullPolyline);
  }
  if (state.playback.playedCasing) {
    map.removeLayer(state.playback.playedCasing);
  }
  if (state.playback.playedPolyline) {
    map.removeLayer(state.playback.playedPolyline);
  }

  const allCoords = points.map(p => [p.lat, p.lon]);
  state.playback.fullPolyline = L.polyline(allCoords, {
    color: '#cbd5e1',
    weight: 3.5,
    opacity: 0.5,
    dashArray: '6, 8'
  }).addTo(map);

  state.playback.playedCasing = L.polyline([[points[0].lat, points[0].lon]], {
    color: '#070b14',
    weight: 8,
    opacity: 0.85,
    lineCap: 'round',
    lineJoin: 'round'
  }).addTo(map);

  state.playback.playedPolyline = L.polyline([[points[0].lat, points[0].lon]], {
    color: getRsrpColor(points[0].rsrp),
    weight: 4.5,
    opacity: 1,
    lineCap: 'round',
    lineJoin: 'round'
  }).addTo(map);

  // Fit Map to Trail
  map.fitBounds(L.latLngBounds(allCoords), { padding: [50, 50] });

  // Create / Move Playback Marker
  if (!state.playback.marker) {
    state.playback.marker = L.marker([points[0].lat, points[0].lon], {
      icon: createPlaybackMarkerIcon(sessionMeta.vehicleId || 'PLAYBACK', 0, points[0].rsrp),
      zIndexOffset: 1200
    }).addTo(map);
  } else {
    state.playback.marker.setLatLng([points[0].lat, points[0].lon]);
    state.playback.marker.setIcon(createPlaybackMarkerIcon(sessionMeta.vehicleId || 'PLAYBACK', 0, points[0].rsrp));
    if (!map.hasLayer(state.playback.marker)) {
      state.playback.marker.addTo(map);
    }
  }

  renderPlaybackStep(0);

  if (state.heatmap.enabled) {
    updateHeatmapData();
  }
}

function loadLocalSessionFile(extracted) {
  if (!extracted || !Array.isArray(extracted.samples) || extracted.samples.length === 0) return;

  if (state.mode !== 'PLAYBACK') {
    setMode('PLAYBACK');
  }
  pausePlayback();

  const points = extracted.samples;
  const avgRsrp = Math.round(
    points.reduce((sum, p) => sum + (Number.isFinite(Number(p.rsrp)) ? Number(p.rsrp) : -100), 0) / points.length
  );
  const meta = {
    sessionId: extracted.sessionId,
    vehicleId: extracted.vehicleId || 'LOCAL-JSON',
    startTime: points[0].ts || Date.now(),
    updatedAt: points[points.length - 1].ts || Date.now(),
    sampleCount: points.length,
    operator: extracted.operator || 'Imported',
    rat: extracted.rat || '5G/LTE',
    avgRsrp,
    isRecording: false
  };

  state.playback.sessions.set(meta.sessionId, meta);
  state.backup.localSamplesBySessionId.set(meta.sessionId, points);
  const list = Array.from(state.playback.sessions.values());
  populateVehicleFilterOptions(list);
  populateSessionDropdown(list);
  renderSessionsArchive(list);

  const select = document.getElementById('playback-session-select');
  if (select) select.value = meta.sessionId;

  applyPlaybackSamples(meta.sessionId, points, meta);
}

function loadSession(sessionId) {
  if (!sessionId) return;

  const cleanUrl = state.firebaseUrl;
  const authParam = state.firebaseToken ? `?auth=${state.firebaseToken.trim()}` : '';

  state.playback.currentSessionId = sessionId;
  pausePlayback();

  // Highlight in dropdown and list
  const select = document.getElementById('playback-session-select');
  if (select) select.value = sessionId;
  renderSessionsArchive(Array.from(state.playback.sessions.values()));

  const sessionNameEl = document.getElementById('scrubber-session-name');
  sessionNameEl.textContent = `LOADING ${sessionId}...`;

  fetch(`${cleanUrl}/fleet/trails/${sessionId}.json${authParam}`)
    .then(res => res.json())
    .then(data => {
      if (!data) {
        sessionNameEl.textContent = `SESSION EMPTY (${sessionId})`;
        return;
      }

      let points = Array.isArray(data) ? data.filter(Boolean) : Object.values(data);
      points = points.filter(p => p && p.lat && p.lon);
      points.sort((a, b) => (a.ts || a.timestamp || 0) - (b.ts || b.timestamp || 0));

      if (points.length === 0) {
        sessionNameEl.textContent = `NO POINTS (${sessionId})`;
        return;
      }

      const sessionMeta = state.playback.sessions.get(sessionId) || {};
      applyPlaybackSamples(sessionId, points, sessionMeta);
    })
    .catch(err => {
      console.error('Failed to load session trail:', err);
      sessionNameEl.textContent = `ERROR LOADING ${sessionId}`;
    });
}

function renderPlaybackStep(index) {
  const points = state.playback.samples;
  if (!points || points.length === 0) return;

  const clampedIndex = Math.max(0, Math.min(points.length - 1, index));
  state.playback.currentIndex = clampedIndex;

  const scrubber = document.getElementById('playback-scrubber');
  if (scrubber) {
    scrubber.value = clampedIndex;
    const pct = points.length > 1 ? (clampedIndex / (points.length - 1)) * 100 : 100;
    scrubber.style.setProperty('--progress', `${pct.toFixed(2)}%`);
  }

  const pt = points[clampedIndex];
  if (!pt) return;

  const sessionMeta = state.playback.sessions.get(state.playback.currentSessionId) || {};
  const vehicleLabel = sessionMeta.vehicleId || 'PLAYBACK';

  // Compute bearing
  let bearing = pt.bearing;
  if (bearing === undefined || bearing === null) {
    if (clampedIndex > 0) {
      bearing = calculateBearing(points[clampedIndex - 1].lat, points[clampedIndex - 1].lon, pt.lat, pt.lon);
    } else {
      bearing = 0;
    }
  }

  // Move marker
  if (state.playback.marker) {
    state.playback.marker.setLatLng([pt.lat, pt.lon]);
    state.playback.marker.setIcon(createPlaybackMarkerIcon(vehicleLabel, bearing, pt.rsrp));
  }

  // Update played polyline + dark high-contrast casing
  const playedCoords = points.slice(0, clampedIndex + 1).map(p => [p.lat, p.lon]);
  if (state.playback.playedCasing) {
    state.playback.playedCasing.setLatLngs(playedCoords);
  }
  if (state.playback.playedPolyline) {
    state.playback.playedPolyline.setLatLngs(playedCoords);
    state.playback.playedPolyline.setStyle({ color: getRsrpColor(pt.rsrp) });
  }

  // Update counters & full 24h timestamp display
  const timeDisplay = document.getElementById('scrubber-time-display');
  const sampleCounter = document.getElementById('scrubber-sample-counter');
  if (timeDisplay) {
    const ts = pt.ts || pt.timestamp;
    timeDisplay.textContent = formatTime24(ts, true);
  }
  if (sampleCounter) {
    sampleCounter.textContent = `${formatCount(clampedIndex + 1)} / ${formatCount(points.length)}`;
  }

  // Drive Dual-SIM RF Inspector
  const inspectorPayload = {
    vehicleId: vehicleLabel,
    vehicleName: `Historical Session ${state.playback.currentSessionId || ''}`,
    operator: sessionMeta.operator || pt.operator || 'Playback SIM',
    lat: pt.lat,
    lon: pt.lon,
    speedKmh: (pt.speed !== undefined) ? pt.speed : (pt.speedKmh || 0),
    rat: pt.rat || sessionMeta.rat || '5G/LTE',
    band: pt.band || '',
    pci: pt.pci || '—',
    cellId: pt.cellId || '—',
    rsrp: pt.rsrp,
    sinr: pt.sinr,
    sim2Rsrp: pt.sim2Rsrp,
    sim2Sinr: pt.sim2Sinr,
    sim2Pci: pt.sim2Pci,
    sim2Rat: pt.sim2Rat,
    sim2Band: pt.sim2Band,
    sim2Operator: pt.sim2Operator,
    pingMs: pt.pingMs ?? pt.qos?.pingMs,
    jitterMs: pt.jitterMs ?? pt.qos?.jitterMs,
    lossPct: pt.lossPct ?? pt.packetLossPct ?? pt.qos?.packetLossPct,
    dlMbps: pt.dlMbps ?? pt.downloadMbps ?? pt.qos?.downloadMbps,
    ulMbps: pt.ulMbps ?? pt.uploadMbps ?? pt.qos?.uploadMbps
  };
  renderInspector(inspectorPayload);
}

function playPlayback() {
  const points = state.playback.samples;
  if (!points || points.length === 0) return;

  if (state.playback.currentIndex >= points.length - 1) {
    state.playback.currentIndex = 0;
  }

  state.playback.isPlaying = true;
  const playBtn = document.getElementById('btn-playback-play');
  if (playBtn) playBtn.setAttribute('aria-pressed', 'true');
  document.getElementById('playback-icon-play').style.display = 'none';
  document.getElementById('playback-icon-pause').style.display = 'block';

  const baseIntervalMs = 250;
  const tickInterval = Math.max(30, Math.round(baseIntervalMs / state.playback.speed));

  if (state.playback.playTimer) clearInterval(state.playback.playTimer);
  state.playback.playTimer = setInterval(() => {
    if (state.playback.currentIndex < points.length - 1) {
      renderPlaybackStep(state.playback.currentIndex + 1);
    } else {
      pausePlayback();
    }
  }, tickInterval);
}

function pausePlayback() {
  state.playback.isPlaying = false;
  if (state.playback.playTimer) {
    clearInterval(state.playback.playTimer);
    state.playback.playTimer = null;
  }
  const playBtn = document.getElementById('btn-playback-play');
  if (playBtn) playBtn.setAttribute('aria-pressed', 'false');
  const playIcon = document.getElementById('playback-icon-play');
  const pauseIcon = document.getElementById('playback-icon-pause');
  if (playIcon) playIcon.style.display = 'block';
  if (pauseIcon) pauseIcon.style.display = 'none';
}

function togglePlayPause() {
  if (state.playback.isPlaying) {
    pausePlayback();
  } else {
    playPlayback();
  }
}

function stepPlayback(delta) {
  pausePlayback();
  const nextIdx = state.playback.currentIndex + delta;
  renderPlaybackStep(nextIdx);
}

function setPlaybackSpeed(speed) {
  state.playback.speed = Number(speed);
  document.querySelectorAll('.speed-btn').forEach(btn => {
    const active = Number(btn.getAttribute('data-speed')) === state.playback.speed;
    btn.classList.toggle('active', active);
    btn.setAttribute('aria-pressed', active ? 'true' : 'false');
  });

  if (state.playback.isPlaying) {
    playPlayback(); // restart timer with new interval
  }
}

// ---------------------------------------------------------------------------
// Mode Switching: LIVE vs HISTORICAL PLAYBACK
// ---------------------------------------------------------------------------
function setMode(newMode) {
  if (state.mode === newMode) return;
  state.mode = newMode;
  document.body.setAttribute('data-mode', newMode);

  const btnLive = document.getElementById('btn-mode-live');
  const btnPlayback = document.getElementById('btn-mode-playback');
  const liveTab = document.getElementById('panel-tab-live');
  const playbackTab = document.getElementById('panel-tab-playback');
  const panelTitle = document.getElementById('left-panel-title');
  const scrubberBar = document.getElementById('playback-scrubber-bar');
  const mobFleetTab = document.getElementById('mobile-fleet-tab-label');

  if (newMode === 'LIVE') {
    btnLive.classList.add('active');
    btnLive.setAttribute('aria-selected', 'true');
    btnPlayback.classList.remove('active');
    btnPlayback.setAttribute('aria-selected', 'false');

    liveTab.style.display = 'flex';
    playbackTab.style.display = 'none';
    panelTitle.textContent = 'FLEET ROSTER';
    scrubberBar.style.display = 'none';

    if (mobFleetTab) {
      mobFleetTab.innerHTML = `FLEET (<span id="mobile-fleet-count">${state.vehicles.size}</span>)`;
    }

    pausePlayback();

    // Remove playback layers
    if (state.playback.marker && map.hasLayer(state.playback.marker)) {
      map.removeLayer(state.playback.marker);
    }
    if (state.playback.fullPolyline && map.hasLayer(state.playback.fullPolyline)) {
      map.removeLayer(state.playback.fullPolyline);
    }
    if (state.playback.playedCasing && map.hasLayer(state.playback.playedCasing)) {
      map.removeLayer(state.playback.playedCasing);
    }
    if (state.playback.playedPolyline && map.hasLayer(state.playback.playedPolyline)) {
      map.removeLayer(state.playback.playedPolyline);
    }

    // Restore live fleet markers
    state.vehicles.forEach(entry => {
      if (entry.marker && !map.hasLayer(entry.marker)) entry.marker.addTo(map);
      if (entry.polyline && !map.hasLayer(entry.polyline)) entry.polyline.addTo(map);
    });

    renderVehicleRoster();

    if (state.selectedVehicleId && state.vehicles.has(state.selectedVehicleId)) {
      renderInspector(state.vehicles.get(state.selectedVehicleId).data);
    } else {
      resetInspector();
    }
  } else if (newMode === 'PLAYBACK') {
    btnPlayback.classList.add('active');
    btnPlayback.setAttribute('aria-selected', 'true');
    btnLive.classList.remove('active');
    btnLive.setAttribute('aria-selected', 'false');

    liveTab.style.display = 'none';
    playbackTab.style.display = 'flex';
    panelTitle.textContent = 'SESSION ARCHIVE';
    scrubberBar.style.display = 'flex';

    if (mobFleetTab) {
      mobFleetTab.innerHTML = `SESSIONS (<span id="mobile-fleet-count">${state.playback.sessions.size}</span>)`;
    }

    // Hide live fleet markers to avoid map clutter
    state.vehicles.forEach(entry => {
      if (entry.marker && map.hasLayer(entry.marker)) map.removeLayer(entry.marker);
      if (entry.polyline && map.hasLayer(entry.polyline)) map.removeLayer(entry.polyline);
    });

    fetchSessions();

    if (state.playback.samples.length > 0) {
      renderPlaybackStep(state.playback.currentIndex);
    }
  }

  if (state.heatmap.enabled) {
    updateHeatmapData();
  }
}

// ---------------------------------------------------------------------------
// Firebase Sync Controller
// ---------------------------------------------------------------------------
function syncLiveFleet(liveData) {
  if (!liveData || typeof liveData !== 'object' || liveData.error) {
    clearFleet();
    return;
  }

  const now = Date.now();
  const HEARTBEAT_TIMEOUT_MS = 2 * 60 * 1000; // 2 minutes

  const activeIncomingMap = new Map();
  Object.values(liveData).forEach(veh => {
    if (veh && veh.vehicleId && veh.lat && veh.lon) {
      const isRecording = veh.isRecording === true;
      const isFresh = veh.updatedAt ? (now - veh.updatedAt < HEARTBEAT_TIMEOUT_MS) : false;

      if (isRecording && isFresh) {
        activeIncomingMap.set(veh.vehicleId, veh);
      }
    }
  });

  const toRemove = [];
  state.vehicles.forEach((_, vId) => {
    if (!activeIncomingMap.has(vId)) {
      toRemove.push(vId);
    }
  });
  toRemove.forEach(vId => removeVehicle(vId));

  activeIncomingMap.forEach(veh => {
    updateVehicle(veh);
  });

  renderVehicleRoster();

  if (state.vehicles.size === 0 && state.mode === 'LIVE') {
    document.getElementById('inspector-vehicle-badge').textContent = 'NO ACTIVE FLEET';
    resetInspector();
  }
}

function setSyncSourceStatus(label, colorClass) {
  const el = document.getElementById('kpi-sync-mode');
  if (!el) return;
  el.textContent = label;
  el.className = `kpi-value ${colorClass}`;
}

function connectFirebase(url, token) {
  const cleanUrl = (url || '').trim().replace(/\/+$/, '').replace(/\.json$/, '');
  if (!cleanUrl.startsWith('http')) {
    console.warn('Invalid Firebase Database URL in env.js:', cleanUrl);
    return;
  }

  state.firebaseUrl = cleanUrl;
  state.firebaseToken = token || '';
  const authParam = token ? `?auth=${token.trim()}` : '';
  syncCellSitesFromCloud();

  const startLivePolling = () => {
    if (state.pollTimer) clearInterval(state.pollTimer);
    state.pollTimer = setInterval(() => {
      if (state.mode !== 'LIVE') return;
      if (typeof navigator !== 'undefined' && navigator.onLine === false) {
        setSyncSourceStatus('OFFLINE · CACHED', 'text-amber');
        return;
      }
      fetch(`${cleanUrl}/fleet/vehicles.json${authParam}`)
        .then(res => {
          const fromCache = res.headers && res.headers.get('X-NOC-Cache') === 'HIT';
          return res.json().then(liveData => ({ liveData, fromCache }));
        })
        .then(({ liveData, fromCache }) => {
          setSyncSourceStatus(fromCache ? 'OFFLINE · CACHED' : 'FIREBASE LIVE', fromCache ? 'text-amber' : 'text-emerald');
          syncLiveFleet(liveData);
        })
        .catch(e => {
          if (typeof navigator !== 'undefined' && navigator.onLine === false) {
            setSyncSourceStatus('OFFLINE · CACHED', 'text-amber');
          } else {
            console.warn('Firebase live poll warning:', e);
          }
        });
    }, 1500);
  };

  fetch(`${cleanUrl}/fleet/vehicles.json${authParam}`)
    .then(res => {
      if (!res.ok) throw new Error(`HTTP ${res.status}: ${res.statusText}`);
      const fromCache = res.headers && res.headers.get('X-NOC-Cache') === 'HIT';
      return res.json().then(data => ({ data, fromCache }));
    })
    .then(({ data, fromCache }) => {
      if (data && data.error) throw new Error(data.error);

      if (fromCache || (typeof navigator !== 'undefined' && navigator.onLine === false)) {
        setSyncSourceStatus('OFFLINE · CACHED', 'text-amber');
      } else {
        setSyncSourceStatus('FIREBASE LIVE', 'text-emerald');
      }

      syncLiveFleet(data);

      if (state.vehicles.size > 0 && state.mode === 'LIVE') {
        const first = Array.from(state.vehicles.values())[0];
        map.panTo([first.data.lat, first.data.lon]);
      }

      startLivePolling();
    })
    .catch(err => {
      if (typeof navigator !== 'undefined' && navigator.onLine === false) {
        setSyncSourceStatus('OFFLINE · CACHED', 'text-amber');
        startLivePolling();
        return;
      }
      console.error('Firebase connection error:', err);
      setSyncSourceStatus('FIREBASE ERROR', 'text-rose');
      const listEl = document.getElementById('vehicle-list');
      listEl.innerHTML = `
        <div class="empty-state" style="padding: 20px 12px; color: #f87171;">
          <svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="#ef4444" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" style="margin-bottom: 6px;">
            <circle cx="12" cy="12" r="10"/><line x1="12" y1="8" x2="12" y2="12"/><line x1="12" y1="16" x2="12.01" y2="16"/>
          </svg>
          <div style="font-weight: 700; margin-bottom: 6px; font-size: 11px; letter-spacing: 0.5px;">FIREBASE CONNECTION ERROR</div>
          <div style="font-size: 10px; line-height: 1.5;">${err.message}<br>โปรดตรวจสอบ Rules ใน Firebase Console (.read: true)</div>
        </div>
      `;
    });
}

function purgeOfflineVehicles() {
  const cleanUrl = state.firebaseUrl;
  if (!cleanUrl) return;

  const authParam = state.firebaseToken ? `?auth=${state.firebaseToken.trim()}` : '';

  fetch(`${cleanUrl}/fleet/vehicles.json${authParam}`)
    .then(res => res.json())
    .then(data => {
      if (!data || typeof data !== 'object') return;
      const now = Date.now();
      const HEARTBEAT_TIMEOUT_MS = 2 * 60 * 1000;

      Object.entries(data).forEach(([vId, veh]) => {
        const isRecording = veh?.isRecording === true;
        const isFresh = veh?.updatedAt ? (now - veh.updatedAt < HEARTBEAT_TIMEOUT_MS) : false;

        if (!isRecording || !isFresh) {
          fetch(`${cleanUrl}/fleet/vehicles/${vId}.json${authParam}`, { method: 'DELETE' })
            .then(() => console.log(`Purged stale vehicle ${vId} from Firebase`))
            .catch(e => console.warn(`Failed to purge ${vId}:`, e));
        }
      });

      clearFleet();
    })
    .catch(e => console.warn('Purge failed:', e));
}

// ---------------------------------------------------------------------------
// Read-Only Archive Backup Export UI Controller
// ---------------------------------------------------------------------------
let fallbackToastTimer = null;

function showNocToast(message, variant = 'info', durationMs = 4500) {
  if (window.NOCPwa && typeof window.NOCPwa.showToast === 'function') {
    window.NOCPwa.showToast(message, variant, durationMs);
    return;
  }
  const toastEl = document.getElementById('pwa-toast');
  const msgEl = document.getElementById('pwa-toast-message');
  if (!toastEl || !msgEl) return;

  msgEl.textContent = message;
  toastEl.dataset.variant = variant;
  toastEl.hidden = false;
  toastEl.classList.add('visible');

  if (fallbackToastTimer) clearTimeout(fallbackToastTimer);
  if (durationMs > 0) {
    fallbackToastTimer = setTimeout(() => {
      toastEl.classList.remove('visible');
      setTimeout(() => {
        if (!toastEl.classList.contains('visible')) toastEl.hidden = true;
      }, 220);
    }, durationMs);
  }
}

function formatByteSize(bytes) {
  const n = Number(bytes) || 0;
  if (n < 1024) return `${n} B`;
  if (n < 1024 * 1024) return `${(n / 1024).toFixed(1)} KB`;
  return `${(n / (1024 * 1024)).toFixed(2)} MB`;
}

function getCurrentSessionFilterOptions() {
  const { from: dateFrom, to: dateTo } = getSessionDateRange();
  return {
    query: (document.getElementById('session-search-input')?.value || '').trim(),
    vehicleId: document.getElementById('session-filter-vehicle')?.value || '',
    sortMode: document.getElementById('session-sort-select')?.value || 'date-desc',
    dateFrom,
    dateTo,
    selectedSessionId: state.playback.currentSessionId || null
  };
}

function getSortModeLabel(sortMode) {
  switch (sortMode) {
    case 'date-asc': return 'Date: Oldest';
    case 'rsrp-desc': return 'RSRP: Best';
    case 'rsrp-asc': return 'RSRP: Weakest';
    case 'pts-desc': return 'Points: Most';
    case 'date-desc':
    default: return 'Date: Newest';
  }
}

function setBackupScope(scope) {
  const valid = scope === 'filtered' || scope === 'selected' ? scope : 'all';
  state.backup.scope = valid;
  refreshBackupPopoverUI();
}

function positionBackupPopover(triggerEl) {
  const popover = document.getElementById('backup-export-popover');
  if (!popover || !triggerEl) return;
  if (window.innerWidth <= 768) {
    popover.style.left = '';
    popover.style.right = '';
    popover.style.top = '';
    return;
  }

  const rect = triggerEl.getBoundingClientRect();
  const popWidth = 348;
  const margin = 12;
  const top = Math.min(window.innerHeight - 360, rect.bottom + 8);
  let left = rect.right - popWidth;
  if (left < margin) left = Math.max(margin, rect.left);
  if (left + popWidth > window.innerWidth - margin) {
    left = window.innerWidth - popWidth - margin;
  }

  popover.style.top = `${Math.max(margin, top)}px`;
  popover.style.left = `${Math.max(margin, left)}px`;
  popover.style.right = 'auto';
}

function refreshBackupPopoverUI() {
  if (!window.NOCBackup) return;

  const allSessions = Array.from(state.playback.sessions.values());
  const opts = getCurrentSessionFilterOptions();
  const allScoped = window.NOCBackup.resolveScopedSessions(allSessions, { ...opts, scope: 'all' });
  const filteredScoped = window.NOCBackup.resolveScopedSessions(allSessions, { ...opts, scope: 'filtered' });
  const selectedScoped = window.NOCBackup.resolveScopedSessions(allSessions, { ...opts, scope: 'selected' });

  // Fall back from 'selected' if the selection was cleared
  if (state.backup.scope === 'selected' && selectedScoped.length === 0) {
    state.backup.scope = (opts.query || opts.vehicleId) ? 'filtered' : 'all';
  }

  const countAllEl = document.getElementById('backup-count-all');
  const countFilteredEl = document.getElementById('backup-count-filtered');
  const countSelectedEl = document.getElementById('backup-count-selected');
  const btnScopeSelected = document.getElementById('btn-backup-scope-selected');

  if (countAllEl) countAllEl.textContent = formatCount(allScoped.length);
  if (countFilteredEl) countFilteredEl.textContent = formatCount(filteredScoped.length);
  if (countSelectedEl) countSelectedEl.textContent = formatCount(selectedScoped.length);
  if (btnScopeSelected) {
    btnScopeSelected.disabled = selectedScoped.length === 0;
    btnScopeSelected.title = selectedScoped.length > 0
      ? `Export only selected session (${selectedScoped[0].vehicleId || 'DT-UNIT'} · ${selectedScoped[0].sessionId})`
      : 'Select a session in Historical Playback to enable';
  }

  document.querySelectorAll('.backup-scope-btn').forEach((btn) => {
    const isActive = btn.getAttribute('data-scope') === state.backup.scope;
    btn.classList.toggle('active', isActive);
    btn.setAttribute('aria-checked', isActive ? 'true' : 'false');
  });

  const targetSessions =
    state.backup.scope === 'selected'
      ? selectedScoped
      : state.backup.scope === 'filtered'
        ? filteredScoped
        : allScoped;

  const estSamples = targetSessions.reduce((sum, s) => sum + (Number(s.sampleCount) || 0), 0);
  const summaryEl = document.getElementById('backup-scope-summary');
  const btnJson = document.getElementById('btn-export-json');
  const btnCsv = document.getElementById('btn-export-csv');
  const btnKmz = document.getElementById('btn-export-kmz');
  const btnPdf = document.getElementById('btn-export-pdf');
  const previewEl = document.getElementById('backup-filename-preview');

  if (previewEl) {
    previewEl.textContent = window.NOCBackup.formatBackupFilename(
      state.backup.lastFormat || 'json',
      new Date(),
      state.backup.kmzColorMode
    );
  }

  const escapeHtml = (str) => String(str || '').replace(/[&<>"']/g, (c) => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;'
  }[c]));

  if (state.backup.isHydrating) {
    if (summaryEl) {
      summaryEl.innerHTML = '<strong>Loading session archive from Firebase...</strong><span class="backup-summary-note">Read-only GET request in progress.</span>';
    }
    if (btnJson) btnJson.disabled = true;
    if (btnCsv) btnCsv.disabled = true;
    return;
  }

  if (summaryEl) {
    if (allSessions.length === 0) {
      summaryEl.innerHTML = '<strong>No archived sessions found in Firebase.</strong><span class="backup-summary-note">Record a drive test session or refresh the archive to enable backup export.</span>';
    } else if (targetSessions.length === 0) {
      summaryEl.innerHTML = '<strong>0 sessions match the selected scope.</strong><span class="backup-summary-note">Switch to "All" or adjust your vehicle/search filter.</span>';
    } else {
      let scopeDesc = '';
      if (state.backup.scope === 'selected') {
        const sel = targetSessions[0];
        scopeDesc = `Exporting selected session <strong>${escapeHtml(sel.vehicleId || 'DT-UNIT')} &middot; ${escapeHtml(sel.sessionId)}</strong> (~${formatCount(estSamples)} pts).`;
      } else if (state.backup.scope === 'filtered') {
        const filterParts = [];
        if (opts.vehicleId) filterParts.push(`Vehicle: ${escapeHtml(opts.vehicleId)}`);
        if (opts.query) filterParts.push(`Search: "${escapeHtml(opts.query)}"`);
        const filterSuffix = filterParts.length ? ` (${filterParts.join(', ')})` : ' (no active filter)';
        scopeDesc = `Exporting <strong>${formatCount(targetSessions.length)} of ${formatCount(allSessions.length)} sessions</strong>${filterSuffix}, ~${formatCount(estSamples)} pts &middot; ${escapeHtml(getSortModeLabel(opts.sortMode))}.`;
      } else {
        scopeDesc = `Exporting <strong>all ${formatCount(targetSessions.length)} archived sessions</strong> (~${formatCount(estSamples)} pts) &middot; ${escapeHtml(getSortModeLabel(opts.sortMode))}.`;
      }
      summaryEl.innerHTML = `${scopeDesc}<span class="backup-summary-note">Read-only export from Firebase RTDB. Large trails are paginated in batches; no data is modified or deleted.</span>`;
    }
  }

  const canExport = !state.backup.isExporting && targetSessions.length > 0;
  if (btnJson) btnJson.disabled = !canExport;
  if (btnCsv) btnCsv.disabled = !canExport;
  if (btnKmz) btnKmz.disabled = !canExport;
  if (btnPdf) btnPdf.disabled = !canExport;
}

async function hydrateSessionsForBackup() {
  if (!window.NOCBackup || !state.firebaseUrl) return;
  if (state.playback.sessions.size > 0 || state.backup.isHydrating) return;

  state.backup.isHydrating = true;
  refreshBackupPopoverUI();

  try {
    const list = await window.NOCBackup.fetchSessionIndex({
      firebaseUrl: state.firebaseUrl,
      firebaseToken: state.firebaseToken
    });
    if (Array.isArray(list) && list.length > 0) {
      const obj = {};
      list.forEach((s) => {
        if (s && s.sessionId) obj[s.sessionId] = s;
      });
      populateSessions(obj);
    }
  } catch (err) {
    console.warn('Failed to hydrate sessions for backup:', err);
    showNocToast(`Could not load session archive: ${err.message || 'Network error'}`, 'error', 5000);
  } finally {
    state.backup.isHydrating = false;
    refreshBackupPopoverUI();
  }
}

function openBackupPopover(triggerEl) {
  if (state.backup.isExporting) {
    showNocToast('A backup export is already running. Use Cancel on the progress card to stop it.', 'info', 3500);
    return;
  }

  const popover = document.getElementById('backup-export-popover');
  if (!popover) return;

  // Toggle closed if clicking the exact same trigger while already open
  if (state.backup.isPopoverOpen && state.backup.activeTriggerEl === triggerEl) {
    closeBackupPopover();
    return;
  }

  const opts = getCurrentSessionFilterOptions();
  if (opts.query || opts.vehicleId || opts.dateFrom || opts.dateTo) {
    state.backup.scope = 'filtered';
  } else {
    state.backup.scope = 'all';
  }

  state.backup.isPopoverOpen = true;
  state.backup.activeTriggerEl = triggerEl || document.getElementById('btn-download-backup');

  popover.hidden = false;
  positionBackupPopover(state.backup.activeTriggerEl);
  setBackupTriggerExpanded(true);
  refreshBackupPopoverUI();

  if (state.playback.sessions.size === 0 && state.firebaseUrl) {
    hydrateSessionsForBackup();
  }
}

function closeBackupPopover() {
  const popover = document.getElementById('backup-export-popover');
  if (popover) popover.hidden = true;
  state.backup.isPopoverOpen = false;
  state.backup.activeTriggerEl = null;
  setBackupTriggerExpanded(false);
}

function setBackupTriggerExpanded(expanded) {
  const splitGroup = document.getElementById('backup-split-group');
  const btnMain = document.getElementById('btn-download-backup');
  const btnCaret = document.getElementById('btn-backup-menu-toggle');
  const btnArchive = document.getElementById('btn-archive-backup');
  const val = expanded ? 'true' : 'false';

  if (splitGroup) splitGroup.classList.toggle('open', expanded);
  if (btnMain) btnMain.setAttribute('aria-expanded', val);
  if (btnCaret) btnCaret.setAttribute('aria-expanded', val);
  if (btnArchive) {
    btnArchive.classList.toggle('open', expanded);
    btnArchive.setAttribute('aria-expanded', val);
  }
}

function setBackupExportingUI(isExporting, format = 'json') {
  const splitGroup = document.getElementById('backup-split-group');
  const btnMain = document.getElementById('btn-download-backup');
  const btnCaret = document.getElementById('btn-backup-menu-toggle');
  const btnArchive = document.getElementById('btn-archive-backup');
  const btnLabel = document.getElementById('backup-btn-label');
  const progressCard = document.getElementById('backup-progress-card');
  const progressTitle = document.getElementById('backup-progress-title');

  if (splitGroup) splitGroup.classList.toggle('is-exporting', isExporting);
  if (btnMain) btnMain.disabled = isExporting;
  if (btnCaret) btnCaret.disabled = isExporting;
  if (btnArchive) btnArchive.disabled = isExporting;
  if (btnLabel) btnLabel.textContent = isExporting ? 'EXPORTING...' : 'DOWNLOAD BACKUP';

  if (progressCard) {
    progressCard.hidden = !isExporting;
  }
  if (progressTitle && isExporting) {
    progressTitle.textContent = `EXPORTING ${String(format).toUpperCase()} BACKUP`;
  }
}

function updateBackupProgressUI(info) {
  const fillEl = document.getElementById('backup-progress-fill');
  const trackEl = document.getElementById('backup-progress-track');
  const detailEl = document.getElementById('backup-progress-detail');
  const pctEl = document.getElementById('backup-progress-pct');

  const total = Math.max(1, Number(info.totalSessions) || 1);
  const completed = Math.min(total, Number(info.completedSessions) || 0);
  const rawPct = info.phase === 'serializing' ? 96 : Math.round((completed / total) * 92);
  const pct = Math.max(2, Math.min(100, rawPct));

  if (fillEl) fillEl.style.width = `${pct}%`;
  if (trackEl) trackEl.setAttribute('aria-valuenow', String(pct));
  if (pctEl) pctEl.textContent = `${pct}%`;
  if (detailEl) {
    if (info.phase === 'serializing') {
      detailEl.textContent = `Building file (${formatCount(info.samplesCollected)} pts)...`;
    } else {
      const failNote = info.failedCount > 0 ? ` · ${info.failedCount} failed` : '';
      detailEl.textContent = `${formatCount(completed)} / ${formatCount(total)} sessions · ${formatCount(info.samplesCollected)} pts${failNote}`;
    }
  }
}

async function startBackupDownload(format = 'json') {
  if (!window.NOCBackup) {
    showNocToast('Backup module failed to initialize.', 'error', 5000);
    return;
  }
  if (state.backup.isExporting) return;

  if (!state.firebaseUrl && state.backup.localSamplesBySessionId.size === 0) {
    showNocToast('Firebase Database URL is not configured in env.js.', 'error', 5000);
    return;
  }

  state.backup.lastFormat = format;
  closeBackupPopover();

  const opts = getCurrentSessionFilterOptions();
  let allSessions = Array.from(state.playback.sessions.values());

  const abortController = new AbortController();
  state.backup.isExporting = true;
  state.backup.abortController = abortController;
  setBackupExportingUI(true, format);
  updateBackupProgressUI({ phase: 'fetching', completedSessions: 0, totalSessions: Math.max(1, allSessions.length), samplesCollected: 0, failedCount: 0 });

  try {
    // Hydrate session index from Firebase if needed (e.g. triggered directly from Live Fleet mode)
    if (allSessions.length === 0 && state.firebaseUrl) {
      const fetched = await window.NOCBackup.fetchSessionIndex({
        firebaseUrl: state.firebaseUrl,
        firebaseToken: state.firebaseToken,
        signal: abortController.signal
      });
      if (fetched.length > 0) {
        const obj = {};
        fetched.forEach((s) => {
          if (s && s.sessionId) obj[s.sessionId] = s;
        });
        populateSessions(obj);
        allSessions = Array.from(state.playback.sessions.values());
      }
    }

    const targetSessions = window.NOCBackup.resolveScopedSessions(allSessions, {
      ...opts,
      scope: state.backup.scope
    });

    if (targetSessions.length === 0) {
      showNocToast('No archived sessions match the selected backup scope.', 'warn', 4500);
      return;
    }

    const result = await window.NOCBackup.runBackupExport({
      format,
      sessions: targetSessions,
      scope: state.backup.scope,
      vehicleId: opts.vehicleId,
      query: opts.query,
      sortMode: opts.sortMode,
      selectedSessionId: opts.selectedSessionId,
      consoleVersion: NOC_VERSION,
      firebaseUrl: state.firebaseUrl,
      firebaseToken: state.firebaseToken,
      localSamplesBySessionId: state.backup.localSamplesBySessionId,
      colorMode: state.backup.kmzColorMode,
      cellSites: state.cellSites.sites,
      signal: abortController.signal,
      onProgress: updateBackupProgressUI
    });

    if (result.failedSessions.length > 0) {
      showNocToast(
        `Exported ${formatCount(result.exportedSessions)}/${formatCount(result.requestedSessions)} sessions (${result.failedSessions.length} failed) · ${result.filename}`,
        'warn',
        6500
      );
    } else {
      showNocToast(
        `Backup downloaded: ${result.filename} (${formatCount(result.exportedSessions)} sessions, ${formatCount(result.totalSamples)} pts, ${formatByteSize(result.sizeBytes)})`,
        'success',
        6000
      );
    }
  } catch (err) {
    if (err && err.name === 'AbortError') {
      showNocToast('Backup export cancelled.', 'info', 3200);
    } else if (err && err.code === 'EMPTY_SCOPE') {
      showNocToast(err.message, 'warn', 4500);
    } else {
      console.error('Backup export failed:', err);
      showNocToast(`Backup failed: ${err && err.message ? err.message : 'Unable to fetch Firebase data'}`, 'error', 6500);
    }
  } finally {
    state.backup.isExporting = false;
    state.backup.abortController = null;
    setBackupExportingUI(false, format);
  }
}

// ---------------------------------------------------------------------------
// Mobile Navigation Setup
// ---------------------------------------------------------------------------
function initMobileNav() {
  const tabButtons = document.querySelectorAll('.mobile-tab-btn');
  const panelLeft = document.querySelector('.panel-left');
  const panelRight = document.querySelector('.panel-right');
  const detailsBtn = document.getElementById('mob-btn-details');

  function switchTab(tab) {
    tabButtons.forEach(b => {
      const active = b.getAttribute('data-tab') === tab;
      b.classList.toggle('active', active);
      b.setAttribute('aria-selected', active ? 'true' : 'false');
    });

    if (tab === 'map') {
      if (panelLeft) panelLeft.classList.remove('active-view');
      if (panelRight) panelRight.classList.remove('active-view');
      if (map) {
        setTimeout(() => map.invalidateSize(), 150);
      }
    } else if (tab === 'fleet') {
      if (panelLeft) panelLeft.classList.add('active-view');
      if (panelRight) panelRight.classList.remove('active-view');
    } else if (tab === 'inspector') {
      if (panelRight) panelRight.classList.add('active-view');
      if (panelLeft) panelLeft.classList.remove('active-view');
    }
  }

  tabButtons.forEach(btn => {
    btn.addEventListener('click', () => {
      const targetTab = btn.getAttribute('data-tab');
      switchTab(targetTab);
    });
  });

  if (detailsBtn) {
    detailsBtn.addEventListener('click', (e) => {
      e.stopPropagation();
      switchTab('inspector');
    });
  }

  window.switchMobileTab = switchTab;
}

// ---------------------------------------------------------------------------
// Delegated interaction handlers — replace inline event attributes.
// Bound once to stable containers so re-renders never lose listeners and
// untrusted data never reaches an HTML attribute as executable code.
// ---------------------------------------------------------------------------
function initSafeDelegatedEvents() {
  const roster = document.getElementById('vehicle-list');
  if (roster) {
    roster.addEventListener('click', (e) => {
      const card = e.target.closest('[data-vehicle-id]');
      if (card) selectVehicle(card.dataset.vehicleId);
    });
    roster.addEventListener('keydown', (e) => {
      if (e.key !== 'Enter' && e.key !== ' ') return;
      const card = e.target.closest('[data-vehicle-id]');
      if (card) {
        e.preventDefault();
        selectVehicle(card.dataset.vehicleId);
      }
    });
  }

  const sessionList = document.getElementById('session-list');
  if (sessionList) {
    sessionList.addEventListener('click', (e) => {
      const reset = e.target.closest('[data-action="reset-filters"]');
      if (reset) {
        resetSessionFilters();
        return;
      }
      const card = e.target.closest('[data-session-id]');
      if (card) loadSession(card.dataset.sessionId);
    });
    sessionList.addEventListener('keydown', (e) => {
      if (e.key !== 'Enter' && e.key !== ' ') return;
      const card = e.target.closest('[data-session-id]');
      if (card) {
        e.preventDefault();
        loadSession(card.dataset.sessionId);
      }
    });
  }

  const feed = document.getElementById('alerts-feed');
  if (feed) {
    const activate = (e) => {
      const item = e.target.closest('[data-lat][data-lon]');
      if (!item) return;
      if (e.type === 'keydown') {
        if (e.key !== 'Enter' && e.key !== ' ') return;
        e.preventDefault();
      }
      const lat = Number(item.dataset.lat);
      const lon = Number(item.dataset.lon);
      if (Number.isFinite(lat) && Number.isFinite(lon)) flyToCoords(lat, lon);
    };
    feed.addEventListener('click', activate);
    feed.addEventListener('keydown', activate);
  }
}

// ---------------------------------------------------------------------------
// DOM Event Listeners & Bootstrapping
// ---------------------------------------------------------------------------
document.addEventListener('DOMContentLoaded', () => {
  restoreSessionDateRange();
  initMap();
  initMobileNav();
  initSafeDelegatedEvents();

  const firebaseUrl = window.ENV?.FIREBASE_DB_URL || 'https://drivetest-telemetry-default-rtdb.asia-southeast1.firebasedatabase.app';
  const firebaseToken = window.ENV?.FIREBASE_AUTH_TOKEN || '';

  connectFirebase(firebaseUrl, firebaseToken);

  // Mode Switchers
  document.getElementById('btn-mode-live').addEventListener('click', () => setMode('LIVE'));
  document.getElementById('btn-mode-playback').addEventListener('click', () => setMode('PLAYBACK'));

  // Map Controls
  document.getElementById('btn-center-fleet').addEventListener('click', () => {
    if (state.mode === 'LIVE') {
      const latLngs = [];
      state.vehicles.forEach(e => latLngs.push([e.data.lat, e.data.lon]));
      if (latLngs.length > 0) {
        map.fitBounds(L.latLngBounds(latLngs), { padding: [50, 50] });
      }
    } else if (state.mode === 'PLAYBACK') {
      if (state.playback.samples.length > 0) {
        const coords = state.playback.samples.map(p => [p.lat, p.lon]);
        map.fitBounds(L.latLngBounds(coords), { padding: [50, 50] });
      }
    }
  });

  document.getElementById('btn-clear-trails').addEventListener('click', () => {
    if (state.mode === 'LIVE') {
      state.vehicles.forEach(e => {
        e.trail = [];
        e.rfPoints = [];
        e.polyline.setLatLngs([]);
      });
      if (state.heatmap.enabled) updateHeatmapData();
    }
  });

  // Destructive Purge Offline with Confirmation Modal
  const purgeModal = document.getElementById('purge-confirm-modal');
  const btnPurgeCancel = document.getElementById('btn-purge-cancel');
  const btnPurgeConfirm = document.getElementById('btn-purge-confirm');
  const btnPurgeOpen = document.getElementById('btn-purge-offline');

  function openPurgeModal() {
    if (!purgeModal) {
      purgeOfflineVehicles();
      return;
    }
    purgeModal.style.display = 'flex';
    if (btnPurgeCancel) btnPurgeCancel.focus();
  }

  function closePurgeModal() {
    if (!purgeModal) return;
    purgeModal.style.display = 'none';
    if (btnPurgeOpen) btnPurgeOpen.focus();
  }

  btnPurgeOpen.addEventListener('click', openPurgeModal);
  if (btnPurgeCancel) btnPurgeCancel.addEventListener('click', closePurgeModal);
  if (btnPurgeConfirm) {
    btnPurgeConfirm.addEventListener('click', () => {
      closePurgeModal();
      purgeOfflineVehicles();
    });
  }
  if (purgeModal) {
    purgeModal.addEventListener('click', (e) => {
      if (e.target === purgeModal) closePurgeModal();
    });
  }

  // Heatmap Controls
  document.getElementById('btn-toggle-heatmap').addEventListener('click', () => {
    toggleHeatmap();
  });

  document.getElementById('btn-metric-rsrp').addEventListener('click', () => {
    setHeatmapMetric('RSRP');
  });

  document.getElementById('btn-metric-sinr').addEventListener('click', () => {
    setHeatmapMetric('SINR');
  });

  const opacitySlider = document.getElementById('heatmap-opacity-slider');
  if (opacitySlider) {
    opacitySlider.addEventListener('input', (e) => {
      setHeatmapOpacity(e.target.value);
    });
  }

  // Collapsible Map Legend
  const legendEl = document.getElementById('map-legend');
  const legendBtn = document.getElementById('btn-toggle-legend');
  if (legendEl && legendBtn) {
    // Default collapsed on small mobile screens for unobstructed map view
    if (window.innerWidth <= 768) {
      legendEl.classList.add('collapsed');
      legendBtn.setAttribute('aria-expanded', 'false');
    }
    legendBtn.addEventListener('click', () => {
      const collapsed = legendEl.classList.toggle('collapsed');
      legendBtn.setAttribute('aria-expanded', collapsed ? 'false' : 'true');
    });
  }

  // Collapsible Desktop Sidebars
  const workspaceEl = document.getElementById('noc-workspace');
  const panelLeft = document.getElementById('panel-left');
  const panelRight = document.getElementById('panel-right');
  const btnCollapseLeft = document.getElementById('btn-collapse-left');
  const btnExpandLeft = document.getElementById('btn-expand-left');
  const btnCollapseRight = document.getElementById('btn-collapse-right');
  const btnExpandRight = document.getElementById('btn-expand-right');

  function setSidebarCollapsed(side, collapsed) {
    const panel = side === 'left' ? panelLeft : panelRight;
    const collapseBtn = side === 'left' ? btnCollapseLeft : btnCollapseRight;
    const expandBtn = side === 'left' ? btnExpandLeft : btnExpandRight;
    if (!panel || !workspaceEl) return;

    panel.classList.toggle('collapsed', collapsed);
    workspaceEl.classList.toggle(`${side}-collapsed`, collapsed);
    if (collapseBtn) collapseBtn.setAttribute('aria-expanded', collapsed ? 'false' : 'true');
    if (expandBtn) expandBtn.setAttribute('aria-expanded', collapsed ? 'false' : 'true');
    if (map) {
      setTimeout(() => map.invalidateSize(), 260);
    }
  }

  if (btnCollapseLeft) btnCollapseLeft.addEventListener('click', () => setSidebarCollapsed('left', true));
  if (btnExpandLeft) btnExpandLeft.addEventListener('click', () => setSidebarCollapsed('left', false));
  if (btnCollapseRight) btnCollapseRight.addEventListener('click', () => setSidebarCollapsed('right', true));
  if (btnExpandRight) btnExpandRight.addEventListener('click', () => setSidebarCollapsed('right', false));

  // Historical Playback Controls
  document.getElementById('btn-playback-play').addEventListener('click', () => {
    togglePlayPause();
  });

  document.getElementById('btn-playback-step-back').addEventListener('click', () => {
    stepPlayback(-1);
  });

  document.getElementById('btn-playback-step-fwd').addEventListener('click', () => {
    stepPlayback(1);
  });

  document.querySelectorAll('.speed-btn').forEach(btn => {
    btn.addEventListener('click', () => {
      const spd = btn.getAttribute('data-speed');
      setPlaybackSpeed(spd);
    });
  });

  const scrubber = document.getElementById('playback-scrubber');
  scrubber.addEventListener('input', (e) => {
    pausePlayback();
    renderPlaybackStep(parseInt(e.target.value, 10));
  });

  // Session selector dropdown in scrubber
  document.getElementById('playback-session-select').addEventListener('change', (e) => {
    const sId = e.target.value;
    if (sId) loadSession(sId);
  });

  // Session search, clear, vehicle filter, sort & refresh in left panel
  const sessionSearchInput = document.getElementById('session-search-input');
  const btnClearSearch = document.getElementById('btn-clear-session-search');
  const filterVehSelect = document.getElementById('session-filter-vehicle');
  const sortSelect = document.getElementById('session-sort-select');
  const dateFromInput = document.getElementById('session-date-from');
  const dateToInput = document.getElementById('session-date-to');
  const datePresets = document.querySelector('.session-date-presets');

  const rerenderSessions = () => renderSessionsArchive(Array.from(state.playback.sessions.values()));

  if (sessionSearchInput) sessionSearchInput.addEventListener('input', rerenderSessions);
  if (btnClearSearch) {
    btnClearSearch.addEventListener('click', () => {
      if (sessionSearchInput) {
        sessionSearchInput.value = '';
        sessionSearchInput.focus();
      }
      rerenderSessions();
    });
  }
  if (filterVehSelect) filterVehSelect.addEventListener('change', rerenderSessions);
  if (sortSelect) sortSelect.addEventListener('change', rerenderSessions);

  const onDateRangeChange = () => {
    saveSessionDateRange();
    rerenderSessions();
  };
  if (dateFromInput) dateFromInput.addEventListener('change', onDateRangeChange);
  if (dateToInput) dateToInput.addEventListener('change', onDateRangeChange);

  if (datePresets) {
    datePresets.addEventListener('click', (e) => {
      const preset = e.target.closest('[data-date-preset]')?.dataset.datePreset;
      if (!preset) return;
      if (preset === 'clear') {
        applySessionDateRange('', '');
        return;
      }
      const today = new Date();
      let from = formatDateInputValue(today);
      if (preset === '7d' || preset === '30d') {
        const start = new Date(today);
        start.setDate(start.getDate() - (preset === '7d' ? 6 : 29));
        from = formatDateInputValue(start);
      }
      applySessionDateRange(from, formatDateInputValue(today));
    });
  }

  document.getElementById('btn-refresh-sessions-list').addEventListener('click', () => {
    fetchSessions();
  });

  // Read-Only Archive Backup Export Controls
  const btnDownloadBackup = document.getElementById('btn-download-backup');
  const btnBackupCaret = document.getElementById('btn-backup-menu-toggle');
  const btnArchiveBackup = document.getElementById('btn-archive-backup');
  const backupPopover = document.getElementById('backup-export-popover');
  const btnBackupClose = document.getElementById('btn-backup-popover-close');
  const btnExportJson = document.getElementById('btn-export-json');
  const btnExportCsv = document.getElementById('btn-export-csv');
  const btnExportKmz = document.getElementById('btn-export-kmz');
  const btnExportPdf = document.getElementById('btn-export-pdf');
  const btnBackupCancel = document.getElementById('btn-backup-cancel');

  if (btnDownloadBackup) {
    btnDownloadBackup.addEventListener('click', (e) => {
      e.stopPropagation();
      openBackupPopover(btnDownloadBackup);
    });
  }
  if (btnBackupCaret) {
    btnBackupCaret.addEventListener('click', (e) => {
      e.stopPropagation();
      openBackupPopover(btnDownloadBackup || btnBackupCaret);
    });
  }
  if (btnArchiveBackup) {
    btnArchiveBackup.addEventListener('click', (e) => {
      e.stopPropagation();
      openBackupPopover(btnArchiveBackup);
    });
  }
  if (btnBackupClose) {
    btnBackupClose.addEventListener('click', () => closeBackupPopover());
  }

  document.querySelectorAll('.backup-scope-btn').forEach((btn) => {
    btn.addEventListener('click', () => {
      const scope = btn.getAttribute('data-scope');
      if (scope) setBackupScope(scope);
    });
  });

  if (btnExportJson) {
    btnExportJson.addEventListener('mouseenter', () => {
      state.backup.lastFormat = 'json';
      const prev = document.getElementById('backup-filename-preview');
      if (prev && window.NOCBackup) prev.textContent = window.NOCBackup.formatBackupFilename('json');
    });
    btnExportJson.addEventListener('click', () => startBackupDownload('json'));
  }

  if (btnExportCsv) {
    btnExportCsv.addEventListener('mouseenter', () => {
      state.backup.lastFormat = 'csv';
      const prev = document.getElementById('backup-filename-preview');
      if (prev && window.NOCBackup) prev.textContent = window.NOCBackup.formatBackupFilename('csv');
    });
    btnExportCsv.addEventListener('click', () => startBackupDownload('csv'));
  }

  document.querySelectorAll('.kmz-mode-chip').forEach((chip) => {
    chip.addEventListener('click', (e) => {
      e.stopPropagation();
      const mode = chip.getAttribute('data-kmz-mode') || 'rsrp';
      state.backup.kmzColorMode = mode;
      state.backup.lastFormat = 'kmz';
      document.querySelectorAll('.kmz-mode-chip').forEach((c) => c.classList.toggle('active', c === chip));
      const prev = document.getElementById('backup-filename-preview');
      if (prev && window.NOCBackup) {
        prev.textContent = window.NOCBackup.formatBackupFilename('kmz', new Date(), mode);
      }
    });
  });

  if (btnExportKmz) {
    btnExportKmz.addEventListener('mouseenter', () => {
      state.backup.lastFormat = 'kmz';
      const prev = document.getElementById('backup-filename-preview');
      if (prev && window.NOCBackup) {
        prev.textContent = window.NOCBackup.formatBackupFilename('kmz', new Date(), state.backup.kmzColorMode);
      }
    });
    btnExportKmz.addEventListener('click', () => startBackupDownload('kmz'));
  }

  if (btnExportPdf) {
    btnExportPdf.addEventListener('mouseenter', () => {
      state.backup.lastFormat = 'pdf';
      const prev = document.getElementById('backup-filename-preview');
      if (prev && window.NOCBackup) prev.textContent = window.NOCBackup.formatBackupFilename('pdf');
    });
    btnExportPdf.addEventListener('click', () => startBackupDownload('pdf'));
  }

  setupCellSiteControls();

  if (btnBackupCancel) {
    btnBackupCancel.addEventListener('click', () => {
      if (state.backup.abortController) {
        state.backup.abortController.abort();
      }
    });
  }

  document.addEventListener('click', (e) => {
    if (!state.backup.isPopoverOpen || !backupPopover) return;
    const target = e.target;
    if (
      backupPopover.contains(target) ||
      (btnDownloadBackup && btnDownloadBackup.contains(target)) ||
      (btnBackupCaret && btnBackupCaret.contains(target)) ||
      (btnArchiveBackup && btnArchiveBackup.contains(target))
    ) {
      return;
    }
    closeBackupPopover();
  });

  window.addEventListener('resize', () => {
    if (state.backup.isPopoverOpen && state.backup.activeTriggerEl) {
      positionBackupPopover(state.backup.activeTriggerEl);
    }
  });

  // Keyboard Accessibility & Playback Shortcuts
  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && state.backup.isPopoverOpen) {
      closeBackupPopover();
      return;
    }
    if (e.key === 'Escape' && purgeModal && purgeModal.style.display !== 'none') {
      closePurgeModal();
      return;
    }
    const tag = (e.target && e.target.tagName) ? e.target.tagName.toLowerCase() : '';
    if (tag === 'input' || tag === 'select' || tag === 'textarea' || (e.target && e.target.isContentEditable)) {
      return;
    }
    if (state.mode === 'PLAYBACK' && state.playback.samples.length > 0) {
      if (e.code === 'Space') {
        e.preventDefault();
        togglePlayPause();
      } else if (e.key === 'ArrowLeft') {
        e.preventDefault();
        stepPlayback(-1);
      } else if (e.key === 'ArrowRight') {
        e.preventDefault();
        stepPlayback(1);
      } else if (e.key === '[' || e.key === ']') {
        const speeds = Array.from(document.querySelectorAll('.speed-btn'))
          .map((btn) => Number(btn.getAttribute('data-speed')))
          .filter((n) => Number.isFinite(n))
          .sort((a, b) => a - b);
        if (speeds.length > 0) {
          const idx = speeds.indexOf(Number(state.playback.speed));
          const nextIdx = e.key === '['
            ? Math.max(0, (idx === -1 ? 0 : idx) - 1)
            : Math.min(speeds.length - 1, (idx === -1 ? 0 : idx) + 1);
          e.preventDefault();
          setPlaybackSpeed(speeds[nextIdx]);
        }
      }
    }
  });

  // PWA 2.0 Runtime Integration (Service Worker, Install, Wake Lock, WCO, Launch Queue, File Handler)
  if (window.NOCPwa && typeof window.NOCPwa.init === 'function') {
    window.NOCPwa.init({
      setMode,
      toggleHeatmap,
      loadSession,
      selectVehicle,
      loadLocalSessionFile,
      onNetworkChange: (online) => {
        if (online) {
          setSyncSourceStatus('FIREBASE LIVE', 'text-emerald');
          if (state.firebaseUrl) {
            connectFirebase(state.firebaseUrl, state.firebaseToken);
            if (state.mode === 'PLAYBACK') fetchSessions();
          }
        } else {
          setSyncSourceStatus('OFFLINE · CACHED', 'text-amber');
        }
      }
    });
  }
});
