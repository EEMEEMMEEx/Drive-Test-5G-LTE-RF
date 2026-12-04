package com.drivetest.lte5g.qos

import com.drivetest.lte5g.model.QosMetrics
import java.io.BufferedInputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.round

data class QosPingProbeResult(
    val ok: Boolean,
    val rttMs: Double?,
    val error: String? = null
)

enum class QosUrlValidationError {
    EMPTY,
    INVALID_SCHEME,
    INVALID_URL
}

sealed interface QosUrlValidationResult {
    data class Valid(val normalizedUrl: String, val host: String) : QosUrlValidationResult
    data class Invalid(val error: QosUrlValidationError) : QosUrlValidationResult
}

enum class QosEndpointSource {
    CUSTOM,
    WORKER_DEFAULT,
    NONE
}

data class QosEndpointState(
    val resolvedUrl: String?,
    val host: String?,
    val source: QosEndpointSource,
    val customUrlError: QosUrlValidationError? = null
) {
    val isValid: Boolean
        get() = resolvedUrl != null
}

enum class QosRunErrorKind {
    CONFIG_REQUIRED,
    PROBE_FAILED,
    NETWORK_ERROR
}

sealed interface QosRunState {
    data object Idle : QosRunState
    data object Running : QosRunState
    data class Success(val metrics: QosMetrics) : QosRunState
    data class Error(val kind: QosRunErrorKind, val detail: String? = null) : QosRunState
}

data class QosConnectionTestResult(
    val ok: Boolean,
    val normalizedUrl: String?,
    val host: String?,
    val latencyMs: Double?,
    val error: String? = null,
    val validationError: QosUrlValidationError? = null
)

data class QosTransferResult(
    val ok: Boolean,
    val bytesTransferred: Long,
    val durationMs: Long,
    val error: String? = null
)

interface QosHttpTransport {
    fun ping(urlString: String, authToken: String, timeoutMs: Int): QosPingProbeResult
    fun download(urlString: String, authToken: String, timeoutMs: Int): QosTransferResult
    fun upload(urlString: String, payloadBytes: Int, authToken: String, timeoutMs: Int): QosTransferResult
}

object HttpUrlConnectionQosTransport : QosHttpTransport {
    private const val BUFFER_BYTES = 32 * 1024

    private val uploadChunk: ByteArray by lazy {
        ByteArray(BUFFER_BYTES) { idx -> ((idx * 31 + 17) and 0xFF).toByte() }
    }

