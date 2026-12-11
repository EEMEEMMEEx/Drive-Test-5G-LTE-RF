/**
 * Node.js verification test for NOC Dashboard v1.18.0:
 * - cell-sites.js (CSV parsing, sector geometry, Overshooting & Swap-Sector detection)
 * - kmz-export.js + backup-export.js (end-to-end KMZ ZIP generation, KML & PNG validation)
 */
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { inflateRawSync } from 'node:zlib';

const require = createRequire(import.meta.url);
const cellSitesApi = require('../noc-dashboard/cell-sites.js');
const kmzApi = require('../noc-dashboard/kmz-export.js');
const pdfApi = require('../noc-dashboard/pdf-report.js');
const backupApi = require('../noc-dashboard/backup-export.js');

// Helper: parse a PKZIP Uint8Array and return Map<filename, Uint8Array>
function unzipBytes(buf) {
  const view = new DataView(buf.buffer, buf.byteOffset, buf.byteLength);
  const files = new Map();
  let off = 0;
  while (off + 30 <= buf.length && view.getUint32(off, true) === 0x04034b50) {
    const method = view.getUint16(off + 8, true);
    const compSize = view.getUint32(off + 18, true);
    const nameLen = view.getUint16(off + 26, true);
    const extraLen = view.getUint16(off + 28, true);
    const name = new TextDecoder().decode(buf.subarray(off + 30, off + 30 + nameLen));
    const dataStart = off + 30 + nameLen + extraLen;
    const raw = buf.subarray(dataStart, dataStart + compSize);
    const data = method === 8 ? new Uint8Array(inflateRawSync(raw)) : new Uint8Array(raw);
    files.set(name, data);
    off = dataStart + compSize;
  }
  return files;
}

// 1. Test Cell Site CSV parsing & Overshoot / Swap detection
const csv = [
  'Site Name,Lat,Lon,Azimuth,PCI,Band,Operator',
  'NK_EAST_01,17.8000,102.7600,90,101,B3,AIS',
  'INVALID,bad,102.7600,0,999,B1,AIS'
].join('\n');

const parsed = cellSitesApi.parseCellSiteCsv(csv);
assert.equal(parsed.errors.length, 0);
assert.equal(parsed.sites.length, 1);
assert.equal(parsed.skipped, 1);
assert.equal(parsed.sites[0].siteName, 'NK_EAST_01');
assert.equal(parsed.sites[0].pci, 101);

const poly = cellSitesApi.buildSectorPolygonCoords(parsed.sites[0], 12);
assert.equal(poly.length, 15, 'Sector wedge must start and close at site coordinates');

const linkAnalysis = cellSitesApi.analyzeServingLinks(
  [
    { lat: 17.8000, lon: 102.7650, pci: 101, rsrp: -85, simIndex: 1 }, // Normal
    { lat: 17.8000, lon: 102.8000, pci: 101, rsrp: -102, simIndex: 1 }, // Overshoot > 3km
    { lat: 17.8000, lon: 102.7550, pci: 101, rsrp: -112, simIndex: 1 } // Swap / Back-lobe (West of East sector)
  ],
  parsed.sites
);
assert.equal(linkAnalysis.summary.matched, 3);
assert.equal(linkAnalysis.summary.normal, 1);
assert.equal(linkAnalysis.summary.overshoot, 1);
assert.equal(linkAnalysis.summary.swap, 1);

// 2. Test end-to-end NOCBackup.runBackupExport with format: 'kmz'
const localSamples = new Map([
  [
    'sess_1',
    [
      { ts: 1700000000000, lat: 17.8000, lon: 102.7650, alt: 185, rsrp: -82, pci: 101, rat: 'LTE', operator: 'AIS', sim2Rsrp: -90, sim2Pci: 201, sim2Rat: 'NR_NSA', sim2Operator: 'TRUE' },
      { ts: 1700000001000, lat: 17.8000, lon: 102.8000, alt: 186, rsrp: -112, pci: 102, rat: 'LTE', operator: 'AIS', sim2Rsrp: -118, sim2Pci: 202, sim2Rat: 'NR_NSA', sim2Operator: 'TRUE' },
      { ts: 1700000002000, lat: 17.8000, lon: 102.7550, alt: 186, rsrp: -118, pci: 101, rat: 'LTE', operator: 'AIS', sim2Rsrp: -116, sim2Pci: 202, sim2Rat: 'NR_NSA', sim2Operator: 'TRUE' }
    ]
  ]
]);

