package com.drivetest.lte5g.export

import com.drivetest.lte5g.model.CellMetrics
import com.drivetest.lte5g.model.DriveTestSample
import com.drivetest.lte5g.ui.map.RouteColorMode
import com.drivetest.lte5g.ui.map.legendKeyFor
import java.io.BufferedOutputStream
import java.io.OutputStream
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object KmlExporter {

    private val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
    private val displayFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault())

    // Both SIM 1 and SIM 2 use the standard RSRP signal-quality palette (green -> red)
    private val SIM1_KML_COLORS = listOf("ff81b910", "ff5ec522", "ff08b3ea", "ff1673f9", "ff4444ef")
    private val SIM2_KML_COLORS = SIM1_KML_COLORS

    private const val SIM1_LINE_WIDTH = 6
    // Wider stroke drawn underneath SIM 1 so both tracks stay visible on the same GPS geometry
    private const val SIM2_LINE_WIDTH = 14

    const val LEGEND_ENTRY_PATH = "files/rsrp_legend.png"

    fun exportKmz(
        samples: List<DriveTestSample>,
        outputStream: OutputStream,
        options: KmlExportOptions = KmlExportOptions()
    ) {
        val hasSim2 = samples.any { it.metricsSim2 != null }
        val sim1Label = simLayerLabel(samples, 1)
        val sim2Label = if (hasSim2) simLayerLabel(samples, 2) else null
        val tierStats = KmlAnalytics.computeTierStats(samples, options.colorMode, hasSim2)
        val legend = KmlLegendRenderer.render(
            sim1Label = sim1Label,
            sim2Label = sim2Label,
            hasSim2 = hasSim2,
            mode = options.colorMode,
            tierStats = tierStats
        )

        val zipOut = ZipOutputStream(BufferedOutputStream(outputStream))
        val entry = ZipEntry("doc.kml")
        zipOut.putNextEntry(entry)
        exportKml(
            samples = samples,
            outputStream = zipOut,
            includeLegendOverlay = true,
            legendWidth = legend.logicalWidth,
            legendHeight = legend.logicalHeight,
            options = options,
            precomputedTierStats = tierStats
        )
        zipOut.closeEntry()

        zipOut.putNextEntry(ZipEntry(LEGEND_ENTRY_PATH))
        zipOut.write(legend.pngBytes)
        zipOut.closeEntry()

        zipOut.finish()
        zipOut.flush()
    }

    fun exportKml(
        samples: List<DriveTestSample>,
        outputStream: OutputStream,
        includeLegendOverlay: Boolean = false,
        legendWidth: Int = KmlLegendRenderer.dimensionsFor(samples.any { it.metricsSim2 != null }).first,
        legendHeight: Int = KmlLegendRenderer.dimensionsFor(samples.any { it.metricsSim2 != null }).second,
        options: KmlExportOptions = KmlExportOptions(),
        precomputedTierStats: List<KmlTierStat>? = null
    ) {
        val writer = outputStream.bufferedWriter(Charsets.UTF_8)
        val hasSim2 = samples.any { it.metricsSim2 != null }
        val tierStats = precomputedTierStats
            ?: KmlAnalytics.computeTierStats(samples, options.colorMode, hasSim2)

        writer.write(kmlHeader(hasSim2, options))

        if (includeLegendOverlay) {
            writeLegendOverlay(
                writer = writer,
                sim1Label = simLayerLabel(samples, 1),
                sim2Label = if (hasSim2) simLayerLabel(samples, 2) else null,
                hasSim2 = hasSim2,
                width = legendWidth,
                height = legendHeight,
                mode = options.colorMode,
                tierStats = tierStats
            )
        }

        // GPS-level Start & End markers (shared coordinates, drawn once)
        writeTripMarkers(writer, samples)

        // Optional Cell Site Sectors & Serving Cell Links (Overshoot / Swap Sector detection)
        if (options.cellSites.isNotEmpty()) {
            val linkAnalysis = if (options.includeServingLines) {
                CellSiteOverlay.analyzeServingLinks(samples, options.cellSites)
            } else {
                null
            }
            CellSiteOverlay.writeCellSiteLayers(writer, options.cellSites, linkAnalysis)
        }

        // SIM 2 layers are written first (wider stroke) so SIM 1 sits on top without hiding them
        if (hasSim2) {
            writeSimLayers(
                writer = writer,
                samples = samples,
                simIndex = 2,
                layerLabel = simLayerLabel(samples, 2),
                options = options,
                tierStats = tierStats
            )
        }
        writeSimLayers(
            writer = writer,
            samples = samples,
            simIndex = 1,
            layerLabel = simLayerLabel(samples, 1),
            options = options,
            tierStats = tierStats
        )

        writer.write("""
</Document>
</kml>""")
        writer.flush()
    }

    // ------------------------------------------------------------------
    // Document header & styles
    // ------------------------------------------------------------------

    private fun kmlHeader(hasSim2: Boolean, options: KmlExportOptions): String = buildString {
        val palette = KmlAnalytics.paletteFor(options.colorMode)
        append(
            """<?xml version="1.0" encoding="UTF-8"?>
<kml xmlns="http://www.opengis.net/kml/2.2">
<Document>
    <name>Drive Test Route (${options.colorMode.label})</name>
    <description>Recorded via Android Drive Test LTE/5G · Mode: ${options.colorMode.legendTitle}${if (hasSim2) " · Dual-SIM Benchmark" else ""}</description>

    <!-- SIM 1 route styles (${options.colorMode.label} - aabbggrr format) -->
"""
        )
        palette.forEach { spec ->
            append("\n    <Style id=\"line_tier${spec.key}\"><LineStyle><color>${spec.kmlColor}</color><width>$SIM1_LINE_WIDTH</width></LineStyle></Style>")
        }
        append("\n\n    <!-- SIM 1 survey point styles -->")
        palette.forEach { spec ->
            append(pointStyleXml("point_tier${spec.key}", spec.kmlColor))
        }

        if (hasSim2) {
            append("\n\n    <!-- SIM 2 route styles (unified palette, wider halo stroke) -->")
            palette.forEach { spec ->
                append("\n    <Style id=\"line_s2_tier${spec.key}\"><LineStyle><color>${spec.kmlColor}</color><width>$SIM2_LINE_WIDTH</width></LineStyle></Style>")
            }
            append("\n\n    <!-- SIM 2 survey point styles -->")
            palette.forEach { spec ->
                append(pointStyleXml("point_s2_tier${spec.key}", spec.kmlColor))
            }
        }

        append(
            """

    <!-- Start, End & RF Event Pin Markers -->
    <Style id="marker_start">
        <IconStyle>
            <scale>1.1</scale>
            <Icon><href>http://maps.google.com/mapfiles/kml/paddle/grn-circle.png</href></Icon>
        </IconStyle>
    </Style>
    <Style id="marker_end">
        <IconStyle>
            <scale>1.1</scale>
            <Icon><href>http://maps.google.com/mapfiles/kml/paddle/red-circle.png</href></Icon>
        </IconStyle>
    </Style>
    <Style id="marker_weak_signal">
        <IconStyle>
            <color>ff4444ef</color>
            <scale>0.95</scale>
            <Icon><href>http://maps.google.com/mapfiles/kml/shapes/caution.png</href></Icon>
        </IconStyle>
        <LabelStyle><scale>0.75</scale></LabelStyle>
        <BalloonStyle><text><![CDATA[$[description]]]></text></BalloonStyle>
    </Style>
    <Style id="marker_handover">
        <IconStyle>
            <color>fff8bd38</color>
            <scale>0.85</scale>
            <Icon><href>http://maps.google.com/mapfiles/kml/shapes/placemark_square.png</href></Icon>
        </IconStyle>
        <LabelStyle><scale>0.75</scale></LabelStyle>
        <BalloonStyle><text><![CDATA[$[description]]]></text></BalloonStyle>
    </Style>
"""
        )
        if (options.cellSites.isNotEmpty()) {
            append(CellSiteOverlay.kmlStylesXml())
        }
    }

    private fun pointStyleXml(id: String, kmlColor: String): String = """

    <Style id="$id">
        <IconStyle>
            <color>$kmlColor</color>
            <scale>0.6</scale>
            <Icon><href>http://maps.google.com/mapfiles/kml/shapes/placemark_circle.png</href></Icon>
        </IconStyle>
        <LabelStyle><scale>0</scale></LabelStyle>
        <BalloonStyle><text><![CDATA[$[description]]]></text></BalloonStyle>
    </Style>"""

    // ------------------------------------------------------------------
    // RSRP Legend ScreenOverlay
    // ------------------------------------------------------------------

    private fun writeLegendOverlay(
        writer: Writer,
        sim1Label: String,
        sim2Label: String?,
        hasSim2: Boolean,
        width: Int,
        height: Int,
        mode: RouteColorMode,
        tierStats: List<KmlTierStat>
    ) {
        val rowsHtml = tierStats.joinToString("") { stat ->
            val safeLabel = escapeHtml(stat.label)
            val p1 = String.format(Locale.US, "%.1f%% (%d)", stat.sim1Percent, stat.sim1Count)
            val sim2Col = if (hasSim2) {
                val p2 = String.format(Locale.US, "%.1f%% (%d)", stat.sim2Percent, stat.sim2Count)
                "<td style=\"text-align:right;\">$p2</td>"
            } else {
                ""
            }
            "<tr><td style=\"text-align:center;\"><span style=\"display:inline-block;width:12px;height:12px;background:${stat.htmlHex};border-radius:2px;\"></span></td><td>$safeLabel</td><td style=\"text-align:right;\">$p1</td>$sim2Col</tr>"
        }
        val pctHeaders = if (hasSim2) "<th>SIM 1</th><th>SIM 2</th>" else "<th>Share</th>"
        val subtitle = escapeHtml(if (hasSim2) "$sim1Label | ${sim2Label ?: "SIM 2"}" else sim1Label)
        val legendName = if (mode == RouteColorMode.RSRP) "RSRP Signal Legend" else "${mode.label} Signal Legend"

        writer.write("""
    <ScreenOverlay>
        <name>$legendName</name>
        <description><![CDATA[
            <div style="font-family:Arial,sans-serif; color:#0f172a;">
                <b>${escapeHtml(mode.legendTitle)}</b><br/>
                <span style="font-size:11px; color:#475569;">$subtitle</span>
                <table border="1" cellpadding="4" cellspacing="0" style="border-collapse:collapse; margin-top:6px; font-size:12px;">
                    <tr><th>Color</th><th>Range</th>$pctHeaders</tr>
                    $rowsHtml
                </table>
            </div>
        ]]></description>
        <Icon>
            <href>$LEGEND_ENTRY_PATH</href>
        </Icon>
        <overlayXY x="0" y="0" xunits="fraction" yunits="fraction"/>
        <screenXY x="16" y="44" xunits="pixels" yunits="pixels"/>
        <rotationXY x="0" y="0" xunits="fraction" yunits="fraction"/>
        <size x="$width" y="$height" xunits="pixels" yunits="pixels"/>
    </ScreenOverlay>
""")
    }

    // ------------------------------------------------------------------
    // Trip markers
    // ------------------------------------------------------------------

    private fun writeTripMarkers(writer: Writer, samples: List<DriveTestSample>) {
        if (samples.isEmpty()) return

        val first = samples.first()
        val startTimeStr = displayFormat.format(Date(first.timestamp))
        writer.write("""
    <Folder>
        <name>Trip Markers</name>
        <Placemark>
            <name>🚩 START: $startTimeStr</name>
            <styleUrl>#marker_start</styleUrl>
            <Point><coordinates>${first.longitude},${first.latitude},${first.altitude}</coordinates></Point>
        </Placemark>""")

        if (samples.size >= 2) {
            val last = samples.last()
            val endTimeStr = displayFormat.format(Date(last.timestamp))
            writer.write("""
        <Placemark>
            <name>🏁 END: $endTimeStr</name>
            <styleUrl>#marker_end</styleUrl>
            <Point><coordinates>${last.longitude},${last.latitude},${last.altitude}</coordinates></Point>
        </Placemark>""")
        }

        writer.write("""
    </Folder>
""")
    }

    // ------------------------------------------------------------------
    // Per-SIM layers
    // ------------------------------------------------------------------

    private fun writeSimLayers(
        writer: Writer,
        samples: List<DriveTestSample>,
        simIndex: Int,
        layerLabel: String,
        options: KmlExportOptions,
        tierStats: List<KmlTierStat>
    ) {
        val weakHotspots = if (options.includeWeakSignalLayer) {
            KmlAnalytics.detectWeakHotspots(samples, simIndex, options.weakSignalThresholdDbm)
        } else {
            emptyList()
        }
        val handovers = if (options.includeHandoverLayer) {
            KmlAnalytics.detectHandovers(samples, simIndex)
        } else {
            emptyList()
        }
        val summary = KmlAnalytics.computeSimSummary(
            samples = samples,
            simIndex = simIndex,
            label = layerLabel,
            weakHotspotCount = weakHotspots.size,
            handoverCount = handovers.size
        )

        writer.write("""
    <Folder>
        <name>$layerLabel</name>
        <description><![CDATA[${buildSimSummaryHtml(summary, options.colorMode, tierStats)}]]></description>
""")

        // Route Track (Color-Coded Polylines)
        writer.write("""
        <Folder>
            <name>$layerLabel · Route Track</name>
""")
        writeRouteSegments(writer, samples, simIndex, options.colorMode)
        writer.write("""
        </Folder>
""")

        // Survey Points (Metric Dots)
        writer.write("""
        <Folder>
            <name>$layerLabel · Survey Points</name>
""")
        writeSurveyPoints(writer, samples, simIndex, options.colorMode)
        writer.write("""
        </Folder>
""")

        // Weak-Signal Hotspots (RSRP < threshold)
        if (options.includeWeakSignalLayer && weakHotspots.isNotEmpty()) {
            val vis = if (options.eventLayersVisibleByDefault) 1 else 0
            writer.write("""
        <Folder>
            <name>$layerLabel · Weak-Signal Hotspots (&lt; ${options.weakSignalThresholdDbm} dBm)</name>
            <visibility>$vis</visibility>
""")
            writeWeakHotspots(writer, simIndex, weakHotspots, vis)
            writer.write("""
        </Folder>
""")
        }

        // PCI Handover Events
        if (options.includeHandoverLayer && handovers.isNotEmpty()) {
            val vis = if (options.eventLayersVisibleByDefault) 1 else 0
            writer.write("""
        <Folder>
            <name>$layerLabel · PCI Handover Events (${handovers.size})</name>
            <visibility>$vis</visibility>
""")
            writeHandoverEvents(writer, simIndex, handovers, vis)
            writer.write("""
        </Folder>
""")
        }

        writer.write("""
    </Folder>
""")
    }

    private fun buildSimSummaryHtml(
        summary: KmlSimSummary,
        mode: RouteColorMode,
        tierStats: List<KmlTierStat>
    ): String {
        val avgRsrpStr = summary.avgRsrp?.let { String.format(Locale.US, "%.1f dBm", it) } ?: "N/A"
        val avgSinrStr = summary.avgSinr?.let { String.format(Locale.US, "%.1f dB", it) } ?: "N/A"
        val rows = tierStats.joinToString("") { stat ->
            val count = if (summary.simIndex == 2) stat.sim2Count else stat.sim1Count
            val pct = if (summary.simIndex == 2) stat.sim2Percent else stat.sim1Percent
            "<tr><td style=\"text-align:center;\"><span style=\"display:inline-block;width:10px;height:10px;background:${stat.htmlHex};border-radius:2px;\"></span></td><td>${escapeHtml(stat.label)}</td><td style=\"text-align:right;\">${String.format(Locale.US, "%.1f%%", pct)} ($count)</td></tr>"
        }
        return """
            <div style="font-family:Arial,sans-serif; min-width:250px; color:#0f172a;">
                <b>${escapeHtml(summary.label)} — ${escapeHtml(mode.legendTitle)}</b><br/>
                <span style="font-size:11px; color:#475569;">Samples: ${summary.sampleCount} · Avg RSRP: $avgRsrpStr · Avg SINR: $avgSinrStr · Weak Zones: ${summary.weakHotspotCount} · Handovers: ${summary.handoverCount}</span>
                <table border="1" cellpadding="4" cellspacing="0" style="border-collapse:collapse; width:100%; margin-top:6px; font-size:12px;">
                    <tr><th>Color</th><th>Range</th><th>Share</th></tr>
                    $rows
                </table>
            </div>
        """.trimIndent()
    }

    private fun writeRouteSegments(
        writer: Writer,
        samples: List<DriveTestSample>,
        simIndex: Int,
        colorMode: RouteColorMode
    ) {
        val defaultKey = KmlAnalytics.paletteFor(colorMode).last().key
        for (i in 0 until samples.size - 1) {
            val p1 = samples[i]
            val p2 = samples[i + 1]
            val m1 = metricsFor(p1, simIndex) ?: continue
            val m2 = metricsFor(p2, simIndex) ?: continue
            val rsrp = rsrpOf(m1) ?: rsrpOf(m2) ?: -120
            val styleKey = legendKeyFor(p1, colorMode, simIndex)
                ?: legendKeyFor(p2, colorMode, simIndex)
                ?: defaultKey

            writer.write("""
        <Placemark>
            <name>SIM $simIndex Segment #$i (${rsrp} dBm)</name>
            <styleUrl>#${lineStyleId(simIndex, styleKey)}</styleUrl>
            <LineString>
                <tessellate>1</tessellate>
                <altitudeMode>clampToGround</altitudeMode>
                <coordinates>
                    ${p1.longitude},${p1.latitude},${p1.altitude}
                    ${p2.longitude},${p2.latitude},${p2.altitude}
                </coordinates>
            </LineString>
        </Placemark>""")
        }
    }

    private fun writeSurveyPoints(
        writer: Writer,
        samples: List<DriveTestSample>,
        simIndex: Int,
        colorMode: RouteColorMode
    ) {
        val defaultKey = KmlAnalytics.paletteFor(colorMode).last().key
        for (sample in samples) {
            val metrics = metricsFor(sample, simIndex) ?: continue
            val isNr = metrics.nr != null
            val rat = when {
                isNr -> if (metrics.nr.isNsa) "5G NSA" else "5G SA"
                metrics.lte != null -> "LTE"
                else -> "Unknown"
            }
            val operatorName = metrics.operatorAlpha ?: ""
            val simName = metrics.simDisplayName ?: sample.simDisplayName ?: "SIM $simIndex"
            val pci = metrics.nr?.pci ?: metrics.lte?.pci ?: 0
            val arfcn = metrics.nr?.nrArfcn ?: metrics.lte?.earfcn ?: 0
            val band = metrics.nr?.band ?: metrics.lte?.band ?: 0
            val rsrp = metrics.nr?.ssRsrp ?: metrics.lte?.rsrp ?: -140
            val rsrq = metrics.nr?.ssRsrq ?: metrics.lte?.rsrq ?: -30
            val sinr = metrics.nr?.ssSinr ?: metrics.lte?.rssnr ?: -20.0
            val timeUtc = dateFormat.format(Date(sample.timestamp))
            val timeDisplay = displayFormat.format(Date(sample.timestamp))
            val styleKey = legendKeyFor(sample, colorMode, simIndex) ?: defaultKey
            val rsrpColorHex = colorHexFor(simIndex, rsrp)

            // Single-SIM balloons stay as before; dual-SIM balloons compare the other slot inline
            val counterpartRow = if (simIndex == 1) sim2ComparisonRow(sample) else ""
            val qosRow = sample.qos?.let { q ->
                val parts = mutableListOf<String>()
                q.downloadMbps?.let { parts.add("DL ${String.format(Locale.US, "%.1f", it)} Mbps") }
                q.uploadMbps?.let { parts.add("UL ${String.format(Locale.US, "%.1f", it)} Mbps") }
                q.pingMs?.let { parts.add("Ping ${String.format(Locale.US, "%.1f", it)} ms") }
                q.jitterMs?.let { parts.add("Jitter ${String.format(Locale.US, "%.1f", it)} ms") }
                q.packetLossPct?.let { parts.add("Loss ${String.format(Locale.US, "%.1f", it)}%") }
                if (parts.isNotEmpty()) {
                    "<tr bgcolor=\"#ecfeff\"><td><b>Active QoS</b></td><td>${escapeHtml(parts.joinToString(" · "))}</td></tr>"
                } else ""
            } ?: ""
            val qosExtendedData = sample.qos?.let { q ->
                buildString {
                    q.pingMs?.let { append("\n                <Data name=\"QoS_Ping_ms\"><value>$it</value></Data>") }
                    q.jitterMs?.let { append("\n                <Data name=\"QoS_Jitter_ms\"><value>$it</value></Data>") }
                    q.packetLossPct?.let { append("\n                <Data name=\"QoS_Loss_pct\"><value>$it</value></Data>") }
                    q.downloadMbps?.let { append("\n                <Data name=\"QoS_DL_Mbps\"><value>$it</value></Data>") }
                    q.uploadMbps?.let { append("\n                <Data name=\"QoS_UL_Mbps\"><value>$it</value></Data>") }
                }
            } ?: ""

            writer.write("""
        <Placemark>
            <name>SIM $simIndex · $rat PCI:$pci (${rsrp}dBm)</name>
            <styleUrl>#${pointStyleId(simIndex, styleKey)}</styleUrl>
            <description><![CDATA[
                <div style="font-family:Arial,sans-serif; min-width:240px; color:#0f172a;">
                    <div style="background-color:${if (simIndex == 2) "#312e81" else "#1e293b"}; color:white; padding:8px 12px; border-radius:6px 6px 0 0;">
                        <h4 style="margin:0; font-size:14px;"><b>$simName — $rat RF Signal Metrics</b></h4>
                        <span style="font-size:11px; color:#94a3b8;">$timeDisplay${if (operatorName.isNotBlank()) " · $operatorName" else ""}</span>
                    </div>
                    <table border="1" cellpadding="6" cellspacing="0" style="border-collapse:collapse; width:100%; font-size:12px; border-color:#e2e8f0;">
                        <tr bgcolor="#f8fafc"><td><b>RSRP (Signal)</b></td><td><b style="color:$rsrpColorHex; font-size:13px;">$rsrp dBm</b></td></tr>
                        <tr><td><b>RSRQ (Quality)</b></td><td>$rsrq dB</td></tr>
                        <tr bgcolor="#f8fafc"><td><b>SINR (Noise Ratio)</b></td><td>$sinr dB</td></tr>
                        <tr><td><b>Band / ARFCN</b></td><td>${if (band > 0) "B$band" else "N/A"} / $arfcn</td></tr>
                        <tr bgcolor="#f8fafc"><td><b>Serving Cell PCI</b></td><td>$pci</td></tr>
                        $counterpartRow
                        $qosRow
                        <tr><td><b>Vehicle Speed</b></td><td>${String.format(Locale.US, "%.1f", sample.speedKmh)} km/h</td></tr>
                        <tr bgcolor="#f8fafc"><td><b>GPS Accuracy</b></td><td>±${String.format(Locale.US, "%.1f", sample.accuracyMeters)} m</td></tr>
                        <tr><td><b>Measurement Cadence</b></td><td>${sample.cadence.label}</td></tr>
                    </table>
                </div>
            ]]></description>
            <TimeStamp><when>$timeUtc</when></TimeStamp>
            <Point>
                <coordinates>${sample.longitude},${sample.latitude},${sample.altitude}</coordinates>
            </Point>
            <ExtendedData>
                <Data name="SIM_Slot"><value>SIM $simIndex</value></Data>
                <Data name="SIM_Name"><value>$simName</value></Data>
                <Data name="RAT"><value>$rat</value></Data>
                <Data name="PCI"><value>$pci</value></Data>
                <Data name="ARFCN"><value>$arfcn</value></Data>
                <Data name="Band"><value>$band</value></Data>
                <Data name="RSRP_dBm"><value>$rsrp</value></Data>
                <Data name="RSRQ_dB"><value>$rsrq</value></Data>
                <Data name="SINR_dB"><value>$sinr</value></Data>
                <Data name="Speed_kmh"><value>${sample.speedKmh}</value></Data>
                <Data name="Accuracy_m"><value>${sample.accuracyMeters}</value></Data>
                <Data name="Cadence_s"><value>${sample.cadence.intervalMs / 1000}</value></Data>$qosExtendedData
            </ExtendedData>
        </Placemark>""")
        }
    }

    private fun writeWeakHotspots(
        writer: Writer,
        simIndex: Int,
        hotspots: List<KmlWeakHotspot>,
        visibility: Int
    ) {
        hotspots.forEachIndexed { idx, spot ->
            val s = spot.worstSample
            val metrics = metricsFor(s, simIndex)
            val pci = metrics?.nr?.pci ?: metrics?.lte?.pci ?: 0
            val sinr = metrics?.nr?.ssSinr ?: metrics?.lte?.rssnr
            val durationSec = ((spot.endTimestamp - spot.startTimestamp).coerceAtLeast(0L)) / 1000L
            val timeDisplay = displayFormat.format(Date(s.timestamp))
            val timeUtc = dateFormat.format(Date(s.timestamp))

            writer.write("""
        <Placemark>
            <name>Weak #${idx + 1}: ${spot.worstRsrp} dBm (${spot.sampleCount} pts)</name>
            <visibility>$visibility</visibility>
            <styleUrl>#marker_weak_signal</styleUrl>
            <description><![CDATA[
                <div style="font-family:Arial,sans-serif; min-width:220px; color:#0f172a;">
                    <div style="background:#7f1d1d; color:#fff; padding:6px 10px;"><b>SIM $simIndex · Weak-Signal Hotspot</b></div>
                    <table border="1" cellpadding="5" cellspacing="0" style="border-collapse:collapse; width:100%; font-size:12px;">
                        <tr><td><b>Worst RSRP</b></td><td><b style="color:#ef4444;">${spot.worstRsrp} dBm</b></td></tr>
                        <tr><td><b>SINR</b></td><td>${sinr?.let { String.format(Locale.US, "%.1f dB", it) } ?: "N/A"}</td></tr>
                        <tr><td><b>Serving PCI</b></td><td>$pci</td></tr>
                        <tr><td><b>Weak Samples</b></td><td>${spot.sampleCount} pts (${durationSec}s)</td></tr>
                        <tr><td><b>Time</b></td><td>$timeDisplay</td></tr>
                    </table>
                </div>
            ]]></description>
            <TimeStamp><when>$timeUtc</when></TimeStamp>
            <Point><coordinates>${s.longitude},${s.latitude},${s.altitude}</coordinates></Point>
        </Placemark>""")
        }
    }

    private fun writeHandoverEvents(
        writer: Writer,
        simIndex: Int,
        events: List<KmlHandoverEvent>,
        visibility: Int
    ) {
        events.forEachIndexed { idx, ev ->
            val s = ev.sample
            val timeDisplay = displayFormat.format(Date(s.timestamp))
            val timeUtc = dateFormat.format(Date(s.timestamp))
            val rsrpFlow = "${ev.fromRsrp?.let { "$it dBm" } ?: "N/A"} → ${ev.toRsrp?.let { "$it dBm" } ?: "N/A"}"
            val bandFlow = "${ev.fromRat}${if (ev.fromBand > 0) " B${ev.fromBand}" else ""} → ${ev.toRat}${if (ev.toBand > 0) " B${ev.toBand}" else ""}"

            writer.write("""
        <Placemark>
            <name>HO #${idx + 1}: PCI ${ev.fromPci} → ${ev.toPci}</name>
            <visibility>$visibility</visibility>
            <styleUrl>#marker_handover</styleUrl>
            <description><![CDATA[
                <div style="font-family:Arial,sans-serif; min-width:220px; color:#0f172a;">
                    <div style="background:#0c4a6e; color:#fff; padding:6px 10px;"><b>SIM $simIndex · PCI Handover</b></div>
                    <table border="1" cellpadding="5" cellspacing="0" style="border-collapse:collapse; width:100%; font-size:12px;">
                        <tr><td><b>PCI Change</b></td><td><b>${ev.fromPci} → ${ev.toPci}</b></td></tr>
                        <tr><td><b>RAT / Band</b></td><td>$bandFlow</td></tr>
                        <tr><td><b>RSRP Before → After</b></td><td>$rsrpFlow</td></tr>
                        <tr><td><b>Speed</b></td><td>${String.format(Locale.US, "%.1f km/h", s.speedKmh)}</td></tr>
                        <tr><td><b>Time</b></td><td>$timeDisplay</td></tr>
                    </table>
                </div>
            ]]></description>
            <TimeStamp><when>$timeUtc</when></TimeStamp>
            <Point><coordinates>${s.longitude},${s.latitude},${s.altitude}</coordinates></Point>
        </Placemark>""")
        }
    }

    private fun escapeHtml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")

    private fun sim2ComparisonRow(sample: DriveTestSample): String {
        val m2 = sample.metricsSim2 ?: return ""
        val isNr2 = m2.nr != null
        val rat2 = when {
            isNr2 -> if (m2.nr.isNsa) "5G NSA" else "5G SA"
            m2.lte != null -> "LTE"
            else -> "Unknown"
        }
        val pci2 = m2.nr?.pci ?: m2.lte?.pci
        val rsrp2 = m2.nr?.ssRsrp ?: m2.lte?.rsrp
        val op2 = m2.operatorAlpha ?: ""
        return """<tr bgcolor="#eef2ff"><td><b>SIM 2 Benchmark</b></td><td>$rat2 (${rsrp2 ?: "--"} dBm, $op2, PCI ${pci2 ?: "--"})</td></tr>"""
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    /** Resolves the RF metrics for slot 1 or slot 2 of a sample. */
    fun metricsFor(sample: DriveTestSample, simIndex: Int): CellMetrics? =
        if (simIndex == 2) sample.metricsSim2 else sample.metrics

    fun rsrpOf(metrics: CellMetrics?): Int? =
        metrics?.nr?.ssRsrp ?: metrics?.lte?.rsrp

    fun tierIndex(rsrp: Int): Int = when {
        rsrp >= -85 -> 1
        rsrp >= -95 -> 2
        rsrp >= -105 -> 3
        rsrp >= -115 -> 4
        else -> 5
    }

    fun lineStyleId(simIndex: Int, tier: Int): String =
        if (simIndex == 2) "line_s2_tier$tier" else "line_tier$tier"

    fun pointStyleId(simIndex: Int, tier: Int): String =
        if (simIndex == 2) "point_s2_tier$tier" else "point_tier$tier"

    fun colorHexFor(simIndex: Int, rsrp: Int): String = getColorHexForRsrp(rsrp)

    fun simLayerLabel(samples: List<DriveTestSample>, simIndex: Int): String {
        val metrics = samples.asSequence()
            .mapNotNull { metricsFor(it, simIndex) }
            .firstOrNull { it.operatorAlpha?.isNotBlank() == true || it.simDisplayName?.isNotBlank() == true }
        val name = metrics?.operatorAlpha?.takeIf { it.isNotBlank() }
            ?: metrics?.simDisplayName?.takeIf { it.isNotBlank() }
        return if (name != null) "SIM $simIndex — $name" else "SIM $simIndex"
    }

    fun exportCsv(samples: List<DriveTestSample>, outputStream: OutputStream) {
        val writer = outputStream.bufferedWriter(Charsets.UTF_8)
        val hasSim2 = samples.any { it.metricsSim2 != null }

        if (hasSim2) {
            writer.write("Timestamp,DateTime,Latitude,Longitude,Altitude_m,Speed_kmh,Bearing,Accuracy_m,Cadence_s,SIM1_Name,SIM1_RAT,SIM1_Operator,SIM1_PCI,SIM1_ARFCN,SIM1_Band,SIM1_RSRP_dBm,SIM1_RSRQ_dB,SIM1_SINR_dB,SIM1_CQI,SIM1_TAC,SIM1_CellID,SIM2_Name,SIM2_RAT,SIM2_Operator,SIM2_PCI,SIM2_ARFCN,SIM2_Band,SIM2_RSRP_dBm,SIM2_RSRQ_dB,SIM2_SINR_dB,SIM2_CQI,SIM2_TAC,SIM2_CellID,Ping_ms,Jitter_ms,Loss_pct,DL_Mbps,UL_Mbps\n")
            for (s in samples) {
                val dt = displayFormat.format(Date(s.timestamp))
                val cadenceSec = s.cadence.intervalMs / 1000

                // SIM 1
                val m1 = s.metrics
                val isNr1 = m1.nr != null
                val rat1 = if (isNr1) (if (m1.nr.isNsa) "5G_NSA" else "5G_SA") else if (m1.lte != null) "LTE" else "Unknown"
                val name1 = m1.simDisplayName ?: s.simDisplayName ?: "SIM 1"
                val op1 = m1.operatorAlpha ?: ""
                val pci1 = m1.nr?.pci ?: m1.lte?.pci ?: ""
                val arfcn1 = m1.nr?.nrArfcn ?: m1.lte?.earfcn ?: ""
                val band1 = m1.nr?.band ?: m1.lte?.band ?: ""
                val rsrp1 = m1.nr?.ssRsrp ?: m1.lte?.rsrp ?: ""
                val rsrq1 = m1.nr?.ssRsrq ?: m1.lte?.rsrq ?: ""
                val sinr1 = m1.nr?.ssSinr ?: m1.lte?.rssnr ?: ""
                val cqi1 = m1.lte?.cqi ?: ""
                val tac1 = m1.nr?.tac ?: m1.lte?.tac ?: ""
                val cellId1 = m1.nr?.nci ?: m1.lte?.eci ?: ""

                // SIM 2
                val m2 = s.metricsSim2
                val isNr2 = m2?.nr != null
                val rat2 = if (m2 == null) "" else if (isNr2) (if (m2.nr.isNsa) "5G_NSA" else "5G_SA") else if (m2.lte != null) "LTE" else "Unknown"
                val name2 = m2?.simDisplayName ?: "SIM 2"
                val op2 = m2?.operatorAlpha ?: ""
                val pci2 = m2?.nr?.pci ?: m2?.lte?.pci ?: ""
                val arfcn2 = m2?.nr?.nrArfcn ?: m2?.lte?.earfcn ?: ""
                val band2 = m2?.nr?.band ?: m2?.lte?.band ?: ""
                val rsrp2 = m2?.nr?.ssRsrp ?: m2?.lte?.rsrp ?: ""
                val rsrq2 = m2?.nr?.ssRsrq ?: m2?.lte?.rsrq ?: ""
                val sinr2 = m2?.nr?.ssSinr ?: m2?.lte?.rssnr ?: ""
                val cqi2 = m2?.lte?.cqi ?: ""
                val tac2 = m2?.nr?.tac ?: m2?.lte?.tac ?: ""
                val cellId2 = m2?.nr?.nci ?: m2?.lte?.eci ?: ""

                val pingMs = s.qos?.pingMs ?: ""
                val jitterMs = s.qos?.jitterMs ?: ""
                val lossPct = s.qos?.packetLossPct ?: ""
                val dlMbps = s.qos?.downloadMbps ?: ""
                val ulMbps = s.qos?.uploadMbps ?: ""

                writer.write("${s.timestamp},$dt,${s.latitude},${s.longitude},${s.altitude},${s.speedKmh},${s.bearing},${s.accuracyMeters},$cadenceSec,$name1,$rat1,$op1,$pci1,$arfcn1,$band1,$rsrp1,$rsrq1,$sinr1,$cqi1,$tac1,$cellId1,$name2,$rat2,$op2,$pci2,$arfcn2,$band2,$rsrp2,$rsrq2,$sinr2,$cqi2,$tac2,$cellId2,$pingMs,$jitterMs,$lossPct,$dlMbps,$ulMbps\n")
            }
        } else {
            writer.write("Timestamp,DateTime,Latitude,Longitude,Altitude_m,Speed_kmh,Bearing,Accuracy_m,Cadence_s,RAT,PCI,ARFCN,Band,RSRP_dBm,RSRQ_dB,SINR_dB,CQI,TAC,CellID,Ping_ms,Jitter_ms,Loss_pct,DL_Mbps,UL_Mbps\n")
            for (s in samples) {
                val m = s.metrics
                val isNr = m.nr != null
                val rat = if (isNr) (if (m.nr.isNsa) "5G_NSA" else "5G_SA") else if (m.lte != null) "LTE" else "Unknown"
                val pci = m.nr?.pci ?: m.lte?.pci ?: ""
                val arfcn = m.nr?.nrArfcn ?: m.lte?.earfcn ?: ""
                val band = m.nr?.band ?: m.lte?.band ?: ""
                val rsrp = m.nr?.ssRsrp ?: m.lte?.rsrp ?: ""
                val rsrq = m.nr?.ssRsrq ?: m.lte?.rsrq ?: ""
                val sinr = m.nr?.ssSinr ?: m.lte?.rssnr ?: ""
                val cqi = m.lte?.cqi ?: ""
                val tac = m.nr?.tac ?: m.lte?.tac ?: ""
                val cellId = m.nr?.nci ?: m.lte?.eci ?: ""
                val dt = displayFormat.format(Date(s.timestamp))
                val cadenceSec = s.cadence.intervalMs / 1000
                val pingMs = s.qos?.pingMs ?: ""
                val jitterMs = s.qos?.jitterMs ?: ""
                val lossPct = s.qos?.packetLossPct ?: ""
                val dlMbps = s.qos?.downloadMbps ?: ""
                val ulMbps = s.qos?.uploadMbps ?: ""

                writer.write("${s.timestamp},$dt,${s.latitude},${s.longitude},${s.altitude},${s.speedKmh},${s.bearing},${s.accuracyMeters},$cadenceSec,$rat,$pci,$arfcn,$band,$rsrp,$rsrq,$sinr,$cqi,$tac,$cellId,$pingMs,$jitterMs,$lossPct,$dlMbps,$ulMbps\n")
            }
        }
        writer.flush()
    }

    fun getStyleForRsrp(rsrp: Int): String = "tier${tierIndex(rsrp)}"

    fun getColorHexForRsrp(rsrp: Int): String {
        return when {
            rsrp >= -85 -> "#10b981"
            rsrp >= -95 -> "#22c55e"
            rsrp >= -105 -> "#eab308"
            rsrp >= -115 -> "#f97316"
            else -> "#ef4444"
        }
    }

    /** SIM 2 shares the standard green -> red RSRP scale in KMZ exports for easy reading. */
    fun getSim2ColorHexForRsrp(rsrp: Int): String = getColorHexForRsrp(rsrp)
}