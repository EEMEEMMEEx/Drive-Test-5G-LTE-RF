// Generates NOC Dashboard PWA 2.0 icons, shortcut icons, and Richer Install UI screenshots
// without external dependencies (pure Node + zlib PNG encoder).
import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';
import { fileURLToPath } from 'node:url';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const OUT_DIR = path.resolve(__dirname, '..', 'noc-dashboard', 'icons');

const PALETTE = {
  space: [7, 11, 20, 255],        // #070b14
  header: [11, 17, 32, 255],      // #0b1120
  card: [14, 22, 40, 255],        // #0e1628
  subcard: [20, 31, 54, 255],     // #141f36
  border: [36, 50, 79, 255],      // #24324f
  cyan: [56, 189, 248, 255],      // #38bdf8
  cyanBright: [125, 211, 252, 255],
  emerald: [16, 185, 129, 255],   // #10b981
  amber: [245, 158, 11, 255],     // #f59e0b
  orange: [249, 115, 22, 255],    // #f97316
  rose: [239, 68, 68, 255],       // #ef4444
  white: [248, 250, 252, 255],    // #f8fafc
  muted: [148, 163, 184, 255],    // #94a3b8
};

// ---------- Pure-Node PNG encoder ----------
const crcTable = (() => {
  const t = new Int32Array(256);
  for (let n = 0; n < 256; n++) {
    let c = n;
    for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    t[n] = c;
  }
  return t;
})();

function crc32(buf) {
  let c = 0xffffffff;
  for (let i = 0; i < buf.length; i++) c = crcTable[(c ^ buf[i]) & 0xff] ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
}

function pngChunk(type, data) {
  const len = Buffer.alloc(4);
  len.writeUInt32BE(data.length);
  const typeBuf = Buffer.from(type, 'ascii');
  const crc = Buffer.alloc(4);
  crc.writeUInt32BE(crc32(Buffer.concat([typeBuf, data])));
  return Buffer.concat([len, typeBuf, data, crc]);
}

function encodePng(width, height, rgba) {
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(width, 0);
  ihdr.writeUInt32BE(height, 4);
  ihdr[8] = 8; // bit depth
  ihdr[9] = 6; // RGBA
  const raw = Buffer.alloc((width * 4 + 1) * height);
  for (let y = 0; y < height; y++) {
    raw[y * (width * 4 + 1)] = 0;
    rgba.copy(raw, y * (width * 4 + 1) + 1, y * width * 4, (y + 1) * width * 4);
  }
  const idat = zlib.deflateSync(raw, { level: 9 });
  return Buffer.concat([
    Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]),
    pngChunk('IHDR', ihdr),
    pngChunk('IDAT', idat),
    pngChunk('IEND', Buffer.alloc(0)),
  ]);
}

// ---------- Canvas drawing primitives ----------
function blendPixel(rgba, W, H, x, y, color, alphaOverride) {
  if (x < 0 || y < 0 || x >= W || y >= H) return;
  const a = alphaOverride !== undefined ? alphaOverride : color[3] / 255;
  if (a <= 0) return;
  const idx = (y * W + x) * 4;
  const dstA = rgba[idx + 3] / 255;
  const outA = a + dstA * (1 - a);
  if (outA <= 0) return;
  rgba[idx] = Math.round((color[0] * a + rgba[idx] * dstA * (1 - a)) / outA);
  rgba[idx + 1] = Math.round((color[1] * a + rgba[idx + 1] * dstA * (1 - a)) / outA);
  rgba[idx + 2] = Math.round((color[2] * a + rgba[idx + 2] * dstA * (1 - a)) / outA);
  rgba[idx + 3] = Math.round(outA * 255);
}

function inRoundedRect(px, py, x0, y0, w, h, r) {
  if (px < x0 || py < y0 || px >= x0 + w || py >= y0 + h) return false;
  if (r <= 0) return true;
  const cx = x0 + w / 2;
  const cy = y0 + h / 2;
  const dx = Math.abs(px - cx);
  const dy = Math.abs(py - cy);
  if (dx <= w / 2 - r || dy <= h / 2 - r) return true;
  const ax = dx - (w / 2 - r);
  const ay = dy - (h / 2 - r);
  return ax * ax + ay * ay <= r * r;
}

