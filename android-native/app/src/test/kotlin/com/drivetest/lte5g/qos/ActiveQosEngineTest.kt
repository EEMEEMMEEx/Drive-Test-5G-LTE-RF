package com.drivetest.lte5g.qos

import com.drivetest.lte5g.cloud.CloudConfig
import com.drivetest.lte5g.cloud.CloudTelemetrySyncManager
import com.drivetest.lte5g.data.SessionRepository
import com.drivetest.lte5g.model.CellMetrics
import com.drivetest.lte5g.model.DriveTestSample
import com.drivetest.lte5g.model.DriveTestSession
import com.drivetest.lte5g.model.LteMetrics
import com.drivetest.lte5g.model.QosMetrics
import com.drivetest.lte5g.model.RatType
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ActiveQosEngineTest {

    private class FakeQosTransport(
        private val pingResults: List<QosPingProbeResult> = emptyList(),
        private val dlResult: QosTransferResult = QosTransferResult(true, 2L * 1024L * 1024L, 200L),
        private val ulResult: QosTransferResult = QosTransferResult(true, 1L * 1024L * 1024L, 400L)
    ) : QosHttpTransport {
        var pingIdx = 0
        val calledUrls = mutableListOf<String>()

        override fun ping(urlString: String, authToken: String, timeoutMs: Int): QosPingProbeResult {
            calledUrls.add(urlString)
            return pingResults.getOrElse(pingIdx++) { QosPingProbeResult(false, null, "eof") }
        }

        override fun download(urlString: String, authToken: String, timeoutMs: Int): QosTransferResult {
            calledUrls.add(urlString)
            return dlResult
        }

        override fun upload(urlString: String, payloadBytes: Int, authToken: String, timeoutMs: Int): QosTransferResult {
            calledUrls.add(urlString)
            return ulResult
        }
    }

    @Test
    fun resolveBaseUrl_prefersCustomAndDerivesOriginFromCloudUploadUrl() {
        assertEquals(
            "https://custom-qos.example.com",
            ActiveQosEngine.resolveBaseUrl("https://custom-qos.example.com/api/qos/ping/", "https://worker.example.dev/api/drive-upload")
        )
        assertEquals(
            "https://drivetest-noc.example.workers.dev",
            ActiveQosEngine.resolveBaseUrl("", "https://drivetest-noc.example.workers.dev/api/drive-upload")
        )
        assertEquals(
            "https://qos.local:8443",
            ActiveQosEngine.resolveBaseUrl("qos.local:8443/", null)
        )
        assertNull(ActiveQosEngine.resolveBaseUrl("", ""))
    }

    @Test
    fun measurePingBurst_computesMedianJitterAndPacketLoss() {
        val transport = FakeQosTransport(
            pingResults = listOf(
                QosPingProbeResult(true, 20.0),
                QosPingProbeResult(true, 30.0),
                QosPingProbeResult(false, null, "timeout"),
                QosPingProbeResult(true, 24.0),
                QosPingProbeResult(true, 28.0)
            )
        )
        val engine = ActiveQosEngine(transport = transport, clockMs = { 1700000005000L })
        val res = engine.measurePingBurst("https://drivetest-noc.workers.dev", probeCount = 5)

        // Sorted successes: [20.0, 24.0, 28.0, 30.0] -> median 26.0
        assertEquals(26.0, res.pingMs!!, 0.01)
        // Consecutive diffs: |30-20|=10, |24-30|=6, |28-24|=4 -> avg 6.666 -> 6.7
        assertEquals(6.7, res.jitterMs!!, 0.01)
        // 1 failed out of 5 -> 20.0%
        assertEquals(20.0, res.packetLossPct!!, 0.01)
        assertEquals(1700000005000L, res.measuredAt)
        assertEquals("drivetest-noc.workers.dev", res.serverLabel)
    }

    @Test
    fun measureThroughputCycle_computesMbpsAndTracksBytes() {
        // 2 MB in 200 ms -> (2097152 * 8) / 0.2 / 1e6 = 83.886 -> 83.89 Mbps
        // 1 MB in 400 ms -> (1048576 * 8) / 0.4 / 1e6 = 20.971 -> 20.97 Mbps
        val transport = FakeQosTransport(
            pingResults = listOf(
                QosPingProbeResult(true, 18.0),
                QosPingProbeResult(true, 22.0)
            ),
            dlResult = QosTransferResult(true, 2L * 1024L * 1024L, 200L),
            ulResult = QosTransferResult(true, 1L * 1024L * 1024L, 400L)
        )
        val engine = ActiveQosEngine(transport = transport, clockMs = { 1700000010000L })
        val res = engine.measureThroughputCycle(
            baseUrl = "https://drivetest-noc.workers.dev",
            downloadSizeMb = 2,
            uploadSizeMb = 1,
            includePing = true,
            pingProbes = 2
        )

        assertEquals(20.0, res.pingMs!!, 0.01)
        assertEquals(83.89, res.downloadMbps!!, 0.01)
        assertEquals(20.97, res.uploadMbps!!, 0.01)
        assertEquals(1700000010000L, res.throughputMeasuredAt)
        assertTrue(res.bytesUsedThisTest >= 3L * 1024L * 1024L)
    }

    @Test
    fun dataCapGuard_enforcesSessionLimit() {
        val mb = ActiveQosEngine.BYTES_PER_MB
        assertTrue(ActiveQosEngine.canRunThroughputWithinCap(96L * mb, 2, 1, 100))
        assertFalse(ActiveQosEngine.canRunThroughputWithinCap(98L * mb, 2, 1, 100))
        assertFalse(ActiveQosEngine.isDataCapReached(99L * mb, 100))
        assertTrue(ActiveQosEngine.isDataCapReached(100L * mb, 100))
    }

    @Test
    fun sessionRepositoryAndCloudSync_preserveQosAndDeduplicateAverages() {
        val tempDir: File = Files.createTempDirectory("qos_repo_test").toFile()
        try {
            SessionRepository.resetForTesting()
            SessionRepository.initStorage(tempDir)
            val session = SessionRepository.createNewSession(name = "QoS Field Run")

            val q1 = QosMetrics(
                pingMs = 20.0,
                jitterMs = 2.5,
                packetLossPct = 0.0,
                downloadMbps = 100.0,
                uploadMbps = 30.0,
                bytesUsedThisTest = 3L * 1024L * 1024L,
                measuredAt = 1700000010000L,
                throughputMeasuredAt = 1700000010000L,
                serverLabel = "drivetest-noc.workers.dev"
            )
            // Carried-forward snapshot on second sample (same measuredAt) must NOT double-count bytes or avg
            val q2PingOnly = QosMetrics(
                pingMs = 40.0,
                jitterMs = 5.0,
                packetLossPct = 0.0,
                downloadMbps = 100.0,
                uploadMbps = 30.0,
                bytesUsedThisTest = 2560L,
                measuredAt = 1700000020000L,
                throughputMeasuredAt = 1700000010000L,
                serverLabel = "drivetest-noc.workers.dev"
            )
            val metrics = CellMetrics(
                ratType = RatType.LTE,
                operatorAlpha = "AIS",
                lte = LteMetrics(101, 1L, 1, 1850, 3, -85, -10, 15.0, 12)
            )
            val s1 = DriveTestSample(1, session.id, 1700000010000L, 13.75, 100.50, 10.0, 40f, 90f, 3f, metrics, qos = q1)
            val s2 = DriveTestSample(2, session.id, 1700000011000L, 13.751, 100.501, 10.0, 40f, 90f, 3f, metrics, qos = q1)
            val s3 = DriveTestSample(3, session.id, 1700000020000L, 13.752, 100.502, 10.0, 40f, 90f, 3f, metrics, qos = q2PingOnly)

            SessionRepository.addSample(s1)
            SessionRepository.addSample(s2)
            SessionRepository.addSample(s3)
            SessionRepository.finishCurrentSession()

            val saved = SessionRepository.sessions.value.first { it.id == session.id }
            assertEquals(30.0, saved.avgPingMs!!, 0.01) // (20 + 40) / 2
            assertEquals(100.0, saved.avgDlMbps!!, 0.01)
            assertEquals(30.0, saved.avgUlMbps!!, 0.01)
            assertEquals(3L * 1024L * 1024L + 2560L, saved.qosBytesUsed)

            // Verify reload from disk (NDJSON + metadata)
            SessionRepository.resetForTesting()
            SessionRepository.initStorage(tempDir)
            val reloaded = SessionRepository.ensureSessionSamplesLoaded(session.id)
            assertNotNull(reloaded)
            assertEquals(3, reloaded!!.samples.size)
            assertEquals(100.0, reloaded.samples[0].qos?.downloadMbps!!, 0.01)
            assertEquals(30.0, reloaded.avgPingMs!!, 0.01)

            // Verify Firebase telemetry JSON includes QoS fields & parses back cleanly
            val cfg = CloudConfig("CAR-01", "https://fb.example", "tok", true, "", true)
            val hb = JSONObject(CloudTelemetrySyncManager.buildVehicleHeartbeatJson(cfg, saved, s1))
            assertEquals(20.0, hb.getDouble("pingMs"), 0.01)
            assertEquals(100.0, hb.getDouble("dlMbps"), 0.01)
            assertEquals(30.0, hb.getDouble("ulMbps"), 0.01)

            val trailStr = CloudTelemetrySyncManager.buildTrailPointJson(s1)
            val parsedSamples = CloudTelemetrySyncManager.parseTrailJsonMapToSamples(
                session.id,
                """{"p1":$trailStr}"""
            )
            assertEquals(1, parsedSamples.size)
            assertEquals(100.0, parsedSamples[0].qos?.downloadMbps!!, 0.01)
            assertEquals(20.0, parsedSamples[0].qos?.pingMs!!, 0.01)
        } finally {
            SessionRepository.resetForTesting()
            tempDir.deleteRecursively()
        }
    }
}
