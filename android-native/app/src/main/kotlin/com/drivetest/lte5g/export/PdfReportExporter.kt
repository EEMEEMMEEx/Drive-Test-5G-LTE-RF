package com.drivetest.lte5g.export

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.drivetest.lte5g.data.analytics.MobilityEventType
import com.drivetest.lte5g.data.analytics.RfAnalyticsEngine
import com.drivetest.lte5g.data.analytics.RfProblemType
import com.drivetest.lte5g.data.analytics.RfSessionAnalytics
import com.drivetest.lte5g.model.DriveTestSession
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PdfReportExporter {

    private const val PAGE_WIDTH = 595  // A4 standard points (72 dpi)
    private const val PAGE_HEIGHT = 842 // A4 standard points (72 dpi)
    private const val MARGIN_X = 36f
    private const val CONTENT_WIDTH = PAGE_WIDTH - (MARGIN_X * 2)

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
    private val timeOnlyFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    fun exportPdfReport(
        session: DriveTestSession,
        analytics: RfSessionAnalytics,
        aiReport: String? = null,
        outputStream: OutputStream
    ) {
        val document = PdfDocument()

        // ----------------------------------------------------
        // PAGE 1: Executive Summary & Site Acceptance Scorecard
        // ----------------------------------------------------
        val pageInfo1 = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create()
        val page1 = document.startPage(pageInfo1)
        renderPage1(page1.canvas, session, analytics)
        document.finishPage(page1)

        // ----------------------------------------------------
        // PAGE 2: Vector Map Snapshot, CDF & Engineering Diagnostics
        // ----------------------------------------------------
        val pageInfo2 = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 2).create()
        val page2 = document.startPage(pageInfo2)
        renderPage2(page2.canvas, session, analytics, aiReport)
        document.finishPage(page2)

        document.writeTo(outputStream)
        document.close()
    }

    // =========================================================================
    // PAGE 1 RENDERING
    // =========================================================================

    private fun renderPage1(canvas: Canvas, session: DriveTestSession, analytics: RfSessionAnalytics) {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        var currentY = 32f

        // 1. BRAND HEADER BAR
        fillPaint.color = Color.rgb(15, 23, 42) // Dark Slate #0F172A
        canvas.drawRoundRect(RectF(MARGIN_X, currentY, MARGIN_X + CONTENT_WIDTH, currentY + 54f), 8f, 8f, fillPaint)

        // Header Title
        textPaint.color = Color.WHITE
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textPaint.textSize = 14f
        canvas.drawText("RF FIELD SUITE — SITE ACCEPTANCE & AUDIT REPORT", MARGIN_X + 14f, currentY + 22f, textPaint)

        textPaint.textSize = 9.5f
        textPaint.color = Color.rgb(148, 163, 184) // Slate 400
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        canvas.drawText("5G NR / LTE Cellular Telephony & Quality Diagnostics · Form Ref: FORTH-DOPA-RF-1.11", MARGIN_X + 14f, currentY + 40f, textPaint)

        // Report ID Badge
        textPaint.color = Color.rgb(56, 189, 248) // Sky 400
        textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textPaint.textSize = 9.5f
        val reportIdStr = "DOC-RF-${session.id}"
        val idWidth = textPaint.measureText(reportIdStr)
        canvas.drawText(reportIdStr, MARGIN_X + CONTENT_WIDTH - idWidth - 14f, currentY + 32f, textPaint)

        currentY += 66f

        // 2. SESSION METADATA CARD (2-Column Grid)
        fillPaint.color = Color.rgb(248, 250, 252) // Light Gray #F8FAFC
        strokePaint.color = Color.rgb(226, 232, 240) // Slate 200
        strokePaint.strokeWidth = 1f
        canvas.drawRoundRect(RectF(MARGIN_X, currentY, MARGIN_X + CONTENT_WIDTH, currentY + 68f), 6f, 6f, fillPaint)
        canvas.drawRoundRect(RectF(MARGIN_X, currentY, MARGIN_X + CONTENT_WIDTH, currentY + 68f), 6f, 6f, strokePaint)

        val col1X = MARGIN_X + 12f
        val col2X = MARGIN_X + (CONTENT_WIDTH / 2f) + 10f

        textPaint.color = Color.rgb(71, 85, 105)
        textPaint.textSize = 8.5f
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)

        // Row 1
        canvas.drawText("Campaign Name: ", col1X, currentY + 18f, textPaint)
        canvas.drawText("Test Date & Time: ", col2X, currentY + 18f, textPaint)

        textPaint.color = Color.rgb(15, 23, 42)
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        canvas.drawText(session.name, col1X + 75f, currentY + 18f, textPaint)
        canvas.drawText(dateFormat.format(Date(session.startTime)), col2X + 85f, currentY + 18f, textPaint)

        // Row 2
        textPaint.color = Color.rgb(71, 85, 105)
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        canvas.drawText("Total Distance: ", col1X, currentY + 36f, textPaint)
        canvas.drawText("Survey Duration: ", col2X, currentY + 36f, textPaint)

        textPaint.color = Color.rgb(15, 23, 42)
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        val distKm = String.format(Locale.US, "%.2f km", analytics.distanceMeters / 1000.0)
        canvas.drawText(distKm, col1X + 75f, currentY + 36f, textPaint)
        canvas.drawText(formatDuration(analytics.durationSeconds), col2X + 85f, currentY + 36f, textPaint)

        // Row 3
        textPaint.color = Color.rgb(71, 85, 105)
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        canvas.drawText("Sample Count: ", col1X, currentY + 54f, textPaint)
        canvas.drawText("Primary Operator: ", col2X, currentY + 54f, textPaint)

        textPaint.color = Color.rgb(15, 23, 42)
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        canvas.drawText("${analytics.totalSamples} pts (${session.cadence.label})", col1X + 75f, currentY + 54f, textPaint)
        val opStr = session.samples.firstOrNull()?.metrics?.operatorAlpha ?: "Cellular Network"
        canvas.drawText(opStr, col2X + 85f, currentY + 54f, textPaint)

        currentY += 80f

        // 3. SECTION 1: EXECUTIVE KPI ACCEPTANCE SCORECARD
        drawSectionTitle(canvas, "1. Executive KPI Acceptance Scorecard & Health Grade", currentY)
        currentY += 18f

        // Health Score & Status Badge banner
        val score = analytics.routeHealthScore
        val isPass = score >= 70
        val statusColor = if (isPass) Color.rgb(22, 163, 74) else Color.rgb(220, 38, 38)

        fillPaint.color = if (isPass) Color.rgb(240, 253, 244) else Color.rgb(254, 242, 242)
        strokePaint.color = statusColor
        canvas.drawRoundRect(RectF(MARGIN_X, currentY, MARGIN_X + CONTENT_WIDTH, currentY + 44f), 6f, 6f, fillPaint)
        canvas.drawRoundRect(RectF(MARGIN_X, currentY, MARGIN_X + CONTENT_WIDTH, currentY + 44f), 6f, 6f, strokePaint)

        textPaint.color = statusColor
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textPaint.textSize = 22f
        canvas.drawText("$score / 100", MARGIN_X + 16f, currentY + 30f, textPaint)

        textPaint.textSize = 10f
        textPaint.color = Color.rgb(51, 65, 85)
        canvas.drawText("Route Quality Grade: ${analytics.scoreGrade}", MARGIN_X + 115f, currentY + 22f, textPaint)
        textPaint.textSize = 8.5f
        textPaint.color = Color.rgb(100, 116, 139)
        canvas.drawText("Standard 3GPP Cellular Acceptance Criteria (SLA Minimum >= 70 pts)", MARGIN_X + 115f, currentY + 34f, textPaint)

        // Status Pill Right
        fillPaint.color = statusColor
        val badgeRect = RectF(MARGIN_X + CONTENT_WIDTH - 95f, currentY + 10f, MARGIN_X + CONTENT_WIDTH - 12f, currentY + 34f)
        canvas.drawRoundRect(badgeRect, 4f, 4f, fillPaint)
        textPaint.color = Color.WHITE
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textPaint.textSize = 10.5f
        val verdictText = if (isPass) "ACCEPT: PASS" else "ACCEPT: FAIL"
        val vWidth = textPaint.measureText(verdictText)
        canvas.drawText(verdictText, badgeRect.left + ((badgeRect.width() - vWidth) / 2f), currentY + 25f, textPaint)

        currentY += 52f

        // KPI Compliance Table
        val rsrpList = session.samples.mapNotNull { it.metrics.nr?.ssRsrp ?: it.metrics.lte?.rsrp }
        val sinrList = session.samples.mapNotNull { it.metrics.nr?.ssSinr ?: it.metrics.lte?.rssnr }
        val pingPongCount = analytics.mobilityEvents.count { it.type == MobilityEventType.PING_PONG_HO }
        val missedHoCount = analytics.mobilityEvents.count { it.type == MobilityEventType.MISSED_HO }

        val rsrpPassCount = rsrpList.count { it >= -95 }
        val rsrpPct = if (rsrpList.isNotEmpty()) (rsrpPassCount.toFloat() / rsrpList.size) * 100f else 0f
        val sinrPassCount = sinrList.count { it >= 0.0 }
        val sinrPct = if (sinrList.isNotEmpty()) (sinrPassCount.toFloat() / sinrList.size) * 100f else 0f

        val kpis = listOf(
            Triple("Radio Coverage RSRP", "Target: >= 90% samples >= -95 dBm", Pair(String.format(Locale.US, "%.1f%%", rsrpPct), rsrpPct >= 90f)),
            Triple("Signal Cleanliness (SINR)", "Target: >= 95% samples >= 0 dB", Pair(String.format(Locale.US, "%.1f%%", sinrPct), sinrPct >= 95f)),
            Triple("Handover Stability", "Target: Ping-Pong count <= 3 events", Pair("$pingPongCount events", pingPongCount <= 3)),
            Triple("Handover Execution", "Target: Missed Handover = 0", Pair("$missedHoCount events", missedHoCount == 0))
        )

        currentY = drawKpiTable(canvas, kpis, currentY)
        currentY += 16f

        // 4. SECTION 2: RADIO SIGNAL STATISTICS TABLE
        drawSectionTitle(canvas, "2. Radio Frequency Signal Statistics (RF Distribution)", currentY)
        currentY += 18f

        currentY = drawSignalStatsTable(canvas, analytics, currentY)
        currentY += 16f

        // 5. SECTION 3: COVERAGE TIER DISTRIBUTION (5-Tier Dual-SIM Parity with KMZ)
        val pdfSummary = PdfReportSummary.from(session)
        drawSectionTitle(canvas, "3. Coverage Quality Tier Distribution (5-Tier RSRP · KMZ Parity)", currentY)
        currentY += 14f

        currentY = drawCoverageDistributionSection(canvas, pdfSummary, currentY)
        currentY += 10f

        // RF Event Summary Cards (Weak-Signal Hotspots & PCI Handovers)
        currentY = drawRfEventSummaryStrip(canvas, pdfSummary, currentY)
        currentY += 10f

        // Dual-SIM Benchmark banner if present
        analytics.dualSimSummary?.let { dual ->
            fillPaint.color = Color.rgb(238, 242, 255)
            strokePaint.color = Color.rgb(99, 102, 241)
            canvas.drawRoundRect(RectF(MARGIN_X, currentY, MARGIN_X + CONTENT_WIDTH, currentY + 26f), 4f, 4f, fillPaint)
            canvas.drawRoundRect(RectF(MARGIN_X, currentY, MARGIN_X + CONTENT_WIDTH, currentY + 26f), 4f, 4f, strokePaint)

            textPaint.color = Color.rgb(67, 56, 202)
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textPaint.textSize = 8.2f
            canvas.drawText("DUAL-SIM BENCHMARK:", MARGIN_X + 10f, currentY + 16f, textPaint)
            textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            canvas.drawText(dual, MARGIN_X + 128f, currentY + 16f, textPaint)
            currentY += 32f
        }

        // FOOTER PAGE 1
        drawFooter(canvas, 1, 2)
    }

    // =========================================================================
    // PAGE 2 RENDERING
    // =========================================================================

    private fun renderPage2(canvas: Canvas, session: DriveTestSession, analytics: RfSessionAnalytics, aiReport: String?) {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

        var currentY = 32f

        // Header Compact
        fillPaint.color = Color.rgb(15, 23, 42)
        canvas.drawRoundRect(RectF(MARGIN_X, currentY, MARGIN_X + CONTENT_WIDTH, currentY + 36f), 6f, 6f, fillPaint)

        textPaint.color = Color.WHITE
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textPaint.textSize = 12f
        canvas.drawText("RF ROUTE TRAJECTORY & ENGINEERING DIAGNOSTICS", MARGIN_X + 12f, currentY + 22f, textPaint)

        textPaint.textSize = 8.5f
        textPaint.color = Color.rgb(148, 163, 184)
        val pageSub = "Route Trajectory Map · CDF Percentiles · Defect Log"
        val subW = textPaint.measureText(pageSub)
        canvas.drawText(pageSub, MARGIN_X + CONTENT_WIDTH - subW - 12f, currentY + 22f, textPaint)

        currentY += 46f

        // 1. SECTION 4: ROUTE MAP VECTOR SNAPSHOT
        drawSectionTitle(canvas, "4. Route Trajectory Map Snapshot (Vector GPS Plotted)", currentY)
        currentY += 14f

        val mapHeight = 170f
        renderRouteMapVector(canvas, session.samples, RectF(MARGIN_X, currentY, MARGIN_X + CONTENT_WIDTH, currentY + mapHeight))
        currentY += mapHeight + 16f

        // 2. SECTION 5: CDF DISTRIBUTION & TOP DEFECTS (Side-by-Side)
        drawSectionTitle(canvas, "5. Cumulative Distribution Function (CDF) & Critical Weak Spots", currentY)
        currentY += 14f

        val cdfWidth = (CONTENT_WIDTH * 0.42f)
        val defectsWidth = CONTENT_WIDTH - cdfWidth - 12f

        // Render CDF Curve
        analytics.rsrpCdf?.let { cdf ->
            renderCdfCanvas(canvas, cdf, RectF(MARGIN_X, currentY, MARGIN_X + cdfWidth, currentY + 125f))
        }

        // Render Defects Table
        renderDefectsTable(canvas, analytics, RectF(MARGIN_X + cdfWidth + 12f, currentY, MARGIN_X + CONTENT_WIDTH, currentY + 125f))

        currentY += 141f

        val qosSummary = PdfReportSummary.computeQosSummary(session.samples, session.qosBytesUsed)
        if (qosSummary != null) {
            drawSectionTitle(canvas, "6. Active QoS & Throughput Performance Summary", currentY)
            currentY += 12f
            currentY = drawActiveQosSummaryCard(canvas, qosSummary, currentY)
            currentY += 14f
        }

        // 3. SECTION 6/7: GEMINI AI RF OPTIMIZATION ADVISOR REPORT
        val aiSectionNum = if (qosSummary != null) "7" else "6"
        drawSectionTitle(canvas, "$aiSectionNum. Gemini AI RF Optimization Advisor (Virtual Senior Engineer)", currentY)
        currentY += 14f

        val aiCardHeight = if (qosSummary != null) 156f else 220f
        fillPaint.color = Color.rgb(240, 249, 255) // Sky 50 #F0F9FF
        strokePaint.color = Color.rgb(2, 132, 199)  // Sky 600 #0284C7
        strokePaint.strokeWidth = 1f
        canvas.drawRoundRect(RectF(MARGIN_X, currentY, MARGIN_X + CONTENT_WIDTH, currentY + aiCardHeight), 6f, 6f, fillPaint)
        canvas.drawRoundRect(RectF(MARGIN_X, currentY, MARGIN_X + CONTENT_WIDTH, currentY + aiCardHeight), 6f, 6f, strokePaint)

        // Gemini AI Badge
        textPaint.color = Color.rgb(2, 132, 199)
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textPaint.textSize = 9.5f
        canvas.drawText("✦ Gemini 3.5 Flash Diagnostic Recommendations:", MARGIN_X + 12f, currentY + 18f, textPaint)

        val reportContent = aiReport?.trim()?.ifBlank { null }
            ?: "ยังไม่มีการวิเคราะห์ด้วย AI สำหรับเซสชันนี้ (แนะนำให้เปิดแอปในหน้า AI Analytics และกดปุ่ม 'วิเคราะห์ด้วย Gemini AI' เพื่อรับคำแนะนำการปรับแต่ง Antenna Tilt, Power และ Handover Parameter อย่างละเอียด)"

        textPaint.color = Color.rgb(30, 41, 59)
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textPaint.textSize = 8.5f
        drawMultilineText(canvas, reportContent, MARGIN_X + 12f, currentY + 34f, CONTENT_WIDTH - 24f, 12, textPaint)

        // FOOTER PAGE 2
        drawFooter(canvas, 2, 2)
    }

    // =========================================================================
    // HELPER DRAWING METHODS
    // =========================================================================

    private fun drawActiveQosSummaryCard(canvas: Canvas, qos: PdfQosSummary, y: Float): Float {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val cardHeight = 46f

        fillPaint.color = Color.rgb(248, 250, 252)
        strokePaint.color = Color.rgb(203, 213, 225)
        canvas.drawRoundRect(RectF(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + cardHeight), 5f, 5f, fillPaint)
        canvas.drawRoundRect(RectF(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + cardHeight), 5f, 5f, strokePaint)

        val dlStr = qos.avgDlMbps?.let {
            val peak = qos.peakDlMbps?.let { p -> " (pk ${String.format(Locale.US, "%.1f", p)})" } ?: ""
            "${String.format(Locale.US, "%.1f", it)} Mbps$peak"
        } ?: "N/A"
        val ulStr = qos.avgUlMbps?.let {
            val peak = qos.peakUlMbps?.let { p -> " (pk ${String.format(Locale.US, "%.1f", p)})" } ?: ""
            "${String.format(Locale.US, "%.1f", it)} Mbps$peak"
        } ?: "N/A"
        val pingStr = qos.avgPingMs?.let {
            val p95 = qos.p95PingMs?.let { p -> " · P95 ${String.format(Locale.US, "%.1f", p)}" } ?: ""
            "${String.format(Locale.US, "%.1f", it)} ms$p95"
        } ?: "N/A"
        val qualityStr = buildString {
            append(qos.avgJitterMs?.let { "Jit ${String.format(Locale.US, "%.1f", it)} ms" } ?: "Jit N/A")
            append(" · ")
            append(qos.avgLossPct?.let { "Loss ${String.format(Locale.US, "%.1f", it)}%" } ?: "Loss N/A")
        }
        val mbUsed = qos.bytesUsed.toDouble() / (1024.0 * 1024.0)
        val metaStr = "${qos.probeCount} probes · ${qos.throughputCount} bursts · ${String.format(Locale.US, "%.1f", mbUsed)} MB"

        val cols = listOf(
            "AVG / PEAK DL" to dlStr,
            "AVG / PEAK UL" to ulStr,
            "PING LATENCY" to pingStr,
            "JITTER / LOSS" to qualityStr
        )
        val colWidth = CONTENT_WIDTH / cols.size
        cols.forEachIndexed { idx, (label, value) ->
            val cx = MARGIN_X + idx * colWidth + 8f
            textPaint.color = Color.rgb(100, 116, 139)
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textPaint.textSize = 7f
            canvas.drawText(label, cx, y + 13f, textPaint)

            textPaint.color = Color.rgb(15, 23, 42)
            textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textPaint.textSize = 8.2f
            canvas.drawText(value, cx, y + 27f, textPaint)
        }

        textPaint.color = Color.rgb(71, 85, 105)
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textPaint.textSize = 7.2f
        canvas.drawText("Active QoS Coverage: $metaStr", MARGIN_X + 8f, y + 40f, textPaint)

        return y + cardHeight
    }

    private fun drawSectionTitle(canvas: Canvas, title: String, y: Float) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = 10.5f
        }
        canvas.drawText(title, MARGIN_X, y, paint)

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(203, 213, 225)
            strokeWidth = 1f
        }
        canvas.drawLine(MARGIN_X, y + 4f, MARGIN_X + CONTENT_WIDTH, y + 4f, linePaint)
    }

    private fun drawKpiTable(
        canvas: Canvas,
        kpis: List<Triple<String, String, Pair<String, Boolean>>>,
        startY: Float
    ): Float {
        var y = startY
        val rowHeight = 22f
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(226, 232, 240)
            strokeWidth = 1f
            style = Paint.Style.STROKE
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8.5f }

        // Header Row
        fillPaint.color = Color.rgb(241, 245, 249)
        canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + rowHeight, fillPaint)
        canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + rowHeight, strokePaint)

        textPaint.color = Color.rgb(51, 65, 85)
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        canvas.drawText("Acceptance KPI Metric", MARGIN_X + 8f, y + 14f, textPaint)
        canvas.drawText("Target Criteria (Benchmark)", MARGIN_X + 170f, y + 14f, textPaint)
        canvas.drawText("Measured Actual", MARGIN_X + 360f, y + 14f, textPaint)
        canvas.drawText("Compliance", MARGIN_X + 450f, y + 14f, textPaint)

        y += rowHeight

        // Data Rows
        kpis.forEachIndexed { i, kpi ->
            fillPaint.color = if (i % 2 == 0) Color.WHITE else Color.rgb(248, 250, 252)
            canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + rowHeight, fillPaint)
            canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + rowHeight, strokePaint)

            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textPaint.color = Color.rgb(15, 23, 42)
            canvas.drawText(kpi.first, MARGIN_X + 8f, y + 14f, textPaint)

            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            textPaint.color = Color.rgb(71, 85, 105)
            canvas.drawText(kpi.second, MARGIN_X + 170f, y + 14f, textPaint)

            textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            canvas.drawText(kpi.third.first, MARGIN_X + 360f, y + 14f, textPaint)

            // Pass/Fail Badge
            val passed = kpi.third.second
            val badgeColor = if (passed) Color.rgb(22, 163, 74) else Color.rgb(220, 38, 38)
            val badgeFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = badgeColor }
            val bRect = RectF(MARGIN_X + 450f, y + 4f, MARGIN_X + 505f, y + 18f)
            canvas.drawRoundRect(bRect, 3f, 3f, badgeFill)

            textPaint.color = Color.WHITE
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textPaint.textSize = 7.5f
            val txt = if (passed) "PASS" else "FAIL"
            val tw = textPaint.measureText(txt)
            canvas.drawText(txt, bRect.left + ((bRect.width() - tw) / 2f), y + 14f, textPaint)

            y += rowHeight
        }
        return y
    }

    private fun drawSignalStatsTable(canvas: Canvas, analytics: RfSessionAnalytics, startY: Float): Float {
        var y = startY
        val rowHeight = 20f
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(226, 232, 240)
            strokeWidth = 1f
            style = Paint.Style.STROKE
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8.5f }

        // Header
        fillPaint.color = Color.rgb(241, 245, 249)
        canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + rowHeight, fillPaint)
        canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + rowHeight, strokePaint)

        textPaint.color = Color.rgb(51, 65, 85)
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        canvas.drawText("Radio Parameter", MARGIN_X + 8f, y + 13f, textPaint)
        canvas.drawText("Average", MARGIN_X + 170f, y + 13f, textPaint)
        canvas.drawText("P50 (Median)", MARGIN_X + 250f, y + 13f, textPaint)
        canvas.drawText("P10 (Cutoff)", MARGIN_X + 340f, y + 13f, textPaint)
        canvas.drawText("Min / Max", MARGIN_X + 420f, y + 13f, textPaint)

        y += rowHeight

        val rows = listOf(
            Triple("RSRP (Power)", analytics.rsrpCdf, "dBm"),
            Triple("RSRQ (Quality)", analytics.rsrqCdf, "dB"),
            Triple("SINR (Interference)", analytics.sinrCdf, "dB")
        )

        rows.forEachIndexed { i, r ->
            fillPaint.color = if (i % 2 == 0) Color.WHITE else Color.rgb(248, 250, 252)
            canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + rowHeight, fillPaint)
            canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + rowHeight, strokePaint)

            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textPaint.color = Color.rgb(15, 23, 42)
            canvas.drawText(r.first, MARGIN_X + 8f, y + 13f, textPaint)

            val cdf = r.second
            textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textPaint.color = Color.rgb(51, 65, 85)
            val avgStr = cdf?.let { String.format(Locale.US, "%.1f %s", it.avg, r.third) } ?: "-"
            val p50Str = cdf?.let { String.format(Locale.US, "%.1f %s", it.p50, r.third) } ?: "-"
            val p10Str = cdf?.let { String.format(Locale.US, "%.1f %s", it.p10, r.third) } ?: "-"
            val minMaxStr = cdf?.let { String.format(Locale.US, "%.0f / %.0f", it.min, it.max) } ?: "-"

            canvas.drawText(avgStr, MARGIN_X + 170f, y + 13f, textPaint)
            canvas.drawText(p50Str, MARGIN_X + 250f, y + 13f, textPaint)
            canvas.drawText(p10Str, MARGIN_X + 340f, y + 13f, textPaint)
            canvas.drawText(minMaxStr, MARGIN_X + 420f, y + 13f, textPaint)

            y += rowHeight
        }

        return y
    }

    private fun drawCoverageDistributionSection(
        canvas: Canvas,
        summary: PdfReportSummary,
        startY: Float
    ): Float {
        var y = startY
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(226, 232, 240)
            strokeWidth = 1f
            style = Paint.Style.STROKE
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 8f }

        // Stacked 5-Tier Bar(s)
        val barHeight = 12f
        fun drawStackedBar(label: String, pctProvider: (KmlTierStat) -> Double) {
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textPaint.color = Color.rgb(71, 85, 105)
            textPaint.textSize = 7.5f
            canvas.drawText(label, MARGIN_X, y + 9f, textPaint)

            val barLeft = MARGIN_X + 46f
            val barWidth = CONTENT_WIDTH - 46f
            var curX = barLeft
            summary.rsrpTiers.forEach { stat ->
                val w = (pctProvider(stat).toFloat() / 100f) * barWidth
                if (w > 0f) {
                    fillPaint.color = stat.argb
                    canvas.drawRect(curX, y, curX + w, y + barHeight, fillPaint)
                    curX += w
                }
            }
            canvas.drawRect(barLeft, y, barLeft + barWidth, y + barHeight, strokePaint)
            y += barHeight + 5f
        }

        drawStackedBar("SIM 1") { it.sim1Percent }
        if (summary.hasSim2) {
            drawStackedBar("SIM 2") { it.sim2Percent }
        }
        y += 3f

        // 5-Tier Comparison Table (Matches KMZ Legend 100%)
        val rowHeight = 17f
        fillPaint.color = Color.rgb(241, 245, 249)
        canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + rowHeight, fillPaint)
        canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + rowHeight, strokePaint)

        textPaint.color = Color.rgb(51, 65, 85)
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textPaint.textSize = 8f
        canvas.drawText("RSRP Tier (5-Level Standard)", MARGIN_X + 8f, y + 12f, textPaint)
        if (summary.hasSim2) {
            canvas.drawText(summary.sim1Label.take(20), MARGIN_X + 225f, y + 12f, textPaint)
            canvas.drawText((summary.sim2Label ?: "SIM 2").take(20), MARGIN_X + 345f, y + 12f, textPaint)
            canvas.drawText("Delta", MARGIN_X + 465f, y + 12f, textPaint)
        } else {
            canvas.drawText("Share (%)", MARGIN_X + 290f, y + 12f, textPaint)
            canvas.drawText("Sample Count", MARGIN_X + 410f, y + 12f, textPaint)
        }
        y += rowHeight

        summary.rsrpTiers.forEachIndexed { idx, stat ->
            fillPaint.color = if (idx % 2 == 0) Color.WHITE else Color.rgb(248, 250, 252)
            canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + rowHeight, fillPaint)
            canvas.drawRect(MARGIN_X, y, MARGIN_X + CONTENT_WIDTH, y + rowHeight, strokePaint)

            // Swatch square
            fillPaint.color = stat.argb
            canvas.drawRoundRect(RectF(MARGIN_X + 8f, y + 4f, MARGIN_X + 17f, y + 13f), 2f, 2f, fillPaint)

            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            textPaint.color = Color.rgb(15, 23, 42)
            textPaint.textSize = 8f
            canvas.drawText(stat.label, MARGIN_X + 23f, y + 11.5f, textPaint)

            textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            textPaint.color = Color.rgb(51, 65, 85)
            if (summary.hasSim2) {
                val s1Str = String.format(Locale.US, "%.1f%% (%d)", stat.sim1Percent, stat.sim1Count)
                val s2Str = String.format(Locale.US, "%.1f%% (%d)", stat.sim2Percent, stat.sim2Count)
                val delta = stat.sim1Percent - stat.sim2Percent
                val dStr = String.format(Locale.US, "%+.1f%%", delta)
                canvas.drawText(s1Str, MARGIN_X + 225f, y + 11.5f, textPaint)
                canvas.drawText(s2Str, MARGIN_X + 345f, y + 11.5f, textPaint)
                textPaint.color = if (delta >= 0) Color.rgb(16, 185, 129) else Color.rgb(239, 68, 68)
                canvas.drawText(dStr, MARGIN_X + 465f, y + 11.5f, textPaint)
            } else {
                canvas.drawText(String.format(Locale.US, "%.1f%%", stat.sim1Percent), MARGIN_X + 290f, y + 11.5f, textPaint)
                canvas.drawText("${stat.sim1Count} pts", MARGIN_X + 410f, y + 11.5f, textPaint)
            }
            y += rowHeight
        }

        return y
    }

    private fun drawRfEventSummaryStrip(
        canvas: Canvas,
        summary: PdfReportSummary,
        startY: Float
    ): Float {
        val cardH = 38f
        val gap = 10f
        val cardW = (CONTENT_WIDTH - gap) / 2f
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Left Card: Weak-Signal Hotspots (< -105 dBm)
        val leftRect = RectF(MARGIN_X, startY, MARGIN_X + cardW, startY + cardH)
        fillPaint.color = Color.rgb(254, 242, 242)
        strokePaint.color = Color.rgb(252, 165, 165)
        canvas.drawRoundRect(leftRect, 5f, 5f, fillPaint)
        canvas.drawRoundRect(leftRect, 5f, 5f, strokePaint)

        textPaint.color = Color.rgb(185, 28, 28)
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textPaint.textSize = 8f
        canvas.drawText("WEAK-SIGNAL HOTSPOTS (RSRP < -105 dBm)", leftRect.left + 10f, startY + 13f, textPaint)

        textPaint.color = Color.rgb(30, 41, 59)
        textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textPaint.textSize = 8f
        val s1Worst = summary.sim1WorstWeakRsrp?.let { " (min $it dBm)" } ?: ""
        val weakLine = if (summary.hasSim2) {
            val s2Worst = summary.sim2WorstWeakRsrp?.let { " ($it)" } ?: ""
            "SIM 1: ${summary.sim1WeakHotspots} zones$s1Worst | SIM 2: ${summary.sim2WeakHotspots}$s2Worst"
        } else {
            "SIM 1: ${summary.sim1WeakHotspots} weak zone(s)$s1Worst"
        }
        canvas.drawText(weakLine, leftRect.left + 10f, startY + 28f, textPaint)

        // Right Card: PCI Handover Events
        val rightRect = RectF(MARGIN_X + cardW + gap, startY, MARGIN_X + CONTENT_WIDTH, startY + cardH)
        fillPaint.color = Color.rgb(240, 249, 255)
        strokePaint.color = Color.rgb(125, 211, 252)
        canvas.drawRoundRect(rightRect, 5f, 5f, fillPaint)
        canvas.drawRoundRect(rightRect, 5f, 5f, strokePaint)

        textPaint.color = Color.rgb(3, 105, 161)
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textPaint.textSize = 8f
        canvas.drawText("PCI HANDOVER EVENTS (SERVING CELL TRANSITIONS)", rightRect.left + 10f, startY + 13f, textPaint)

        textPaint.color = Color.rgb(30, 41, 59)
        textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        textPaint.textSize = 8f
        val hoLine = if (summary.hasSim2) {
            "SIM 1: ${summary.sim1Handovers} handovers | SIM 2: ${summary.sim2Handovers} handovers"
        } else {
            "SIM 1: ${summary.sim1Handovers} serving-cell PCI handover(s)"
        }
        canvas.drawText(hoLine, rightRect.left + 10f, startY + 28f, textPaint)

        return startY + cardH
    }

    private fun renderRouteMapVector(canvas: Canvas, samples: List<com.drivetest.lte5g.model.DriveTestSample>, rect: RectF) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(11, 19, 41) }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }

        // Draw Map Box
        canvas.drawRoundRect(rect, 8f, 8f, bgPaint)
        canvas.drawRoundRect(rect, 8f, 8f, strokePaint)

        if (samples.isEmpty()) return

        // Compute Bounding Box
        var minLat = Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var minLon = Double.MAX_VALUE
        var maxLon = -Double.MAX_VALUE

        samples.forEach { s ->
            if (s.latitude < minLat) minLat = s.latitude
            if (s.latitude > maxLat) maxLat = s.latitude
            if (s.longitude < minLon) minLon = s.longitude
            if (s.longitude > maxLon) maxLon = s.longitude
        }

        val dLat = (maxLat - minLat).coerceAtLeast(0.0005)
        val dLon = (maxLon - minLon).coerceAtLeast(0.0005)

        val padX = 24f
        val padY = 20f
        val plotW = rect.width() - (padX * 2)
        val plotH = rect.height() - (padY * 2)

        // Draw coordinate grid lines
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(30, 41, 59)
            pathEffect = DashPathEffect(floatArrayOf(4f, 4f), 0f)
            strokeWidth = 1f
            style = Paint.Style.STROKE
        }
        canvas.drawLine(rect.left, rect.centerY(), rect.right, rect.centerY(), gridPaint)
        canvas.drawLine(rect.centerX(), rect.top, rect.centerX(), rect.bottom, gridPaint)

        // Draw Route Polyline
        val trackPath = Path()
        val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG)

        samples.forEachIndexed { i, s ->
            val px = rect.left + padX + (((s.longitude - minLon) / dLon).toFloat() * plotW)
            val py = rect.bottom - padY - (((s.latitude - minLat) / dLat).toFloat() * plotH)

            if (i == 0) trackPath.moveTo(px, py) else trackPath.lineTo(px, py)
        }

        val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(100, 116, 139)
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            strokeCap = Paint.Cap.ROUND
            alpha = 150
        }
        canvas.drawPath(trackPath, linePaint)

        // Plot colored survey points
        samples.forEach { s ->
            val px = rect.left + padX + (((s.longitude - minLon) / dLon).toFloat() * plotW)
            val py = rect.bottom - padY - (((s.latitude - minLat) / dLat).toFloat() * plotH)
            val rsrp = s.metrics.nr?.ssRsrp ?: s.metrics.lte?.rsrp ?: -120

            pointPaint.color = getTierColor(rsrp)
            canvas.drawCircle(px, py, 2.8f, pointPaint)
        }

        // START & END Markers
        val s0 = samples.first()
        val sEnd = samples.last()
        val startX = rect.left + padX + (((s0.longitude - minLon) / dLon).toFloat() * plotW)
        val startY = rect.bottom - padY - (((s0.latitude - minLat) / dLat).toFloat() * plotH)
        val endX = rect.left + padX + (((sEnd.longitude - minLon) / dLon).toFloat() * plotW)
        val endY = rect.bottom - padY - (((sEnd.latitude - minLat) / dLat).toFloat() * plotH)

        // Start circle (Green)
        pointPaint.color = Color.rgb(34, 197, 94)
        canvas.drawCircle(startX, startY, 5f, pointPaint)
        // End circle (Red)
        pointPaint.color = Color.rgb(239, 68, 68)
        canvas.drawCircle(endX, endY, 5f, pointPaint)

        // Map Legend Bottom Left
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(148, 163, 184)
            textSize = 7.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        canvas.drawText("● Start (Green)  ● End (Red)  | GPS Points: ${samples.size}", rect.left + 10f, rect.bottom - 6f, textPaint)
    }

    private fun renderCdfCanvas(canvas: Canvas, cdf: com.drivetest.lte5g.data.analytics.CdfDistribution, rect: RectF) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(15, 23, 42) }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(51, 65, 85)
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        canvas.drawRoundRect(rect, 6f, 6f, bgPaint)
        canvas.drawRoundRect(rect, 6f, 6f, borderPaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 8.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("CDF Curve: RSRP (dBm)", rect.left + 8f, rect.top + 14f, textPaint)

        val plotL = rect.left + 16f
        val plotR = rect.right - 14f
        val plotT = rect.top + 24f
        val plotB = rect.bottom - 16f
        val w = plotR - plotL
        val h = plotB - plotT

        val minV = cdf.min.toFloat()
        val maxV = cdf.max.toFloat()
        val range = (maxV - minV).coerceAtLeast(1f)

        // Grid lines (50%)
        val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(51, 65, 85)
            strokeWidth = 0.75f
            pathEffect = DashPathEffect(floatArrayOf(3f, 3f), 0f)
        }
        canvas.drawLine(plotL, plotT + (h * 0.5f), plotR, plotT + (h * 0.5f), gridPaint)

        // CDF Path
        val path = Path()
        var isFirst = true
        cdf.points.forEach { (v, pct) ->
            val px = plotL + (((v.toFloat() - minV) / range) * w)
            val py = plotB - ((pct.toFloat() / 100f) * h)
            if (isFirst) {
                path.moveTo(px, py)
                isFirst = false
            } else {
                path.lineTo(px, py)
            }
        }

        val curvePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(6, 182, 212) // Cyan 500
            style = Paint.Style.STROKE
            strokeWidth = 2f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawPath(path, curvePaint)

        // P50 Dot
        val p50X = plotL + (((cdf.p50.toFloat() - minV) / range) * w)
        val p50Y = plotB - (0.5f * h)
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(56, 189, 248) }
        canvas.drawCircle(p50X, p50Y, 3.5f, dotPaint)

        textPaint.textSize = 7f
        textPaint.color = Color.rgb(148, 163, 184)
        canvas.drawText("P50: ${String.format(Locale.US, "%.0f dBm", cdf.p50)}", p50X - 18f, p50Y - 6f, textPaint)
        canvas.drawText("${String.format(Locale.US, "%.0f", cdf.min)}", plotL, rect.bottom - 4f, textPaint)
        canvas.drawText("${String.format(Locale.US, "%.0f dBm", cdf.max)}", plotR - 26f, rect.bottom - 4f, textPaint)
    }

    private fun renderDefectsTable(canvas: Canvas, analytics: RfSessionAnalytics, rect: RectF) {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(248, 250, 252) }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(226, 232, 240)
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        canvas.drawRoundRect(rect, 6f, 6f, fillPaint)
        canvas.drawRoundRect(rect, 6f, 6f, strokePaint)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(15, 23, 42)
            textSize = 8.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("Top Critical Defects & Weak Spots", rect.left + 8f, rect.top + 14f, textPaint)

        val topProblems = analytics.problemAreas.take(4)
        var rowY = rect.top + 28f

        if (topProblems.isEmpty()) {
            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            textPaint.color = Color.rgb(100, 116, 139)
            textPaint.textSize = 8f
            canvas.drawText("ไม่พบจุดสัญญาณวิกฤต (Coverage Holes / Interference)", rect.left + 8f, rowY + 20f, textPaint)
            return
        }

        topProblems.forEachIndexed { i, p ->
            val dotColor = if (p.type == RfProblemType.COVERAGE_HOLE) Color.rgb(239, 68, 68) else Color.rgb(234, 179, 8)
            val pPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = dotColor }
            canvas.drawCircle(rect.left + 12f, rowY + 5f, 3.5f, pPaint)

            textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textPaint.color = Color.rgb(15, 23, 42)
            textPaint.textSize = 7.5f
            val label = "#${i + 1} ${p.type.name} · ${timeOnlyFormat.format(Date(p.timestamp))}"
            canvas.drawText(label, rect.left + 22f, rowY + 5f, textPaint)

            textPaint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
            textPaint.color = Color.rgb(71, 85, 105)
            textPaint.textSize = 7f
            val coords = String.format(Locale.US, "GPS: %.4f, %.4f", p.latitude, p.longitude)
            canvas.drawText(coords, rect.left + 22f, rowY + 14f, textPaint)

            rowY += 20f
        }
    }

    private fun drawFooter(canvas: Canvas, pageNum: Int, totalPages: Int) {
        val y = PAGE_HEIGHT - 22f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(148, 163, 184)
            textSize = 7.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        canvas.drawText("Confidential — Generated by Drive Test LTE/5G v${com.drivetest.lte5g.BuildConfig.VERSION_NAME} Android Native", MARGIN_X, y, paint)

        val pageStr = "Page $pageNum of $totalPages"
        val pw = paint.measureText(pageStr)
        canvas.drawText(pageStr, MARGIN_X + CONTENT_WIDTH - pw, y, paint)
    }

    private fun drawMultilineText(canvas: Canvas, text: String, x: Float, startY: Float, maxWidth: Float, maxLines: Int, paint: Paint) {
        val words = text.replace("\n", " \n ").split(Regex("\\s+"))
        var line = ""
        var currentY = startY
        var linesDrawn = 0
        val lineHeight = paint.textSize * 1.4f

        for (word in words) {
            if (linesDrawn >= maxLines) break

            if (word == "\n") {
                canvas.drawText(line, x, currentY, paint)
                line = ""
                currentY += lineHeight
                linesDrawn++
                continue
            }

            val testLine = if (line.isEmpty()) word else "$line $word"
            val width = paint.measureText(testLine)

            if (width > maxWidth) {
                canvas.drawText(line, x, currentY, paint)
                line = word
                currentY += lineHeight
                linesDrawn++
            } else {
                line = testLine
            }
        }

        if (line.isNotEmpty() && linesDrawn < maxLines) {
            canvas.drawText(line, x, currentY, paint)
        }
    }

    private fun getTierColor(rsrp: Int): Int {
        return when {
            rsrp >= -85 -> Color.rgb(16, 185, 129)
            rsrp >= -95 -> Color.rgb(34, 197, 94)
            rsrp >= -105 -> Color.rgb(234, 179, 8)
            rsrp >= -115 -> Color.rgb(249, 115, 22)
            else -> Color.rgb(239, 68, 68)
        }
    }

    private fun formatDuration(seconds: Long): String {
        val hrs = seconds / 3600
        val mins = (seconds % 3600) / 60
        val secs = seconds % 60
        return if (hrs > 0) String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
        else String.format(Locale.US, "%02d:%02d", mins, secs)
    }
}
