# UI/UX & Visual Design — Improvement Plan

**Repository:** `D:\APP\drive-test-lte-5g`
**Prepared:** 2026-12-07 · **Audit type:** read-only static audit (no build, browser, or emulator run)
**Approved scope:** **Phase 1 — Foundations & Critical Fixes only**
**Status:** 🟡 Phase 1 in progress · Phases 2–4 deferred pending re-approval

> สรุปสั้น ๆ: ตรวจพบจุดวิกฤต 1 รายการ (Stored XSS ใน NOC PWA) และปัญหาระดับสูงอีกหลายรายการใน Android (สถาปัตยกรรมคู่/นำทาง/theme/contrast/a11y) และ NOC (silent Firebase error/export/a11y/perf) แผนนี้แบ่งเป็น 4 Phase โดย Phase 1 ที่อนุมัติแล้วเน้น " foundations + critical fixes " ก่อน

**Path shorthand**

| Shorthand | Path |
|---|---|
| `A/` | `android-native/app/src/main/kotlin/com/drivetest/lte5g/` |
| `N/` | `noc-dashboard/` |
| `D/` | `docs/` |

---

## 1. Audit scorecards

### Android (native)
| # | Dimension | Score | Key finding |
|---|---|---|---|
| 1 | Accessibility | 2/4 | Unlabeled clickables, 32 dp targets, auto-size defeats font scaling, charts lack text equivalent |
| 2 | Performance | 2/4 | 22-flow recomposition scope, eager session list, main-thread export, per-segment polylines |
| 3 | Appearance & theming | 1/4 | Four-role theme, hardcoded dark surfaces, light/dark mismatch, no type scale, 3 token systems |
| 4 | Platform conformance | 2/4 | 5-item bottom bar at all widths, no back-stack semantics, hardcoded English labels |
| 5 | Adaptivity | 1/4 | No window size classes, no foldable/tablet layout, fixed metric rows |
| | **Total** | **8/20 — Poor** | Functional with systemic foundational debt |

### Web NOC PWA
| # | Dimension | Score | Key finding |
|---|---|---|---|
| 1 | Accessibility | 2/4 | `aria-live` spam, invalid mobile tabs, no focus trap/reduced motion, plus P0 XSS surface |
| 2 | Performance | 2/4 | Full roster rebuild + IDW heatmap + ≤600 links every 1.5 s |
| 3 | Theming | 3/4 | Strong tokens; tier-threshold drift, one undefined token, 8.5 px labels |
| 4 | Responsive | 3/4 | Strong breakpoints/safe areas; `vh`/`dvh` mismatch and toolbar crowding |
| 5 | Implementation integrity | 3/4 | Coherent NOC-specific system; global-script coupling |
| | **Total** | **13/20 — Acceptable** | One P0 security fix + a11y/perf pass before release |

---

## 2. Severity-ranked findings

### P0 — Blocking
| ID | Finding | Location |
|---|---|---|
| P0-1 | Stored XSS: HTML-escaped IDs interpolated into inline `onclick`/`onkeydown`; vehicle IDs fully unescaped; reachable via PWA `.json` File Handler / drag-and-drop. Origin holds Firebase URL/token. | `N/app.js:1293-1295,1379-1380,727,552-559`; `N/pwa.js:441-479` |

