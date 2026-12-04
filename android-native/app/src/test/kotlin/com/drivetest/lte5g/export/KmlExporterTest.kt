package com.drivetest.lte5g.export

import com.drivetest.lte5g.model.CellMetrics
import com.drivetest.lte5g.model.DriveTestSample
import com.drivetest.lte5g.model.LteMetrics
import com.drivetest.lte5g.model.MeasurementCadence
import com.drivetest.lte5g.model.RatLockMode
import com.drivetest.lte5g.model.RatType
import com.drivetest.lte5g.ui.map.RouteColorMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class KmlExporterTest {

    @Test
    fun exportKmz_createsValidZipWithDocKml() {
        val sample1 = DriveTestSample(
            id = 1,
            sessionId = 100,
            timestamp = 1700000000000L,
            latitude = 13.7563,
            longitude = 100.5018,
            altitude = 15.0,
            speedKmh = 42.0f,
            bearing = 120.0f,
            accuracyMeters = 3.2f,
            metrics = CellMetrics(
                ratType = RatType.LTE,
                plmn = "520-01",
                operatorAlpha = "AIS",
                lte = LteMetrics(
                    pci = 142,
                    eci = 28491024L,
                    tac = 45210,
                    earfcn = 1850,
                    band = 3,
                    rsrp = -82,
                    rsrq = -10,
                    rssnr = 18.5,
                    cqi = 12
                )
            ),
            ratLockMode = RatLockMode.LTE_ONLY,
            cadence = MeasurementCadence.PRECISE
        )

        val sample2 = sample1.copy(
            id = 2,
            timestamp = 1700000001000L,
            latitude = 13.7570,
            longitude = 100.5025,
            metrics = sample1.metrics.copy(
                lte = sample1.metrics.lte?.copy(rsrp = -88)
            )
        )

        val out = ByteArrayOutputStream()
        KmlExporter.exportKmz(listOf(sample1, sample2), out)

        val bytes = out.toByteArray()
        assertTrue("KMZ output must not be empty", bytes.isNotEmpty())

        // Validate ZIP structure
        val zipIn = ZipInputStream(ByteArrayInputStream(bytes))
        val entry = zipIn.nextEntry
        assertNotNull("KMZ must contain an entry", entry)
        assertTrue("Entry must be doc.kml", entry?.name == "doc.kml")

        val kmlContent = zipIn.bufferedReader(Charsets.UTF_8).readText()
        assertTrue("Must have KML root namespace", kmlContent.contains("<kml xmlns=\"http://www.opengis.net/kml/2.2\">"))
        assertTrue("Must include route coordinate", kmlContent.contains("100.5018,13.7563,15.0"))
        assertTrue("Must include Cadence_s", kmlContent.contains("<Data name=\"Cadence_s\"><value>1</value></Data>"))
        assertTrue("Must include RSRP data", kmlContent.contains("<Data name=\"RSRP_dBm\"><value>-82</value></Data>"))
        assertTrue("Must contain circle icon for points", kmlContent.contains("placemark_circle.png"))
        assertTrue("Must contain point_tier1 style", kmlContent.contains("<styleUrl>#point_tier1</styleUrl>"))
        assertTrue("Must contain line_tier1 style", kmlContent.contains("<styleUrl>#line_tier1</styleUrl>"))
        assertTrue("Must contain start marker", kmlContent.contains("🚩 START"))
        assertTrue("Must contain end marker", kmlContent.contains("🏁 END"))
        assertTrue("Route LineString must enable tessellation", kmlContent.contains("<tessellate>1</tessellate>"))
        assertTrue("Route LineString must clamp to ground", kmlContent.contains("<altitudeMode>clampToGround</altitudeMode>"))
        assertFalse("Route LineString must not use relativeToGround with GPS altitude", kmlContent.contains("<altitudeMode>relativeToGround</altitudeMode>"))
        assertTrue("KMZ must include RSRP legend ScreenOverlay", kmlContent.contains("<ScreenOverlay>"))
        assertTrue("Legend overlay must reference bundled PNG", kmlContent.contains("<href>files/rsrp_legend.png</href>"))
        assertTrue("Legend description must include RSRP thresholds", kmlContent.contains("≥ -85 dBm (Excellent)"))
        assertTrue("Legend description must include Bad tier", kmlContent.contains("&lt; -115 dBm (Bad)") || kmlContent.contains("< -115 dBm (Bad)"))

        zipIn.closeEntry()

        val legendEntry = zipIn.nextEntry
        assertNotNull("KMZ must bundle legend PNG entry", legendEntry)
        assertEquals("Legend entry path must match href", KmlExporter.LEGEND_ENTRY_PATH, legendEntry?.name)
        val pngBytes = zipIn.readBytes()
        assertTrue("Legend PNG must have valid PNG magic header", pngBytes.size > 24 && pngBytes[0] == 0x89.toByte() && pngBytes[1] == 0x50.toByte() && pngBytes[2] == 0x4E.toByte() && pngBytes[3] == 0x47.toByte())

        zipIn.closeEntry()
        zipIn.close()
    }


    @Test

    fun exportCsv_withDualSim_exportsBothSimColumns() {

        val sample = DriveTestSample(

            id = 1,

            sessionId = 100,

            timestamp = 1700000000000L,

            latitude = 13.7563,

            longitude = 100.5018,

            altitude = 15.0,

            speedKmh = 42.0f,

            bearing = 120.0f,

            accuracyMeters = 3.2f,

            metrics = CellMetrics(

                ratType = RatType.LTE,

                plmn = "520-01",

                operatorAlpha = "AIS",

                simDisplayName = "SIM 1: AIS",

                lte = LteMetrics(

                    pci = 142,

                    eci = 28491024L,

                    tac = 45210,

                    earfcn = 1850,

                    band = 3,

                    rsrp = -82,

                    rsrq = -10,

                    rssnr = 18.5,

                    cqi = 12

                )

            ),

            metricsSim2 = CellMetrics(

                ratType = RatType.NR_NSA,

                plmn = "520-04",

                operatorAlpha = "TRUE",

                simDisplayName = "SIM 2: TRUE",

                nr = com.drivetest.lte5g.model.NrMetrics(

                    pci = 220,

                    nci = 9876543L,

                    tac = 500,

                    nrArfcn = 630000,

                    band = 78,

                    ssRsrp = -90,

                    ssRsrq = -11,

                    ssSinr = 14.0,

                    csiRsrp = -92,

                    csiRsrq = -12,

                    csiSinr = 13.0,

                    isNsa = true

                )

            ),

            ratLockMode = RatLockMode.AUTO,

            cadence = MeasurementCadence.PRECISE

        )



        val out = ByteArrayOutputStream()

        KmlExporter.exportCsv(listOf(sample), out)

        val csv = out.toString(Charsets.UTF_8.name())



        assertTrue("CSV header must contain SIM1 columns", csv.contains("SIM1_Name,SIM1_RAT,SIM1_Operator,SIM1_PCI"))

        assertTrue("CSV header must contain SIM2 columns", csv.contains("SIM2_Name,SIM2_RAT,SIM2_Operator,SIM2_PCI"))

        assertTrue("CSV must contain AIS metrics", csv.contains("SIM 1: AIS,LTE,AIS,142,1850,3,-82"))

        assertTrue("CSV must contain TRUE metrics", csv.contains("SIM 2: TRUE,5G_NSA,TRUE,220,630000,78,-90"))

    }

    @Test
    fun exportKmz_dualSim_isolatesSimLayersWithDistinctStyles() {
        val base = DriveTestSample(
            id = 1,
            sessionId = 100,
            timestamp = 1700000000000L,
            latitude = 13.7563,
            longitude = 100.5018,
            altitude = 15.0,
            speedKmh = 42.0f,
            bearing = 120.0f,
            accuracyMeters = 3.2f,
            metrics = CellMetrics(
                ratType = RatType.LTE,
                plmn = "520-01",
                operatorAlpha = "AIS",
                simDisplayName = "SIM 1: AIS",
                lte = LteMetrics(
                    pci = 142, eci = 28491024L, tac = 45210, earfcn = 1850, band = 3,
                    rsrp = -82, rsrq = -10, rssnr = 18.5, cqi = 12
                )
            ),
            metricsSim2 = CellMetrics(
                ratType = RatType.NR_NSA,
                plmn = "520-04",
                operatorAlpha = "TRUE",
                simDisplayName = "SIM 2: TRUE",
                nr = com.drivetest.lte5g.model.NrMetrics(
                    pci = 220, nci = 9876543L, tac = 500, nrArfcn = 630000, band = 78,
                    ssRsrp = -90, ssRsrq = -11, ssSinr = 14.0,
                    csiRsrp = -92, csiRsrq = -12, csiSinr = 13.0, isNsa = true
                )
            ),
            ratLockMode = RatLockMode.AUTO,
            cadence = MeasurementCadence.PRECISE
        )
        val sample2 = base.copy(
            id = 2,
            timestamp = 1700000001000L,
            latitude = 13.7570,
            longitude = 100.5025
        )

        val out = ByteArrayOutputStream()
        KmlExporter.exportKmz(listOf(base, sample2), out)

        val zipIn = ZipInputStream(ByteArrayInputStream(out.toByteArray()))
        val entry = zipIn.nextEntry
        assertNotNull("KMZ must contain an entry", entry)
        val kml = zipIn.bufferedReader(Charsets.UTF_8).readText()
        zipIn.closeEntry()
        zipIn.close()

        // Distinct top-level folders per SIM, labelled with the operator name
        assertTrue("Must isolate SIM 1 folder", kml.contains("<name>SIM 1 — AIS</name>"))
        assertTrue("Must isolate SIM 2 folder", kml.contains("<name>SIM 2 — TRUE</name>"))
        assertTrue("SIM 1 folder must nest a route track layer", kml.contains("<name>SIM 1 — AIS · Route Track</name>"))
        assertTrue("SIM 2 folder must nest a survey points layer", kml.contains("<name>SIM 2 — TRUE · Survey Points</name>"))

        // Dedicated SIM 2 style namespace so layers cannot be confused
        assertTrue("Must declare SIM 2 line styles", kml.contains("<Style id=\"line_s2_tier3\">"))
        assertTrue("Must declare SIM 2 point styles", kml.contains("<Style id=\"point_s2_tier3\">"))
        assertTrue("SIM 1 must keep legacy style ids", kml.contains("<Style id=\"line_tier1\">"))

        // Both SIMs share the standard green -> red RSRP palette; SIM 2 keeps wider halo stroke
        assertTrue("SIM 2 line must use standard RSRP color with wider halo stroke", kml.contains("<Style id=\"line_s2_tier3\"><LineStyle><color>ff08b3ea</color><width>14</width></LineStyle></Style>"))
        assertTrue("SIM 1 line must keep the original stroke width", kml.contains("<Style id=\"line_tier1\"><LineStyle><color>ff81b910</color><width>6</width></LineStyle></Style>"))
        assertTrue("SIM 2 tier 1 must match SIM 1 green color", kml.contains("<Style id=\"line_s2_tier1\"><LineStyle><color>ff81b910</color><width>14</width></LineStyle></Style>"))
        assertFalse("SIM 2 must not use legacy blue/magenta palette", kml.contains("fffa8ba7"))

        // Both SIMs must emit their own RSRP values and placemarks
        assertTrue("SIM 1 placemark must carry operator label", kml.contains("SIM 1 · LTE PCI:142 (-82dBm)"))
        assertTrue("SIM 2 placemark must carry operator label", kml.contains("SIM 2 · 5G NSA PCI:220 (-90dBm)"))
        assertTrue("SIM 2 styleUrl must reference the s2 namespace", kml.contains("<styleUrl>#point_s2_tier2</styleUrl>"))
        assertTrue("SIM 1 styleUrl must reference the legacy namespace", kml.contains("<styleUrl>#point_tier1</styleUrl>"))

        // SIM identity must travel in ExtendedData for GIS filtering
        assertTrue("Must tag SIM slot 2", kml.contains("<Data name=\"SIM_Slot\"><value>SIM 2</value></Data>"))
        assertTrue("Must tag SIM name 2", kml.contains("<Data name=\"SIM_Name\"><value>SIM 2: TRUE</value></Data>"))

        // Trip markers stay GPS-level and must appear exactly once
        assertEquals("Trip markers must not be duplicated per SIM", 1, Regex("🚩 START").findAll(kml).count())
        assertEquals("End marker must not be duplicated per SIM", 1, Regex("🏁 END").findAll(kml).count())

        // Dual-SIM legend must list both SIM labels and use the unified standard green -> red palette
        assertTrue("Dual-SIM KMZ must include legend overlay", kml.contains("<ScreenOverlay>"))
        assertTrue("Dual-SIM legend must reference SIM 1 and SIM 2 labels", kml.contains("SIM 1 — AIS | SIM 2 — TRUE"))
        assertTrue("Dual-SIM legend must include standard green -> red colors", kml.contains("#10b981") && kml.contains("#ef4444"))
        assertFalse("Dual-SIM legend must not include legacy SIM 2 cyan color", kml.contains("#38bdf8"))
        assertEquals(KmlExporter.colorHexFor(1, -82), KmlExporter.colorHexFor(2, -82))
        assertEquals("#ef4444", KmlExporter.colorHexFor(2, -120))
        val (dualW, dualH) = KmlLegendRenderer.dimensionsFor(hasSim2 = true)
        assertTrue("Dual-SIM legend must use dual-SIM size", kml.contains("<size x=\"$dualW\" y=\"$dualH\" xunits=\"pixels\" yunits=\"pixels\"/>"))
    }

    @Test
    fun exportKmz_singleSim_omitsSim2Layers() {
        val sample = DriveTestSample(
            id = 1,
            sessionId = 100,
            timestamp = 1700000000000L,
            latitude = 13.7563,
            longitude = 100.5018,
            altitude = 15.0,
            speedKmh = 42.0f,
            bearing = 120.0f,
            accuracyMeters = 3.2f,
            metrics = CellMetrics(
                ratType = RatType.LTE,
                operatorAlpha = "AIS",
                lte = LteMetrics(
                    pci = 142, eci = 28491024L, tac = 45210, earfcn = 1850, band = 3,
                    rsrp = -82, rsrq = -10, rssnr = 18.5, cqi = 12
                )
            ),
            cadence = MeasurementCadence.PRECISE
        )

        val out = ByteArrayOutputStream()
        KmlExporter.exportKmz(listOf(sample), out)

        val zipIn = ZipInputStream(ByteArrayInputStream(out.toByteArray()))
        zipIn.nextEntry
        val kml = zipIn.bufferedReader(Charsets.UTF_8).readText()
        zipIn.closeEntry()
        zipIn.close()

        assertTrue("Single-SIM export must still emit SIM 1 layer", kml.contains("<name>SIM 1 — AIS</name>"))
        assertFalse("Single-SIM export must not declare SIM 2 styles", kml.contains("line_s2_tier"))
        assertFalse("Single-SIM export must not emit SIM 2 folder", kml.contains("<name>SIM 2"))
    }

    @Test
    fun metricsFor_andStyleIds_routeToCorrectSimNamespace() {
        val sample = DriveTestSample(
            latitude = 1.0, longitude = 2.0, altitude = 3.0,
            speedKmh = 0f, bearing = 0f, accuracyMeters = 1f,
            metrics = CellMetrics(
                lte = LteMetrics(
                    pci = 142, eci = 28491024L, tac = 45210, earfcn = 1850, band = 3,
                    rsrp = -82, rsrq = -10, rssnr = 18.5, cqi = 12
                )
            ),
            metricsSim2 = CellMetrics(
                lte = LteMetrics(
                    pci = 220, eci = 9876543L, tac = 500, earfcn = 630000, band = 78,
                    rsrp = -110, rsrq = -12, rssnr = 5.0, cqi = 7
                )
            )
        )

        assertEquals(-82, KmlExporter.rsrpOf(KmlExporter.metricsFor(sample, 1)))
        assertEquals(-110, KmlExporter.rsrpOf(KmlExporter.metricsFor(sample, 2)))
        assertNull("SIM 2 metrics must be null when absent", KmlExporter.metricsFor(sample.copy(metricsSim2 = null), 2))

        assertEquals("line_tier1", KmlExporter.lineStyleId(1, 1))
        assertEquals("line_s2_tier5", KmlExporter.lineStyleId(2, 5))
        assertEquals("point_tier3", KmlExporter.pointStyleId(1, 3))
        assertEquals("point_s2_tier3", KmlExporter.pointStyleId(2, 3))

        // Tier boundaries must stay identical for both SIMs
        assertEquals(1, KmlExporter.tierIndex(-85))
        assertEquals(5, KmlExporter.tierIndex(-116))
    }

    @Test
    fun exportKmz_computesPerSimTierPercentagesAndEmitsRfEventLayers() {
        fun sampleOf(id: Long, ts: Long, pci1: Int, rsrp1: Int, pci2: Int, rsrp2: Int) = DriveTestSample(
            id = id,
            sessionId = 200,
            timestamp = ts,
            latitude = 17.80 + id * 0.001,
            longitude = 102.76 + id * 0.001,
            altitude = 185.0,
            speedKmh = 50.0f,
            bearing = 90.0f,
            accuracyMeters = 3.0f,
            metrics = CellMetrics(
                ratType = RatType.LTE,
                operatorAlpha = "AIS",
                lte = LteMetrics(
                    pci = pci1, eci = 100L, tac = 1, earfcn = 1850, band = 3,
                    rsrp = rsrp1, rsrq = -10, rssnr = 15.0, cqi = 10
                )
            ),
            metricsSim2 = CellMetrics(
                ratType = RatType.LTE,
                operatorAlpha = "TRUE",
                lte = LteMetrics(
                    pci = pci2, eci = 200L, tac = 2, earfcn = 1300, band = 3,
                    rsrp = rsrp2, rsrq = -12, rssnr = 8.0, cqi = 8
                )
            ),
            cadence = MeasurementCadence.PRECISE
        )

        // 4 samples:
        // SIM 1: 2 Excellent (-80, -82), 2 consecutive Weak (-108, -118 -> clustered into 1 hotspot at -118), 1 PCI HO (101 -> 102)
        // SIM 2: 1 Good (-90), 3 Bad (-116, -120, -118 -> 1 hotspot at -120), 0 PCI HO
        val samples = listOf(
            sampleOf(1, 1700000000000L, pci1 = 101, rsrp1 = -80, pci2 = 201, rsrp2 = -90),
            sampleOf(2, 1700000001000L, pci1 = 101, rsrp1 = -82, pci2 = 201, rsrp2 = -116),
            sampleOf(3, 1700000002000L, pci1 = 102, rsrp1 = -108, pci2 = 201, rsrp2 = -120),
            sampleOf(4, 1700000003000L, pci1 = 102, rsrp1 = -118, pci2 = 201, rsrp2 = -118)
        )

        val stats = KmlAnalytics.computeTierStats(samples, RouteColorMode.RSRP, hasSim2 = true)
        assertEquals(50.0, stats[0].sim1Percent, 0.01) // 2/4 Excellent
        assertEquals(25.0, stats[3].sim1Percent, 0.01) // 1/4 Poor (-108)
        assertEquals(25.0, stats[4].sim1Percent, 0.01) // 1/4 Bad (-118)
        assertEquals(25.0, stats[1].sim2Percent, 0.01) // 1/4 Good (-90)
        assertEquals(75.0, stats[4].sim2Percent, 0.01) // 3/4 Bad

        val sim1Hotspots = KmlAnalytics.detectWeakHotspots(samples, simIndex = 1)
        assertEquals("Contiguous weak samples must cluster into 1 hotspot", 1, sim1Hotspots.size)
        assertEquals(-118, sim1Hotspots.first().worstRsrp)
        assertEquals(2, sim1Hotspots.first().sampleCount)

        val sim1Handovers = KmlAnalytics.detectHandovers(samples, simIndex = 1)
        assertEquals(1, sim1Handovers.size)
        assertEquals(101, sim1Handovers.first().fromPci)
        assertEquals(102, sim1Handovers.first().toPci)

        val out = ByteArrayOutputStream()
        KmlExporter.exportKmz(samples, out, KmlExportOptions())
        val zipIn = ZipInputStream(ByteArrayInputStream(out.toByteArray()))
        zipIn.nextEntry
        val kml = zipIn.bufferedReader(Charsets.UTF_8).readText()
        zipIn.closeEntry()
        zipIn.close()

        assertTrue("Legend must include 50.0% SIM 1 Excellent share", kml.contains("50.0% (2)"))
        assertTrue("Legend must include 75.0% SIM 2 Bad share", kml.contains("75.0% (3)"))
        assertTrue("SIM 1 folder must include Weak-Signal Hotspots layer", kml.contains("SIM 1 — AIS · Weak-Signal Hotspots"))
        assertTrue("Weak hotspot pin must report worst RSRP", kml.contains("Weak #1: -118 dBm (2 pts)"))
        assertTrue("SIM 1 folder must include PCI Handover layer", kml.contains("SIM 1 — AIS · PCI Handover Events (1)"))
        assertTrue("Handover pin must report PCI transition", kml.contains("HO #1: PCI 101 → 102"))
        assertTrue("Event layers must default to hidden visibility", kml.contains("<visibility>0</visibility>"))
    }

    @Test
    fun exportKmz_technologyAndSinrModes_emitMatchingPalettesAndLegendTitles() {
        val sampleNr = DriveTestSample(
            id = 1,
            sessionId = 300,
            timestamp = 1700000000000L,
            latitude = 13.75,
            longitude = 100.50,
            altitude = 20.0,
            speedKmh = 30.0f,
            bearing = 0.0f,
            accuracyMeters = 4.0f,
            metrics = CellMetrics(
                ratType = RatType.NR_NSA,
                operatorAlpha = "AIS",
                nr = com.drivetest.lte5g.model.NrMetrics(
                    pci = 310, nci = 999L, tac = 10, nrArfcn = 630000, band = 78,
                    ssRsrp = -88, ssRsrq = -9, ssSinr = 22.0,
                    csiRsrp = -90, csiRsrq = -10, csiSinr = 20.0, isNsa = true
                )
            ),
            cadence = MeasurementCadence.PRECISE
        )
        val sampleLte = sampleNr.copy(
            id = 2,
            timestamp = 1700000001000L,
            latitude = 13.76,
            longitude = 100.51,
            metrics = CellMetrics(
                ratType = RatType.LTE,
                operatorAlpha = "AIS",
                lte = LteMetrics(
                    pci = 120, eci = 888L, tac = 10, earfcn = 1850, band = 3,
                    rsrp = -95, rsrq = -11, rssnr = 3.0, cqi = 9
                )
            )
        )

        // Technology mode (5G SA / 5G NSA / LTE / Unknown -> 4 legend rows)
        val techOut = ByteArrayOutputStream()
        KmlExporter.exportKmz(
            listOf(sampleNr, sampleLte),
            techOut,
            KmlExportOptions(colorMode = RouteColorMode.TECHNOLOGY, includeWeakSignalLayer = false, includeHandoverLayer = false)
        )
        val techZip = ZipInputStream(ByteArrayInputStream(techOut.toByteArray()))
        techZip.nextEntry
        val techKml = techZip.bufferedReader(Charsets.UTF_8).readText()
        techZip.closeEntry()
        techZip.close()

        assertTrue("Tech mode must use RADIO ACCESS TECHNOLOGY title", techKml.contains("RADIO ACCESS TECHNOLOGY"))
        assertTrue("Tech mode must emit 5G NSA cyan color", techKml.contains("ffd4b606"))
        assertTrue("Tech mode must emit LTE blue color", techKml.contains("fff6823b"))
        val (tw, th) = KmlLegendRenderer.dimensionsFor(hasSim2 = false, rowCount = 4)
        assertTrue("Tech legend must match 4-row dimensions", techKml.contains("<size x=\"$tw\" y=\"$th\" xunits=\"pixels\" yunits=\"pixels\"/>"))
        assertFalse("Disabled handover layer must be omitted", techKml.contains("PCI Handover Events"))

        // SINR mode
        val sinrOut = ByteArrayOutputStream()
        KmlExporter.exportKmz(
            listOf(sampleNr, sampleLte),
            sinrOut,
            KmlExportOptions(colorMode = RouteColorMode.SINR)
        )
        val sinrZip = ZipInputStream(ByteArrayInputStream(sinrOut.toByteArray()))
        sinrZip.nextEntry
        val sinrKml = sinrZip.bufferedReader(Charsets.UTF_8).readText()
        sinrZip.closeEntry()
        sinrZip.close()

        assertTrue("SINR mode must use SINR NOISE RATIO title", sinrKml.contains("SINR NOISE RATIO (dB)"))
        assertTrue("SINR mode must include >= 20 dB tier", sinrKml.contains("≥ 20 dB (Excellent)"))

        // Throughput & Latency KMZ modes + CSV QoS columns
        val qosSample1 = sampleNr.copy(
            qos = com.drivetest.lte5g.model.QosMetrics(
                pingMs = 18.5, jitterMs = 2.1, packetLossPct = 0.0,
                downloadMbps = 115.4, uploadMbps = 34.2, measuredAt = 1700000000000L
            )
        )
        val qosSample2 = sampleLte.copy(
            qos = com.drivetest.lte5g.model.QosMetrics(
                pingMs = 95.0, jitterMs = 11.0, packetLossPct = 10.0,
                downloadMbps = 12.0, uploadMbps = 4.5, measuredAt = 1700000001000L
            )
        )
        val tpOut = ByteArrayOutputStream()
        KmlExporter.exportKmz(listOf(qosSample1, qosSample2), tpOut, KmlExportOptions(colorMode = RouteColorMode.THROUGHPUT))
        val tpZip = ZipInputStream(ByteArrayInputStream(tpOut.toByteArray()))
        tpZip.nextEntry
        val tpKml = tpZip.bufferedReader(Charsets.UTF_8).readText()
        tpZip.closeEntry()
        tpZip.close()
        assertTrue("Throughput mode title", tpKml.contains("DL THROUGHPUT (Mbps)"))
        assertTrue("Throughput ExtendedData", tpKml.contains("<Data name=\"QoS_DL_Mbps\"><value>115.4</value></Data>"))

        val latOut = ByteArrayOutputStream()
        KmlExporter.exportKmz(listOf(qosSample1, qosSample2), latOut, KmlExportOptions(colorMode = RouteColorMode.LATENCY))
        val latZip = ZipInputStream(ByteArrayInputStream(latOut.toByteArray()))
        latZip.nextEntry
        val latKml = latZip.bufferedReader(Charsets.UTF_8).readText()
        latZip.closeEntry()
        latZip.close()
        assertTrue("Latency mode title", latKml.contains("PING LATENCY (ms)"))

        val csvOut = ByteArrayOutputStream()
        KmlExporter.exportCsv(listOf(qosSample1), csvOut)
        val csvText = csvOut.toString(Charsets.UTF_8.name())
        assertTrue("CSV includes QoS headers", csvText.contains("Ping_ms,Jitter_ms,Loss_pct,DL_Mbps,UL_Mbps"))
        assertTrue("CSV includes QoS values", csvText.contains("18.5,2.1,0.0,115.4,34.2"))
    }
}