function fillRoundedRect(rgba, W, H, x0, y0, w, h, r, color, alpha = 1) {
  const xMin = Math.max(0, Math.floor(x0));
  const yMin = Math.max(0, Math.floor(y0));
  const xMax = Math.min(W, Math.ceil(x0 + w));
  const yMax = Math.min(H, Math.ceil(y0 + h));
  for (let y = yMin; y < yMax; y++) {
    for (let x = xMin; x < xMax; x++) {
      if (inRoundedRect(x + 0.5, y + 0.5, x0, y0, w, h, r)) {
        blendPixel(rgba, W, H, x, y, color, alpha);
      }
    }
  }
}

function drawRing(rgba, W, H, cx, cy, radius, thickness, color, alpha = 1) {
  const outer = radius + thickness / 2;
  const inner = Math.max(0, radius - thickness / 2);
  const xMin = Math.max(0, Math.floor(cx - outer - 2));
  const xMax = Math.min(W - 1, Math.ceil(cx + outer + 2));
  const yMin = Math.max(0, Math.floor(cy - outer - 2));
  const yMax = Math.min(H - 1, Math.ceil(cy + outer + 2));
  for (let y = yMin; y <= yMax; y++) {
    for (let x = xMin; x <= xMax; x++) {
      const d = Math.hypot(x + 0.5 - cx, y + 0.5 - cy);
      if (d >= inner - 1 && d <= outer + 1) {
        const edgeIn = Math.min(1, Math.max(0, d - (inner - 1)));
        const edgeOut = Math.min(1, Math.max(0, outer + 1 - d));
        const cov = Math.min(edgeIn, edgeOut);
        if (cov > 0) blendPixel(rgba, W, H, x, y, color, alpha * cov);
      }
    }
  }
}

function drawDisc(rgba, W, H, cx, cy, radius, color, alpha = 1) {
  const xMin = Math.max(0, Math.floor(cx - radius - 2));
  const xMax = Math.min(W - 1, Math.ceil(cx + radius + 2));
  const yMin = Math.max(0, Math.floor(cy - radius - 2));
  const yMax = Math.min(H - 1, Math.ceil(cy + radius + 2));
  for (let y = yMin; y <= yMax; y++) {
    for (let x = xMin; x <= xMax; x++) {
      const d = Math.hypot(x + 0.5 - cx, y + 0.5 - cy);
      if (d <= radius + 1) {
        const cov = Math.min(1, Math.max(0, radius + 1 - d));
        blendPixel(rgba, W, H, x, y, color, alpha * cov);
      }
    }
  }
}

function drawLine(rgba, W, H, x0, y0, x1, y1, thickness, color, alpha = 1) {
  const dx = x1 - x0;
  const dy = y1 - y0;
  const lenSq = dx * dx + dy * dy || 1;
  const pad = thickness / 2 + 2;
  const xMin = Math.max(0, Math.floor(Math.min(x0, x1) - pad));
  const xMax = Math.min(W - 1, Math.ceil(Math.max(x0, x1) + pad));
  const yMin = Math.max(0, Math.floor(Math.min(y0, y1) - pad));
  const yMax = Math.min(H - 1, Math.ceil(Math.max(y0, y1) + pad));
  const half = thickness / 2;
  for (let y = yMin; y <= yMax; y++) {
    for (let x = xMin; x <= xMax; x++) {
      const t = Math.max(0, Math.min(1, ((x + 0.5 - x0) * dx + (y + 0.5 - y0) * dy) / lenSq));
      const px = x0 + t * dx;
      const py = y0 + t * dy;
      const d = Math.hypot(x + 0.5 - px, y + 0.5 - py);
      if (d <= half + 1) {
        const cov = Math.min(1, Math.max(0, half + 1 - d));
        blendPixel(rgba, W, H, x, y, color, alpha * cov);
      }
    }
  }
}

