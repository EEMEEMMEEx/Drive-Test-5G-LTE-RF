package com.drivetest.lte5g.data

import com.drivetest.lte5g.export.CellSiteRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CellSiteRepositoryTest {

    private class FakeCellSiteHttpClient(
        var getResponse: String? = null,
        var putResult: Boolean = true
    ) : CellSiteHttpClient {
        var lastPutUrl: String? = null
        var lastPutBody: String? = null
        var lastGetUrl: String? = null

        override fun get(urlString: String): String? {
            lastGetUrl = urlString
            return getResponse
        }

        override fun put(urlString: String, jsonBody: String): Boolean {
            lastPutUrl = urlString
            lastPutBody = jsonBody
            return putResult
        }
    }

    @Test
    fun importCsvAndSync_persistsLocallyAndPushesToFirebase() {
        val tempFile = File.createTempFile("cell_sites_test", ".json").apply { delete() }
        val http = FakeCellSiteHttpClient()
        CellSiteRepository.initForTesting(tempFile, http)

        val csv = """
            Site Name,Lat,Lon,Azimuth,PCI,Band,Operator
            NK_01,17.8000,102.7600,120,105,B3,AIS
            NK_02,17.8100,102.7700,240,210,n78,TRUE
        """.trimIndent()

        val result = CellSiteRepository.importCsvAndSync(
            csvText = csv,
            sourceLabel = "UnitTest",
            firebaseUrlOverride = "https://example-rtdb.firebaseio.com",
            firebaseTokenOverride = "tok123"
        )

        assertEquals(2, result.sites.size)
        assertEquals(2, CellSiteRepository.sites.value.size)
        assertTrue("Cache file must be persisted", tempFile.exists())
        assertEquals("https://example-rtdb.firebaseio.com/fleet/cellSites.json?auth=tok123", http.lastPutUrl)
        assertNotNull(http.lastPutBody)
        assertTrue(http.lastPutBody!!.contains("NK_01"))

        // Re-initialize from disk cache (simulating app restart offline)
        CellSiteRepository.initForTesting(tempFile, FakeCellSiteHttpClient(getResponse = null))
        assertEquals(2, CellSiteRepository.sites.value.size)
        assertEquals("NK_01", CellSiteRepository.sites.value.first().siteName)
        tempFile.delete()
    }

    @Test
    fun pullFromCloudSync_replacesLocalOnlyWhenCloudTimestampIsNewer() {
        val tempFile = File.createTempFile("cell_sites_pull", ".json").apply { delete() }
        val cloudJson = CellSiteRepository.serializePayload(
            sites = listOf(
                CellSiteRecord("CLOUD_SITE", 17.85, 102.79, 45.0, 303, 65.0, 500.0, "B1", "AIS")
            ),
            updatedAt = 2_000_000_000_000L,
            source = "NOC v1.19.0"
        )
        val http = FakeCellSiteHttpClient(getResponse = cloudJson)
        CellSiteRepository.initForTesting(tempFile, http)

        val pulled = CellSiteRepository.pullFromCloudSync(
            firebaseUrlOverride = "https://example-rtdb.firebaseio.com"
        )
        assertTrue(pulled)
        assertEquals(1, CellSiteRepository.sites.value.size)
        assertEquals("CLOUD_SITE", CellSiteRepository.sites.value.first().siteName)

        // Older cloud snapshot must NOT overwrite newer local cache
        val olderJson = CellSiteRepository.serializePayload(
            sites = listOf(CellSiteRecord("STALE_SITE", 13.0, 100.0, 0.0, 1)),
            updatedAt = 1_000_000_000_000L,
            source = "Old"
        )
        http.getResponse = olderJson
        val pulledOlder = CellSiteRepository.pullFromCloudSync(
            firebaseUrlOverride = "https://example-rtdb.firebaseio.com"
        )
        assertFalse(pulledOlder)
        assertEquals("CLOUD_SITE", CellSiteRepository.sites.value.first().siteName)
        tempFile.delete()
    }
}
