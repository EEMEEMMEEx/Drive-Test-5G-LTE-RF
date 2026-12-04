package com.drivetest.lte5g.export

import com.drivetest.lte5g.model.CellMetrics
import com.drivetest.lte5g.model.DriveTestSample
import com.drivetest.lte5g.model.DriveTestSession
import com.drivetest.lte5g.model.LteMetrics
import com.drivetest.lte5g.model.MeasurementCadence
import com.drivetest.lte5g.model.RatType
import com.drivetest.lte5g.ui.map.RouteColorMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfReportSummaryTest {

    @Test
    fun fromSession_matchesKmlAnalyticsFiveTierDualSimAndEventsExactly() {
        fun sample(id: Long, pci1: Int, rsrp1: Int, pci2: Int, rsrp2: Int) = DriveTestSample(
            id = id,
            sessionId = 50,
            timestamp = 1700000000000L + id * 1000L,
            latitude = 17.80 + id * 0.001,
            longitude = 102.76 + id * 0.001,
            altitude = 185.0,
            speedKmh = 45f,
            bearing = 0f,
            accuracyMeters = 3f,
            metrics = CellMetrics(
                ratType = RatType.LTE,
                operatorAlpha = "AIS",
                lte = LteMetrics(pci = pci1, eci = 1L, tac = 1, earfcn = 1850, band = 3, rsrp = rsrp1, rsrq = -10, rssnr = 12.0, cqi = 10)
            ),
            metricsSim2 = CellMetrics(
                ratType = RatType.LTE,
                operatorAlpha = "TRUE",
                lte = LteMetrics(pci = pci2, eci = 2L, tac = 2, earfcn = 1300, band = 3, rsrp = rsrp2, rsrq = -11, rssnr = 9.0, cqi = 9)
            ),
            cadence = MeasurementCadence.PRECISE
        )

        val samples = listOf(
            sample(1, pci1 = 101, rsrp1 = -80, pci2 = 201, rsrp2 = -88),
            sample(2, pci1 = 101, rsrp1 = -92, pci2 = 202, rsrp2 = -100),
            sample(3, pci1 = 102, rsrp1 = -108, pci2 = 202, rsrp2 = -112),
            sample(4, pci1 = 102, rsrp1 = -118, pci2 = 203, rsrp2 = -119)
        )
        val session = DriveTestSession(
            id = 50,
            name = "Parity Test",
            startTime = 1700000000000L,
            endTime = 1700000004000L,
            samples = samples
        )

        val pdf = PdfReportSummary.from(session)
        val kmlTiers = KmlAnalytics.computeTierStats(samples, RouteColorMode.RSRP, hasSim2 = true)

        assertTrue(pdf.hasSim2)
        assertEquals(5, pdf.rsrpTiers.size)
        assertEquals(kmlTiers, pdf.rsrpTiers)
        assertEquals(1, pdf.sim1WeakHotspots)
        assertEquals(-118, pdf.sim1WorstWeakRsrp)
        assertEquals(1, pdf.sim2WeakHotspots)
        assertEquals(-119, pdf.sim2WorstWeakRsrp)
        assertEquals(1, pdf.sim1Handovers) // 101 -> 102
        assertEquals(2, pdf.sim2Handovers) // 201 -> 202 -> 203
    }

    @Test
    fun computeQosSummary_deduplicatesAndComputesP95AndPeak() {
        val m = CellMetrics(
            ratType = RatType.LTE,
            lte = LteMetrics(101, 1L, 1, 1850, 3, -85, -10, 12.0, 10)
        )
        val q1 = com.drivetest.lte5g.model.QosMetrics(
            pingMs = 20.0, jitterMs = 2.0, packetLossPct = 0.0,
            downloadMbps = 80.0, uploadMbps = 25.0,
            bytesUsedThisTest = 3_000_000L, measuredAt = 1000L, throughputMeasuredAt = 1000L
        )
        val q2 = com.drivetest.lte5g.model.QosMetrics(
            pingMs = 60.0, jitterMs = 6.0, packetLossPct = 20.0,
            downloadMbps = 120.0, uploadMbps = 45.0,
            bytesUsedThisTest = 3_000_000L, measuredAt = 2000L, throughputMeasuredAt = 2000L
        )
        val samples = listOf(
            DriveTestSample(1, 1, 1000L, 13.0, 100.0, 0.0, 30f, 0f, 3f, m, qos = q1),
            DriveTestSample(2, 1, 1100L, 13.0, 100.0, 0.0, 30f, 0f, 3f, m, qos = q1), // dup
            DriveTestSample(3, 1, 2000L, 13.0, 100.0, 0.0, 30f, 0f, 3f, m, qos = q2)
        )
        val summary = PdfReportSummary.computeQosSummary(samples)!!
        assertEquals(2, summary.probeCount)
        assertEquals(2, summary.throughputCount)
        assertEquals(40.0, summary.avgPingMs!!, 0.01)
        assertEquals(60.0, summary.p95PingMs!!, 0.01)
        assertEquals(100.0, summary.avgDlMbps!!, 0.01)
        assertEquals(120.0, summary.peakDlMbps!!, 0.01)
        assertEquals(35.0, summary.avgUlMbps!!, 0.01)
        assertEquals(45.0, summary.peakUlMbps!!, 0.01)
        assertEquals(6_000_000L, summary.bytesUsed)
    }
}
