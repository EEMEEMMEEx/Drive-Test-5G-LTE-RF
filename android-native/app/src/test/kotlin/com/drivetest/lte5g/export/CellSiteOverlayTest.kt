package com.drivetest.lte5g.export

import com.drivetest.lte5g.model.CellMetrics
import com.drivetest.lte5g.model.DriveTestSample
import com.drivetest.lte5g.model.LteMetrics
import com.drivetest.lte5g.model.MeasurementCadence
import com.drivetest.lte5g.model.RatType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

class CellSiteOverlayTest {

    @Test
    fun parseCsv_supportsFlexibleHeaderAliasesAndDefaults() {
        val csv = """
            Site Name,Latitude,Longitude,Bearing,PCI,Band,Carrier
            NK_SITE_01,17.8000,102.7600,90,101,B3,AIS
            NK_SITE_02,17.8100,102.7700,270,202,n78,TRUE
            BAD_ROW,not_a_lat,102.7700,0,303,B1,AIS
        """.trimIndent()

        val result = CellSiteOverlay.parseCsv(csv)
        assertNull(result.error)
        assertEquals(2, result.sites.size)
        assertEquals(1, result.skipped)
        assertEquals("NK_SITE_01", result.sites[0].siteName)
        assertEquals(90.0, result.sites[0].azimuth, 0.01)
        assertEquals(101, result.sites[0].pci)
        assertEquals(65.0, result.sites[0].beamwidth, 0.01)
        assertEquals("AIS", result.sites[0].operator)
    }

    @Test
    fun analyzeServingLinks_flagsNormalOvershootAndSwapSector() {
        val site = CellSiteRecord(
            siteName = "NK_EAST_SEC1",
            latitude = 17.8000,
            longitude = 102.7600,
            azimuth = 90.0, // Pointing due East
            pci = 101,
            beamwidth = 65.0,
            radiusMeters = 400.0
        )

        fun makeSample(id: Long, lat: Double, lon: Double, pci: Int) = DriveTestSample(
            id = id,
            sessionId = 1,
            timestamp = 1700000000000L + id * 1000L,
            latitude = lat,
            longitude = lon,
            altitude = 185.0,
            speedKmh = 40f,
            bearing = 90f,
            accuracyMeters = 3f,
            metrics = CellMetrics(
                ratType = RatType.LTE,
                operatorAlpha = "AIS",
                lte = LteMetrics(pci = pci, eci = 1L, tac = 1, earfcn = 1850, band = 3, rsrp = -88, rsrq = -10, rssnr = 12.0, cqi = 10)
            ),
            cadence = MeasurementCadence.PRECISE
        )

        val samples = listOf(
            // ~530m due East -> NORMAL
            makeSample(1, 17.8000, 102.7650, pci = 101),
            // ~4.2km due East -> OVERSHOOT (> 3000m)
            makeSample(2, 17.8000, 102.8000, pci = 101),
            // ~530m due West (bearing 270°, Δ180° off azimuth 90°) -> SWAP / BACK-LOBE
            makeSample(3, 17.8000, 102.7550, pci = 101)
        )

        val analysis = CellSiteOverlay.analyzeServingLinks(samples, listOf(site))
        assertEquals(3, analysis.matchedCount)
        assertEquals(1, analysis.normalCount)
        assertEquals(1, analysis.overshootCount)
        assertEquals(1, analysis.swapCount)

        // Verify KML integration emits both sectors and serving links
        val out = ByteArrayOutputStream()
        KmlExporter.exportKmz(
            samples = samples,
            outputStream = out,
            options = KmlExportOptions(cellSites = listOf(site), includeServingLines = true)
        )
        val zipIn = ZipInputStream(ByteArrayInputStream(out.toByteArray()))
        zipIn.nextEntry
        val kml = zipIn.bufferedReader(Charsets.UTF_8).readText()
        zipIn.closeEntry()
        zipIn.close()

        assertTrue("Must emit Cell Sites & Sectors folder", kml.contains("Cell Sites &amp; Sectors (1)"))
        assertTrue("Must emit sector polygon style", kml.contains("cell_sector_poly"))
        assertTrue("Must emit Serving Cell Links folder", kml.contains("Serving Cell Links (3 matched · 1 overshoot · 1 swap)"))
        assertTrue("Must tag OVERSHOOT link", kml.contains("OVERSHOOT: NK_EAST_SEC1 PCI:101"))
        assertTrue("Must tag SWAP/BACK-LOBE link", kml.contains("SWAP/BACK-LOBE: NK_EAST_SEC1 PCI:101"))
    }
}