const res = await backupApi.runBackupExport({
  format: 'kmz',
  sessions: [{ sessionId: 'sess_1', sessionName: 'NongKhai_Run', vehicleId: 'DT-01', sampleCount: 3 }],
  localSamplesBySessionId: localSamples,
  cellSites: parsed.sites,
  cellSitesApi,
  kmzApi,
  triggerDownload: false
});

assert.equal(res.format, 'kmz');
assert.equal(res.mimeType, 'application/vnd.google-earth.kmz');
assert.ok(res.filename.endsWith('.kmz'));
assert.equal(res.parts.length, 1);

const entries = unzipBytes(res.parts[0]);
assert.ok(entries.has('doc.kml'), 'KMZ must contain doc.kml');
assert.ok(entries.has('files/rsrp_legend.png'), 'KMZ must contain files/rsrp_legend.png');

const png = entries.get('files/rsrp_legend.png');
assert.equal(png[0], 0x89);
assert.equal(png[1], 0x50);
assert.equal(png[2], 0x4e);
assert.equal(png[3], 0x47);

const kml = new TextDecoder().decode(entries.get('doc.kml'));
assert.ok(kml.includes('<altitudeMode>clampToGround</altitudeMode>'));
assert.ok(kml.includes('<tessellate>1</tessellate>'));
assert.ok(!kml.includes('relativeToGround'));
assert.ok(!kml.includes('fffa8ba7'), 'SIM 2 must use unified green->red palette');
assert.ok(kml.includes('<ScreenOverlay>'));
assert.ok(kml.includes('Weak-Signal Hotspots'));
assert.ok(kml.includes('PCI Handover Events'));
assert.ok(kml.includes('Cell Sites &amp; Sectors (1)'));
assert.ok(kml.includes('Serving Cell Links'));
assert.ok(kml.includes('SWAP/BACK-LOBE: NK_EAST_01'));

console.log('NOC_KMZ_AND_CELLSITES_TESTS_PASS', {
  filename: res.filename,
  sizeBytes: res.sizeBytes,
  entries: Array.from(entries.keys())
});

// 3. Test 5-mode KMZ export (SINR & TECH)
const techRes = await backupApi.runBackupExport({
  format: 'kmz',
  colorMode: 'tech',
  sessions: [{ sessionId: 'sess_1', sessionName: 'NongKhai_Run', vehicleId: 'DT-01', sampleCount: 3 }],
  localSamplesBySessionId: localSamples,
  kmzApi,
  triggerDownload: false
});
assert.ok(techRes.filename.endsWith('_tech.kmz'), `Expected _tech.kmz filename, got ${techRes.filename}`);
const techEntries = unzipBytes(techRes.parts[0]);
const techKml = new TextDecoder().decode(techEntries.get('doc.kml'));
assert.ok(techKml.includes('RADIO ACCESS TECHNOLOGY'));
assert.ok(techKml.includes('ffd4b606'), 'Tech mode must include 5G NSA cyan color');
assert.ok(techKml.includes('fff6823b'), 'Tech mode must include LTE blue color');

const sinrRes = await backupApi.runBackupExport({
  format: 'kmz',
  colorMode: 'sinr',
  sessions: [{ sessionId: 'sess_1', sessionName: 'NongKhai_Run', vehicleId: 'DT-01', sampleCount: 3 }],
  localSamplesBySessionId: localSamples,
  kmzApi,
  triggerDownload: false
});
assert.ok(sinrRes.filename.endsWith('_sinr.kmz'));
const sinrKml = new TextDecoder().decode(unzipBytes(sinrRes.parts[0]).get('doc.kml'));
assert.ok(sinrKml.includes('SINR NOISE RATIO (dB)'));

