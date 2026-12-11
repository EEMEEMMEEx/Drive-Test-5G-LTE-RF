/**
 * Browser-side A4 Vector Site Acceptance PDF / Print Report Generator (v1.21.0)
 * Pure JS (UMD: window.NOCPdfReport + CommonJS for Node tests), zero external dependencies.
 * Parity with Android PdfReportExporter.kt & KmlExporter.kt:
 * - 5-tier RSRP distribution (% SIM 1 vs SIM 2 + Delta)
 * - Executive SLA KPI Scorecard (RSRP >= -95 dBm, SINR >= 0 dB)
 * - Weak-Signal Hotspots (< -105 dBm) & PCI Handover Events summary
 * - Optional Cell Site Serving Link diagnostics (Overshooting / Swap Sector)
 * - Inline SVG Stacked Coverage Bar & GPS Route Trajectory Plot
 */
(function initNocPdfReport(global) {
  'use strict';

  // Synchronized with the NOC map / legend 3GPP RSRP tiers (see app.js COLORS, styles.css --tier*).
  const RSRP_TIERS = [
    { key: 1, label: '≥ -80 dBm (Excellent)', hex: '#10b981' },
    { key: 2, label: '-80 to -90 dBm (Good)', hex: '#38bdf8' },
    { key: 3, label: '-90 to -100 dBm (Fair)', hex: '#f59e0b' },
    { key: 4, label: '-100 to -110 dBm (Poor)', hex: '#f97316' },
    { key: 5, label: '< -110 dBm (Coverage Hole)', hex: '#ef4444' }
  ];

  function escapeHtml(str) {
    return String(str ?? '')
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#39;');
  }

  function rsrpTier(val) {
    if (val >= -80) return 1;
    if (val >= -90) return 2;
    if (val >= -100) return 3;
    if (val >= -110) return 4;
    return 5;
  }

  function haversineMeters(lat1, lon1, lat2, lon2) {
    const R = 6371000;
    const rad = Math.PI / 180;
    const dLat = (lat2 - lat1) * rad;
    const dLon = (lon2 - lon1) * rad;
    const a =
      Math.sin(dLat / 2) * Math.sin(dLat / 2) +
      Math.cos(lat1 * rad) * Math.cos(lat2 * rad) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
    return 2 * R * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0, 1 - a)));
  }

  function percentile(sorted, p) {
    if (!sorted.length) return null;
    const idx = Math.min(sorted.length - 1, Math.max(0, Math.floor((p / 100) * (sorted.length - 1))));
    return sorted[idx];
  }

  function calcStats(values) {
    if (!values.length) return null;
    const sorted = [...values].sort((a, b) => a - b);
    const sum = values.reduce((acc, v) => acc + v, 0);
    return {
      avg: sum / values.length,
      p50: percentile(sorted, 50),
      p10: percentile(sorted, 10),
      min: sorted[0],
      max: sorted[sorted.length - 1]
    };
  }

  function detectWeakAndHandovers(samples, rsrpKey, pciKey) {
    let weakZones = 0;
    let worstWeak = null;
    let inWeak = false;
    let handovers = 0;
    let prevPci = null;

    for (const p of samples) {
      const rv = p[rsrpKey];
      if (rv != null && Number.isFinite(Number(rv))) {
        const n = Number(rv);
        if (n < -105) {
          if (!inWeak) {
            weakZones++;
            inWeak = true;
          }
          if (worstWeak === null || n < worstWeak) worstWeak = Math.round(n);
        } else {
          inWeak = false;
        }
      }
      const pv = p[pciKey];
      if (pv != null && Number.isFinite(Number(pv)) && Number(pv) > 0) {
        const pci = Math.round(Number(pv));
        if (prevPci !== null && prevPci !== pci) handovers++;
        prevPci = pci;
      }
    }
    return { weakZones, worstWeak, handovers };
  }

  function computeReportModel(collection, context = {}) {
    const sessions = Array.isArray(collection?.sessions) ? collection.sessions : [];
    const cellSites = Array.isArray(context.cellSites) ? context.cellSites : [];
    const cellSiteApi = context.cellSitesApi || global.NOCCellSites || null;

    const allSamples = [];
    let totalDistanceM = 0;
    let totalDurationMs = 0;
    let sim1Op = '';
    let sim2Op = '';

    for (const sess of sessions) {
      const pts = (sess.samples || [])
        .filter((p) => p.lat != null && p.lon != null && p.ts != null)
        .sort((a, b) => a.ts - b.ts);
      if (pts.length === 0) continue;
      if (pts.length >= 2) {
        totalDurationMs += Math.max(0, pts[pts.length - 1].ts - pts[0].ts);
      }
      for (let i = 0; i < pts.length; i++) {
        const p = pts[i];
        allSamples.push(p);
        if (!sim1Op && p.operator) sim1Op = String(p.operator);
        if (!sim2Op && p.sim2Operator) sim2Op = String(p.sim2Operator);
        if (i > 0 && pts[i].ts - pts[i - 1].ts <= 300000) {
          totalDistanceM += haversineMeters(pts[i - 1].lat, pts[i - 1].lon, p.lat, p.lon);
        }
      }
    }

    const sim1Rsrps = allSamples.map((p) => p.rsrp).filter((v) => v != null && Number.isFinite(Number(v))).map(Number);
    const sim1Rsrqs = allSamples.map((p) => p.rsrq).filter((v) => v != null && Number.isFinite(Number(v))).map(Number);
    const sim1Sinrs = allSamples.map((p) => p.sinr).filter((v) => v != null && Number.isFinite(Number(v))).map(Number);
    const sim2Rsrps = allSamples.map((p) => p.sim2Rsrp).filter((v) => v != null && Number.isFinite(Number(v))).map(Number);
    const hasSim2 = sim2Rsrps.length > 0;

    const c1 = [0, 0, 0, 0, 0, 0];
    const c2 = [0, 0, 0, 0, 0, 0];
    sim1Rsrps.forEach((v) => c1[rsrpTier(v)]++);
    sim2Rsrps.forEach((v) => c2[rsrpTier(v)]++);

    const tierStats = RSRP_TIERS.map((t) => ({
      ...t,
      sim1Count: c1[t.key],
      sim1Pct: sim1Rsrps.length ? (c1[t.key] * 100) / sim1Rsrps.length : 0,
      sim2Count: c2[t.key],
      sim2Pct: sim2Rsrps.length ? (c2[t.key] * 100) / sim2Rsrps.length : 0
    }));

    const rsrpPassPct = sim1Rsrps.length ? (sim1Rsrps.filter((v) => v >= -95).length * 100) / sim1Rsrps.length : 0;
    const sinrPassPct = sim1Sinrs.length ? (sim1Sinrs.filter((v) => v >= 0).length * 100) / sim1Sinrs.length : 0;
    const healthScore = Math.round(Math.min(100, Math.max(0, rsrpPassPct * 0.65 + sinrPassPct * 0.35)));

    const sim1Events = detectWeakAndHandovers(allSamples, 'rsrp', 'pci');
    const sim2Events = hasSim2
      ? detectWeakAndHandovers(allSamples, 'sim2Rsrp', 'sim2Pci')
      : { weakZones: 0, worstWeak: null, handovers: 0 };

    const qosStats = computeQosStats(allSamples);

    let cellSiteSummary = null;
    if (cellSites.length > 0 && cellSiteApi) {
      const linkSamples = [];
      for (const p of allSamples) {
        if (p.pci != null) linkSamples.push({ lat: p.lat, lon: p.lon, pci: p.pci, rsrp: p.rsrp, simIndex: 1 });
        if (p.sim2Pci != null) linkSamples.push({ lat: p.lat, lon: p.lon, pci: p.sim2Pci, rsrp: p.sim2Rsrp, simIndex: 2 });
      }
      cellSiteSummary = cellSiteApi.analyzeServingLinks(linkSamples, cellSites).summary;
    }

    const exportedAt = context.exportedAt instanceof Date ? context.exportedAt : new Date();
    return {
      title: context.title || 'RF Field Suite — Site Acceptance & Audit Report',
      consoleVersion: context.consoleVersion || '1.21.0',
      generatedAt: exportedAt.toISOString().replace('T', ' ').slice(0, 19) + ' UTC',
      sessionCount: sessions.length,
      sessionNames: sessions.map((s) => s.metadata?.sessionName || s.metadata?.sessionId || 'Session'),
      totalSamples: allSamples.length,
      distanceKm: totalDistanceM / 1000,
      durationMin: totalDurationMs / 60000,
      hasSim2,
      sim1Label: sim1Op ? `SIM 1 — ${sim1Op}` : 'SIM 1',
      sim2Label: hasSim2 ? (sim2Op ? `SIM 2 — ${sim2Op}` : 'SIM 2') : null,
      rsrpStats: calcStats(sim1Rsrps),
      rsrqStats: calcStats(sim1Rsrqs),
      sinrStats: calcStats(sim1Sinrs),
      rsrpPassPct,
      sinrPassPct,
      healthScore,
      verdictPass: healthScore >= 70,
      tierStats,
      sim1Events,
      sim2Events,
      qosStats,
      cellSiteCount: cellSites.length,
      cellSiteSummary,
      routePoints: allSamples.length > 800
        ? allSamples.filter((_, idx) => idx % Math.ceil(allSamples.length / 800) === 0)
        : allSamples
    };
  }

  function computeQosStats(samples) {
    const seenPing = new Set();
    const seenTp = new Set();
    const pings = [];
    const jitters = [];
    const losses = [];
    const dls = [];
    const uls = [];

    for (const p of samples) {
      const pKey = p.qosAt ?? p.ts;
      if (!seenPing.has(pKey)) {
        let added = false;
        if (p.pingMs != null && Number.isFinite(Number(p.pingMs))) {
          pings.push(Number(p.pingMs));
          added = true;
        }
        if (p.jitterMs != null && Number.isFinite(Number(p.jitterMs))) {
          jitters.push(Number(p.jitterMs));
          added = true;
        }
        if (p.lossPct != null && Number.isFinite(Number(p.lossPct))) {
          losses.push(Number(p.lossPct));
          added = true;
        }
        if (added) seenPing.add(pKey);
      }

      const tpKey = p.qosTpAt ?? pKey;
      const hasDl = p.dlMbps != null && Number.isFinite(Number(p.dlMbps));
      const hasUl = p.ulMbps != null && Number.isFinite(Number(p.ulMbps));
      if ((hasDl || hasUl) && !seenTp.has(tpKey)) {
        seenTp.add(tpKey);
        if (hasDl) dls.push(Number(p.dlMbps));
        if (hasUl) uls.push(Number(p.ulMbps));
      }
    }

    if (pings.length === 0 && dls.length === 0 && uls.length === 0) return null;

    const sortedPings = [...pings].sort((a, b) => a - b);
    const p95PingMs = sortedPings.length ? percentile(sortedPings, 95) : null;
    const avg = (arr) => (arr.length ? arr.reduce((a, b) => a + b, 0) / arr.length : null);

    return {
      probeCount: pings.length,
      throughputCount: Math.max(dls.length, uls.length),
      avgPingMs: avg(pings),
      p95PingMs,
      avgJitterMs: avg(jitters),
      avgLossPct: avg(losses),
      avgDlMbps: avg(dls),
      peakDlMbps: dls.length ? Math.max(...dls) : null,
      avgUlMbps: avg(uls),
      peakUlMbps: uls.length ? Math.max(...uls) : null
    };
  }

  function buildRouteSvg(routePoints) {
    if (!routePoints || routePoints.length < 2) {
      return '<div class="empty-box">Insufficient GPS coordinates to render trajectory plot.</div>';
    }
    const W = 680;
    const H = 180;
    const pad = 18;
    let minLat = Infinity;
    let maxLat = -Infinity;
    let minLon = Infinity;
    let maxLon = -Infinity;
    for (const p of routePoints) {
      if (p.lat < minLat) minLat = p.lat;
      if (p.lat > maxLat) maxLat = p.lat;
      if (p.lon < minLon) minLon = p.lon;
      if (p.lon > maxLon) maxLon = p.lon;
    }
    const latSpan = Math.max(maxLat - minLat, 0.0005);
    const lonSpan = Math.max(maxLon - minLon, 0.0005);
    const toX = (lon) => pad + ((lon - minLon) / lonSpan) * (W - pad * 2);
    const toY = (lat) => H - pad - ((lat - minLat) / latSpan) * (H - pad * 2);

    const segs = [];
    for (let i = 0; i < routePoints.length - 1; i++) {
      const p1 = routePoints[i];
      const p2 = routePoints[i + 1];
      if (p2.ts - p1.ts > 300000) continue;
      const tier = rsrpTier(p1.rsrp ?? -120);
      const color = RSRP_TIERS[tier - 1].hex;
      segs.push(
        `<line x1="${toX(p1.lon).toFixed(1)}" y1="${toY(p1.lat).toFixed(1)}" ` +
        `x2="${toX(p2.lon).toFixed(1)}" y2="${toY(p2.lat).toFixed(1)}" ` +
        `stroke="${color}" stroke-width="3" stroke-linecap="round"/>`
      );
    }
    const first = routePoints[0];
    const last = routePoints[routePoints.length - 1];
    return (
      `<svg viewBox="0 0 ${W} ${H}" class="route-svg" xmlns="http://www.w3.org/2000/svg">` +
      `<rect width="${W}" height="${H}" rx="6" fill="#0f172a"/>` +
      segs.join('') +
      `<circle cx="${toX(first.lon).toFixed(1)}" cy="${toY(first.lat).toFixed(1)}" r="5" fill="#10b981" stroke="#fff" stroke-width="1.5"/>` +
      `<circle cx="${toX(last.lon).toFixed(1)}" cy="${toY(last.lat).toFixed(1)}" r="5" fill="#ef4444" stroke="#fff" stroke-width="1.5"/>` +
      `</svg>`
    );
  }

  function buildStackedBarSvg(tierStats, field) {
    const W = 540;
    const H = 14;
    let x = 0;
    const rects = [];
    for (const s of tierStats) {
      const w = (s[field] / 100) * W;
      if (w > 0) {
        rects.push(`<rect x="${x.toFixed(1)}" y="0" width="${w.toFixed(1)}" height="${H}" fill="${s.hex}"/>`);
        x += w;
      }
    }
    return `<svg viewBox="0 0 ${W} ${H}" class="bar-svg" xmlns="http://www.w3.org/2000/svg"><rect width="${W}" height="${H}" fill="#e2e8f0" rx="3"/>${rects.join('')}</svg>`;
  }

  function fmtStat(stat, unit) {
    if (!stat) return { avg: '-', p50: '-', p10: '-', minmax: '-' };
    return {
      avg: `${stat.avg.toFixed(1)} ${unit}`,
      p50: `${stat.p50.toFixed(1)} ${unit}`,
      p10: `${stat.p10.toFixed(1)} ${unit}`,
      minmax: `${Math.round(stat.min)} / ${Math.round(stat.max)}`
    };
  }

  function buildPrintableReportHtml(model) {
    const rsrpRow = fmtStat(model.rsrpStats, 'dBm');
    const rsrqRow = fmtStat(model.rsrqStats, 'dB');
    const sinrRow = fmtStat(model.sinrStats, 'dB');
    const tierRows = model.tierStats
      .map((t) => {
        if (model.hasSim2) {
          const delta = t.sim1Pct - t.sim2Pct;
          const dColor = delta >= 0 ? '#059669' : '#dc2626';
          return (
            `<tr><td><span class="swatch" style="background:${t.hex}"></span>${escapeHtml(t.label)}</td>` +
            `<td class="num">${t.sim1Pct.toFixed(1)}% (${t.sim1Count})</td>` +
            `<td class="num">${t.sim2Pct.toFixed(1)}% (${t.sim2Count})</td>` +
            `<td class="num" style="color:${dColor};font-weight:700">${delta >= 0 ? '+' : ''}${delta.toFixed(1)}%</td></tr>`
          );
        }
        return (
          `<tr><td><span class="swatch" style="background:${t.hex}"></span>${escapeHtml(t.label)}</td>` +
          `<td class="num">${t.sim1Pct.toFixed(1)}%</td><td class="num">${t.sim1Count} pts</td></tr>`
        );
      })
      .join('');

    const tierHeaders = model.hasSim2
      ? `<tr><th>RSRP Tier (5-Level Standard)</th><th class="num">${escapeHtml(model.sim1Label)}</th><th class="num">${escapeHtml(model.sim2Label)}</th><th class="num">Delta</th></tr>`
      : '<tr><th>RSRP Tier (5-Level Standard)</th><th class="num">Share (%)</th><th class="num">Samples</th></tr>';

    const cellSummaryHtml = model.cellSiteSummary
      ? `<div class="event-card card-sky"><div class="event-title">CELL SITE SERVING DIAGNOSTICS (${model.cellSiteCount} SECTORS)</div>` +
        `<div class="event-val">Matched: ${model.cellSiteSummary.matched} | Overshoot (&gt;3 km): ${model.cellSiteSummary.overshoot} | Swap/Back-Lobe (&gt;90°): ${model.cellSiteSummary.swap}</div></div>`
      : '';

    const s1Worst = model.sim1Events.worstWeak !== null ? ` (min ${model.sim1Events.worstWeak} dBm)` : '';
    const s2Worst = model.sim2Events.worstWeak !== null ? ` (${model.sim2Events.worstWeak} dBm)` : '';
    const weakText = model.hasSim2
      ? `SIM 1: ${model.sim1Events.weakZones} zones${s1Worst} | SIM 2: ${model.sim2Events.weakZones} zones${s2Worst}`
      : `SIM 1: ${model.sim1Events.weakZones} weak zone(s)${s1Worst}`;
    const hoText = model.hasSim2
      ? `SIM 1: ${model.sim1Events.handovers} handovers | SIM 2: ${model.sim2Events.handovers} handovers`
      : `SIM 1: ${model.sim1Events.handovers} serving-cell PCI handover(s)`;

    return `<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8"/>
<title>${escapeHtml(model.title)}</title>
<style>
  @page { size: A4 portrait; margin: 12mm; }
  * { box-sizing: border-box; -webkit-print-color-adjust: exact !important; print-color-adjust: exact !important; }
  body { font-family: Inter, "Segoe UI", Arial, sans-serif; color: #0f172a; margin: 0; font-size: 11px; line-height: 1.4; }
  .header { background: #0f172a; color: #fff; padding: 14px 18px; border-radius: 8px; display: flex; justify-content: space-between; align-items: center; }
  .header h1 { margin: 0; font-size: 15px; letter-spacing: 0.3px; }
  .header .sub { color: #94a3b8; font-size: 10px; margin-top: 3px; }
  .badge { padding: 6px 12px; border-radius: 5px; font-weight: 700; font-size: 11px; color: #fff; background: ${model.verdictPass ? '#16a34a' : '#dc2626'}; }
  .meta-grid { display: grid; grid-template-columns: repeat(4, 1fr); gap: 8px; margin: 12px 0; background: #f8fafc; border: 1px solid #e2e8f0; border-radius: 6px; padding: 10px 12px; }
  .meta-k { color: #64748b; font-size: 9px; text-transform: uppercase; font-weight: 700; }
  .meta-v { font-weight: 700; font-size: 12px; margin-top: 2px; }
  h2 { font-size: 11.5px; color: #0f172a; border-bottom: 1.5px solid #cbd5e1; padding-bottom: 3px; margin: 14px 0 8px; text-transform: uppercase; letter-spacing: 0.4px; }
  table { width: 100%; border-collapse: collapse; font-size: 10.5px; }
  th, td { border: 1px solid #e2e8f0; padding: 5px 8px; text-align: left; }
  th { background: #f1f5f9; color: #334155; font-weight: 700; }
  td.num, th.num { text-align: right; font-variant-numeric: tabular-nums; }
  .swatch { display: inline-block; width: 10px; height: 10px; border-radius: 2px; margin-right: 6px; vertical-align: middle; }
  .bar-row { display: flex; align-items: center; gap: 8px; margin-bottom: 5px; }
  .bar-lbl { width: 42px; font-weight: 700; font-size: 10px; color: #475569; }
  .bar-svg { flex: 1; height: 14px; border-radius: 3px; }
  .events-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; margin-top: 10px; }
  .event-card { padding: 8px 10px; border-radius: 6px; border: 1px solid #e2e8f0; }
  .card-red { background: #fef2f2; border-color: #fca5a5; }
  .card-sky { background: #f0f9ff; border-color: #7dd3fc; margin-top: 8px; }
  .event-title { font-size: 9.5px; font-weight: 700; color: #334155; margin-bottom: 3px; }
  .event-val { font-family: Consolas, monospace; font-weight: 700; font-size: 10.5px; }
  .route-svg { width: 100%; height: auto; border-radius: 6px; display: block; }
  .pill-pass { background: #16a34a; color: #fff; padding: 2px 7px; border-radius: 3px; font-weight: 700; font-size: 9.5px; }
  .pill-fail { background: #dc2626; color: #fff; padding: 2px 7px; border-radius: 3px; font-weight: 700; font-size: 9.5px; }
  .footer { margin-top: 14px; padding-top: 8px; border-top: 1px solid #e2e8f0; display: flex; justify-content: space-between; color: #64748b; font-size: 9.5px; }
  @media screen { body { max-width: 820px; margin: 16px auto; padding: 0 16px; } .print-bar { margin-bottom: 12px; display: flex; justify-content: flex-end; gap: 8px; } .print-btn { background: #0f172a; color: #fff; border: none; padding: 8px 16px; border-radius: 6px; cursor: pointer; font-weight: 700; } }
  @media print { .print-bar { display: none; } }
</style>
</head>
<body>
  <div class="print-bar"><button class="print-btn" id="noc-print-btn" type="button">Print / Save as PDF</button></div>
  <div class="header">
    <div>
      <h1>${escapeHtml(model.title)}</h1>
      <div class="sub">NOC Dashboard v${escapeHtml(model.consoleVersion)} · Generated ${escapeHtml(model.generatedAt)} · Health Score: ${model.healthScore}/100</div>
    </div>
    <div class="badge">${model.verdictPass ? 'ACCEPT: PASS' : 'ACCEPT: FAIL'}</div>
  </div>

  <div class="meta-grid">
    <div><div class="meta-k">Sessions</div><div class="meta-v">${model.sessionCount}</div></div>
    <div><div class="meta-k">Total Samples</div><div class="meta-v">${model.totalSamples.toLocaleString('en-US')} pts</div></div>
    <div><div class="meta-k">Drive Distance</div><div class="meta-v">${model.distanceKm.toFixed(2)} km</div></div>
    <div><div class="meta-k">Duration</div><div class="meta-v">${model.durationMin.toFixed(1)} min</div></div>
  </div>

  <h2>1. Executive SLA Compliance &amp; RF Signal Statistics</h2>
  <table>
    <tr><th>KPI / Metric</th><th>Target / Average</th><th class="num">P50 (Median)</th><th class="num">P10 (Cutoff)</th><th class="num">Status / Min-Max</th></tr>
    <tr><td>Radio Coverage (RSRP ≥ -95 dBm)</td><td>Target ≥ 90.0%</td><td class="num">${model.rsrpPassPct.toFixed(1)}%</td><td class="num">—</td><td class="num"><span class="${model.rsrpPassPct >= 90 ? 'pill-pass' : 'pill-fail'}">${model.rsrpPassPct >= 90 ? 'PASS' : 'FAIL'}</span></td></tr>
    <tr><td>Signal Cleanliness (SINR ≥ 0 dB)</td><td>Target ≥ 95.0%</td><td class="num">${model.sinrPassPct.toFixed(1)}%</td><td class="num">—</td><td class="num"><span class="${model.sinrPassPct >= 95 ? 'pill-pass' : 'pill-fail'}">${model.sinrPassPct >= 95 ? 'PASS' : 'FAIL'}</span></td></tr>
    <tr><td>RSRP (Signal Power)</td><td>${rsrpRow.avg}</td><td class="num">${rsrpRow.p50}</td><td class="num">${rsrpRow.p10}</td><td class="num">${rsrpRow.minmax} dBm</td></tr>
    <tr><td>RSRQ (Signal Quality)</td><td>${rsrqRow.avg}</td><td class="num">${rsrqRow.p50}</td><td class="num">${rsrqRow.p10}</td><td class="num">${rsrqRow.minmax} dB</td></tr>
    <tr><td>SINR (Noise Ratio)</td><td>${sinrRow.avg}</td><td class="num">${sinrRow.p50}</td><td class="num">${sinrRow.p10}</td><td class="num">${sinrRow.minmax} dB</td></tr>
  </table>

  <h2>2. Coverage Quality Tier Distribution (5-Tier RSRP · KMZ Parity)</h2>
  <div class="bar-row"><span class="bar-lbl">SIM 1</span>${buildStackedBarSvg(model.tierStats, 'sim1Pct')}</div>
  ${model.hasSim2 ? `<div class="bar-row"><span class="bar-lbl">SIM 2</span>${buildStackedBarSvg(model.tierStats, 'sim2Pct')}</div>` : ''}
  <table>${tierHeaders}${tierRows}</table>

  <div class="events-grid">
    <div class="event-card card-red"><div class="event-title">WEAK-SIGNAL HOTSPOTS (RSRP &lt; -105 dBm)</div><div class="event-val">${escapeHtml(weakText)}</div></div>
    <div class="event-card card-sky" style="margin-top:0"><div class="event-title">PCI HANDOVER EVENTS (SERVING CELL TRANSITIONS)</div><div class="event-val">${escapeHtml(hoText)}</div></div>
  </div>
  ${cellSummaryHtml}
  ${model.qosStats ? `
  <h2>3. Active QoS &amp; Throughput Performance</h2>
  <table>
    <tr><th>Active QoS Metric</th><th class="num">Average</th><th class="num">Peak / P95</th><th class="num">Samples</th></tr>
    <tr><td>Downlink Throughput (DL)</td><td class="num">${model.qosStats.avgDlMbps != null ? `${model.qosStats.avgDlMbps.toFixed(1)} Mbps` : 'N/A'}</td><td class="num">${model.qosStats.peakDlMbps != null ? `Peak ${model.qosStats.peakDlMbps.toFixed(1)} Mbps` : 'N/A'}</td><td class="num">${model.qosStats.throughputCount} bursts</td></tr>
    <tr><td>Uplink Throughput (UL)</td><td class="num">${model.qosStats.avgUlMbps != null ? `${model.qosStats.avgUlMbps.toFixed(1)} Mbps` : 'N/A'}</td><td class="num">${model.qosStats.peakUlMbps != null ? `Peak ${model.qosStats.peakUlMbps.toFixed(1)} Mbps` : 'N/A'}</td><td class="num">${model.qosStats.throughputCount} bursts</td></tr>
    <tr><td>Ping Latency (RTT)</td><td class="num">${model.qosStats.avgPingMs != null ? `${model.qosStats.avgPingMs.toFixed(1)} ms` : 'N/A'}</td><td class="num">${model.qosStats.p95PingMs != null ? `P95 ${model.qosStats.p95PingMs.toFixed(1)} ms` : 'N/A'}</td><td class="num">${model.qosStats.probeCount} probes</td></tr>
    <tr><td>Jitter / Packet Loss</td><td class="num">${model.qosStats.avgJitterMs != null ? `${model.qosStats.avgJitterMs.toFixed(1)} ms` : 'N/A'}</td><td class="num">${model.qosStats.avgLossPct != null ? `Loss ${model.qosStats.avgLossPct.toFixed(1)}%` : 'N/A'}</td><td class="num">${model.qosStats.probeCount} probes</td></tr>
  </table>` : ''}

  <h2>${model.qosStats ? '4' : '3'}. Route Trajectory Snapshot (Vector GPS Plot)</h2>
  ${buildRouteSvg(model.routePoints)}

  <div class="footer">
    <span>Sessions: ${escapeHtml(model.sessionNames.slice(0, 4).join(', '))}${model.sessionNames.length > 4 ? ` (+${model.sessionNames.length - 4} more)` : ''}</span>
    <span>Drive Test LTE/5G RF Field Suite · NOC v${escapeHtml(model.consoleVersion)}</span>
  </div>
</body>
</html>`;
  }

  function openPrintablePdfReport(collection, context = {}) {
    const model = computeReportModel(collection, context);
    const htmlDoc = buildPrintableReportHtml(model);
    if (typeof document === 'undefined') return { model, html: htmlDoc, printed: false };

    const iframe = document.createElement('iframe');
    iframe.style.position = 'fixed';
    iframe.style.right = '0';
    iframe.style.bottom = '0';
    iframe.style.width = '0';
    iframe.style.height = '0';
    iframe.style.border = '0';
    document.body.appendChild(iframe);

    const doc = iframe.contentWindow && iframe.contentWindow.document;
    if (doc) {
      doc.open();
      doc.write(htmlDoc);
      doc.close();
      const printBtn = doc.getElementById('noc-print-btn');
      if (printBtn) {
        printBtn.addEventListener('click', () => {
          try { iframe.contentWindow.focus(); iframe.contentWindow.print(); } catch { /* ignore */ }
        });
      }
      setTimeout(() => {
        try {
          iframe.contentWindow.focus();
          iframe.contentWindow.print();
        } finally {
          setTimeout(() => {
            try {
              document.body.removeChild(iframe);
            } catch {
              // ignore
            }
          }, 1500);
        }
      }, 200);
      return { model, html: htmlDoc, printed: true };
    }
    return { model, html: htmlDoc, printed: false };
  }

  const api = {
    computeReportModel,
    buildPrintableReportHtml,
    openPrintablePdfReport
  };

  global.NOCPdfReport = api;
  if (typeof module !== 'undefined' && module.exports) {
    module.exports = api;
  }
})(typeof window !== 'undefined' ? window : globalThis);
