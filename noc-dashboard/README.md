# Live Fleet NOC Dashboard — Drive Test LTE/5G (`v1.21.0`)

Web Console สำหรับศูนย์ปฏิบัติการโครงข่าย (Network Operations Center — NOC) แสดงตำแหน่งรถทดสอบสัญญาณภาคสนามแบบ Real-Time พร้อมวิเคราะห์ค่า RF Telemetry 5G NR / LTE แบบ Dual-SIM, เล่นข้อมูลย้อนหลัง (Historical Session Playback) และสร้างแผนที่ความครอบคลุมสัญญาณ (Multi-Vehicle Coverage Heatmap) อัตโนมัติโดยไม่ต้องมีขั้นตอน build

---

## ฟีเจอร์หลัก (Key Features)

1. **Live Fleet Map (Leaflet 1.9.4 + Dark NOC OpenStreetMap):**
   - แผนที่ธีมมืด (Dark NOC) ไม่มี watermark และไม่ต้องใช้ API Key แสดงตำแหน่งรถที่กำลังสตรีมสด (`isRecording === true` และ heartbeat ภายใน 2 นาที) พร้อมทิศทางหัวรถ (Bearing)
   - แถบ KPI ด้านบนแสดง **ACTIVE FLEET**, **TOTAL SAMPLES**, **ANOMALIES** และสถานะ **SYNC SOURCE** (`FIREBASE LIVE` / `FIREBASE ERROR`)
   - เส้นทางวิ่ง (Breadcrumb Trail) แยกสีตามเกณฑ์ RSRP มาตรฐาน 3GPP / ITU-R พร้อม Legend แบบพับเก็บได้:

| Tier | ช่วงค่า RSRP | ช่วงค่า SINR | ระดับคุณภาพ |
| --- | --- | --- | --- |
| T1 | `>= -80 dBm` | `>= 20 dB` | Excellent |
| T2 | `-80` ถึง `-90 dBm` | `13` ถึง `20 dB` | Good |
| T3 | `-90` ถึง `-100 dBm` | `5` ถึง `13 dB` | Fair |
| T4 | `-100` ถึง `-110 dBm` | `0` ถึง `5 dB` | Poor |
| T5 | `< -110 dBm` | `< 0 dB` | Coverage Hole / Interference |

2. **Historical Session Playback (Timeline Scrubber & Archive):**
   - สลับโหมด **LIVE FLEET** และ **HISTORICAL PLAYBACK** จากแถบด้านบนได้ทันที
   - ดึงรายการและเส้นทางย้อนหลังจาก Firebase RTDB (`/fleet/sessions` และ `/fleet/trails`) พร้อมระบบค้นหา (Vehicle / Session ID / SIM), กรองตามรถ (`All Vehicles`), กรองช่วงวันที่เริ่ม session (From / To พร้อมปุ่ม Today, Last 7 days, Last 30 days, Clear และจำช่วงที่เลือกไว้ใน localStorage), เรียงลำดับ (`Date`, `RSRP`, `Points`) และปุ่มรีเฟรช
   - แถบควบคุม Timeline Scrubber: Play/Pause, Step Back/Forward, ปรับความเร็ว `1x` / `2x` / `5x` พร้อมแอนิเมชันหัวรถ เส้นทางที่เล่นแล้ว และเกจ Dual-SIM RF Inspector แบบเรียลไทม์
   - คีย์ลัดขณะอยู่ในโหมด Playback: `Space` (Play/Pause), `ArrowLeft` / `ArrowRight` (เลื่อนทีละ sample), `Esc` (ปิดหน้าต่างยืนยัน)
3. **Multi-Vehicle Coverage Heatmap (`rf-heatmap.js` — IDW Interpolation):**
   - เอนจินคำนวณการกระจายสัญญาณเชิงพื้นที่แบบ **Inverse Distance Weighting (IDW)** บน HTML5 Canvas ซิงก์กับ Leaflet โดยไม่มี dependency ภายนอกเพิ่ม
   - สลับมิติได้ระหว่าง **RSRP** (`-135` ถึง `-55 dBm`) และ **SINR** (`-10` ถึง `30 dB`) พร้อมสไลเดอร์ปรับความโปร่งใส (`15%–95%`, ค่าเริ่มต้น `52%`) และปรับ Legend อัตโนมัติ
   - ใช้งานได้ทั้งข้อมูลจากรถทุกคันในโหมด Live Fleet และข้อมูลเส้นทางในโหมด Historical Playback