// 4. Test NOC A4 Vector PDF Acceptance Report
const pdfRes = await backupApi.runBackupExport({
  format: 'pdf',
  sessions: [{ sessionId: 'sess_1', sessionName: 'NongKhai_Run', vehicleId: 'DT-01', sampleCount: 3 }],
  localSamplesBySessionId: localSamples,
  cellSites: parsed.sites,
  cellSitesApi,
  pdfApi,
  triggerDownload: false
});
assert.equal(pdfRes.format, 'pdf');
assert.ok(pdfRes.reportModel.hasSim2);
assert.equal(pdfRes.reportModel.tierStats.length, 5);
assert.equal(pdfRes.reportModel.cellSiteSummary.swap, 1);
assert.ok(pdfRes.parts[0].includes('Coverage Quality Tier Distribution'));
assert.ok(pdfRes.parts[0].includes('route-svg'));

// 5. Test Cell Site Firebase cloud sync payload round-trip
const payload = cellSitesApi.buildCellSitesCloudPayload(parsed.sites, 'NOC Test', 1796265000000);
const restored = cellSitesApi.parseCellSitesCloudPayload(payload);
assert.equal(restored.updatedAt, 1796265000000);
assert.equal(restored.sites.length, 1);
assert.equal(restored.sites[0].siteName, 'NK_EAST_01');

console.log('NOC_V1_19_ALL_TESTS_PASS');

// 6. Test v1.20.0 Active QoS parity (CSV, 7-mode KMZ throughput/latency, PDF QoS scorecard)
const qosSamples = new Map([
  [
    'sess_qos',
    [
      {
        ts: 1700000000000, lat: 17.8000, lon: 102.7650, alt: 185,
        rsrp: -82, sinr: 18.0, pci: 101, rat: 'NR_SA', operator: 'AIS',
        pingMs: 18.5, jitterMs: 2.0, lossPct: 0.0, dlMbps: 112.4, ulMbps: 34.5,
        qosAt: 1700000000000, qosTpAt: 1700000000000
      },
      {
        ts: 1700000001000, lat: 17.8005, lon: 102.7660, alt: 185,
        rsrp: -88, sinr: 14.0, pci: 101, rat: 'NR_SA', operator: 'AIS',
        pingMs: 18.5, jitterMs: 2.0, lossPct: 0.0, dlMbps: 112.4, ulMbps: 34.5,
        qosAt: 1700000000000, qosTpAt: 1700000000000 // carried forward — must deduplicate
      },
      {
        ts: 1700000010000, lat: 17.8010, lon: 102.7670, alt: 186,
        rsrp: -102, sinr: 6.0, pci: 102, rat: 'LTE', operator: 'AIS',
        pingMs: 65.5, jitterMs: 8.0, lossPct: 10.0, dlMbps: 24.0, ulMbps: 8.5,
        qosAt: 1700000010000, qosTpAt: 1700000010000
      }
    ]
  ]
]);

const csvRes = await backupApi.runBackupExport({
  format: 'csv',
  sessions: [{ sessionId: 'sess_qos', sessionName: 'QoS_Route', vehicleId: 'DT-01', sampleCount: 3 }],
  localSamplesBySessionId: qosSamples,
  triggerDownload: false
});
const csvBody = csvRes.parts.join('');
assert.ok(csvBody.includes('pingMs,jitterMs,lossPct,dlMbps,ulMbps'));
assert.ok(csvBody.includes('18.5,2,0,112.4,34.5'));

const tpKmz = await backupApi.runBackupExport({
  format: 'kmz',
  colorMode: 'throughput',
  sessions: [{ sessionId: 'sess_qos', sessionName: 'QoS_Route', vehicleId: 'DT-01', sampleCount: 3 }],
  localSamplesBySessionId: qosSamples,
  kmzApi,
  triggerDownload: false
});
assert.ok(tpKmz.filename.endsWith('_throughput.kmz'));
const tpKml = new TextDecoder().decode(unzipBytes(tpKmz.parts[0]).get('doc.kml'));
assert.ok(tpKml.includes('DL THROUGHPUT (Mbps)'));
assert.ok(tpKml.includes('QoS_DL_Mbps'));