// ---------- Main NOC Radar + Signal Icon ----------
function makeNocIcon(size, { maskable = false, fullBleed = false, accent = PALETTE.cyan, badge = PALETTE.emerald } = {}) {
  const W = size;
  const H = size;
  const rgba = Buffer.alloc(W * H * 4);
  const radius = maskable || fullBleed ? 0 : Math.round(W * 0.22);

  // Dark NOC vertical gradient background
  for (let y = 0; y < H; y++) {
    for (let x = 0; x < W; x++) {
      if (maskable || fullBleed || inRoundedRect(x + 0.5, y + 0.5, 0, 0, W, H, radius)) {
        const t = y / Math.max(1, H - 1);
        const idx = (y * W + x) * 4;
        rgba[idx] = Math.round(11 - t * 4);
        rgba[idx + 1] = Math.round(17 - t * 6);
        rgba[idx + 2] = Math.round(32 - t * 10);
        rgba[idx + 3] = 255;
      }
    }
  }

  const cx = W / 2;
  const cy = H / 2;
  // Safe zone for maskable icons is inner 80% circle (radius 0.40 * W); scale artwork cleanly inside it
  const scale = maskable ? 0.72 : 0.86;

  // Subtle radar sweep glow
  for (let y = 0; y < H; y++) {
    for (let x = 0; x < W; x++) {
      const dx = x + 0.5 - cx;
      const dy = y + 0.5 - cy;
      const d = Math.hypot(dx, dy);
      const maxR = W * 0.38 * scale;
      if (d <= maxR) {
        const ang = Math.atan2(dy, dx); // -PI..PI
        if (ang > -Math.PI * 0.65 && ang < -Math.PI * 0.15) {
          const frac = (ang + Math.PI * 0.65) / (Math.PI * 0.5);
          const radialFade = 1 - d / maxR;
          blendPixel(rgba, W, H, x, y, accent, frac * radialFade * 0.26);
        }
      }
    }
  }

  // Concentric NOC radar rings
  drawRing(rgba, W, H, cx, cy, W * 0.38 * scale, Math.max(1.5, W * 0.028 * scale), accent, 0.34);
  drawRing(rgba, W, H, cx, cy, W * 0.25 * scale, Math.max(1.5, W * 0.026 * scale), accent, 0.58);
  drawRing(rgba, W, H, cx, cy, W * 0.12 * scale, Math.max(1.2, W * 0.022 * scale), accent, 0.85);

  // Subtle crosshairs
  const crossLen = W * 0.38 * scale;
  const crossThick = Math.max(1, W * 0.014 * scale);
  drawLine(rgba, W, H, cx - crossLen, cy, cx + crossLen, cy, crossThick, accent, 0.18);
  drawLine(rgba, W, H, cx, cy - crossLen, cx, cy + crossLen, crossThick, accent, 0.18);

  // Radar sweep arm
  const sweepAngle = -Math.PI * 0.18;
  drawLine(
    rgba, W, H,
    cx, cy,
    cx + Math.cos(sweepAngle) * crossLen,
    cy + Math.sin(sweepAngle) * crossLen,
    Math.max(1.5, W * 0.032 * scale),
    PALETTE.cyanBright,
    0.92
  );

  // Telemetry center pulse dot
  drawDisc(rgba, W, H, cx, cy, Math.max(2, W * 0.075 * scale), accent, 1);

  // Fleet vehicle blips on radar
  drawDisc(rgba, W, H, cx + W * 0.20 * scale, cy - W * 0.12 * scale, Math.max(1.5, W * 0.042 * scale), badge, 1);
  drawDisc(rgba, W, H, cx - W * 0.17 * scale, cy + W * 0.15 * scale, Math.max(1.4, W * 0.032 * scale), PALETTE.amber, 0.95);

  return encodePng(W, H, rgba);
}