4. **Dual-SIM RF Inspector & Active QoS Strip:**
   - เปรียบเทียบสัญญาณสดหรือข้อมูลย้อนหลังของ **SIM 1 (Primary)** vs **SIM 2 (Benchmark)**:
     - Operator, RAT / Band (`5G SA` / `NSA` / `LTE`), PCI / NCI / Cell ID
     - เกจ RSRP และ SINR พร้อมหลอดแสดงผลตามระดับสี
     - คำนวณ **RSRP Advantage (`Δ RSRP`)** แบบ Real-Time
   - แถบ **Active QoS** แสดงผลสดและย้อนหลัง: DL Mbps, UL Mbps, Ping ms และ Jitter / Packet Loss พร้อมสีตามเกณฑ์คุณภาพ
5. **Live RF Anomaly Feed & Fleet Controls:**
   - ตรวจจับจุดอับสัญญาณ (`COVERAGE_HOLE`: `RSRP < -110 dBm`) และพื้นที่สัญญาณรบกวน (`INTERFERENCE`: `RSRP >= -95 dBm` แต่ `SINR < 0 dB`) คลิกที่รายการเพื่อบินไปยังพิกัดบนแผนที่ได้ทันที
   - ปุ่มควบคุมบนแผนที่: **FIT ALL** (จัดกรอบแผนที่ให้เห็นทั้ง fleet/เส้นทาง), **CLEAR TRAILS** และ **PURGE OFFLINE** (มีหน้าต่างยืนยันก่อนลบรถที่ขาด heartbeat เกิน 2 นาทีออกจาก `/fleet/vehicles` โดยไม่กระทบข้อมูล historical sessions)
6. **Responsive & Collapsible Layout:**
   - **Desktop:** พับ/กางแผงด้านซ้าย (Fleet Roster / Sessions) และด้านขวา (Dual-SIM Inspector / Anomalies) เพื่อขยายพื้นที่แผนที่ได้เต็มจอ
   - **Mobile / Tablet:** แถบแท็บด้านล่าง (`MAP`, `FLEET`, `RF INSPECTOR`), Floating Bottom Mini Drawer สำหรับรถที่เลือก และพับ Legend อัตโนมัติเมื่อหน้าจอแคบ (`<= 768px`)
7. **PWA 2.0 Support (`manifest.webmanifest`, `sw.js`, `pwa.js`, `offline.html`):**
   - **Installable Standalone & Richer Install UI:** ไอคอน `any` / `maskable` / `apple-touch-icon` / SVG และภาพตัวอย่างติดตั้ง (`wide` 1280×720, `narrow` 540×720) พร้อมปุ่ม **INSTALL** บนแถบหัวหน้าจอ (เจนใหม่ได้ด้วย `node scripts/generate-noc-pwa-assets.mjs`)
   - **Window Controls Overlay (WCO) & Safe-Area Insets:** รองรับแถบหัวหน้าต่างเดสก์ท็อป (`display_override: ["window-controls-overlay", "standalone", "minimal-ui"]`) และการเว้นระยะ notch/home indicator (`100dvh`, `viewport-fit=cover`)
   - **Resilient Offline Caching (`sw.js`):** Precache App Shell + Navigation Preload, Cache-First สำหรับ Map Tiles (จำกัดสูงสุด 250 tiles), Network-First พร้อม Offline Snapshot (`X-NOC-Cache: HIT`) สำหรับ Firebase RTDB (ตัด `auth` token ออกจาก cache key) และแถบแจ้งเตือนอัปเดตเวอร์ชันแบบกดยืนยันรีโหลดเองได้
   - **Modern Web Capabilities:** **Screen Wake Lock API** (ปุ่ม `AWAKE` สำหรับจอ NOC wallboard/แท็บเล็ต พร้อมขอสิทธิ์ซ้ำอัตโนมัติเมื่อกลับมาโฟกัส), **App Badging API** (แสดงจำนวน RF Anomalies บนไอคอนแอป), **App Shortcuts** (`Live Fleet`, `Historical Playback`, `RF Coverage Heatmap`), **Launch Handler (`focus-existing`)**, **Protocol Handler (`web+drivetest`)** และ **File Handlers + Drag-and-Drop** สำหรับเปิดไฟล์ `.json` drive-test trail เข้าสู่โหมด Playback ได้ทันทีแม้ออฟไลน์