    override fun ping(urlString: String, authToken: String, timeoutMs: Int): QosPingProbeResult {
        var conn: HttpURLConnection? = null
        return try {
            val startedNs = System.nanoTime()
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                useCaches = false
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("Cache-Control", "no-store, no-cache")
                if (authToken.isNotBlank()) {
                    setRequestProperty("x-app-auth", authToken.trim())
                }
            }
            val code = conn.responseCode
            runCatching {
                (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { stream ->
                    val buf = ByteArray(1024)
                    while (stream.read(buf) != -1) {
                        // drain
                    }
                }
            }
            val elapsedMs = (System.nanoTime() - startedNs) / 1_000_000.0
            if (code in 200..299) {
                QosPingProbeResult(ok = true, rttMs = elapsedMs)
            } else {
                QosPingProbeResult(ok = false, rttMs = null, error = "HTTP $code")
            }
        } catch (e: Exception) {
            QosPingProbeResult(ok = false, rttMs = null, error = e.message ?: e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }

    override fun download(urlString: String, authToken: String, timeoutMs: Int): QosTransferResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                useCaches = false
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setRequestProperty("Cache-Control", "no-store, no-cache")
                setRequestProperty("Accept-Encoding", "identity")
                if (authToken.isNotBlank()) {
                    setRequestProperty("x-app-auth", authToken.trim())
                }
            }
            val startedNs = System.nanoTime()
            val code = conn.responseCode
            if (code !in 200..299) {
                runCatching { conn.errorStream?.close() }
                return QosTransferResult(ok = false, bytesTransferred = 0L, durationMs = 0L, error = "HTTP $code")
            }
            var totalRead = 0L
            BufferedInputStream(conn.inputStream, BUFFER_BYTES).use { input ->
                val buf = ByteArray(BUFFER_BYTES)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    totalRead += n
                }
            }
            val elapsedMs = maxOf(1L, ((System.nanoTime() - startedNs) / 1_000_000L))
            QosTransferResult(ok = true, bytesTransferred = totalRead, durationMs = elapsedMs)
        } catch (e: Exception) {
            QosTransferResult(ok = false, bytesTransferred = 0L, durationMs = 0L, error = e.message ?: e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }

    override fun upload(urlString: String, payloadBytes: Int, authToken: String, timeoutMs: Int): QosTransferResult {
        var conn: HttpURLConnection? = null
        return try {
            val safePayloadBytes = payloadBytes.coerceIn(1024, ActiveQosEngine.MAX_TRANSFER_BYTES)
            conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                useCaches = false
                doOutput = true
                doInput = true
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                setFixedLengthStreamingMode(safePayloadBytes)
                setRequestProperty("Cache-Control", "no-store, no-cache")
                setRequestProperty("Content-Type", "application/octet-stream")
                if (authToken.isNotBlank()) {
                    setRequestProperty("x-app-auth", authToken.trim())
                }
            }
            val startedNs = System.nanoTime()
            var remaining = safePayloadBytes
            conn.outputStream.use { out ->
                while (remaining > 0) {
                    val toWrite = min(uploadChunk.size, remaining)
                    out.write(uploadChunk, 0, toWrite)
                    remaining -= toWrite
                }
                out.flush()
            }
            val code = conn.responseCode
            runCatching {
                (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { stream ->
                    val buf = ByteArray(1024)
                    while (stream.read(buf) != -1) {
                        // drain response
                    }
                }
            }
            val elapsedMs = maxOf(1L, ((System.nanoTime() - startedNs) / 1_000_000L))
            if (code in 200..299) {
                QosTransferResult(ok = true, bytesTransferred = safePayloadBytes.toLong(), durationMs = elapsedMs)
            } else {
                QosTransferResult(ok = false, bytesTransferred = 0L, durationMs = elapsedMs, error = "HTTP $code")
            }
        } catch (e: Exception) {
            QosTransferResult(ok = false, bytesTransferred = 0L, durationMs = 0L, error = e.message ?: e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }
}

class ActiveQosEngine(
    private val transport: QosHttpTransport = HttpUrlConnectionQosTransport,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    fun testConnection(
        baseUrl: String,
        authToken: String = "",
        timeoutMs: Int = DEFAULT_PING_TIMEOUT_MS
    ): QosConnectionTestResult {
        return when (val validation = validateBaseUrl(baseUrl)) {
            is QosUrlValidationResult.Invalid -> QosConnectionTestResult(
                ok = false,
                normalizedUrl = null,
                host = null,
                latencyMs = null,
                validationError = validation.error
            )
            is QosUrlValidationResult.Valid -> {
                val probeUrl = "${validation.normalizedUrl}/api/qos/ping?seq=0&t=${clockMs()}"
                val probe = transport.ping(probeUrl, authToken, timeoutMs)
                if (probe.ok && probe.rttMs != null && probe.rttMs.isFinite() && probe.rttMs >= 0.0) {
                    QosConnectionTestResult(
                        ok = true,
                        normalizedUrl = validation.normalizedUrl,
                        host = validation.host,
                        latencyMs = round1(probe.rttMs)
                    )
                } else {
                    QosConnectionTestResult(
                        ok = false,
                        normalizedUrl = validation.normalizedUrl,
                        host = validation.host,
                        latencyMs = null,
                        error = probe.error ?: "Unreachable"
                    )
                }
            }
        }
    }

    fun measurePingBurst(
        baseUrl: String,
        authToken: String = "",
        probeCount: Int = DEFAULT_PING_PROBES,
        timeoutMs: Int = DEFAULT_PING_TIMEOUT_MS,
        previousMetrics: QosMetrics? = null
    ): QosMetrics {
        val count = probeCount.coerceIn(1, 20)
        val cleanBase = baseUrl.trimEnd('/')
        val rtts = ArrayList<Double>(count)
        var successCount = 0

        for (i in 0 until count) {
            val probeUrl = "$cleanBase/api/qos/ping?seq=$i&t=${clockMs()}"
            val res = transport.ping(probeUrl, authToken, timeoutMs)
            if (res.ok && res.rttMs != null && res.rttMs.isFinite() && res.rttMs >= 0.0) {
                successCount++
                rtts.add(res.rttMs)
            }
        }

        val medianPing = computeMedian(rtts)?.let { round1(it) }
        val jitter = computeJitter(rtts)?.let { round1(it) }
        val lossPct = round1(((count - successCount) * 100.0) / count.toDouble())
        val now = clockMs()

        return QosMetrics(
            pingMs = medianPing,
            jitterMs = jitter,
            packetLossPct = lossPct,
            downloadMbps = previousMetrics?.downloadMbps,
            uploadMbps = previousMetrics?.uploadMbps,
            bytesUsedThisTest = successCount.toLong() * PING_PROBE_OVERHEAD_BYTES,
            measuredAt = now,
            throughputMeasuredAt = previousMetrics?.throughputMeasuredAt,
            serverLabel = extractServerLabel(cleanBase)
        )
    }

    fun measureThroughputCycle(
        baseUrl: String,
        authToken: String = "",
        downloadSizeMb: Int = 2,
        uploadSizeMb: Int = 1,
        includePing: Boolean = true,
        pingProbes: Int = DEFAULT_PING_PROBES,
        timeoutMs: Int = DEFAULT_TRANSFER_TIMEOUT_MS,
        previousMetrics: QosMetrics? = null
    ): QosMetrics {
        val cleanBase = baseUrl.trimEnd('/')
        val pingResult = if (includePing) {
            measurePingBurst(
                baseUrl = cleanBase,
                authToken = authToken,
                probeCount = pingProbes,
                timeoutMs = DEFAULT_PING_TIMEOUT_MS,
                previousMetrics = previousMetrics
            )
        } else {
            null
        }

        val dlBytes = (downloadSizeMb.coerceIn(1, 16) * BYTES_PER_MB).toInt()
        val ulBytes = (uploadSizeMb.coerceIn(1, 16) * BYTES_PER_MB).toInt()

        val dlRes = transport.download("$cleanBase/api/qos/download?bytes=$dlBytes&t=${clockMs()}", authToken, timeoutMs)
        val ulRes = transport.upload("$cleanBase/api/qos/upload?t=${clockMs()}", ulBytes, authToken, timeoutMs)

        val dlMbps = if (dlRes.ok) computeMbps(dlRes.bytesTransferred, dlRes.durationMs) else null
        val ulMbps = if (ulRes.ok) computeMbps(ulRes.bytesTransferred, ulRes.durationMs) else null
        val totalBytes = (pingResult?.bytesUsedThisTest ?: 0L) +
            (if (dlRes.ok) dlRes.bytesTransferred else 0L) +
            (if (ulRes.ok) ulRes.bytesTransferred else 0L)
        val now = clockMs()
        val hasFreshThroughput = dlMbps != null || ulMbps != null

        return QosMetrics(
            pingMs = pingResult?.pingMs ?: previousMetrics?.pingMs,
            jitterMs = pingResult?.jitterMs ?: previousMetrics?.jitterMs,
            packetLossPct = pingResult?.packetLossPct ?: previousMetrics?.packetLossPct,
            downloadMbps = dlMbps ?: previousMetrics?.downloadMbps,
            uploadMbps = ulMbps ?: previousMetrics?.uploadMbps,
            bytesUsedThisTest = totalBytes,
            measuredAt = now,
            throughputMeasuredAt = if (hasFreshThroughput) now else previousMetrics?.throughputMeasuredAt,
            serverLabel = extractServerLabel(cleanBase)
        )
    }

    companion object {
        const val DEFAULT_PING_PROBES = 5
        const val DEFAULT_PING_TIMEOUT_MS = 4_000
        const val DEFAULT_TRANSFER_TIMEOUT_MS = 20_000
        const val BYTES_PER_MB = 1024L * 1024L
        const val MAX_TRANSFER_BYTES = 16 * 1024 * 1024
        private const val PING_PROBE_OVERHEAD_BYTES = 512L

        private val EXPLICIT_SCHEME_REGEX = Regex("""^([a-zA-Z][a-zA-Z0-9+.-]*)://""")
        private val WHITESPACE_AND_CONTROL_REGEX = Regex("""[\s\u200B-\u200D\uFEFF]+""")

        /** Removes leading/trailing whitespace and embedded newlines/spaces/zero-width chars from pasted URLs. */
        fun normalizeInputUrl(raw: String?): String =
            raw?.replace(WHITESPACE_AND_CONTROL_REGEX, "")?.trim().orEmpty()

        /**
         * Parses and validates a QoS base URL using [URI] and [URL].
         * Requires HTTPS (bare hostnames default to `https://`; explicit `http://` or other schemes are rejected).
         */
        fun validateBaseUrl(
            raw: String?,
            stripPathToOrigin: Boolean = false
        ): QosUrlValidationResult {
            val cleaned = normalizeInputUrl(raw)
            if (cleaned.isEmpty()) {
                return QosUrlValidationResult.Invalid(QosUrlValidationError.EMPTY)
            }
            val schemeMatch = EXPLICIT_SCHEME_REGEX.find(cleaned)
            val withScheme = if (schemeMatch != null) {
                val explicitScheme = schemeMatch.groupValues[1].lowercase()
                if (explicitScheme != "https") {
                    return QosUrlValidationResult.Invalid(QosUrlValidationError.INVALID_SCHEME)
                }
                "https://" + cleaned.substring(schemeMatch.value.length)
            } else if (cleaned.contains("://")) {
                return QosUrlValidationResult.Invalid(QosUrlValidationError.INVALID_SCHEME)
            } else {
                "https://$cleaned"
            }

            return try {
                val uri = URI(withScheme)
                val parsedUrl = URL(withScheme)
                val scheme = uri.scheme?.lowercase() ?: return QosUrlValidationResult.Invalid(QosUrlValidationError.INVALID_URL)
                if (scheme != "https" || !parsedUrl.protocol.equals("https", ignoreCase = true)) {
                    return QosUrlValidationResult.Invalid(QosUrlValidationError.INVALID_SCHEME)
                }
                val host = uri.host?.lowercase()?.takeIf { it.isNotBlank() }
                    ?: return QosUrlValidationResult.Invalid(QosUrlValidationError.INVALID_URL)
                val validHost = host == "localhost" ||
                    (host.contains('.') && !host.startsWith('.') && !host.endsWith('.') && !host.contains(".."))
                if (!validHost) {
                    return QosUrlValidationResult.Invalid(QosUrlValidationError.INVALID_URL)
                }
                if (uri.port != -1 && uri.port !in 1..65535) {
                    return QosUrlValidationResult.Invalid(QosUrlValidationError.INVALID_URL)
                }
                val portPart = if (uri.port != -1) ":${uri.port}" else ""
                val normalized = if (stripPathToOrigin) {
                    "https://$host$portPart"
                } else {
                    val cleanPath = (uri.path ?: "")
                        .replace(Regex("/api/(drive-upload|qos(?:/.*)?)$"), "")
                        .trimEnd('/')
                    "https://$host$portPart$cleanPath"
                }
                QosUrlValidationResult.Valid(normalizedUrl = normalized, host = host)
            } catch (_: Exception) {
                QosUrlValidationResult.Invalid(QosUrlValidationError.INVALID_URL)
            }
        }

        /** Single source of truth for resolving custom QoS URL vs fallback Worker origin. */
        fun resolveEndpointState(customBaseUrl: String?, cloudUploadUrl: String?): QosEndpointState {
            val customCleaned = normalizeInputUrl(customBaseUrl)
            if (customCleaned.isNotEmpty()) {
                return when (val res = validateBaseUrl(customCleaned, stripPathToOrigin = false)) {
                    is QosUrlValidationResult.Valid -> QosEndpointState(
                        resolvedUrl = res.normalizedUrl,
                        host = res.host,
                        source = QosEndpointSource.CUSTOM,
                        customUrlError = null
                    )
                    is QosUrlValidationResult.Invalid -> QosEndpointState(
                        resolvedUrl = null,
                        host = null,
                        source = QosEndpointSource.NONE,
                        customUrlError = res.error
                    )
                }
            }
            val uploadCleaned = normalizeInputUrl(cloudUploadUrl)
            if (uploadCleaned.isNotEmpty()) {
                val res = validateBaseUrl(uploadCleaned, stripPathToOrigin = true)
                if (res is QosUrlValidationResult.Valid) {
                    return QosEndpointState(
                        resolvedUrl = res.normalizedUrl,
                        host = res.host,
                        source = QosEndpointSource.WORKER_DEFAULT,
                        customUrlError = null
                    )
                }
            }
            return QosEndpointState(
                resolvedUrl = null,
                host = null,
                source = QosEndpointSource.NONE,
                customUrlError = QosUrlValidationError.EMPTY
            )
        }

        fun resolveBaseUrl(customBaseUrl: String?, cloudUploadUrl: String?): String? =
            resolveEndpointState(customBaseUrl, cloudUploadUrl).resolvedUrl

        fun extractServerLabel(baseUrl: String): String {
            return try {
                URI(baseUrl).host?.takeIf { it.isNotBlank() } ?: baseUrl
            } catch (_: Exception) {
                baseUrl
            }
        }

        fun computeMbps(bytes: Long, durationMs: Long): Double? {
            if (bytes <= 0L || durationMs <= 0L) return null
            val bitsPerSecond = (bytes.toDouble() * 8.0) / (durationMs.toDouble() / 1000.0)
            val mbps = bitsPerSecond / 1_000_000.0
            return round(mbps * 100.0) / 100.0
        }

        fun computeMedian(values: List<Double>): Double? {
            if (values.isEmpty()) return null
            val sorted = values.sorted()
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 1) {
                sorted[mid]
            } else {
                (sorted[mid - 1] + sorted[mid]) / 2.0
            }
        }

        fun computeJitter(values: List<Double>): Double? {
            if (values.isEmpty()) return null
            if (values.size == 1) return 0.0
            var diffSum = 0.0
            for (i in 1 until values.size) {
                diffSum += abs(values[i] - values[i - 1])
            }
            return diffSum / (values.size - 1).toDouble()
        }

        fun isDataCapReached(usedBytes: Long, sessionDataCapMb: Int): Boolean {
            if (sessionDataCapMb <= 0) return false
            return usedBytes >= sessionDataCapMb.toLong() * BYTES_PER_MB
        }

        fun canRunThroughputWithinCap(
            usedBytes: Long,
            downloadSizeMb: Int,
            uploadSizeMb: Int,
            sessionDataCapMb: Int
        ): Boolean {
            if (sessionDataCapMb <= 0) return true
            val capBytes = sessionDataCapMb.toLong() * BYTES_PER_MB
            val plannedBytes = (downloadSizeMb.coerceAtLeast(1) + uploadSizeMb.coerceAtLeast(1)).toLong() * BYTES_PER_MB
            return (usedBytes + plannedBytes) <= capBytes
        }

        private fun round1(v: Double): Double = round(v * 10.0) / 10.0
    }
}
