package com.drivetest.lte5g.ui.map

import androidx.compose.runtime.Immutable
import com.drivetest.lte5g.model.CellMetrics
import com.drivetest.lte5g.model.DriveTestSample
import com.drivetest.lte5g.model.DriveTestSession
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** Collapsible detents for the Route Map live recording bottom sheet. */
enum class LivePanelDetent {
    COLLAPSED,
    HALF,
    EXPANDED;

    fun stepUp(): LivePanelDetent = when (this) {
        COLLAPSED -> HALF
        HALF -> EXPANDED
        EXPANDED -> EXPANDED
    }

    fun stepDown(): LivePanelDetent = when (this) {
        COLLAPSED -> COLLAPSED
        HALF -> COLLAPSED
        EXPANDED -> HALF
    }

    fun nextOnHandleTap(): LivePanelDetent = when (this) {
        COLLAPSED -> HALF
        HALF -> EXPANDED
        EXPANDED -> COLLAPSED
    }
}

/**
 * Resolves the target detent after a vertical drag gesture.
 * Negative [dragDeltaPx] means dragging upward (expanding); positive means dragging downward (collapsing).
 */
fun resolveDetentAfterDrag(
    current: LivePanelDetent,
    dragDeltaPx: Float,
    thresholdPx: Float = 48f
): LivePanelDetent = when {
    dragDeltaPx <= -thresholdPx -> current.stepUp()
    dragDeltaPx >= thresholdPx -> current.stepDown()
    else -> current
}

/** Threshold-based signal quality classification (never rendered with color alone). */
enum class SignalSeverity {
    GOOD,
    FAIR,
    POOR,
    BAD,
    UNKNOWN
}

/** Live GPS acquisition and permission state. */
enum class GpsFixStatus {
    LOCKED,
    WEAK,
    NO_FIX,
    NO_PERMISSION
}

/** Session recording lifecycle state for badge & controls. */
enum class RecordingBadgeState {
    LIVE,
    PAUSED,
    SAVED,
    IDLE
}

/** User-dropped field waypoint marker pinned on the Route Map. */
@Immutable
data class RoutePinMarker(
    val id: Long,
    val index: Int,
    val latitude: Double,
    val longitude: Double,
    val timestampMs: Long,
    val rsrpDbm: Int?,
    val sinrDb: Double?,
    val ratCategory: RatCategory
)

/** Split representation of a session display name into primary title and optional timestamp subtitle. */
@Immutable
data class ParsedSessionHeader(
    val title: String,
    val timestampSubtitle: String?
)

/** Formatted live reading for a single metric slot. */
@Immutable
data class LiveMetricReading(
    val formattedValue: String,
    val unit: String,
    val severity: SignalSeverity,
    val isAvailable: Boolean
)

/** Stable, immutable UI state consumed by the Route Map bottom sheet (throttled to ~1 Hz for telemetry). */
@Immutable
data class LiveRecordingPanelUiState(
    val badgeState: RecordingBadgeState,
    val isRecording: Boolean,
    val isPaused: Boolean,
    val hasSession: Boolean,
    val sessionTitle: String,
    val sessionTimestamp: String?,
    val pointCount: Int,
    val formattedPointCount: String,
    val speedValue: String,
    val rsrpReading: LiveMetricReading,
    val sinrReading: LiveMetricReading,
    val selectedMode: RouteColorMode,
    val selectedModeReading: LiveMetricReading,
    val ratCategory: RatCategory,
    val operatorLabel: String?,
    val gpsStatus: GpsFixStatus,
    val gpsAccuracyMeters: Int?,
    val formattedDistance: String,
    val formattedDuration: String,
    val formattedAvgRsrp: String,
    val avgRsrpSeverity: SignalSeverity,
    val formattedAvgSinr: String,
    val avgSinrSeverity: SignalSeverity,
    val hasStats: Boolean,
    val markerCount: Int,
    val canAddMarker: Boolean
)