8. **Read-Only Archive Backup Export (`backup-export.js`):**
   - ปุ่ม **DOWNLOAD BACKUP** แบบ Split/Dropdown บนแถบเครื่องมือแผนที่ (และปุ่มดาวน์โหลดด่วนข้างปุ่ม Refresh ในแผง `SESSION ARCHIVE`) สำหรับสำรองข้อมูลเซสชันจาก Firebase RTDB แบบอ่านอย่างเดียว (`GET` เท่านั้น ไม่มีผลกระทบต่อข้อมูลหรือปุ่ม `PURGE OFFLINE`)
   - เลือกขอบเขตได้ 3 แบบ: **All** (ทุกเซสชันในคลัง), **Filtered** (ตามตัวกรองรถ / คำค้นหา / การเรียงลำดับปัจจุบัน) หรือ **Selected** (เฉพาะเซสชันที่เลือกในโหมด Playback)
   - รองรับ 4 รูปแบบไฟล์: **Full JSON Backup**, **Spreadsheet CSV** (UTF-8 BOM รวมคอลัมน์ `pingMs/jitterMs/lossPct/dlMbps/ulMbps`), **Google Earth KMZ 7 โหมดสี** (`RSRP`, `RSRQ`, `SINR`, `5G/LTE`, `SPEED`, `DL MBPS`, `PING`) และ **A4 Vector Site Acceptance PDF Report** (รวมตาราง Active QoS Performance) พร้อมแบ่งหน้า pagination สำหรับเซสชันขนาดใหญ่โดยไม่ค้าง UI, แถบความคืบหน้าพร้อมปุ่ม Cancel และแจ้งเตือน Toast สถานะสำเร็จ/ผิดพลาด

---

## การตั้งค่า (Configuration)

กำหนดค่าเชื่อมต่อ Firebase Realtime Database ที่ไฟล์ `noc-dashboard/env.js`:

```js
window.ENV = {
  FIREBASE_DB_URL: "https://<your-project>-default-rtdb.<region>.firebasedatabase.app",
  FIREBASE_AUTH_TOKEN: ""
};
```

- โหมด Live Fleet จะ poll `/fleet/vehicles.json` ทุก `1.5` วินาที
- กฎและ index ของฐานข้อมูลอยู่ใน [firebase/database.rules.json](../firebase/database.rules.json) (paths: `/fleet/vehicleClaims`, `/fleet/vehicles`, `/fleet/sessions`, `/fleet/trails`)
- ห้ามใส่ credential ลับลงในไฟล์ที่ถูกเสิร์ฟให้เบราว์เซอร์ (ดู `.assetsignore` สำหรับไฟล์ที่ถูกกันออกจาก Cloudflare Workers static assets)

---

## วิธีเปิดใช้งาน (How to Run)

### วิธีที่ 1: เปิดไฟล์ตรงๆ (Zero Setup)
เปิดไฟล์ `noc-dashboard/index.html` ด้วยเบราว์เซอร์ (Chrome / Edge / Firefox) ได้ทันที

### วิธีที่ 2: รันผ่าน Local Web Server (แนะนำ)

```powershell
# 1. ใช้ Go Local Server (จากโฟลเดอร์ noc-dashboard; ปิด cache ด้วย no-store และบล็อก dotfiles/.go/go.mod)
cd noc-dashboard
go run .
# ตัวเลือกเสริม: -host (default 127.0.0.1), -port (default 3000 หรือ env PORT), -dir, -open
go run . -port 3000 -open

# 2. หรือใช้ Node / Python จาก root ของ repo
npx serve noc-dashboard -p 3000
python -m http.server 3000 --directory noc-dashboard
```

เปิดเบราว์เซอร์ไปที่ `http://127.0.0.1:3000`

### วิธีที่ 3: Cloudflare Workers (Dev & Production)

อิงการตั้งค่าจาก `wrangler.jsonc` ที่ root ของ repo (เสิร์ฟ `noc-dashboard/` เป็น static assets ร่วมกับ Worker `worker/drive-upload.js`):

```powershell
npx wrangler dev
npx wrangler deploy
```

---

## วิธีเชื่อมต่อกับแอป Android (`Drive Test LTE/5G v1.18.0`)

1. เปิดแอป **Drive Test LTE/5G** บนมือถือ (ตั้งค่า Firebase RTDB และการสตรีม Telemetry ไว้พร้อมใช้งาน)
2. ระบบจะจอง **Vehicle ID** ที่ไม่ซ้ำกันอัตโนมัติผ่าน `/fleet/vehicleClaims` (สามารถแก้ไขชื่อ/รหัสรถได้ในแท็บ **Settings**)
3. กดปุ่ม **START** บนหน้าหลักเพื่อเริ่มบันทึกและสตรีมข้อมูลภาคสนาม
4. เมื่ออุปกรณ์ส่งพิกัดและค่า RF Dual-SIM รถจะปรากฏบนหน้าจอ NOC Dashboard แบบสดทันที และบันทึกเข้า Historical Playback เมื่อจบ session
