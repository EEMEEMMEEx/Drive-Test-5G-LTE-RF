/**
 * Browser-side Google Earth KMZ Archive Exporter for NOC Dashboard (v1.18.0)
 * Zero external dependencies — works 100% offline in PWA 2.0 and in Node.js tests.
 *
 * Output matches Android KmlExporter.kt & scripts/convert_backup.py:
 * - Ground-clamped LineStrings (<tessellate>1</tessellate><altitudeMode>clampToGround</altitudeMode>)
 * - Unified green -> red RSRP color scale for both SIM 1 & SIM 2
 * - 2x Canvas PNG Legend (<ScreenOverlay>) with per-SIM % distribution
 * - Weak-Signal Hotspots (< -105 dBm) & PCI Handover Events folders (hidden by default)
 * - Optional Cell Sites & Serving Cell Links folders when tower CSV is loaded
 */
(function initNocKmzExport(global) {
  'use strict';

  const LEGEND_ENTRY_PATH = 'files/rsrp_legend.png';
  const SIM1_LINE_WIDTH = 6;
  const SIM2_LINE_WIDTH = 14;

  const QUALITY_COLORS = {
    1: { hex: '#10b981', kml: 'ff81b910', rgba: [16, 185, 129, 255] },
    2: { hex: '#22c55e', kml: 'ff5ec522', rgba: [34, 197, 94, 255] },
    3: { hex: '#eab308', kml: 'ff08b3ea', rgba: [234, 179, 8, 255] },
    4: { hex: '#f97316', kml: 'ff1673f9', rgba: [249, 115, 22, 255] },
    5: { hex: '#ef4444', kml: 'ff4444ef', rgba: [239, 68, 68, 255] }
  };

  const KMZ_COLOR_MODES = {
    rsrp: {
      id: 'rsrp',
      label: 'RSRP',
      legendTitle: 'RSRP SIGNAL LEVEL (dBm)',
      tiers: [
        { key: 1, label: '≥ -85 dBm (Excellent)', ...QUALITY_COLORS[1] },
        { key: 2, label: '-85 to -95 dBm (Good)', ...QUALITY_COLORS[2] },
        { key: 3, label: '-95 to -105 dBm (Fair)', ...QUALITY_COLORS[3] },
        { key: 4, label: '-105 to -115 dBm (Poor)', ...QUALITY_COLORS[4] },
        { key: 5, label: '< -115 dBm (Bad)', ...QUALITY_COLORS[5] }
      ]
    },
    rsrq: {
      id: 'rsrq',
      label: 'RSRQ',
      legendTitle: 'RSRQ QUALITY (dB)',
      tiers: [
        { key: 1, label: '≥ -10 dB (Excellent)', ...QUALITY_COLORS[1] },
        { key: 2, label: '-10 to -15 dB (Good)', ...QUALITY_COLORS[2] },
        { key: 3, label: '-15 to -19 dB (Fair)', ...QUALITY_COLORS[3] },
        { key: 5, label: '< -19 dB (Poor)', ...QUALITY_COLORS[5] }
      ]
    },
    sinr: {
      id: 'sinr',
      label: 'SINR',
      legendTitle: 'SINR NOISE RATIO (dB)',
      tiers: [
        { key: 1, label: '≥ 20 dB (Excellent)', ...QUALITY_COLORS[1] },
        { key: 2, label: '13 to 20 dB (Good)', ...QUALITY_COLORS[2] },
        { key: 3, label: '5 to 13 dB (Fair)', ...QUALITY_COLORS[3] },
        { key: 4, label: '0 to 5 dB (Poor)', ...QUALITY_COLORS[4] },
        { key: 5, label: '< 0 dB (Bad)', ...QUALITY_COLORS[5] }
      ]
    },
    tech: {
      id: 'tech',
      label: 'TECH',
      legendTitle: 'RADIO ACCESS TECHNOLOGY',
      tiers: [
        { key: 1, label: '5G SA', hex: '#10b981', kml: 'ff81b910', rgba: [16, 185, 129, 255] },
        { key: 2, label: '5G NSA', hex: '#06b6d4', kml: 'ffd4b606', rgba: [6, 182, 212, 255] },
        { key: 3, label: 'LTE', hex: '#3b82f6', kml: 'fff6823b', rgba: [59, 130, 246, 255] },
        { key: 4, label: 'Unknown', hex: '#64748b', kml: 'ff8b7464', rgba: [100, 116, 139, 255] }
      ]
    },
    speed: {
      id: 'speed',
      label: 'SPEED',
      legendTitle: 'VEHICLE SPEED (km/h)',
      tiers: [
        { key: 1, label: '< 20 km/h (Idle)', hex: '#22d3ee', kml: 'ffeed322', rgba: [34, 211, 238, 255] },
        { key: 2, label: '20 to 40 km/h (Urban)', hex: '#34d399', kml: 'ff99d334', rgba: [52, 211, 153, 255] },
        { key: 3, label: '40 to 60 km/h (Suburban)', hex: '#facc15', kml: 'ff15ccfa', rgba: [250, 204, 21, 255] },
        { key: 4, label: '60 to 80 km/h (Arterial)', hex: '#fb923c', kml: 'ff3c92fb', rgba: [251, 146, 60, 255] },
        { key: 5, label: '≥ 80 km/h (Highway)', hex: '#ef4444', kml: 'ff4444ef', rgba: [239, 68, 68, 255] }
      ]
    },
    throughput: {
      id: 'throughput',
      label: 'DL MBPS',
      legendTitle: 'DL THROUGHPUT (Mbps)',
      tiers: [
        { key: 1, label: '≥ 100 Mbps (Excellent)', ...QUALITY_COLORS[1] },
        { key: 2, label: '50 to 100 Mbps (Good)', ...QUALITY_COLORS[2] },
        { key: 3, label: '20 to 50 Mbps (Fair)', ...QUALITY_COLORS[3] },
        { key: 4, label: '5 to 20 Mbps (Poor)', ...QUALITY_COLORS[4] },
        { key: 5, label: '< 5 Mbps (Bad)', ...QUALITY_COLORS[5] }
      ]
    },
    latency: {
      id: 'latency',
      label: 'PING',
      legendTitle: 'PING LATENCY (ms)',
      tiers: [
        { key: 1, label: '≤ 20 ms (Excellent)', ...QUALITY_COLORS[1] },
        { key: 2, label: '20 to 40 ms (Good)', ...QUALITY_COLORS[2] },
        { key: 3, label: '40 to 80 ms (Fair)', ...QUALITY_COLORS[3] },
        { key: 4, label: '80 to 150 ms (Poor)', ...QUALITY_COLORS[4] },
        { key: 5, label: '> 150 ms (Bad)', ...QUALITY_COLORS[5] }
      ]
    }
  };

  const RSRP_TIERS = KMZ_COLOR_MODES.rsrp.tiers;

  function resolveColorMode(modeId) {
    const key = String(modeId || 'rsrp').toLowerCase().trim();
    return KMZ_COLOR_MODES[key] || KMZ_COLOR_MODES.rsrp;
  }

  function sampleLegendKey(sample, modeId, simIndex) {
    const isS2 = simIndex === 2;
    const m = String(modeId || 'rsrp').toLowerCase();
    if (m === 'rsrq') {
      const v = sample[isS2 ? 'sim2Rsrq' : 'rsrq'];
      if (v == null || !Number.isFinite(Number(v))) return null;
      const n = Number(v);
      return n >= -10 ? 1 : n >= -15 ? 2 : n >= -19 ? 3 : 5;
    }
    if (m === 'sinr') {
      const v = sample[isS2 ? 'sim2Sinr' : 'sinr'];
      if (v == null || !Number.isFinite(Number(v))) return null;
      const n = Number(v);
      return n >= 20 ? 1 : n >= 13 ? 2 : n >= 5 ? 3 : n >= 0 ? 4 : 5;
    }
    if (m === 'tech') {
      const rat = String(sample[isS2 ? 'sim2Rat' : 'rat'] || '').toUpperCase();
      if (!rat) return null;
      if (rat.includes('SA') && !rat.includes('NSA')) return 1;
      if (rat.includes('NSA') || rat.includes('5G')) return 2;
      if (rat.includes('LTE') || rat.includes('4G')) return 3;
      return 4;
    }
    if (m === 'speed') {
      const v = Number(sample.speedKmh);
      if (!Number.isFinite(v)) return 1;
      return v < 20 ? 1 : v < 40 ? 2 : v < 60 ? 3 : v < 80 ? 4 : 5;
    }
    if (m === 'throughput') {
      const v = sample.dlMbps;
      if (v == null || !Number.isFinite(Number(v))) return null;
      const n = Number(v);
      return n >= 100 ? 1 : n >= 50 ? 2 : n >= 20 ? 3 : n >= 5 ? 4 : 5;
    }
    if (m === 'latency') {
      const v = sample.pingMs;
      if (v == null || !Number.isFinite(Number(v))) return null;
      const n = Number(v);
      return n <= 20 ? 1 : n <= 40 ? 2 : n <= 80 ? 3 : n <= 150 ? 4 : 5;
    }
    const v = sample[isS2 ? 'sim2Rsrp' : 'rsrp'];
    if (v == null || !Number.isFinite(Number(v))) return null;
    return rsrpTierIndex(v);
  }

  function computeModeTierStats(allSamples, modeId, hasSim2) {
    const modeSpec = resolveColorMode(modeId);
    const c1 = new Map();
    const c2 = new Map();
    let t1 = 0;
    let t2 = 0;
    for (const p of allSamples) {
      const k1 = sampleLegendKey(p, modeSpec.id, 1);
      if (k1 != null) {
        c1.set(k1, (c1.get(k1) || 0) + 1);
        t1++;
      }
      if (hasSim2) {
        const k2 = sampleLegendKey(p, modeSpec.id, 2);
        if (k2 != null) {
          c2.set(k2, (c2.get(k2) || 0) + 1);
          t2++;
        }
      }
    }
    return modeSpec.tiers.map((tier) => {
      const n1 = c1.get(tier.key) || 0;
      const n2 = c2.get(tier.key) || 0;
      return {
        ...tier,
        sim1Count: n1,
        sim1Pct: t1 > 0 ? (n1 * 100) / t1 : 0,
        sim2Count: n2,
        sim2Pct: t2 > 0 ? (n2 * 100) / t2 : 0
      };
    });
  }

  const CRC_TABLE = (() => {
    const t = new Uint32Array(256);
    for (let n = 0; n < 256; n++) {
      let c = n;
      for (let k = 0; k < 8; k++) {
        c = (c & 1) ? (0xedb88320 ^ (c >>> 1)) : (c >>> 1);
      }
      t[n] = c >>> 0;
    }
    return t;
  })();

  function crc32(bytes) {
    let c = 0xffffffff;
    for (let i = 0; i < bytes.length; i++) {
      c = CRC_TABLE[(c ^ bytes[i]) & 0xff] ^ (c >>> 8);
    }
    return (c ^ 0xffffffff) >>> 0;
  }

  function escapeXml(str) {
    return String(str ?? '')
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&apos;');
  }

  function rsrpTierIndex(rsrp) {
    const v = Number(rsrp);
    if (!Number.isFinite(v)) return 5;
    if (v >= -85) return 1;
    if (v >= -95) return 2;
    if (v >= -105) return 3;
    if (v >= -115) return 4;
    return 5;
  }

  function formatUtcIso(tsMs) {
    try {
      return new Date(Number(tsMs)).toISOString().replace(/\.\d{3}Z$/, 'Z');
    } catch {
      return '';
    }
  }

  function formatLocalBangkok(tsMs) {
    const d = new Date(Number(tsMs) + 7 * 3600 * 1000);
    if (Number.isNaN(d.getTime())) return '';
    const pad = (n) => String(n).padStart(2, '0');
    return `${d.getUTCFullYear()}-${pad(d.getUTCMonth() + 1)}-${pad(d.getUTCDate())} ${pad(d.getUTCHours())}:${pad(d.getUTCMinutes())}:${pad(d.getUTCSeconds())}`;
  }

  function computeTierStats(sim1Rsrps, sim2Rsrps) {
    const c1 = [0, 0, 0, 0, 0, 0];
    const c2 = [0, 0, 0, 0, 0, 0];
    for (const v of sim1Rsrps) c1[rsrpTierIndex(v)]++;
    for (const v of sim2Rsrps) c2[rsrpTierIndex(v)]++;
    const t1 = sim1Rsrps.length;
    const t2 = sim2Rsrps.length;

    return RSRP_TIERS.map((tier) => ({
      ...tier,
      sim1Count: c1[tier.key],
      sim1Pct: t1 > 0 ? (c1[tier.key] * 100) / t1 : 0,
      sim2Count: c2[tier.key],
      sim2Pct: t2 > 0 ? (c2[tier.key] * 100) / t2 : 0
    }));
  }

  async function compressStream(bytes, format) {
    if (typeof CompressionStream === 'undefined') return null;
    try {
      const cs = new CompressionStream(format);
      const writer = cs.writable.getWriter();
      const writePromise = writer.write(bytes).then(() => writer.close());
      const reader = cs.readable.getReader();
      const chunks = [];
      let total = 0;
      while (true) {
        const { done, value } = await reader.read();
        if (done) break;
        chunks.push(value);
        total += value.length;
      }
      await writePromise;
      const out = new Uint8Array(total);
      let off = 0;
      for (const ch of chunks) {
        out.set(ch, off);
        off += ch.length;
      }
      return out;
    } catch {
      return null;
    }
  }

  function writeUint16LE(view, off, val) {
    view.setUint16(off, val & 0xffff, true);
  }
  function writeUint32LE(view, off, val) {
    view.setUint32(off, val >>> 0, true);
  }

  /**
   * Build a valid PKZIP archive (DEFLATE via CompressionStream('deflate-raw'), STORE fallback).
   * entries: [{ name: string, data: Uint8Array }]
   */
  async function buildZipBytes(entries) {
    const encoder = new TextEncoder();
    const prepared = [];

    for (const entry of entries) {
      const nameBytes = encoder.encode(entry.name);
      const rawData = entry.data instanceof Uint8Array ? entry.data : encoder.encode(String(entry.data));
      const crc = crc32(rawData);
      const deflated = await compressStream(rawData, 'deflate-raw');
      const useDeflate = deflated !== null && deflated.length < rawData.length;
      const body = useDeflate ? deflated : rawData;
      prepared.push({
        nameBytes,
        rawSize: rawData.length,
        body,
        crc,
        method: useDeflate ? 8 : 0
      });
    }

    let localTotal = 0;
    let centralTotal = 0;
    for (const p of prepared) {
      p.offset = localTotal;
      localTotal += 30 + p.nameBytes.length + p.body.length;
      centralTotal += 46 + p.nameBytes.length;
    }

    const totalSize = localTotal + centralTotal + 22;
    const out = new Uint8Array(totalSize);
    const view = new DataView(out.buffer);
    let pos = 0;

    for (const p of prepared) {
      writeUint32LE(view, pos, 0x04034b50); // Local file header signature
      writeUint16LE(view, pos + 4, 20); // Version needed
      writeUint16LE(view, pos + 6, 0x0800); // UTF-8 filename flag
      writeUint16LE(view, pos + 8, p.method);
      writeUint16LE(view, pos + 10, 0);
      writeUint16LE(view, pos + 12, 0);
      writeUint32LE(view, pos + 14, p.crc);
      writeUint32LE(view, pos + 18, p.body.length);
      writeUint32LE(view, pos + 22, p.rawSize);
      writeUint16LE(view, pos + 26, p.nameBytes.length);
      writeUint16LE(view, pos + 28, 0);
      out.set(p.nameBytes, pos + 30);
      out.set(p.body, pos + 30 + p.nameBytes.length);
      pos += 30 + p.nameBytes.length + p.body.length;
    }

    const centralStart = pos;
    for (const p of prepared) {
      writeUint32LE(view, pos, 0x02014b50); // Central directory signature
      writeUint16LE(view, pos + 4, 20);
      writeUint16LE(view, pos + 6, 20);
      writeUint16LE(view, pos + 8, 0x0800);
      writeUint16LE(view, pos + 10, p.method);
      writeUint16LE(view, pos + 12, 0);
      writeUint16LE(view, pos + 14, 0);
      writeUint32LE(view, pos + 16, p.crc);
      writeUint32LE(view, pos + 20, p.body.length);
      writeUint32LE(view, pos + 24, p.rawSize);
      writeUint16LE(view, pos + 28, p.nameBytes.length);
      writeUint16LE(view, pos + 30, 0);
      writeUint16LE(view, pos + 32, 0);
      writeUint16LE(view, pos + 34, 0);
      writeUint16LE(view, pos + 36, 0);
      writeUint32LE(view, pos + 38, 0);
      writeUint32LE(view, pos + 42, p.offset);
      out.set(p.nameBytes, pos + 46);
      pos += 46 + p.nameBytes.length;
    }

    writeUint32LE(view, pos, 0x06054b50); // EOCD signature
    writeUint16LE(view, pos + 4, 0);
    writeUint16LE(view, pos + 6, 0);
    writeUint16LE(view, pos + 8, prepared.length);
    writeUint16LE(view, pos + 10, prepared.length);
    writeUint32LE(view, pos + 12, centralTotal);
    writeUint32LE(view, pos + 16, centralStart);
    writeUint16LE(view, pos + 20, 0);

    return out;
  }

  function truncateText(text, maxLen) {
    const s = String(text || '');
    return s.length <= maxLen ? s : `${s.slice(0, maxLen - 1)}…`;
  }

  function drawRoundedRect(ctx, x, y, w, h, r) {
    ctx.beginPath();
    ctx.moveTo(x + r, y);
    ctx.lineTo(x + w - r, y);
    ctx.quadraticCurveTo(x + w, y, x + w, y + r);
    ctx.lineTo(x + w, y + h - r);
    ctx.quadraticCurveTo(x + w, y + h, x + w - r, y + h);
    ctx.lineTo(x + r, y + h);
    ctx.quadraticCurveTo(x, y + h, x, y + h - r);
    ctx.lineTo(x, y + r);
    ctx.quadraticCurveTo(x, y, x + r, y);
    ctx.closePath();
  }

  function writePngChunk(chunks, type, payload) {
    const typeBytes = new TextEncoder().encode(type);
    const buf = new Uint8Array(12 + payload.length);
    const view = new DataView(buf.buffer);
    view.setUint32(0, payload.length, false);
    buf.set(typeBytes, 4);
    buf.set(payload, 8);
    const crcInput = new Uint8Array(4 + payload.length);
    crcInput.set(typeBytes, 0);
    crcInput.set(payload, 4);
    view.setUint32(8 + payload.length, crc32(crcInput), false);
    chunks.push(buf);
  }

  async function encodeFallbackPng(width, height, hasSim2, tierStats) {
    const raw = new Uint8Array((1 + width * 4) * height);
    const startTop = hasSim2 ? 91 : 71;
    for (let y = 0; y < height; y++) {
      const rowStart = y * (1 + width * 4);
      raw[rowStart] = 0;
      for (let x = 0; x < width; x++) {
        let rgba = x === 0 || y === 0 || x === width - 1 || y === height - 1 ? [51, 65, 85, 255] : [15, 23, 42, 235];
        for (let idx = 0; idx < tierStats.length; idx++) {
          const top = startTop + idx * 28;
          if (y >= top && y < top + 14 && x >= 18 && x < 32) {
            rgba = tierStats[idx].rgba;
          }
        }
        const off = rowStart + 1 + x * 4;
        raw[off] = rgba[0];
        raw[off + 1] = rgba[1];
        raw[off + 2] = rgba[2];
        raw[off + 3] = rgba[3];
      }
    }

    let idat = await compressStream(raw, 'deflate');
    if (!idat) {
      // Uncompressed zlib stored blocks fallback
      const blocks = [new Uint8Array([0x78, 0x01])];
      let offset = 0;
      let a = 1;
      let b = 0;
      for (let i = 0; i < raw.length; i++) {
        a = (a + raw[i]) % 65521;
        b = (b + a) % 65521;
      }
      while (offset < raw.length) {
        const len = Math.min(65535, raw.length - offset);
        const isLast = offset + len >= raw.length ? 1 : 0;
        const hdr = new Uint8Array(5);
        hdr[0] = isLast;
        hdr[1] = len & 0xff;
        hdr[2] = (len >>> 8) & 0xff;
        hdr[3] = ~len & 0xff;
        hdr[4] = (~len >>> 8) & 0xff;
        blocks.push(hdr, raw.subarray(offset, offset + len));
        offset += len;
      }
      const adler = new Uint8Array(4);
      new DataView(adler.buffer).setUint32(0, ((b << 16) | a) >>> 0, false);
      blocks.push(adler);
      const total = blocks.reduce((s, x) => s + x.length, 0);
      idat = new Uint8Array(total);
      let p = 0;
      for (const blk of blocks) {
        idat.set(blk, p);
        p += blk.length;
      }
    }

    const chunks = [new Uint8Array([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a])];
    const ihdr = new Uint8Array(13);
    const ihdrView = new DataView(ihdr.buffer);
    ihdrView.setUint32(0, width, false);
    ihdrView.setUint32(4, height, false);
    ihdr[8] = 8;
    ihdr[9] = 6;
    writePngChunk(chunks, 'IHDR', ihdr);
    writePngChunk(chunks, 'IDAT', idat);
    writePngChunk(chunks, 'IEND', new Uint8Array(0));

    const totalLen = chunks.reduce((s, c) => s + c.length, 0);
    const png = new Uint8Array(totalLen);
    let p = 0;
    for (const c of chunks) {
      png.set(c, p);
      p += c.length;
    }
    return png;
  }

  async function renderLegendPng(sim1Label, sim2Label, hasSim2, tierStats, title = 'RSRP SIGNAL LEVEL (dBm)') {
    const logicalW = hasSim2 ? 432 : 352;
    const logicalH = (hasSim2 ? 96 : 76) + tierStats.length * 28 + 16;

    if (typeof document !== 'undefined' && typeof document.createElement === 'function') {
      try {
        const scale = 2;
        const canvas = document.createElement('canvas');
        canvas.width = logicalW * scale;
        canvas.height = logicalH * scale;
        const ctx = canvas.getContext('2d');
        if (ctx) {
          ctx.scale(scale, scale);

          drawRoundedRect(ctx, 1, 1, logicalW - 2, logicalH - 2, 14);
          ctx.fillStyle = 'rgba(15, 23, 42, 0.92)';
          ctx.fill();
          ctx.strokeStyle = '#334155';
          ctx.lineWidth = 1.5;
          ctx.stroke();

          ctx.fillStyle = '#94a3b8';
          ctx.font = '700 12.5px Inter, "Segoe UI", Arial, sans-serif';
          ctx.textAlign = 'left';
          ctx.fillText(title, 18, 30);

          const subtitle = hasSim2
            ? `${truncateText(sim1Label, 22)}  |  ${truncateText(sim2Label || 'SIM 2', 22)}`
            : truncateText(sim1Label, 36);
          ctx.fillStyle = '#cbd5e1';
          ctx.font = '700 11px Inter, "Segoe UI", Arial, sans-serif';
          ctx.fillText(subtitle, 18, 48);

          let firstRowTop = 68;
          if (hasSim2) {
            ctx.fillStyle = '#94a3b8';
            ctx.font = '700 10px Inter, "Segoe UI", Arial, sans-serif';
            ctx.textAlign = 'left';
            ctx.fillText('RANGE', 44, 68);
            ctx.textAlign = 'right';
            ctx.fillText('SIM 1', logicalW - 86, 68);
            ctx.fillText('SIM 2', logicalW - 18, 68);
            ctx.strokeStyle = '#1e293b';
            ctx.lineWidth = 1;
            ctx.beginPath();
            ctx.moveTo(18, 76);
            ctx.lineTo(logicalW - 18, 76);
            ctx.stroke();
            firstRowTop = 88;
          } else {
            ctx.strokeStyle = '#1e293b';
            ctx.lineWidth = 1;
            ctx.beginPath();
            ctx.moveTo(18, 58);
            ctx.lineTo(logicalW - 18, 58);
            ctx.stroke();
          }

          tierStats.forEach((stat, idx) => {
            const rowTop = firstRowTop + idx * 28;
            drawRoundedRect(ctx, 18, rowTop + 3, 14, 14, 3.5);
            ctx.fillStyle = stat.hex;
            ctx.fill();

            ctx.fillStyle = '#f8fafc';
            ctx.font = '400 13px Inter, "Segoe UI", Arial, sans-serif';
            ctx.textAlign = 'left';
            ctx.fillText(stat.label, 44, rowTop + 15);

            ctx.fillStyle = '#e2e8f0';
            ctx.font = '700 12px Inter, "Segoe UI", Arial, sans-serif';
            ctx.textAlign = 'right';
            if (hasSim2) {
              ctx.fillText(`${stat.sim1Pct.toFixed(1)}%`, logicalW - 86, rowTop + 15);
              ctx.fillText(`${stat.sim2Pct.toFixed(1)}%`, logicalW - 18, rowTop + 15);
            } else {
              ctx.fillText(`${stat.sim1Pct.toFixed(1)}%`, logicalW - 18, rowTop + 15);
            }
          });

          const blob = await new Promise((resolve) => canvas.toBlob(resolve, 'image/png'));
          if (blob) {
            const bytes = new Uint8Array(await blob.arrayBuffer());
            return { width: logicalW, height: logicalH, pngBytes: bytes };
          }
        }
      } catch {
        // Fall through to pure JS PNG fallback
      }
    }

    const fallback = await encodeFallbackPng(logicalW, logicalH, hasSim2, tierStats);
    return { width: logicalW, height: logicalH, pngBytes: fallback };
  }

  function buildLegendOverlayXml(sim1Label, sim2Label, hasSim2, tierStats, width, height, modeSpec = KMZ_COLOR_MODES.rsrp) {
    const rows = tierStats
      .map((s) => {
        const sim2Col = hasSim2
          ? `<td style="text-align:right;">${s.sim2Pct.toFixed(1)}% (${s.sim2Count})</td>`
          : '';
        return (
          `<tr><td style="text-align:center;"><span style="display:inline-block;width:12px;height:12px;background:${s.hex};border-radius:2px;"></span></td>` +
          `<td>${escapeXml(s.label)}</td><td style="text-align:right;">${s.sim1Pct.toFixed(1)}% (${s.sim1Count})</td>${sim2Col}</tr>`
        );
      })
      .join('');
    const pctHdr = hasSim2 ? '<th>SIM 1</th><th>SIM 2</th>' : '<th>Share</th>';
    const sub = escapeXml(hasSim2 ? `${sim1Label} | ${sim2Label || 'SIM 2'}` : sim1Label);
    const legendName = modeSpec.id === 'rsrp' ? 'RSRP Signal Legend' : `${modeSpec.label} Signal Legend`;
    return (
      '  <ScreenOverlay>\n' +
      `    <name>${escapeXml(legendName)}</name>\n` +
      '    <description><![CDATA[\n' +
      '      <div style="font-family:Arial,sans-serif; color:#0f172a;">\n' +
      `        <b>${escapeXml(modeSpec.legendTitle)}</b><br/>\n` +
      `        <span style="font-size:11px; color:#475569;">${sub}</span>\n` +
      '        <table border="1" cellpadding="4" cellspacing="0" style="border-collapse:collapse; margin-top:6px; font-size:12px;">\n' +
      `          <tr><th>Color</th><th>Range</th>${pctHdr}</tr>\n` +
      `          ${rows}\n` +
      '        </table>\n' +
      '      </div>\n' +
      '    ]]></description>\n' +
      `    <Icon><href>${LEGEND_ENTRY_PATH}</href></Icon>\n` +
      '    <overlayXY x="0" y="0" xunits="fraction" yunits="fraction"/>\n' +
      '    <screenXY x="16" y="44" xunits="pixels" yunits="pixels"/>\n' +
      '    <rotationXY x="0" y="0" xunits="fraction" yunits="fraction"/>\n' +
      `    <size x="${width}" y="${height}" xunits="pixels" yunits="pixels"/>\n` +
      '  </ScreenOverlay>\n'
    );
  }

  function buildSimLayerXml(samples, simIndex, sessionLabel, modeSpec = KMZ_COLOR_MODES.rsrp) {
    const isS2 = simIndex === 2;
    const rsrpKey = isS2 ? 'sim2Rsrp' : 'rsrp';
    const ratKey = isS2 ? 'sim2Rat' : 'rat';
    const pciKey = isS2 ? 'sim2Pci' : 'pci';
    const bandKey = isS2 ? 'sim2Band' : 'band';
    const arfcnKey = isS2 ? 'sim2Arfcn' : 'arfcn';
    const rsrqKey = isS2 ? 'sim2Rsrq' : 'rsrq';
    const sinrKey = isS2 ? 'sim2Sinr' : 'sinr';
    const opKey = isS2 ? 'sim2Operator' : 'operator';
    const nameKey = isS2 ? 'sim2Name' : 'simName';
    const linePrefix = isS2 ? 'line_s2_tier' : 'line_tier';
    const pointPrefix = isS2 ? 'point_s2_tier' : 'point_tier';
    const hdrBg = isS2 ? '#312e81' : '#1e293b';
    const defaultKey = modeSpec.tiers[modeSpec.tiers.length - 1].key;

    const simSamples = samples.filter((p) => p[rsrpKey] != null || p[ratKey] != null);
    if (simSamples.length === 0) return '';

    const parts = [];
    parts.push(`      <Folder><name>SIM ${simIndex}</name>\n`);

    // Route Track (ground-clamped)
    parts.push(`        <Folder><name>SIM ${simIndex} · Route Track</name>\n`);
    for (let i = 0; i < simSamples.length - 1; i++) {
      const p1 = simSamples[i];
      const p2 = simSamples[i + 1];
      if (p2.ts - p1.ts > 300000) continue;
      const rsrp = p1[rsrpKey] ?? p2[rsrpKey] ?? -120;
      const styleKey =
        sampleLegendKey(p1, modeSpec.id, simIndex) ??
        sampleLegendKey(p2, modeSpec.id, simIndex) ??
        defaultKey;
      const alt1 = Number(p1.alt || 0).toFixed(1);
      const alt2 = Number(p2.alt || 0).toFixed(1);
      parts.push(
        `<Placemark><name>S${simIndex} #${i} (${rsrp} dBm)</name>` +
        `<styleUrl>#${linePrefix}${styleKey}</styleUrl>` +
        `<LineString><tessellate>1</tessellate><altitudeMode>clampToGround</altitudeMode><coordinates>` +
        `${p1.lon},${p1.lat},${alt1} ${p2.lon},${p2.lat},${alt2}` +
        `</coordinates></LineString></Placemark>\n`
      );
    }
    parts.push('        </Folder>\n');

    // Survey Points
    parts.push(`        <Folder><name>SIM ${simIndex} · Survey Points</name>\n`);
    for (const p of simSamples) {
      const rsrp = p[rsrpKey] != null ? Math.round(Number(p[rsrpKey])) : -140;
      const styleKey = sampleLegendKey(p, modeSpec.id, simIndex) ?? defaultKey;
      const hex = RSRP_TIERS[rsrpTierIndex(rsrp) - 1].hex;
      const rat = escapeXml(p[ratKey] || 'Unknown');
      const pci = p[pciKey] ?? 0;
      const band = escapeXml(p[bandKey] || 'N/A');
      const arfcn = p[arfcnKey] ?? '';
      const rsrq = p[rsrqKey] ?? '';
      const sinr = p[sinrKey] ?? '';
      const op = escapeXml(p[opKey] || '');
      const simName = escapeXml(p[nameKey] || `SIM ${simIndex}`);
      const spd = Number(p.speedKmh || 0).toFixed(1);
      const alt = Number(p.alt || 0).toFixed(1);
      const utc = formatUtcIso(p.ts);
      const local = formatLocalBangkok(p.ts);

      const qosParts = [];
      if (p.dlMbps != null && Number.isFinite(Number(p.dlMbps))) qosParts.push(`DL ${Number(p.dlMbps).toFixed(1)} Mbps`);
      if (p.ulMbps != null && Number.isFinite(Number(p.ulMbps))) qosParts.push(`UL ${Number(p.ulMbps).toFixed(1)} Mbps`);
      if (p.pingMs != null && Number.isFinite(Number(p.pingMs))) qosParts.push(`Ping ${Number(p.pingMs).toFixed(1)} ms`);
      if (p.jitterMs != null && Number.isFinite(Number(p.jitterMs))) qosParts.push(`Jitter ${Number(p.jitterMs).toFixed(1)} ms`);
      if (p.lossPct != null && Number.isFinite(Number(p.lossPct))) qosParts.push(`Loss ${Number(p.lossPct).toFixed(1)}%`);
      const qosRowHtml = qosParts.length > 0
        ? `<tr bgcolor="#ecfeff"><td><b>Active QoS</b></td><td>${escapeXml(qosParts.join(' · '))}</td></tr>`
        : '';
      const qosDataXml =
        (p.dlMbps != null ? `<Data name="QoS_DL_Mbps"><value>${Number(p.dlMbps)}</value></Data>` : '') +
        (p.ulMbps != null ? `<Data name="QoS_UL_Mbps"><value>${Number(p.ulMbps)}</value></Data>` : '') +
        (p.pingMs != null ? `<Data name="QoS_Ping_ms"><value>${Number(p.pingMs)}</value></Data>` : '') +
        (p.jitterMs != null ? `<Data name="QoS_Jitter_ms"><value>${Number(p.jitterMs)}</value></Data>` : '') +
        (p.lossPct != null ? `<Data name="QoS_Loss_pct"><value>${Number(p.lossPct)}</value></Data>` : '');

      parts.push(
        `<Placemark><name>SIM ${simIndex} · ${rat} PCI:${pci} (${rsrp}dBm)</name>` +
        `<styleUrl>#${pointPrefix}${styleKey}</styleUrl>` +
        `<description><![CDATA[<div style="font-family:Arial,sans-serif;min-width:230px;color:#0f172a;">` +
        `<div style="background:${hdrBg};color:#fff;padding:6px 10px;"><b>${simName} — ${rat}</b><br/>` +
        `<span style="font-size:11px;color:#94a3b8;">${local} · ${op} · ${escapeXml(sessionLabel)}</span></div>` +
        `<table border="1" cellpadding="4" cellspacing="0" style="border-collapse:collapse;width:100%;font-size:12px;">` +
        `<tr><td><b>RSRP</b></td><td><b style="color:${hex};">${rsrp} dBm</b></td></tr>` +
        `<tr><td><b>RSRQ / SINR</b></td><td>${rsrq} dB / ${sinr} dB</td></tr>` +
        `<tr><td><b>Band / ARFCN</b></td><td>${band} / ${arfcn}</td></tr>` +
        `<tr><td><b>PCI / Speed</b></td><td>${pci} / ${spd} km/h</td></tr>` +
        qosRowHtml +
        `</table></div>]]></description>` +
        `<TimeStamp><when>${utc}</when></TimeStamp>` +
        `<Point><coordinates>${p.lon},${p.lat},${alt}</coordinates></Point>` +
        `<ExtendedData><Data name="SIM_Slot"><value>SIM ${simIndex}</value></Data>` +
        `<Data name="RSRP_dBm"><value>${rsrp}</value></Data><Data name="PCI"><value>${pci}</value></Data>${qosDataXml}</ExtendedData></Placemark>\n`
      );
    }
    parts.push('        </Folder>\n');

    // Weak-Signal Hotspots (< -105 dBm, clustered, hidden by default)
    const hotspots = [];
    let worst = null;
    let worstRsrp = Infinity;
    let runCount = 0;
    for (const p of simSamples) {
      const rv = p[rsrpKey];
      if (rv != null && Number(rv) < -105) {
        runCount++;
        if (Number(rv) < worstRsrp) {
          worstRsrp = Math.round(Number(rv));
          worst = p;
        }
      } else if (runCount > 0 && worst) {
        hotspots.push({ p: worst, rsrp: worstRsrp, count: runCount });
        worst = null;
        worstRsrp = Infinity;
        runCount = 0;
      }
    }
    if (runCount > 0 && worst) hotspots.push({ p: worst, rsrp: worstRsrp, count: runCount });

    if (hotspots.length > 0) {
      parts.push(`        <Folder><name>SIM ${simIndex} · Weak-Signal Hotspots (&lt; -105 dBm)</name><visibility>0</visibility>\n`);
      hotspots.forEach((h, idx) => {
        parts.push(
          `<Placemark><name>Weak #${idx + 1}: ${h.rsrp} dBm (${h.count} pts)</name><visibility>0</visibility>` +
          `<styleUrl>#marker_weak_signal</styleUrl><TimeStamp><when>${formatUtcIso(h.p.ts)}</when></TimeStamp>` +
          `<Point><coordinates>${h.p.lon},${h.p.lat},${Number(h.p.alt || 0).toFixed(1)}</coordinates></Point></Placemark>\n`
        );
      });
      parts.push('        </Folder>\n');
    }

    // PCI Handover Events (hidden by default)
    const handovers = [];
    let prevPci = null;
    for (const p of simSamples) {
      const pci = p[pciKey] != null ? Math.round(Number(p[pciKey])) : 0;
      if (pci <= 0) continue;
      if (prevPci !== null && prevPci !== pci) {
        handovers.push({ p, fromPci: prevPci, toPci: pci });
      }
      prevPci = pci;
    }

    if (handovers.length > 0) {
      parts.push(`        <Folder><name>SIM ${simIndex} · PCI Handover Events (${handovers.length})</name><visibility>0</visibility>\n`);
      handovers.forEach((ho, idx) => {
        parts.push(
          `<Placemark><name>HO #${idx + 1}: PCI ${ho.fromPci} → ${ho.toPci}</name><visibility>0</visibility>` +
          `<styleUrl>#marker_handover</styleUrl><TimeStamp><when>${formatUtcIso(ho.p.ts)}</when></TimeStamp>` +
          `<Point><coordinates>${ho.p.lon},${ho.p.lat},${Number(ho.p.alt || 0).toFixed(1)}</coordinates></Point></Placemark>\n`
        );
      });
      parts.push('        </Folder>\n');
    }

    parts.push('      </Folder>\n');
    return parts.join('');
  }

  /**
   * Build a complete KMZ archive (Uint8Array) from a NOCBackup collection.
   */
  async function buildKmzArchive(collection, context = {}) {
    const sessions = Array.isArray(collection?.sessions) ? collection.sessions : [];
    const cellSites = Array.isArray(context.cellSites) ? context.cellSites : [];
    const cellSiteApi = context.cellSitesApi || global.NOCCellSites || null;
    const modeSpec = resolveColorMode(context.colorMode || 'rsrp');

    const allSamples = [];
    let hasSim2 = false;
    let sim1Op = '';
    let sim2Op = '';
    const linkCandidates = [];

    for (const sess of sessions) {
      for (const p of sess.samples || []) {
        if (p.lat == null || p.lon == null) continue;
        allSamples.push(p);
        if (!sim1Op && p.operator) sim1Op = String(p.operator);
        if (p.sim2Rsrp != null || p.sim2Rat != null) hasSim2 = true;
        if (!sim2Op && p.sim2Operator) sim2Op = String(p.sim2Operator);
        if (cellSites.length > 0) {
          if (p.pci != null) linkCandidates.push({ lat: p.lat, lon: p.lon, pci: p.pci, rsrp: p.rsrp, simIndex: 1 });
          if (p.sim2Pci != null) linkCandidates.push({ lat: p.lat, lon: p.lon, pci: p.sim2Pci, rsrp: p.sim2Rsrp, simIndex: 2 });
        }
      }
    }

    const sim1Label = sim1Op ? `SIM 1 — ${sim1Op}` : 'SIM 1';
    const sim2Label = hasSim2 ? (sim2Op ? `SIM 2 — ${sim2Op}` : 'SIM 2') : null;
    const tierStats = computeModeTierStats(allSamples, modeSpec.id, hasSim2);
    const legend = await renderLegendPng(sim1Label, sim2Label, hasSim2, tierStats, modeSpec.legendTitle);

    const kmlParts = [];
    kmlParts.push(
      '<?xml version="1.0" encoding="UTF-8"?>\n' +
      '<kml xmlns="http://www.opengis.net/kml/2.2">\n' +
      '<Document>\n' +
      `  <name>${escapeXml(context.docName || `Drive Test NOC Export (${modeSpec.label})`)}</name>\n` +
      `  <description>${escapeXml(`${collection.totalSamples || 0} samples across ${sessions.length} session(s) · Mode: ${modeSpec.legendTitle} · NOC v${context.consoleVersion || '1.20.0'}`)}</description>\n`
    );

    for (const tier of modeSpec.tiers) {
      kmlParts.push(
        `  <Style id="line_tier${tier.key}"><LineStyle><color>${tier.kml}</color><width>${SIM1_LINE_WIDTH}</width></LineStyle></Style>\n` +
        `  <Style id="point_tier${tier.key}"><IconStyle><color>${tier.kml}</color><scale>0.6</scale>` +
        '<Icon><href>http://maps.google.com/mapfiles/kml/shapes/placemark_circle.png</href></Icon></IconStyle>' +
        '<LabelStyle><scale>0</scale></LabelStyle></Style>\n'
      );
    }
    if (hasSim2) {
      for (const tier of modeSpec.tiers) {
        kmlParts.push(
          `  <Style id="line_s2_tier${tier.key}"><LineStyle><color>${tier.kml}</color><width>${SIM2_LINE_WIDTH}</width></LineStyle></Style>\n` +
          `  <Style id="point_s2_tier${tier.key}"><IconStyle><color>${tier.kml}</color><scale>0.6</scale>` +
          '<Icon><href>http://maps.google.com/mapfiles/kml/shapes/placemark_circle.png</href></Icon></IconStyle>' +
          '<LabelStyle><scale>0</scale></LabelStyle></Style>\n'
        );
      }
    }

    kmlParts.push(
      '  <Style id="marker_start"><IconStyle><scale>1.1</scale><Icon><href>http://maps.google.com/mapfiles/kml/paddle/grn-circle.png</href></Icon></IconStyle></Style>\n' +
      '  <Style id="marker_end"><IconStyle><scale>1.1</scale><Icon><href>http://maps.google.com/mapfiles/kml/paddle/red-circle.png</href></Icon></IconStyle></Style>\n' +
      '  <Style id="marker_weak_signal"><IconStyle><color>ff4444ef</color><scale>0.95</scale><Icon><href>http://maps.google.com/mapfiles/kml/shapes/caution.png</href></Icon></IconStyle><LabelStyle><scale>0.75</scale></LabelStyle></Style>\n' +
      '  <Style id="marker_handover"><IconStyle><color>fff8bd38</color><scale>0.85</scale><Icon><href>http://maps.google.com/mapfiles/kml/shapes/placemark_square.png</href></Icon></IconStyle><LabelStyle><scale>0.75</scale></LabelStyle></Style>\n'
    );

    if (cellSites.length > 0 && cellSiteApi) {
      kmlParts.push(cellSiteApi.buildCellSitesKmlStylesXml());
    }

    kmlParts.push(buildLegendOverlayXml(sim1Label, sim2Label, hasSim2, tierStats, legend.width, legend.height, modeSpec));

    if (cellSites.length > 0 && cellSiteApi) {
      const linkResult = cellSiteApi.analyzeServingLinks(linkCandidates, cellSites);
      kmlParts.push(cellSiteApi.buildCellSitesKmlXml(cellSites, linkResult.links, linkResult.summary));
    }

    for (const sess of sessions) {
      const valid = (sess.samples || []).filter((p) => p.lat != null && p.lon != null && p.ts != null);
      if (valid.length === 0) continue;
      valid.sort((a, b) => a.ts - b.ts);
      const meta = sess.metadata || {};
      const sname = meta.sessionName || meta.sessionId || 'Session';
      const label = meta.vehicleId ? `${sname} [${meta.vehicleId}]` : sname;

      kmlParts.push(`  <Folder><name>${escapeXml(label)} (${valid.length} pts)</name>\n`);
      const first = valid[0];
      const last = valid[valid.length - 1];
      kmlParts.push(
        `    <Placemark><name>START (${formatLocalBangkok(first.ts)})</name><styleUrl>#marker_start</styleUrl>` +
        `<Point><coordinates>${first.lon},${first.lat},${Number(first.alt || 0).toFixed(1)}</coordinates></Point></Placemark>\n` +
        `    <Placemark><name>END (${formatLocalBangkok(last.ts)})</name><styleUrl>#marker_end</styleUrl>` +
        `<Point><coordinates>${last.lon},${last.lat},${Number(last.alt || 0).toFixed(1)}</coordinates></Point></Placemark>\n`
      );
      if (hasSim2) kmlParts.push(buildSimLayerXml(valid, 2, label, modeSpec));
      kmlParts.push(buildSimLayerXml(valid, 1, label, modeSpec));
      kmlParts.push('  </Folder>\n');
    }

    kmlParts.push('</Document>\n</kml>\n');

    const kmlText = kmlParts.join('');
    const zipBytes = await buildZipBytes([
      { name: 'doc.kml', data: new TextEncoder().encode(kmlText) },
      { name: LEGEND_ENTRY_PATH, data: legend.pngBytes }
    ]);

    return { zipBytes, kmlText, legendWidth: legend.width, legendHeight: legend.height, tierStats, colorMode: modeSpec.id };
  }

  const api = {
    LEGEND_ENTRY_PATH,
    KMZ_COLOR_MODES,
    RSRP_TIERS,
    resolveColorMode,
    sampleLegendKey,
    rsrpTierIndex,
    computeTierStats,
    computeModeTierStats,
    buildZipBytes,
    renderLegendPng,
    buildKmzArchive
  };

  global.NOCKmzExport = api;
  if (typeof module !== 'undefined' && module.exports) {
    module.exports = api;
  }
})(typeof window !== 'undefined' ? window : globalThis);