/** Raw high-frequency telemetry snapshot fed through [throttleLatest] before UI mapping. */
data class RawLiveTelemetrySnapshot(
    val session: DriveTestSession?,
    val latestSample: DriveTestSample?,
    val liveMetrics: CellMetrics?,
    val sampleCount: Int,
    val lastSampleTimestamp: Long?,
    val isGpsStale: Boolean,
    val distanceMeters: Double,
    val durationMs: Long,
    val avgRsrp: Int?,
    val avgSinr: Double?
)

private val TRAILING_TIMESTAMP_REGEX = Regex("""^(.*?)\s*\((\d{4}-\d{2}-\d{2}(?:[ T]\d{2}:\d{2}(?::\d{2})?)?)\)\s*$""")

/**
 * Separates names like `"Session #12 (2026-12-04 14:49)"` into a concise primary title
 * (`"Session #12"`) and secondary timestamp (`"2026-12-04 14:49"`), so the title truncates
 * cleanly and never squeezes the speed column.
 */
fun parseSessionHeader(
    rawName: String?,
    startTimeMs: Long?,
    fallbackTitle: String,
    locale: Locale = Locale.getDefault()
): ParsedSessionHeader {
    val trimmed = rawName?.trim().orEmpty()
    if (trimmed.isEmpty()) {
        return ParsedSessionHeader(title = fallbackTitle, timestampSubtitle = null)
    }
    val match = TRAILING_TIMESTAMP_REGEX.matchEntire(trimmed)
    if (match != null) {
        val baseTitle = match.groupValues[1].trim().ifEmpty { fallbackTitle }
        val ts = match.groupValues[2].trim()
        return ParsedSessionHeader(title = baseTitle, timestampSubtitle = ts)
    }
    val formattedStart = startTimeMs?.takeIf { it > 0L }?.let { millis ->
        SimpleDateFormat("yyyy-MM-dd HH:mm", locale).format(Date(millis))
    }
    return ParsedSessionHeader(title = trimmed, timestampSubtitle = formattedStart)
}

/** RSRP severity: >= -80 dBm good, -100..-81 dBm fair, < -100 dBm poor. */
fun evaluateRsrpSeverity(rsrpDbm: Int?): SignalSeverity = when {
    rsrpDbm == null -> SignalSeverity.UNKNOWN
    rsrpDbm >= -80 -> SignalSeverity.GOOD
    rsrpDbm >= -100 -> SignalSeverity.FAIR
    else -> SignalSeverity.POOR
}

/** SINR severity: >= 13 dB good, 0..<13 dB fair, < 0 dB bad. */
fun evaluateSinrSeverity(sinrDb: Double?): SignalSeverity = when {
    sinrDb == null || sinrDb.isNaN() -> SignalSeverity.UNKNOWN
    sinrDb >= 13.0 -> SignalSeverity.GOOD
    sinrDb >= 0.0 -> SignalSeverity.FAIR
    else -> SignalSeverity.BAD
}

/** RSRQ severity: >= -10 dB good, -15..-11 dB fair, < -15 dB poor. */
fun evaluateRsrqSeverity(rsrqDb: Int?): SignalSeverity = when {
    rsrqDb == null -> SignalSeverity.UNKNOWN
    rsrqDb >= -10 -> SignalSeverity.GOOD
    rsrqDb >= -15 -> SignalSeverity.FAIR
    else -> SignalSeverity.POOR
}

/** Downlink throughput severity. */
fun evaluateThroughputSeverity(dlMbps: Double?): SignalSeverity = when {
    dlMbps == null || dlMbps.isNaN() -> SignalSeverity.UNKNOWN
    dlMbps >= 50.0 -> SignalSeverity.GOOD
    dlMbps >= 15.0 -> SignalSeverity.FAIR
    else -> SignalSeverity.POOR
}

/** Ping latency severity. */
fun evaluateLatencySeverity(pingMs: Double?): SignalSeverity = when {
    pingMs == null || pingMs.isNaN() -> SignalSeverity.UNKNOWN
    pingMs <= 40.0 -> SignalSeverity.GOOD
    pingMs <= 100.0 -> SignalSeverity.FAIR
    else -> SignalSeverity.POOR
}