// ---------- Richer Install UI Screenshots (Wide 1280x720 & Narrow 540x720) ----------
function makeScreenshot(W, H, isWide) {
  const rgba = Buffer.alloc(W * H * 4);
  // Base background (#070b14)
  for (let i = 0; i < W * H; i++) {
    rgba[i * 4] = PALETTE.space[0];
    rgba[i * 4 + 1] = PALETTE.space[1];
    rgba[i * 4 + 2] = PALETTE.space[2];
    rgba[i * 4 + 3] = 255;
  }

  // Top NOC header
  const headerH = isWide ? 64 : 58;
  fillRoundedRect(rgba, W, H, 0, 0, W, headerH, 0, PALETTE.header, 1);
  fillRoundedRect(rgba, W, H, 0, headerH - 2, W, 2, 0, PALETTE.emerald, 0.45);
  // Radar pulse dot in header
  drawDisc(rgba, W, H, 28, headerH / 2, 7, PALETTE.emerald, 1);
  // Title bars
  fillRoundedRect(rgba, W, H, 46, headerH / 2 - 11, isWide ? 160 : 120, 9, 4, PALETTE.white, 0.9);
  fillRoundedRect(rgba, W, H, 46, headerH / 2 + 4, isWide ? 220 : 140, 6, 3, PALETTE.cyan, 0.7);

  if (isWide) {
    // KPI cards in header
    const kpiColors = [PALETTE.cyan, PALETTE.emerald, PALETTE.rose, PALETTE.emerald];
    kpiColors.forEach((c, idx) => {
      const kx = 360 + idx * 124;
      fillRoundedRect(rgba, W, H, kx, 12, 112, 40, 8, PALETTE.card, 1);
      fillRoundedRect(rgba, W, H, kx, 12, 3, 40, 1, c, 1);
      fillRoundedRect(rgba, W, H, kx + 12, 20, 56, 6, 3, PALETTE.muted, 0.65);
      fillRoundedRect(rgba, W, H, kx + 12, 32, 44, 10, 3, c, 0.92);
    });
    // Mode switcher pill on right
    fillRoundedRect(rgba, W, H, W - 260, 14, 240, 36, 8, PALETTE.card, 1);
    fillRoundedRect(rgba, W, H, W - 255, 18, 112, 28, 6, PALETTE.emerald, 0.25);
  }

  // Workspace layout
  const leftW = isWide ? 270 : 0;
  const rightW = isWide ? 310 : 0;
  const mapX = leftW;
  const mapY = headerH;
  const mapW = W - leftW - rightW;
  const mapH = H - headerH - (isWide ? 0 : 120);

  // Dark map grid
  for (let x = mapX; x < mapX + mapW; x += 48) {
    fillRoundedRect(rgba, W, H, x, mapY, 1, mapH, 0, PALETTE.border, 0.35);
  }
  for (let y = mapY; y < mapY + mapH; y += 48) {
    fillRoundedRect(rgba, W, H, mapX, y, mapW, 1, 0, PALETTE.border, 0.35);
  }

  // Simulated IDW Heatmap blobs on map
  const blobs = [
    { x: mapX + mapW * 0.35, y: mapY + mapH * 0.42, r: Math.min(mapW, mapH) * 0.22, c: PALETTE.emerald },
    { x: mapX + mapW * 0.52, y: mapY + mapH * 0.48, r: Math.min(mapW, mapH) * 0.20, c: PALETTE.cyan },
    { x: mapX + mapW * 0.66, y: mapY + mapH * 0.56, r: Math.min(mapW, mapH) * 0.17, c: PALETTE.amber },
    { x: mapX + mapW * 0.74, y: mapY + mapH * 0.63, r: Math.min(mapW, mapH) * 0.12, c: PALETTE.rose },
  ];
  for (const b of blobs) {
    for (let ring = 4; ring >= 1; ring--) {
      drawDisc(rgba, W, H, b.x, b.y, (b.r * ring) / 4, b.c, 0.08 * (5 - ring));
    }
  }

  // Drive-test breadcrumb trail segments (RSRP tiers)
  const pts = [
    [mapX + mapW * 0.22, mapY + mapH * 0.35, PALETTE.emerald],
    [mapX + mapW * 0.36, mapY + mapH * 0.42, PALETTE.emerald],
    [mapX + mapW * 0.50, mapY + mapH * 0.48, PALETTE.cyan],
    [mapX + mapW * 0.64, mapY + mapH * 0.56, PALETTE.amber],
    [mapX + mapW * 0.75, mapY + mapH * 0.62, PALETTE.rose],
  ];
  for (let i = 0; i < pts.length - 1; i++) {
    drawLine(rgba, W, H, pts[i][0], pts[i][1], pts[i + 1][0], pts[i + 1][1], 6, pts[i][2], 0.95);
  }
  // Vehicle markers
  drawDisc(rgba, W, H, pts[1][0], pts[1][1], 11, PALETTE.cyan, 1);
  drawDisc(rgba, W, H, pts[1][0], pts[1][1], 5, PALETTE.space, 1);
  drawDisc(rgba, W, H, pts[3][0], pts[3][1], 11, PALETTE.emerald, 1);
  drawDisc(rgba, W, H, pts[3][0], pts[3][1], 5, PALETTE.space, 1);

  // Floating map toolbar pill
  fillRoundedRect(rgba, W, H, mapX + 16, mapY + 14, Math.min(340, mapW - 32), 34, 8, PALETTE.header, 0.92);
  fillRoundedRect(rgba, W, H, mapX + 26, mapY + 23, 70, 16, 4, PALETTE.cyan, 0.28);
  fillRoundedRect(rgba, W, H, mapX + 104, mapY + 23, 66, 16, 4, PALETTE.subcard, 1);

  if (isWide) {
    // Left Fleet Roster sidebar
    fillRoundedRect(rgba, W, H, 0, headerH, leftW, H - headerH, 0, PALETTE.card, 1);
    fillRoundedRect(rgba, W, H, leftW - 1, headerH, 1, H - headerH, 0, PALETTE.border, 1);
    for (let i = 0; i < 4; i++) {
      const cy = headerH + 54 + i * 94;
      fillRoundedRect(rgba, W, H, 14, cy, leftW - 28, 80, 10, PALETTE.subcard, 1);
      fillRoundedRect(rgba, W, H, 26, cy + 14, 96, 10, 4, PALETTE.white, 0.85);
      fillRoundedRect(rgba, W, H, 26, cy + 34, 140, 8, 4, i === 0 ? PALETTE.emerald : PALETTE.cyan, 0.8);
      fillRoundedRect(rgba, W, H, 26, cy + 54, leftW - 56, 8, 4, PALETTE.border, 0.9);
      fillRoundedRect(rgba, W, H, 26, cy + 54, (leftW - 56) * (0.85 - i * 0.14), 8, 4, i === 3 ? PALETTE.rose : PALETTE.emerald, 0.9);
    }

    // Right Dual-SIM RF Inspector sidebar
    const rx = W - rightW;
    fillRoundedRect(rgba, W, H, rx, headerH, rightW, H - headerH, 0, PALETTE.card, 1);
    fillRoundedRect(rgba, W, H, rx, headerH, 1, H - headerH, 0, PALETTE.border, 1);
    fillRoundedRect(rgba, W, H, rx + 14, headerH + 54, (rightW - 38) / 2, 210, 10, PALETTE.subcard, 1);
    fillRoundedRect(rgba, W, H, rx + 24 + (rightW - 38) / 2, headerH + 54, (rightW - 38) / 2, 210, 10, PALETTE.subcard, 1);
    fillRoundedRect(rgba, W, H, rx + 24, headerH + 70, 74, 14, 5, PALETTE.cyan, 0.35);
    fillRoundedRect(rgba, W, H, rx + 34 + (rightW - 38) / 2, headerH + 70, 74, 14, 5, PALETTE.amber, 0.35);
    fillRoundedRect(rgba, W, H, rx + 14, headerH + 280, rightW - 28, 44, 8, PALETTE.emerald, 0.16);
    // Anomalies feed
    for (let i = 0; i < 3; i++) {
      const ay = headerH + 370 + i * 74;
      fillRoundedRect(rgba, W, H, rx + 14, ay, rightW - 28, 62, 8, PALETTE.subcard, 1);
      fillRoundedRect(rgba, W, H, rx + 14, ay, 4, 62, 2, i === 0 ? PALETTE.rose : PALETTE.amber, 1);
      fillRoundedRect(rgba, W, H, rx + 28, ay + 14, 140, 9, 4, PALETTE.white, 0.82);
      fillRoundedRect(rgba, W, H, rx + 28, ay + 34, 210, 7, 3, PALETTE.muted, 0.65);
    }
  } else {
    // Narrow mobile floating bottom drawer + bottom tab bar
    fillRoundedRect(rgba, W, H, 14, H - 156, W - 28, 92, 12, PALETTE.header, 0.96);
    fillRoundedRect(rgba, W, H, 28, H - 140, 120, 11, 4, PALETTE.white, 0.9);
    fillRoundedRect(rgba, W, H, W - 102, H - 142, 74, 22, 5, PALETTE.cyan, 0.9);
    for (let i = 0; i < 4; i++) {
      const mx = 28 + i * ((W - 56) / 4);
      fillRoundedRect(rgba, W, H, mx, H - 102, 56, 7, 3, PALETTE.muted, 0.6);
      fillRoundedRect(rgba, W, H, mx, H - 86, 68, 10, 3, i === 1 ? PALETTE.emerald : PALETTE.cyan, 0.9);
    }
    // Bottom tab navigation bar
    fillRoundedRect(rgba, W, H, 0, H - 52, W, 52, 0, PALETTE.header, 1);
    fillRoundedRect(rgba, W, H, 0, H - 52, W, 1, 0, PALETTE.border, 1);
    fillRoundedRect(rgba, W, H, 18, H - 40, (W - 56) / 3, 28, 6, PALETTE.cyan, 0.25);
  }

  return encodePng(W, H, rgba);
}

