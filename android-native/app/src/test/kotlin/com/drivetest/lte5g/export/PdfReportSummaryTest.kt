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
}