### P1 — High
| ID | Finding | Location |
|---|---|---|
| P1-2 | Two parallel UI architectures; production app is a 5-branch `when`, MVVM/Nav3 stack is dead (incl. TODO template button); UI tests cover only dead screen | `A/MainActivity.kt:57-59`; `A/Navigation.kt:13-26`; `A/ui/main/MainScreen.kt:30-53,80-85` |
| P1-3 | Tab state uses `remember` → lost on rotation/process death/language switch | `A/MainActivity.kt:68` |
| P1-4 | No back-stack semantics, no deep links; Back exits from every tab | `A/MainActivity.kt:189-197`; `A/AndroidManifest.xml:33-40` |
| P1-5 | Dashboard collects 22 flows and renders 1,300 lines in one recomposition scope | `A/ui/dashboard/DashboardScreen.kt:74-101,163-1315` |
| P1-6 | Eager session list instead of `LazyColumn` | `A/ui/sessions/SessionsScreen.kt:488-512` |
| P1-7 | Main-thread sample hydration + `RfAnalyticsEngine.analyze` (ANR risk) | `A/ui/sessions/SessionsScreen.kt:115-119,155,185,206,229,249,212` |
| P1-8 | 2×(N−1) `Polyline` composables per recomposition; haversine recomputed each second | `A/ui/map/DriveTestMapScreen.kt:487-519,242-258` |
| P1-9 | Firebase poll error silent; `clearFleet()` on error; sync label can stay "FIREBASE LIVE" | `N/app.js:1830-1834,1898-1913` |
| P1-10 | Export hydration disables only JSON/CSV then returns → KMZ/PDF stay enabled and fail | `N/app.js:2141-2148,2173-2177` |
| P1-11 | KPI `aria-live` spam every 1.5 s; no `prefers-reduced-motion` anywhere | `N/index.html:47-59,648`; `N/styles.css:196,859,1908,2992` |
| P1-12 | Clickable surfaces without role/label/selected state | `A/ui/dashboard/DashboardScreen.kt:477,560,1183,1212,1328,1354,1557`; `A/ui/sessions/SessionsScreen.kt:855,885,1088,1495`; `A/ui/settings/SettingsScreen.kt:411,469,1612,2244` |
| P1-13 | 32 dp and ~16 dp touch targets | `A/ui/sessions/SessionsScreen.kt:361-366,1080-1090` |
| P1-14 | `TextAutoSize` shrinks to 10 sp instead of reflowing → defeats 200% font scale | `A/ui/map/LiveRecordingPanelComponents.kt:93-115`; `A/ui/qos/QosDesignTokens.kt:310-335` |
| P1-15 | RSRP trend + CDF canvases have no semantics/text summary (QoS sparkline does) | `A/ui/dashboard/DashboardScreen.kt:1027-1051`; `A/ui/analytics/AnalyticsTelemetryCards.kt:551-589` |
| P1-16 | Only 4 M3 color roles; `dynamicColor=false`; hardcoded dark surfaces → light/dark mismatch | `A/ui/theme/Theme.kt:29-63`; `A/MainActivity.kt:109` |
| P1-17 | Contrast < 4.5:1: `#64748B` on `#131C2E` ≈3.58:1; white on `#16A34A` ≈3.30:1; white on `#EF4444` ≈3.76:1; cyan on `#1E3A8A` ≈4.27:1 | `A/ui/dashboard/DashboardScreen.kt:206,251,217-227,1110`; `A/ui/sessions/SessionsScreen.kt:291,558,633`; `A/ui/settings/SettingsScreen.kt:379` |
| P1-18 | Mixed localization: Dashboard/Sessions/Settings/bottom bar hardcoded while Thai resources exist | `A/MainActivity.kt:119-172`; `A/ui/dashboard/DashboardScreen.kt:198` |
| P1-19 | No failure feedback on `newSession`, RAT lock, cadence setters | `A/ui/dashboard/DashboardScreen.kt:399-421,534-548,1291-1296`; `A/ui/sessions/SessionsScreen.kt:549-554` |
| P1-20 | No window size classes / foldable support; 5 bottom tabs at 10 sp on all widths | `A/MainActivity.kt:111-181`; `A/ui/dashboard/DashboardScreen.kt:857-885,940-964` |

### P2 — Medium (selected)
| ID | Finding | Location |
|---|---|---|
| P2-21 | Unescaped Firebase/CSV strings in `innerHTML`/Leaflet popups | `N/app.js:726-748,1123-1131,290-295` |
| P2-23 | Poll rebuilds roster DOM + heatmap + ≤600 links every 1.5 s | `N/app.js:677,683-685,243,328-356` |
| P2-24 | `loadSession()` stale-response race | `N/app.js:1537-1578` |
| P2-25 | "TOTAL SAMPLES" increments per poll, not per GPS sample | `N/app.js:595-596` |
| P2-26 | RF tier thresholds disagree: ‑80/‑90/‑100/‑110 vs ‑85/‑95/‑105/‑115 | `N/app.js:25-33`; `N/styles.css:417-421`; `N/pdf-report.js:14-19`; `N/kmz-export.js:33-38` |
| P2-27 | `.noc-workspace` uses `100vh` while `#app` uses `100dvh` | `N/styles.css:378,124,2551` |
| P2-28 | Mobile tabs use `aria-selected` without `role="tab"`/`tablist` | `N/index.html:137-150`; `N/app.js:2426` |
| P2-29 | No focus trap/`inert` on modal; `alertdialog` misused; collapsed panels remain tabbable | `N/index.html:675,656`; `N/styles.css:405-410` |
| P2-30 | Icon-only buttons lose accessible names at ≤900 px | `N/styles.css:2562-2564`; `N/index.html:79-104,356` |
| P2-32 | Three independent token systems; Dashboard/Sessions/Settings use none | `A/ui/{analytics,map,qos}/*DesignTokens.kt` |
| P2-33 | Hundreds of raw `Color(0xFF…)` values | `A/ui/dashboard/DashboardScreen.kt:182-340`; `A/ui/sessions/SessionsScreen.kt:302-310`; `A/ui/settings/SettingsScreen.kt:401-823` |
| P2-34 | No type scale; only `bodyLarge` overridden; ad-hoc 9–32 sp | `A/ui/theme/Type.kt:10-35` |
| P2-39 | Undefined CSS token `--text-primary` | `N/styles.css:1780` |
| P2-40 | Landing page version drift (`v1.9.9` / `v1.14.0` vs actual `v1.18.0` / `v1.20.0`) | `D/index.html:81,124,590`; `D/assets/landing.js:275` |

