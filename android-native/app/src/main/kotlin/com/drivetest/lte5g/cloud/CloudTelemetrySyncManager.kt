package com.drivetest.lte5g.cloud

import android.content.Context
import android.util.Log
import com.drivetest.lte5g.model.CellMetrics
import com.drivetest.lte5g.model.DriveTestSample
import com.drivetest.lte5g.model.DriveTestSession
import com.drivetest.lte5g.model.LteMetrics
import com.drivetest.lte5g.model.NrMetrics
import com.drivetest.lte5g.model.QosMetrics
import com.drivetest.lte5g.model.RatLockMode
import com.drivetest.lte5g.model.RatType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object CloudTelemetrySyncManager {
    private const val TAG = "CloudTelemetrySync"
    const val MAX_OFFLINE_QUEUE_SIZE = 5000

    private var ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

    private var storageDir: File? = null
    private var isInitialized = false

    private data class TelemetryWorkItem(
        val config: CloudConfig,
        val sessionHeader: DriveTestSession,
        val sample: DriveTestSample
    )

    private const val LIVE_CHANNEL_CAPACITY = 64
    private val telemetryChannel = Channel<TelemetryWorkItem>(
        capacity = LIVE_CHANNEL_CAPACITY,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    @Volatile
    private var consumerStarted = false

    @Volatile
    private var lastActiveSession: DriveTestSession? = null
    @Volatile
    private var lastActiveSessionId: String? = null

    private fun ensureConsumerStarted() {
        if (consumerStarted) return
        synchronized(this) {
            if (consumerStarted) return
            consumerStarted = true
            scope.launch(ioDispatcher) {
                for (item in telemetryChannel) {
                    try {
                        val heartbeatJson = buildVehicleHeartbeatJson(item.config, item.sessionHeader, item.sample)
                        val trailPointJson = buildTrailPointJson(item.sample)
                        val sessionMetaJson = buildSessionMetadataJson(
                            item.config,
                            item.sessionHeader,
                            item.sample,
                            isRecording = true
                        )

                        val success = trySendTelemetry(
                            item.config,
                            heartbeatJson,
                            item.sessionHeader.id.toString(),
                            trailPointJson,
                            sessionMetaJson
                        )
                        if (!success) {
                            saveToOfflineQueue(
                                heartbeatJson,
                                item.sessionHeader.id.toString(),
                                trailPointJson,
                                sessionMetaJson
                            )
                        } else {
                            flushOfflineQueueAsync(item.config)
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Telemetry worker iteration failed: ${e.message}")
                    }
                }
            }
        }
    }

    fun resetForTesting() {
        lastActiveSession = null
        lastActiveSessionId = null
    }

    fun init(context: Context, customDir: File? = null, dispatcher: CoroutineDispatcher = Dispatchers.IO) {
        CloudConfigRepository.init(context)
        storageDir = customDir ?: File(context.filesDir, "cloud_queue").apply { if (!exists()) mkdirs() }
        ioDispatcher = dispatcher
        isInitialized = true
    }

    fun setStorageDirForTesting(dir: File, dispatcher: CoroutineDispatcher = Dispatchers.IO) {
        storageDir = dir
        ioDispatcher = dispatcher
        isInitialized = true
    }

    /**
     * Categorize RF anomaly state for live NOC alerts.
     */
    fun computeAlertState(rsrp: Int?, sinr: Double?): String {
        return when {
            rsrp != null && rsrp <= -110 -> "COVERAGE_HOLE"
            rsrp != null && rsrp >= -95 && sinr != null && sinr < 0.0 -> "INTERFERENCE"
            else -> "NORMAL"
        }
    }

    fun extractPrimaryMetrics(sample: DriveTestSample): Triple<String, Int?, Double?> {
        val rat = sample.metrics.ratType.name
        val rsrp = sample.metrics.nr?.ssRsrp ?: sample.metrics.lte?.rsrp
        val sinr = sample.metrics.nr?.ssSinr ?: sample.metrics.lte?.rssnr
        return Triple(rat, rsrp, sinr)
    }

    private fun extractBandLabel(metrics: CellMetrics): String? =
        metrics.nr?.band?.let { "n$it" } ?: metrics.lte?.band?.let { "B$it" }

    private fun extractCellIdString(metrics: CellMetrics): String? =
        metrics.nr?.nci?.toString() ?: metrics.lte?.eci?.toString()

    private fun putSim2Fields(root: JSONObject, sim2: CellMetrics, includeExtendedFields: Boolean) {
        val sim2Rsrp = sim2.nr?.ssRsrp ?: sim2.lte?.rsrp
        val sim2Rsrq = sim2.nr?.ssRsrq ?: sim2.lte?.rsrq
        val sim2Sinr = sim2.nr?.ssSinr ?: sim2.lte?.rssnr
        val sim2Pci = sim2.nr?.pci ?: sim2.lte?.pci
        val sim2Band = extractBandLabel(sim2)

        sim2.operatorAlpha?.takeIf { it.isNotBlank() }?.let { root.put("sim2Operator", it) }
        root.put("sim2Rat", sim2.ratType.name)
        sim2Band?.let { root.put("sim2Band", it) }
        sim2Pci?.let { root.put("sim2Pci", it) }
        sim2Rsrp?.let { root.put("sim2Rsrp", it) }
        sim2Rsrq?.let { root.put("sim2Rsrq", it) }
        sim2Sinr?.let { root.put("sim2Sinr", it) }

        if (includeExtendedFields) {
            sim2.simDisplayName?.takeIf { it.isNotBlank() }?.let { root.put("sim2Name", it) }
            sim2.plmn?.takeIf { it.isNotBlank() }?.let { root.put("sim2Plmn", it) }
            val sim2Arfcn = sim2.nr?.nrArfcn ?: sim2.lte?.earfcn
            val sim2Tac = sim2.nr?.tac ?: sim2.lte?.tac
            val sim2CellId = extractCellIdString(sim2)
            sim2Arfcn?.let { root.put("sim2Arfcn", it) }
            sim2.lte?.cqi?.let { root.put("sim2Cqi", it) }
            sim2Tac?.let { root.put("sim2Tac", it) }
            sim2CellId?.let { root.put("sim2CellId", it) }
        }
    }

    private fun putQosFields(root: JSONObject, qos: QosMetrics) {
        qos.pingMs?.let { root.put("pingMs", it) }
        qos.jitterMs?.let { root.put("jitterMs", it) }
        qos.packetLossPct?.let { root.put("lossPct", it) }
        qos.downloadMbps?.let { root.put("dlMbps", it) }
        qos.uploadMbps?.let { root.put("ulMbps", it) }
        if (qos.measuredAt > 0L) root.put("qosAt", qos.measuredAt)
        qos.throughputMeasuredAt?.let { root.put("qosTpAt", it) }
    }

    /**
     * Build the JSON payload for the live vehicle status node (/fleet/vehicles/{vehicleId}).
     */
    fun buildVehicleHeartbeatJson(
        config: CloudConfig,
        session: DriveTestSession,
        sample: DriveTestSample
    ): String {
        val (rat, rsrp, sinr) = extractPrimaryMetrics(sample)
        val rsrq = sample.metrics.nr?.ssRsrq ?: sample.metrics.lte?.rsrq
        val pci = sample.metrics.nr?.pci ?: sample.metrics.lte?.pci
        val band = extractBandLabel(sample.metrics)
        val cellId = extractCellIdString(sample.metrics)
        val alertState = computeAlertState(rsrp, sinr)

        val root = JSONObject().apply {
            put("vehicleId", config.vehicleId)
            put("deviceInstallId", CloudConfigRepository.getDeviceInstallId())
            put("sessionId", session.id.toString())
            put("isRecording", true)
            put("updatedAt", sample.timestamp)
            put("lat", sample.latitude)
            put("lon", sample.longitude)
            put("speedKmh", sample.speedKmh.toDouble())
            put("accuracyM", sample.accuracyMeters.toDouble())
            put("bearing", sample.bearing.toDouble())
            put("rat", rat)
            band?.let { put("band", it) }
            pci?.let { put("pci", it) }
            cellId?.let { put("cellId", it) }
            rsrp?.let { put("rsrp", it) }
            rsrq?.let { put("rsrq", it) }
            sinr?.let { put("sinr", it) }
            sample.metrics.operatorAlpha?.let { put("operator", it) }

            // Dual-SIM secondary info
            sample.metricsSim2?.let { putSim2Fields(this, it, includeExtendedFields = false) }
            sample.qos?.let { putQosFields(this, it) }

            put("sampleCount", session.samples.size + 1)
            put("alertState", alertState)
        }
        return root.toString()
    }

    /**
     * Build the JSON payload for a breadcrumb trail sample (/fleet/trails/{sessionId}/{sampleId}).
     * Preserves all legacy top-level SIM 1 keys and appends full SIM 1 + SIM 2 RF fields when present.
     */
    fun buildTrailPointJson(sample: DriveTestSample): String {
        val m1 = sample.metrics
        val (rat, rsrp, sinr) = extractPrimaryMetrics(sample)
        val rsrq = m1.nr?.ssRsrq ?: m1.lte?.rsrq
        val pci = m1.nr?.pci ?: m1.lte?.pci
        val arfcn = m1.nr?.nrArfcn ?: m1.lte?.earfcn
        val band = extractBandLabel(m1)
        val tac = m1.nr?.tac ?: m1.lte?.tac
        val cellId = extractCellIdString(m1)
        val simName = m1.simDisplayName?.takeIf { it.isNotBlank() }
            ?: sample.simDisplayName?.takeIf { it.isNotBlank() }

        val root = JSONObject().apply {
            put("ts", sample.timestamp)
            put("lat", sample.latitude)
            put("lon", sample.longitude)
            put("alt", sample.altitude)
            put("speed", sample.speedKmh.toDouble())
            put("bearing", sample.bearing.toDouble())
            put("accuracyM", sample.accuracyMeters.toDouble())
            put("cadenceSec", sample.cadence.intervalMs / 1000L)
            put("rat", rat)
            simName?.let { put("simName", it) }
            m1.operatorAlpha?.takeIf { it.isNotBlank() }?.let { put("operator", it) }
            m1.plmn?.takeIf { it.isNotBlank() }?.let { put("plmn", it) }
            pci?.let { put("pci", it) }
            arfcn?.let { put("arfcn", it) }
            band?.let { put("band", it) }
            rsrp?.let { put("rsrp", it) }
            rsrq?.let { put("rsrq", it) }
            sinr?.let { put("sinr", it) }
            m1.lte?.cqi?.let { put("cqi", it) }
            tac?.let { put("tac", it) }
            cellId?.let { put("cellId", it) }

            // Dual-SIM secondary RF fields (omitted cleanly on single-SIM devices)
            sample.metricsSim2?.let { putSim2Fields(this, it, includeExtendedFields = true) }
            sample.qos?.let { putQosFields(this, it) }
        }
        return root.toString()
    }

    fun calculateAverageRsrp(session: DriveTestSession, sample: DriveTestSample? = null): Double? {
        if (session.samples.isEmpty()) {
            return session.avgRsrp?.toDouble()
                ?: sample?.let { (it.metrics.nr?.ssRsrp ?: it.metrics.lte?.rsrp)?.toDouble() }
        }
        val existingRsrps = session.samples.mapNotNull { it.metrics.nr?.ssRsrp ?: it.metrics.lte?.rsrp }
        val allRsrps = if (sample != null && !session.samples.any { it.id == sample.id }) {
            val sRsrp = sample.metrics.nr?.ssRsrp ?: sample.metrics.lte?.rsrp
            if (sRsrp != null) existingRsrps + sRsrp else existingRsrps
        } else {
            existingRsrps
        }
        return when {
            allRsrps.isNotEmpty() -> {
                val avg = allRsrps.average()
                kotlin.math.round(avg * 10.0) / 10.0
            }
            session.avgRsrp != null -> session.avgRsrp.toDouble()
            sample != null -> {
                val sRsrp = sample.metrics.nr?.ssRsrp ?: sample.metrics.lte?.rsrp
                sRsrp?.toDouble()
            }
            else -> null
        }
    }

    fun calculateSampleCount(session: DriveTestSession, sample: DriveTestSample? = null): Int {
        return when {
            session.samples.isNotEmpty() && sample != null && !session.samples.any { it.id == sample.id } -> session.samples.size + 1
            session.samples.isNotEmpty() -> session.samples.size
            session.sampleCount > 0 -> session.sampleCount
            sample != null -> 1
            else -> 0
        }
    }

    /**
     * Build the JSON payload for session metadata node (/fleet/sessions/{sessionId}).
     */
    fun buildSessionMetadataJson(
        config: CloudConfig,
        session: DriveTestSession,
        sample: DriveTestSample? = null,
        isRecording: Boolean = true
    ): String {
        val (rat, _, _) = if (sample != null) {
            extractPrimaryMetrics(sample)
        } else {
            val lastSample = session.samples.lastOrNull()
            if (lastSample != null) {
                extractPrimaryMetrics(lastSample)
            } else {
                val fallbackRat = when (session.ratLockMode) {
                    RatLockMode.NR_ONLY -> "NR_SA"
                    RatLockMode.LTE_ONLY -> "LTE"
                    else -> "AUTO"
                }
                Triple(fallbackRat, null, null)
            }
        }

        val operator = sample?.metrics?.operatorAlpha
            ?: session.samples.lastOrNull()?.metrics?.operatorAlpha
            ?: session.simDisplayName

        val avgRsrp = calculateAverageRsrp(session, sample)
        val sampleCount = calculateSampleCount(session, sample)
        val updatedAt = sample?.timestamp ?: System.currentTimeMillis()

        val root = JSONObject().apply {
            put("sessionId", session.id.toString())
            put("sessionName", session.name)
            put("cadence", session.cadence.name)
            put("vehicleId", config.vehicleId)
            put("startTime", session.startTime)
            put("updatedAt", updatedAt)
            put("sampleCount", sampleCount)
            operator?.let { put("operator", it) }
            put("rat", rat)
            avgRsrp?.let { put("avgRsrp", it) }
            session.avgPingMs?.let { put("avgPingMs", it) }
            session.avgDlMbps?.let { put("avgDlMbps", it) }
            session.avgUlMbps?.let { put("avgUlMbps", it) }
            if (session.qosBytesUsed > 0L) put("qosBytesUsed", session.qosBytesUsed)
            put("isRecording", isRecording)
        }
        return root.toString()
    }

    /**
     * Enqueue a new sample from the foreground service loop using a bounded channel and lightweight
     * session header (never retaining the full in-memory samples list across network coroutines).
     */
    fun enqueueSample(session: DriveTestSession, sample: DriveTestSample) {
        val lightweightHeader = session.copy(samples = emptyList())
        lastActiveSession = lightweightHeader
        lastActiveSessionId = session.id.toString()

        val config = CloudConfigRepository.config.value
        if (!config.liveTelemetryEnabled || config.firebaseDbUrl.isBlank()) {
            return
        }

        ensureConsumerStarted()
        telemetryChannel.trySend(TelemetryWorkItem(config, lightweightHeader, sample))
    }

    private suspend fun trySendTelemetry(
        config: CloudConfig,
        heartbeatJson: String,
        sessionId: String,
        trailPointJson: String,
        sessionMetaJson: String? = null
    ): Boolean = withContext(ioDispatcher) {
        try {
            val authParam = if (config.firebaseAuthToken.isNotBlank()) "?auth=${config.firebaseAuthToken}" else ""
            val baseUrl = config.firebaseDbUrl.trimEnd('/')

            // 1. Update vehicle heartbeat via PUT
            val vehicleUrl = "$baseUrl/fleet/vehicles/${config.vehicleId}.json$authParam"
            val heartbeatSuccess = executeHttpRequest(vehicleUrl, "PUT", heartbeatJson)

            // 2. Append trail point via POST
            val trailUrl = "$baseUrl/fleet/trails/$sessionId.json$authParam"
            val trailSuccess = executeHttpRequest(trailUrl, "POST", trailPointJson)

            // 3. Update session metadata via PUT
            val sessionSuccess = if (sessionMetaJson != null) {
                val sessionUrl = "$baseUrl/fleet/sessions/$sessionId.json$authParam"
                executeHttpRequest(sessionUrl, "PUT", sessionMetaJson)
            } else true

            heartbeatSuccess && trailSuccess && sessionSuccess
        } catch (e: Exception) {
            Log.w(TAG, "Telemetry transmission failed: ${e.message}")
            false
        }
    }

    fun markSessionStarted(session: DriveTestSession) {
        val lightweightHeader = session.copy(samples = emptyList())
        lastActiveSession = lightweightHeader
        lastActiveSessionId = session.id.toString()

        val config = CloudConfigRepository.config.value
        if (!config.liveTelemetryEnabled || config.firebaseDbUrl.isBlank()) return

        scope.launch(ioDispatcher) {
            try {
                val authParam = if (config.firebaseAuthToken.isNotBlank()) "?auth=${config.firebaseAuthToken}" else ""
                val baseUrl = config.firebaseDbUrl.trimEnd('/')

                // 1. Write initial session metadata to /fleet/sessions/{sessionId}.json
                val sessionUrl = "$baseUrl/fleet/sessions/${session.id}.json$authParam"
                val sessionMetaJson = buildSessionMetadataJson(config, session, null, isRecording = true)
                executeHttpRequest(sessionUrl, "PUT", sessionMetaJson)

                // 2. Update vehicle state to indicate recording started
                val vehicleUrl = "$baseUrl/fleet/vehicles/${config.vehicleId}.json$authParam"
                val vehiclePayload = JSONObject().apply {
                    put("vehicleId", config.vehicleId)
                    put("deviceInstallId", CloudConfigRepository.getDeviceInstallId())
                    put("sessionId", session.id.toString())
                    put("isRecording", true)
                    put("updatedAt", System.currentTimeMillis())
                }.toString()
                executeHttpRequest(vehicleUrl, "PATCH", vehiclePayload)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to mark session started: ${e.message}")
            }
        }
    }

    fun markSessionStopped(session: DriveTestSession? = null) {
        val targetSession = session ?: lastActiveSession
        val targetSessionId = targetSession?.id?.toString() ?: lastActiveSessionId
        val config = CloudConfigRepository.config.value
        if (config.firebaseDbUrl.isBlank()) return

        scope.launch(ioDispatcher) {
            try {
                val authParam = if (config.firebaseAuthToken.isNotBlank()) "?auth=${config.firebaseAuthToken}" else ""
                val baseUrl = config.firebaseDbUrl.trimEnd('/')

                // 1. Update vehicle state to stopped
                val vehicleUrl = "$baseUrl/fleet/vehicles/${config.vehicleId}.json$authParam"
                val vehiclePayload = JSONObject().apply {
                    put("isRecording", false)
                    put("updatedAt", System.currentTimeMillis())
                }.toString()
                executeHttpRequest(vehicleUrl, "PATCH", vehiclePayload)

                // 2. Update session metadata at /fleet/sessions/{sessionId}.json
                if (targetSessionId != null) {
                    val sessionUrl = "$baseUrl/fleet/sessions/$targetSessionId.json$authParam"
                    val sessionPayload = if (targetSession != null) {
                        buildSessionMetadataJson(config, targetSession, null, isRecording = false)
                    } else {
                        JSONObject().apply {
                            put("isRecording", false)
                            put("updatedAt", System.currentTimeMillis())
                        }.toString()
                    }
                    val method = if (targetSession != null) "PUT" else "PATCH"
                    executeHttpRequest(sessionUrl, method, sessionPayload)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to mark vehicle and session stopped: ${e.message}")
            }
        }
    }

    private fun executeHttpRequest(urlString: String, method: String, payload: String?): Boolean {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(urlString)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 6000
                readTimeout = 6000
                doInput = true
                if (payload != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                }
            }

            if (payload != null) {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                    writer.write(payload)
                    writer.flush()
                }
            }

            val code = conn.responseCode
            code in 200..299
        } catch (e: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    @Synchronized
    fun saveToOfflineQueue(
        heartbeatJson: String,
        sessionId: String,
        trailPointJson: String,
        sessionMetaJson: String? = null
    ) {
        val dir = storageDir ?: return
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, "cloud_offline_queue.jsonl")

        val entry = JSONObject().apply {
            put("hb", heartbeatJson)
            put("sid", sessionId)
            put("tp", trailPointJson)
            sessionMetaJson?.let { put("sm", it) }
        }.toString()

        try {
            // Check size limit: read lines if large
            if (file.exists() && file.length() > 500_000) {
                val lines = file.readLines()
                if (lines.size >= MAX_OFFLINE_QUEUE_SIZE) {
                    // Retain the newest entries
                    val pruned = lines.takeLast(MAX_OFFLINE_QUEUE_SIZE - 500)
                    file.writeText(pruned.joinToString("\n") + "\n")
                }
            }
            file.appendText(entry + "\n")
        } catch (e: Exception) {
            Log.e(TAG, "Failed writing to offline queue", e)
        }
    }

    @Synchronized
    fun getOfflineQueueCount(): Int {
        val file = File(storageDir ?: return 0, "cloud_offline_queue.jsonl")
        if (!file.exists()) return 0
        return try {
            file.useLines { it.count() }
        } catch (_: Exception) {
            0
        }
    }

    fun flushOfflineQueueIfAny() {
        val config = CloudConfigRepository.config.value
        if (!config.liveTelemetryEnabled || config.firebaseDbUrl.isBlank()) return
        flushOfflineQueueAsync(config)
    }

    private fun flushOfflineQueueAsync(config: CloudConfig) {
        val dir = storageDir ?: return
        val file = File(dir, "cloud_offline_queue.jsonl")
        if (!file.exists() || file.length() == 0L) return

        scope.launch(ioDispatcher) {
            flushOfflineQueueSync(config)
        }
    }

    @Synchronized
    fun flushOfflineQueueSync(config: CloudConfig): Int {
        val dir = storageDir ?: return 0
        val file = File(dir, "cloud_offline_queue.jsonl")
        if (!file.exists() || file.length() == 0L) return 0

        val lines = try {
            file.readLines()
        } catch (_: Exception) {
            return 0
        }
        if (lines.isEmpty()) return 0

        var flushedCount = 0
        val remainingLines = mutableListOf<String>()

        for (line in lines) {
            if (line.isBlank()) continue
            try {
                val obj = JSONObject(line)
                val hb = obj.getString("hb")
                val sid = obj.getString("sid")
                val tp = obj.getString("tp")
                val sm = if (obj.has("sm")) obj.getString("sm") else null

                val success = trySendTelemetrySync(config, hb, sid, tp, sm)
                if (success) {
                    flushedCount++
                } else {
                    remainingLines.add(line)
                }
            } catch (e: Exception) {
                // Malformed line, skip
            }
        }

        if (remainingLines.isEmpty()) {
            file.delete()
        } else {
            file.writeText(remainingLines.joinToString("\n") + "\n")
        }

        return flushedCount
    }

    private fun trySendTelemetrySync(
        config: CloudConfig,
        heartbeatJson: String,
        sessionId: String,
        trailPointJson: String,
        sessionMetaJson: String? = null
    ): Boolean {
        val authParam = if (config.firebaseAuthToken.isNotBlank()) "?auth=${config.firebaseAuthToken}" else ""
        val baseUrl = config.firebaseDbUrl.trimEnd('/')

        val vehicleUrl = "$baseUrl/fleet/vehicles/${config.vehicleId}.json$authParam"
        val heartbeatSuccess = executeHttpRequest(vehicleUrl, "PUT", heartbeatJson)

        val trailUrl = "$baseUrl/fleet/trails/$sessionId.json$authParam"
        val trailSuccess = executeHttpRequest(trailUrl, "POST", trailPointJson)

        val sessionSuccess = if (sessionMetaJson != null) {
            val sessionUrl = "$baseUrl/fleet/sessions/$sessionId.json$authParam"
            executeHttpRequest(sessionUrl, "PUT", sessionMetaJson)
        } else true

        return heartbeatSuccess && trailSuccess && sessionSuccess
    }

    suspend fun testFirebaseConnection(dbUrl: String, authToken: String?): Result<String> = withContext(ioDispatcher) {
        val cleanUrl = dbUrl.trim().trimEnd('/')
        if (cleanUrl.isBlank() || !cleanUrl.startsWith("http")) {
            return@withContext Result.failure(IllegalArgumentException("URL ต้องเริ่มต้นด้วย https://"))
        }

        val authParam = if (!authToken.isNullOrBlank()) "?auth=${authToken.trim()}" else ""
        val testUrl = "$cleanUrl/.json$authParam"

        var conn: HttpURLConnection? = null
        try {
            val url = URL(testUrl)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                doInput = true
                setRequestProperty("Accept", "application/json")
            }

            val code = conn.responseCode
            if (code in 200..299) {
                Result.success("เชื่อมต่อ Firebase Realtime Database สำเร็จ (HTTP $code)")
            } else {
                val err = conn.errorStream?.bufferedReader()?.use(BufferedReader::readText) ?: "HTTP $code"
                Result.failure(Exception("การเชื่อมต่อล้มเหลว: $err (HTTP $code)"))
            }
        } catch (e: Exception) {
            Result.failure(Exception("ไม่สามารถเชื่อมต่อได้: ${e.message}"))
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Extracts any queued offline trail points for [sessionId] from `cloud_offline_queue.jsonl`
     * without removing them from the upload queue, so crash recovery can restore local samples.
     */
    @Synchronized
    fun extractOfflineQueuedSamplesForSession(sessionId: Long): List<DriveTestSample> {
        val dir = storageDir ?: return emptyList()
        val file = File(dir, "cloud_offline_queue.jsonl")
        if (!file.exists() || file.length() == 0L) return emptyList()
        val targetSid = sessionId.toString()
        val recovered = ArrayList<DriveTestSample>()
        var nextId = 1L
        try {
            file.forEachLine { line ->
                if (line.isBlank()) return@forEachLine
                try {
                    val obj = JSONObject(line)
                    if (obj.optString("sid") != targetSid) return@forEachLine
                    val tpRaw = obj.optString("tp")
                    if (tpRaw.isBlank()) return@forEachLine
                    val tp = JSONObject(tpRaw)
                    parseTrailPointToSample(sessionId, nextId++, tp)?.let { recovered.add(it) }
                } catch (_: Exception) {
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed extracting offline queued samples for $sessionId: ${e.message}")
        }
        return recovered.sortedBy { it.timestamp }
    }

    /**
     * Fetches breadcrumb trail points for [sessionId] from Firebase RTDB `/fleet/trails/{sessionId}.json`
     * to reconcile local sessions that lost samples prior to crash-safe NDJSON persistence.
     */
    fun fetchTrailPointsForSession(sessionId: Long, config: CloudConfig = CloudConfigRepository.config.value): List<DriveTestSample> {
        if (config.firebaseDbUrl.isBlank()) return emptyList()
        val baseUrl = config.firebaseDbUrl.trimEnd('/')
        val authParam = if (config.firebaseAuthToken.isNotBlank()) "?auth=${config.firebaseAuthToken}" else ""
        val trailUrl = "$baseUrl/fleet/trails/$sessionId.json$authParam"
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(trailUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 10000
                doInput = true
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) {
                return emptyList()
            }
            val body = conn.inputStream.bufferedReader().use(BufferedReader::readText)
            parseTrailJsonMapToSamples(sessionId, body)
        } catch (e: Exception) {
            Log.w(TAG, "Failed fetching Firebase trail for $sessionId: ${e.message}")
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    internal fun parseTrailJsonMapToSamples(sessionId: Long, jsonBody: String): List<DriveTestSample> {
        val trimmed = jsonBody.trim()
        if (trimmed.isEmpty() || trimmed == "null") return emptyList()
        val root = JSONObject(trimmed)
        val result = ArrayList<DriveTestSample>(root.length())
        var nextId = 1L
        val keys = root.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val tp = root.optJSONObject(key) ?: continue
            parseTrailPointToSample(sessionId, nextId++, tp)?.let { result.add(it) }
        }
        return result.sortedBy { it.timestamp }.mapIndexed { idx, s -> s.copy(id = idx + 1L) }
    }

    private fun parseTrailPointToSample(sessionId: Long, sampleId: Long, tp: JSONObject): DriveTestSample? {
        val ts = tp.optLong("ts", 0L)
        if (ts <= 0L) return null
        val lat = tp.optDouble("lat", Double.NaN)
        val lon = tp.optDouble("lon", Double.NaN)
        if (lat.isNaN() || lon.isNaN()) return null

        val speed = tp.optDouble("speed", 0.0).toFloat()
        val alt = tp.optDouble("alt", 0.0)
        val bearing = tp.optDouble("bearing", 0.0).toFloat()
        val accuracyM = tp.optDouble("accuracyM", 0.0).toFloat()
        val cadence = when (tp.optLong("cadenceSec", 1L)) {
            5L -> com.drivetest.lte5g.model.MeasurementCadence.ECO
            2L -> com.drivetest.lte5g.model.MeasurementCadence.STANDARD
            else -> com.drivetest.lte5g.model.MeasurementCadence.PRECISE
        }

        val sim1Metrics = parseCellMetricsFromTrailPoint(
            tp = tp,
            ratKey = "rat",
            rsrpKey = "rsrp",
            rsrqKey = "rsrq",
            sinrKey = "sinr",
            pciKey = "pci",
            arfcnKey = "arfcn",
            bandKey = "band",
            cqiKey = "cqi",
            tacKey = "tac",
            cellIdKey = "cellId",
            operatorKey = "operator",
            plmnKey = "plmn",
            simNameKey = "simName",
            slotIndex = 0
        )

        val hasSim2 = tp.has("sim2Rat") || tp.has("sim2Rsrp") || tp.has("sim2Sinr") ||
            tp.has("sim2Pci") || tp.has("sim2Operator") || tp.has("sim2Band") ||
            tp.has("sim2Rsrq") || tp.has("sim2Arfcn") || tp.has("sim2CellId")

        val sim2Metrics = if (hasSim2) {
            parseCellMetricsFromTrailPoint(
                tp = tp,
                ratKey = "sim2Rat",
                rsrpKey = "sim2Rsrp",
                rsrqKey = "sim2Rsrq",
                sinrKey = "sim2Sinr",
                pciKey = "sim2Pci",
                arfcnKey = "sim2Arfcn",
                bandKey = "sim2Band",
                cqiKey = "sim2Cqi",
                tacKey = "sim2Tac",
                cellIdKey = "sim2CellId",
                operatorKey = "sim2Operator",
                plmnKey = "sim2Plmn",
                simNameKey = "sim2Name",
                slotIndex = 1
            )
        } else null

        val qosMetrics = parseQosFromTrailPoint(tp)

        return DriveTestSample(
            id = sampleId,
            sessionId = sessionId,
            timestamp = ts,
            latitude = lat,
            longitude = lon,
            altitude = alt,
            speedKmh = speed,
            bearing = bearing,
            accuracyMeters = accuracyM,
            metrics = sim1Metrics,
            metricsSim2 = sim2Metrics,
            cadence = cadence,
            simDisplayName = sim1Metrics.simDisplayName,
            qos = qosMetrics
        )
    }

    private fun parseQosFromTrailPoint(tp: JSONObject): QosMetrics? {
        val pingMs = if (tp.has("pingMs") && !tp.isNull("pingMs")) tp.optDouble("pingMs").takeIf { it.isFinite() } else null
        val jitterMs = if (tp.has("jitterMs") && !tp.isNull("jitterMs")) tp.optDouble("jitterMs").takeIf { it.isFinite() } else null
        val lossPct = if (tp.has("lossPct") && !tp.isNull("lossPct")) tp.optDouble("lossPct").takeIf { it.isFinite() } else null
        val dlMbps = if (tp.has("dlMbps") && !tp.isNull("dlMbps")) tp.optDouble("dlMbps").takeIf { it.isFinite() } else null
        val ulMbps = if (tp.has("ulMbps") && !tp.isNull("ulMbps")) tp.optDouble("ulMbps").takeIf { it.isFinite() } else null
        if (pingMs == null && jitterMs == null && lossPct == null && dlMbps == null && ulMbps == null) {
            return null
        }
        val measuredAt = tp.optLong("qosAt", tp.optLong("ts", 0L))
        val throughputMeasuredAt = if (tp.has("qosTpAt") && !tp.isNull("qosTpAt")) tp.optLong("qosTpAt") else null
        return QosMetrics(
            pingMs = pingMs,
            jitterMs = jitterMs,
            packetLossPct = lossPct,
            downloadMbps = dlMbps,
            uploadMbps = ulMbps,
            measuredAt = measuredAt,
            throughputMeasuredAt = throughputMeasuredAt
        )
    }

    private fun parseCellMetricsFromTrailPoint(
        tp: JSONObject,
        ratKey: String,
        rsrpKey: String,
        rsrqKey: String,
        sinrKey: String,
        pciKey: String,
        arfcnKey: String,
        bandKey: String,
        cqiKey: String,
        tacKey: String,
        cellIdKey: String,
        operatorKey: String,
        plmnKey: String,
        simNameKey: String,
        slotIndex: Int
    ): CellMetrics {
        val ratStr = tp.optString(ratKey, RatType.UNKNOWN.name)
        val rat = try { RatType.valueOf(ratStr) } catch (_: Exception) { RatType.UNKNOWN }
        val rsrp = if (tp.has(rsrpKey) && !tp.isNull(rsrpKey)) tp.optInt(rsrpKey) else null
        val rsrq = if (tp.has(rsrqKey) && !tp.isNull(rsrqKey)) tp.optInt(rsrqKey) else null
        val sinr = if (tp.has(sinrKey) && !tp.isNull(sinrKey)) tp.optDouble(sinrKey) else null
        val pci = if (tp.has(pciKey) && !tp.isNull(pciKey)) tp.optInt(pciKey) else null
        val arfcn = if (tp.has(arfcnKey) && !tp.isNull(arfcnKey)) tp.optInt(arfcnKey) else null
        val bandStr = if (tp.has(bandKey) && !tp.isNull(bandKey)) tp.optString(bandKey).takeIf { it.isNotBlank() } else null
        val bandNum = bandStr?.removePrefix("n")?.removePrefix("N")?.removePrefix("B")?.removePrefix("b")?.toIntOrNull()
        val cqi = if (tp.has(cqiKey) && !tp.isNull(cqiKey)) tp.optInt(cqiKey) else null
        val tac = if (tp.has(tacKey) && !tp.isNull(tacKey)) tp.optInt(tacKey) else null
        val cellId = if (tp.has(cellIdKey) && !tp.isNull(cellIdKey)) tp.optString(cellIdKey).toLongOrNull() else null
        val operator = if (tp.has(operatorKey) && !tp.isNull(operatorKey)) tp.optString(operatorKey).takeIf { it.isNotBlank() } else null
        val plmn = if (tp.has(plmnKey) && !tp.isNull(plmnKey)) tp.optString(plmnKey).takeIf { it.isNotBlank() } else null
        val simName = if (tp.has(simNameKey) && !tp.isNull(simNameKey)) tp.optString(simNameKey).takeIf { it.isNotBlank() } else null

        val isNrNsaBand = rat == RatType.NR_NSA && bandStr?.startsWith("n", ignoreCase = true) == true
        val lte = when {
            rat == RatType.LTE || (rat == RatType.NR_NSA && !isNrNsaBand) -> LteMetrics(
                pci = pci,
                eci = cellId,
                tac = tac,
                earfcn = arfcn,
                band = bandNum,
                rsrp = rsrp,
                rsrq = rsrq,
                rssnr = sinr,
                cqi = cqi
            )
            isNrNsaBand && cqi != null -> LteMetrics(
                pci = null,
                eci = null,
                tac = null,
                earfcn = null,
                band = null,
                rsrp = null,
                rsrq = null,
                rssnr = null,
                cqi = cqi
            )
            else -> null
        }
        val nr = if (rat == RatType.NR_SA || isNrNsaBand) {
            NrMetrics(
                pci = pci,
                nci = cellId,
                tac = tac,
                nrArfcn = arfcn,
                band = bandNum,
                ssRsrp = rsrp,
                ssRsrq = rsrq,
                ssSinr = sinr,
                csiRsrp = null,
                csiRsrq = null,
                csiSinr = null,
                isNsa = (rat == RatType.NR_NSA)
            )
        } else null

        return CellMetrics(
            ratType = rat,
            plmn = plmn,
            operatorAlpha = operator,
            lte = lte,
            nr = nr,
            selectedSimSlot = slotIndex,
            simDisplayName = simName
        )
    }
}