/** Derives GPS status from permission, staleness, fix presence, and horizontal accuracy. */
fun evaluateGpsFixStatus(
    hasLocationPermission: Boolean,
    isGpsStale: Boolean,
    hasFix: Boolean,
    accuracyMeters: Float?
): GpsFixStatus = when {
    !hasLocationPermission -> GpsFixStatus.NO_PERMISSION
    !hasFix -> GpsFixStatus.NO_FIX
    isGpsStale -> GpsFixStatus.WEAK
    accuracyMeters != null && accuracyMeters > 25f -> GpsFixStatus.WEAK
    else -> GpsFixStatus.LOCKED
}

/** Formats speed using the active locale with exactly 1 decimal place (e.g., `"0.0"`, `"48.5"`). */
fun formatLocaleDecimal(value: Double, decimals: Int = 1, locale: Locale = Locale.getDefault()): String {
    val safeValue = if (value.isNaN() || value.isInfinite()) 0.0 else if (abs(value) < 0.0001) 0.0 else value
    val nf = NumberFormat.getNumberInstance(locale).apply {
        minimumFractionDigits = decimals
        maximumFractionDigits = decimals
        isGroupingUsed = false
    }
    return nf.format(safeValue)
}

/** Formats integer values using the active locale (with optional grouping). */
fun formatLocaleInt(value: Int, grouping: Boolean = true, locale: Locale = Locale.getDefault()): String {
    val nf = NumberFormat.getIntegerInstance(locale).apply {
        isGroupingUsed = grouping
    }
    return nf.format(value)
}

/** Compact single-line distance (e.g. `"8 m"`, `"1.2 km"`). */
fun formatCompactDistance(
    meters: Double,
    meterUnit: String,
    kmUnit: String,
    locale: Locale = Locale.getDefault()
): String {
    val clamped = meters.coerceAtLeast(0.0)
    return if (clamped < 1000.0) {
        val m = clamped.roundToLong().toInt()
        "${formatLocaleInt(m, grouping = false, locale = locale)} $meterUnit"
    } else {
        val km = clamped / 1000.0
        "${formatLocaleDecimal(km, decimals = 1, locale = locale)} $kmUnit"
    }
}

/** Compact single-line colon duration (e.g. `"0:08"`, `"1:00"`, `"1:05:12"`). */
fun formatCompactDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

/**
 * Throttles upstream emissions to at most once every [intervalMs] while guaranteeing:
 * 1. The very first emission passes through immediately.
 * 2. Rapid bursts within [intervalMs] coalesce and emit the latest value once the window expires.
 */
fun <T> Flow<T>.throttleLatest(
    intervalMs: Long = 1000L,
    clockMs: () -> Long = System::currentTimeMillis
): Flow<T> {
    require(intervalMs > 0L) { "intervalMs must be > 0" }
    return channelFlow {
        val mutex = Mutex()
        var lastEmitMs = Long.MIN_VALUE
        var hasPending = false
        var pendingValue: T? = null
        var flushJob: Job? = null

        collect { value ->
            var emitNow = false
            var waitMs = 0L
            mutex.withLock {
                val now = clockMs()
                if (lastEmitMs == Long.MIN_VALUE || now - lastEmitMs >= intervalMs) {
                    lastEmitMs = now
                    hasPending = false
                    pendingValue = null
                    flushJob?.cancel()
                    flushJob = null
                    emitNow = true
                } else {
                    pendingValue = value
                    hasPending = true
                    if (flushJob == null || flushJob?.isActive != true) {
                        waitMs = (intervalMs - (now - lastEmitMs)).coerceAtLeast(1L)
                    }
                }
            }
            if (emitNow) {
                send(value)
            } else if (waitMs > 0L) {
                flushJob = launch {
                    delay(waitMs)
                    val toSend = mutex.withLock {
                        flushJob = null
                        if (hasPending) {
                            hasPending = false
                            lastEmitMs = clockMs()
                            val v = pendingValue
                            pendingValue = null
                            true to v
                        } else {
                            false to null
                        }
                    }
                    if (toSend.first) {
                        @Suppress("UNCHECKED_CAST")
                        send(toSend.second as T)
                    }
                }
            }
        }
        // Wait for any trailing pending flush before closing the channel.
        flushJob?.join()
    }
}