// ---------- SVG Master Icon ----------
const MASTER_SVG = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 512 512">
  <defs>
    <linearGradient id="bg" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0%" stop-color="#0b1120"/>
      <stop offset="100%" stop-color="#070b14"/>
    </linearGradient>
    <linearGradient id="sweep" x1="0" y1="0" x2="1" y2="1">
      <stop offset="0%" stop-color="#38bdf8" stop-opacity="0.38"/>
      <stop offset="100%" stop-color="#38bdf8" stop-opacity="0"/>
    </linearGradient>
  </defs>
  <rect width="512" height="512" rx="112" fill="url(#bg)"/>
  <path d="M256 256 L256 88 A168 168 0 0 1 402 172 Z" fill="url(#sweep)"/>
  <circle cx="256" cy="256" r="168" fill="none" stroke="#38bdf8" stroke-width="12" opacity="0.35"/>
  <circle cx="256" cy="256" r="112" fill="none" stroke="#38bdf8" stroke-width="11" opacity="0.6"/>
  <circle cx="256" cy="256" r="56" fill="none" stroke="#38bdf8" stroke-width="10" opacity="0.88"/>
  <line x1="88" y1="256" x2="424" y2="256" stroke="#38bdf8" stroke-width="5" opacity="0.2"/>
  <line x1="256" y1="88" x2="256" y2="424" stroke="#38bdf8" stroke-width="5" opacity="0.2"/>
  <line x1="256" y1="256" x2="394" y2="162" stroke="#7dd3fc" stroke-width="14" stroke-linecap="round"/>
  <circle cx="256" cy="256" r="32" fill="#38bdf8"/>
  <circle cx="348" cy="204" r="18" fill="#10b981"/>
  <circle cx="178" cy="322" r="14" fill="#f59e0b"/>