const latKmz = await backupApi.runBackupExport({
  format: 'kmz',
  colorMode: 'latency',
  sessions: [{ sessionId: 'sess_qos', sessionName: 'QoS_Route', vehicleId: 'DT-01', sampleCount: 3 }],
  localSamplesBySessionId: qosSamples,
  kmzApi,
  triggerDownload: false
});
assert.ok(latKmz.filename.endsWith('_latency.kmz'));
const latKml = new TextDecoder().decode(unzipBytes(latKmz.parts[0]).get('doc.kml'));
assert.ok(latKml.includes('PING LATENCY (ms)'));
assert.ok(latKml.includes('QoS_Ping_ms'));

const qosPdf = await backupApi.runBackupExport({
  format: 'pdf',
  sessions: [{ sessionId: 'sess_qos', sessionName: 'QoS_Route', vehicleId: 'DT-01', sampleCount: 3 }],
  localSamplesBySessionId: qosSamples,
  pdfApi,
  triggerDownload: false
});
assert.equal(qosPdf.reportModel.qosStats.probeCount, 2);
assert.equal(qosPdf.reportModel.qosStats.throughputCount, 2);
assert.equal(Math.round(qosPdf.reportModel.qosStats.avgPingMs * 10) / 10, 42.0);
assert.equal(Math.round(qosPdf.reportModel.qosStats.avgDlMbps * 10) / 10, 68.2);
assert.ok(qosPdf.parts[0].includes('Active QoS &amp; Throughput Performance'));

console.log('NOC_V1_20_ACTIVE_QOS_TESTS_PASS');

// 7. Test Session Archive date-range filter (raw start timestamps, not BE display text)
const atDate = (y, m, d, h = 12, min = 0) => new Date(y, m - 1, d, h, min, 0, 0).getTime();
const datedSessions = [
  { sessionId: 's1_old',   sessionName: 'Old_Run',     vehicleId: 'DT-01', startTime: atDate(2026, 12, 10, 23, 59) },
  { sessionId: 's2_start', sessionName: 'Morning_Run', vehicleId: 'DT-01', startTime: atDate(2026, 12, 11, 0, 0) },
  { sessionId: 's3_end',   sessionName: 'Evening_Run',  vehicleId: 'DT-02', startTime: atDate(2026, 12, 11, 23, 59) },
  { sessionId: 's4_next',  sessionName: 'Today_Run',    vehicleId: 'DT-01', startTime: atDate(2026, 12, 12, 12, 0) },
  { sessionId: 's5_fb',    sessionName: 'Fallback_Run', vehicleId: 'DT-01', updatedAt: atDate(2026, 12, 11, 10, 0) }
];
const ids = (list) => list.map(s => s.sessionId).sort();
const dayRange = { dateFrom: '2026-12-11', dateTo: '2026-12-11' };

// "11 Dec 2569" is the BE display of a 2026-12-11 timestamp; filtering uses the raw timestamp.
assert.equal(new Date(datedSessions[1].startTime).getFullYear() + 543, 2569);
assert.deepEqual(ids(backupApi.filterAndSortSessions(datedSessions, { ...dayRange, sortMode: 'date-asc' })),
  ['s2_start', 's3_end', 's5_fb']);
assert.deepEqual(ids(backupApi.filterAndSortSessions(datedSessions, { ...dayRange, vehicleId: 'DT-01' })),
  ['s2_start', 's5_fb']);
assert.deepEqual(ids(backupApi.filterAndSortSessions(datedSessions, { ...dayRange, query: 'evening' })),
  ['s3_end']);
assert.deepEqual(ids(backupApi.filterAndSortSessions(datedSessions, { dateFrom: '2026-12-12' })),
  ['s4_next']);
assert.deepEqual(ids(backupApi.filterAndSortSessions(datedSessions, { dateTo: '2026-12-10' })),
  ['s1_old']);
assert.deepEqual(ids(backupApi.resolveScopedSessions(datedSessions, { ...dayRange, scope: 'filtered' })),
  ['s2_start', 's3_end', 's5_fb']);
assert.equal(backupApi.resolveScopedSessions(datedSessions, { ...dayRange, scope: 'all' }).length, 5);

console.log('NOC_DATE_RANGE_FILTER_TESTS_PASS');