/** Computes aggregate distance, duration, avg RSRP and avg SINR in a single pass. */
data class PanelRouteAggregates(
    val distanceMeters: Double,
    val durationMs: Long,
    val avgRsrp: Int?,
    val avgSinr: Double?
)

fun computePanelRouteAggregates(samples: List<DriveTestSample>): PanelRouteAggregates {
    if (samples.isEmpty()) {
        return PanelRouteAggregates(0.0, 0L, null, null)
    }
    var distance = 0.0
    var rsrpSum = 0L
    var rsrpCount = 0
    var sinrSum = 0.0
    var sinrCount = 0
    for (i in samples.indices) {
        val s = samples[i]
        if (i > 0) {
            val prev = samples[i - 1]
            distance += haversineDistanceMeters(prev.latitude, prev.longitude, s.latitude, s.longitude)
        }
        val m = metricsForSim(s, 1)
        rsrpOf(m)?.let {
            rsrpSum += it
            rsrpCount++
        }
        sinrOf(m)?.takeIf { !it.isNaN() }?.let {
            sinrSum += it
            sinrCount++
        }
    }
    val durationMs = (samples.last().timestamp - samples.first().timestamp).coerceAtLeast(0L)
    val avgRsrp = if (rsrpCount > 0) (rsrpSum / rsrpCount).toInt() else null
    val avgSinr = if (sinrCount > 0) sinrSum / sinrCount else null
    return PanelRouteAggregates(distance, durationMs, avgRsrp, avgSinr)
}

/**
 * Pure state mapper that transforms raw throttled telemetry and UI controls into an immutable
 * [LiveRecordingPanelUiState] ready for 60fps Compose rendering.
 */