### P3 — Nice-to-have
Dead template error text; missing scroll affordances; 15 s needless timer; duplicated toast/SW trim logic; RTL declaration without RTL-aware rows.

---

## 3. Coverage of review areas

| Requested area | Addressed by |
|---|---|
| Structure / architecture | P1-2, P2-32; dead Nav3 graph vs real host |
| Screens & components | Full inventories in audit; component catalog in §5 |
| Navigation flow | P1-3, P1-4; NOC mode switching, deep links, shortcuts |
| State handling | P1-5, P1-9, P2-24/25; fragile Analytics hydration (`A/ui/analytics/AnalyticsScreen.kt:126-141`) |
| Styling / theme | P1-16/17/18, P2-32/33/34, §5 |
| Responsiveness | P1-20, P2-27; NOC breakpoints ≥1536/≤1024/≤900/≤768/≤520 |
| Accessibility | P1-11…15, P2-28/29/30 |
| Performance | P1-5…8, P2-23; PWA caching positives in `N/sw.js` |
| Error / empty / loading | P1-9/10/19, P2-38/41; positives: `A/ui/analytics/AnalyticsStateViews.kt`, NOC empty states |

**Preserve:** Analytics state views; QoS error UI; `@Immutable` panel model + 1 s throttle (`A/ui/map/LiveRecordingPanelModel.kt:86-143,293-355`); tabular numerals (`MapPanelDesignTokens.kt:144`); NOC semantic tokens, focus ring, offline snapshots, 3GPP tier model; `A/DriveTestApp.kt:15-24` centralized init.

---

## 4. Quick wins vs larger refactors

### Quick wins
1. Remove inline handlers + escape via DOM APIs; add CSP — P0-1
2. `FIREBASE ERROR` + banner + Retry on poll failure — P1-9
3. Disable all four export formats during hydration — P1-10
4. Remove `aria-live` from KPI numbers; one transition-only status region; reduced-motion CSS — P1-11
5. `role="tablist"`/`role="tab"` on mobile tabs; `inert` on collapsed panels; focus trap + Escape — P2-28/29
6. `aria-label` on icon-only controls — P2-30
7. `rememberSaveable` for active tab; `stringResource` labels — P1-3, P1-18
8. Roles/descriptions/selected state on unlabeled clickables; 48 dp targets — P1-12/13
9. Unify RF tier thresholds — P2-26
10. `100vh` → `100dvh`; remove undefined `--text-primary` — P2-27, P2-39
11. Failure snackbars for session start/RAT lock; export progress — P1-19, P2-38
12. Refresh landing page version strings — P2-40
13. Document dead-template decision — P1-2

### Larger refactors (Phases 2–4, not in approved scope)
Typed navigation graph; ViewModel/UiState holders; Dashboard decomposition + `LazyColumn` + off-thread export + polyline batching; web DOM diffing + request tokens + heatmap throttling; generated design tokens + full M3 roles + type scale + component catalog; comprehensive UI/a11y/perf test suites.

---

## 5. Design-system recommendations (target state, Phase 3)