</svg>
`;

fs.mkdirSync(OUT_DIR, { recursive: true });

function writeBuf(name, buf) {
  const dest = path.join(OUT_DIR, name);
  fs.writeFileSync(dest, buf);
  console.log(` - ${name} (${buf.length} bytes)`);
}

console.log(`Generating NOC PWA 2.0 assets into ${OUT_DIR}`);
writeBuf('icon.svg', Buffer.from(MASTER_SVG, 'utf8'));
writeBuf('icon-192.png', makeNocIcon(192));
writeBuf('icon-512.png', makeNocIcon(512));
writeBuf('maskable-192.png', makeNocIcon(192, { maskable: true }));
writeBuf('maskable-512.png', makeNocIcon(512, { maskable: true }));
writeBuf('apple-touch-icon.png', makeNocIcon(180, { fullBleed: true }));
writeBuf('favicon-32.png', makeNocIcon(32));
writeBuf('favicon-64.png', makeNocIcon(64));

// Shortcut icons (96x96)
writeBuf('shortcut-live.png', makeNocIcon(96, { accent: PALETTE.emerald, badge: PALETTE.cyan }));
writeBuf('shortcut-playback.png', makeNocIcon(96, { accent: PALETTE.amber, badge: PALETTE.cyan }));
writeBuf('shortcut-heatmap.png', makeNocIcon(96, { accent: PALETTE.cyan, badge: PALETTE.rose }));

// Richer Install UI screenshots
writeBuf('screenshot-wide.png', makeScreenshot(1280, 720, true));
writeBuf('screenshot-narrow.png', makeScreenshot(540, 720, false));
console.log('Done.');