fun buildLiveRecordingPanelState(
    snapshot: RawLiveTelemetrySnapshot,
    isRecording: Boolean,
    isPaused: Boolean,
    hasLocationPermission: Boolean,
    selectedMode: RouteColorMode,
    markerCount: Int,
    locale: Locale,
    fallbackTitle: String,
    naLabel: String,
    meterUnit: String,
    kmUnit: String,
    kmhUnit: String,
    dbmUnit: String,
    dbUnit: String,
    mbpsUnit: String,
    msUnit: String,
    ratLabels: Map<RatCategory, String>
): LiveRecordingPanelUiState {
    val session = snapshot.session
    val sample = snapshot.latestSample
    val activeMetrics = sample?.metrics ?: snapshot.liveMetrics
    val header = parseSessionHeader(
        rawName = session?.name,
        startTimeMs = session?.startTime,
        fallbackTitle = fallbackTitle,
        locale = locale
    )

    val badgeState = when {
        isRecording && isPaused -> RecordingBadgeState.PAUSED
        isRecording -> RecordingBadgeState.LIVE
        session != null && (snapshot.sampleCount > 0 || session.sampleCount > 0) -> RecordingBadgeState.SAVED
        else -> RecordingBadgeState.IDLE
    }

    val rsrp = rsrpOf(activeMetrics)
    val rsrq = rsrqOf(activeMetrics)
    val sinr = sinrOf(activeMetrics)
    val ratCategory = ratCategoryOf(activeMetrics)
    val speedKmh = sample?.speedKmh?.takeIf { !it.isNaN() && it >= 0f } ?: 0f

    val rsrpReading = LiveMetricReading(
        formattedValue = rsrp?.let { formatLocaleInt(it, grouping = false, locale = locale) } ?: naLabel,
        unit = if (rsrp != null) dbmUnit else "",
        severity = evaluateRsrpSeverity(rsrp),
        isAvailable = rsrp != null
    )
    val sinrReading = LiveMetricReading(
        formattedValue = sinr?.let { formatLocaleDecimal(it, decimals = 1, locale = locale) } ?: naLabel,
        unit = if (sinr != null) dbUnit else "",
        severity = evaluateSinrSeverity(sinr),
        isAvailable = sinr != null
    )

    val selectedModeReading = when (selectedMode) {
        RouteColorMode.RSRP -> rsrpReading
        RouteColorMode.RSRQ -> LiveMetricReading(
            formattedValue = rsrq?.let { formatLocaleInt(it, grouping = false, locale = locale) } ?: naLabel,
            unit = if (rsrq != null) dbUnit else "",
            severity = evaluateRsrqSeverity(rsrq),
            isAvailable = rsrq != null
        )
        RouteColorMode.SINR -> sinrReading
        RouteColorMode.TECHNOLOGY -> LiveMetricReading(
            formattedValue = ratLabels[ratCategory] ?: ratCategory.label,
            unit = "",
            severity = if (ratCategory == RatCategory.UNKNOWN) SignalSeverity.UNKNOWN else SignalSeverity.GOOD,
            isAvailable = ratCategory != RatCategory.UNKNOWN
        )
        RouteColorMode.SPEED -> LiveMetricReading(
            formattedValue = formatLocaleDecimal(speedKmh.toDouble(), decimals = 1, locale = locale),
            unit = kmhUnit,
            severity = SignalSeverity.UNKNOWN,
            isAvailable = sample != null
        )
        RouteColorMode.THROUGHPUT -> {
            val dl = sample?.qos?.downloadMbps
            LiveMetricReading(
                formattedValue = dl?.let { formatLocaleDecimal(it, decimals = 1, locale = locale) } ?: naLabel,
                unit = if (dl != null) mbpsUnit else "",
                severity = evaluateThroughputSeverity(dl),
                isAvailable = dl != null
            )
        }
        RouteColorMode.LATENCY -> {
            val ping = sample?.qos?.pingMs
            LiveMetricReading(
                formattedValue = ping?.let { formatLocaleInt(it.roundToLong().toInt(), grouping = false, locale = locale) } ?: naLabel,
                unit = if (ping != null) msUnit else "",
                severity = evaluateLatencySeverity(ping),
                isAvailable = ping != null
            )
        }
    }

    val gpsStatus = evaluateGpsFixStatus(
        hasLocationPermission = hasLocationPermission,
        isGpsStale = snapshot.isGpsStale,
        hasFix = sample != null,
        accuracyMeters = sample?.accuracyMeters
    )

    val avgRsrp = snapshot.avgRsrp ?: session?.avgRsrp
    val avgSinr = snapshot.avgSinr ?: session?.avgSinr
    val pointCount = maxOf(snapshot.sampleCount, session?.sampleCount ?: 0)
    val hasStats = pointCount > 0 || snapshot.durationMs > 0L || snapshot.distanceMeters > 0.0

    return LiveRecordingPanelUiState(
        badgeState = badgeState,
        isRecording = isRecording,
        isPaused = isPaused,
        hasSession = session != null,
        sessionTitle = header.title,
        sessionTimestamp = header.timestampSubtitle,
        pointCount = pointCount,
        formattedPointCount = formatLocaleInt(pointCount, grouping = true, locale = locale),
        speedValue = formatLocaleDecimal(speedKmh.toDouble(), decimals = 1, locale = locale),
        rsrpReading = rsrpReading,
        sinrReading = sinrReading,
        selectedMode = selectedMode,
        selectedModeReading = selectedModeReading,
        ratCategory = ratCategory,
        operatorLabel = activeMetrics?.operatorAlpha?.trim()?.ifBlank { null },
        gpsStatus = gpsStatus,
        gpsAccuracyMeters = sample?.accuracyMeters?.takeIf { !it.isNaN() && it > 0f }?.roundToLong()?.toInt(),
        formattedDistance = formatCompactDistance(snapshot.distanceMeters, meterUnit, kmUnit, locale),
        formattedDuration = formatCompactDuration(snapshot.durationMs),
        formattedAvgRsrp = avgRsrp?.let { "${formatLocaleInt(it, grouping = false, locale = locale)} $dbmUnit" } ?: naLabel,
        avgRsrpSeverity = evaluateRsrpSeverity(avgRsrp),
        formattedAvgSinr = avgSinr?.let { "${formatLocaleDecimal(it, decimals = 1, locale = locale)} $dbUnit" } ?: naLabel,
        avgSinrSeverity = evaluateSinrSeverity(avgSinr),
        hasStats = hasStats,
        markerCount = markerCount,
        canAddMarker = isRecording && sample != null
    )
}