- **One source of truth:** `tokens.json` → generated `Color.kt` / `Type.kt` / `Dimens.kt` and CSS `:root` variables; CI rejects raw hex/`dp`/`px` in UI files.
- **Color:** complete M3 roles (`primary/onPrimary/primaryContainer/surface*/outline/error` + `on*`); domain roles `signalTier1..5` on one threshold set (‑80/‑90/‑100/‑110), `sim2Tier*`, `speedTier*`, `rat.*`, `qos.*`, `status.*`; never encode status by color alone; contrast ≥4.5:1 body.
- **Typography:** full M3 scale on Android (remove raw `fontSize`), `tnum` numeric style; web floor 11–12 px labels / 14 px body / 16–18 px KPI; remove shrink-to-fit.
- **Spacing/shape:** 4 px/dp base grid (4/8/12/16/24/32); radii 4/8/12/999; M3 tonal elevation on Android, existing shadow tokens on web.
- **Components:** catalog with defined states (default/hover/focus/pressed/disabled/selected/loading/error), 48 dp/44 px targets, focus ring, semantics/ARIA contract, reduced-motion behavior: `MetricTile`, `SignalGauge`, `StatusBadge`, `SessionCard`, `ToolbarButton`, `EmptyState`, `ErrorState`, `LoadingSkeleton`, `ConfirmDialog`, `Scrubber`.
- **Dark mode:** Android light+dark both first-class through M3 roles, or document a deliberate dark-only product decision; NOC stays dark (control room) but adds `prefers-contrast: more` and reduced-motion; landing page stays dark brand.
- **Motion:** 150/220 ms easings; honor Android "Remove animations" and `prefers-reduced-motion` without removing feedback.

---

## 6. Phased roadmap

### Phase 1 — Foundations & critical fixes · 2–3 weeks · ✅ APPROVED
Scope: P0-1; P1-3, P1-9, P1-10, P1-11, P1-12, P1-13, P1-16/17/18 partial, P1-19; P2-26/27/28/29/30/39/40; dead-template decision; `tokens.json` generator skeleton.
**Acceptance:** no inline handlers or unescaped interpolation in `N/`; CSP present (report-only where risk exists); sync status accurate on failure; export buttons correctly disabled; every interactive element named/roled; tab survives rotation; contrast ≥4.5:1 for touched text; token skeleton imports; existing unit/Go/Node tests green.

### Phase 2 — Core UX & layout · 3–4 weeks · ⏸ DEFERRED
Navigation graph; state holders; Dashboard decomposition; `LazyColumn`; off-thread export; polyline batching; web DOM diffing + request tokens + heatmap throttling; `dvh` fix, focus trap/inert; reduced motion and live-region fixes; saved input state.
**Acceptance:** correct Back from every tab; no ANR on 9 h export; virtualized session list; ≤1 roster DOM rebuild per data change; heatmap ≤1 redraw/frame; TalkBack and keyboard walkthroughs pass; zero P1 remaining.

### Phase 3 — Visual polish & design consistency · 2–3 weeks · ⏸ DEFERRED
Generated tokens + full M3 roles + type scale + component catalog across surfaces; dark/light parity; chart text summaries; landing refresh; screenshot goldens.
**Acceptance:** no raw hex/`fontSize`/`dp` outside token/component files; all component states implemented; goldens for phone/tablet/1920×800, dark/light, 200% font scale; design sign-off.

### Phase 4 — QA, a11y, performance & release readiness · 2 weeks · ⏸ DEFERRED
Compose UI tests; browser E2E for mode switching/playback/export/offline; automated a11y scans; TalkBack/NVDA manual passes; perf traces; CI gates; release checklist.
**Acceptance:** CI green with new gates; zero P0/P1 on re-audit; documented WCAG AA level; no dropped frames at 1 Hz; offline/PWA flows pass; signed release sign-off.

**Total program:** ≈10–12 weeks (1 senior Android + 1 senior web engineer + part-time QA). Phase 1 can ship independently in ≈1 week.

---

## 7. Approval gate & progress log

| Phase | Status | Approved | Notes |
|---|---|---|---|
| 1 | 🟡 In progress | ✅ 2026-12-07 | Foundations + critical fixes |
| 2 | ⏸ Deferred | ❌ | Requires separate approval |
| 3 | ⏸ Deferred | ❌ | Requires separate approval |
| 4 | ⏸ Deferred | ❌ | Requires separate approval |

**Rule:** no code outside Phase 1 scope will be changed. Verification = static re-check + existing test suites only; no new build/browser/emulator run unless separately approved.
