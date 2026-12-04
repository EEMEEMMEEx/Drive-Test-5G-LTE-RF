package com.drivetest.lte5g.ui.map

import com.drivetest.lte5g.model.CellMetrics
import com.drivetest.lte5g.model.DriveTestSample
import com.drivetest.lte5g.model.DriveTestSession
import com.drivetest.lte5g.model.LteMetrics
import com.drivetest.lte5g.model.NrMetrics
import com.drivetest.lte5g.model.RatType
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class LiveRecordingPanelModelTest {

    private fun sample(
        id: Long = 1L,
        timestamp: Long = 0L,
        lat: Double = 13.7563,
        lon: Double = 100.5018,
        speedKmh: Float = 0f,
        accuracyMeters: Float = 8f,
        rsrp: Int? = -82,
        sinr: Double? = 14.2,
        nr: Boolean = false
    ): DriveTestSample {
        val metrics = if (nr) {
            CellMetrics(
                ratType = RatType.NR_SA,
                operatorAlpha = "AIS",
                nr = NrMetrics(
                    pci = 101, nci = 1L, tac = 1, nrArfcn = 630000, band = 78,
                    ssRsrp = rsrp, ssRsrq = -9, ssSinr = sinr,
                    csiRsrp = null, csiRsrq = null, csiSinr = null, isNsa = false
                )
            )
        } else {
            CellMetrics(
                ratType = RatType.LTE,
                operatorAlpha = "TRUE",
                lte = LteMetrics(
                    pci = 202, eci = 2L, tac = 1, earfcn = 1800, band = 3,
                    rsrp = rsrp, rsrq = -11, rssnr = sinr, cqi = 12
                )
            )
        }
        return DriveTestSample(
            id = id,
            sessionId = 12L,
            timestamp = timestamp,
            latitude = lat,
            longitude = lon,
            altitude = 10.0,
            speedKmh = speedKmh,
            bearing = 0f,
            accuracyMeters = accuracyMeters,
            metrics = metrics
        )
    }

    // ---- Session Header Parsing --------------------------------------------

    @Test
    fun parseSessionHeader_splitsTrailingTimestampParentheses() {
        val parsed = parseSessionHeader(
            rawName = "Session #12 (2026-12-04 14:49)",
            startTimeMs = null,
            fallbackTitle = "Route Map",
            locale = Locale.US
        )
        assertEquals("Session #12", parsed.title)
        assertEquals("2026-12-04 14:49", parsed.timestampSubtitle)
    }

    @Test
    fun parseSessionHeader_usesFallbackWhenNullOrBlank() {
        val parsed = parseSessionHeader(
            rawName = "   ",
            startTimeMs = null,
            fallbackTitle = "Route Map",
            locale = Locale.US
        )
        assertEquals("Route Map", parsed.title)
        assertNull(parsed.timestampSubtitle)
    }

    // ---- Severity Thresholds -----------------------------------------------

    @Test
    fun evaluateRsrpSeverity_matchesThresholds() {
        assertEquals(SignalSeverity.GOOD, evaluateRsrpSeverity(-75))
        assertEquals(SignalSeverity.GOOD, evaluateRsrpSeverity(-80))
        assertEquals(SignalSeverity.FAIR, evaluateRsrpSeverity(-81))
        assertEquals(SignalSeverity.FAIR, evaluateRsrpSeverity(-100))
        assertEquals(SignalSeverity.POOR, evaluateRsrpSeverity(-101))
        assertEquals(SignalSeverity.UNKNOWN, evaluateRsrpSeverity(null))
    }

    @Test
    fun evaluateSinrSeverity_matchesThresholds() {
        assertEquals(SignalSeverity.GOOD, evaluateSinrSeverity(20.0))
        assertEquals(SignalSeverity.GOOD, evaluateSinrSeverity(13.0))
        assertEquals(SignalSeverity.FAIR, evaluateSinrSeverity(12.9))
        assertEquals(SignalSeverity.FAIR, evaluateSinrSeverity(0.0))
        assertEquals(SignalSeverity.BAD, evaluateSinrSeverity(-0.1))
        assertEquals(SignalSeverity.UNKNOWN, evaluateSinrSeverity(null))
        assertEquals(SignalSeverity.UNKNOWN, evaluateSinrSeverity(Double.NaN))
    }

    @Test
    fun evaluateRsrqSeverity_matchesThresholds() {
        assertEquals(SignalSeverity.GOOD, evaluateRsrqSeverity(-10))
        assertEquals(SignalSeverity.FAIR, evaluateRsrqSeverity(-11))
        assertEquals(SignalSeverity.FAIR, evaluateRsrqSeverity(-15))
        assertEquals(SignalSeverity.POOR, evaluateRsrqSeverity(-16))
        assertEquals(SignalSeverity.UNKNOWN, evaluateRsrqSeverity(null))
    }

    // ---- GPS Fix Status ----------------------------------------------------

    @Test
    fun evaluateGpsFixStatus_distinguishesPermissionNoFixWeakAndLocked() {
        assertEquals(GpsFixStatus.NO_PERMISSION, evaluateGpsFixStatus(false, false, true, 5f))
        assertEquals(GpsFixStatus.NO_FIX, evaluateGpsFixStatus(true, false, false, null))
        assertEquals(GpsFixStatus.WEAK, evaluateGpsFixStatus(true, true, true, 8f))
        assertEquals(GpsFixStatus.WEAK, evaluateGpsFixStatus(true, false, true, 30f))
        assertEquals(GpsFixStatus.LOCKED, evaluateGpsFixStatus(true, false, true, 12f))
    }

    // ---- Compact Formatting & Locale ---------------------------------------

    @Test
    fun formatCompactDistance_formatsMetersAndKilometersByLocale() {
        assertEquals("8 m", formatCompactDistance(8.2, "m", "km", Locale.US))
        assertEquals("1.2 km", formatCompactDistance(1240.0, "m", "km", Locale.US))
        assertEquals("8 ม.", formatCompactDistance(8.0, "ม.", "กม.", Locale.forLanguageTag("th-TH")))
        assertEquals("0 m", formatCompactDistance(-5.0, "m", "km", Locale.US))
    }

    @Test
    fun formatCompactDuration_formatsMinutesAndHoursCompactly() {
        assertEquals("0:00", formatCompactDuration(-1000L))
        assertEquals("0:08", formatCompactDuration(8_000L))
        assertEquals("1:00", formatCompactDuration(60_000L))
        assertEquals("1:05:12", formatCompactDuration(3_912_000L))
    }

    @Test
    fun formatLocaleDecimal_avoidsNegativeZero() {
        assertEquals("0.0", formatLocaleDecimal(-0.0, 1, Locale.US))
        assertEquals("48.5", formatLocaleDecimal(48.54, 1, Locale.US))
    }

    // ---- Sheet Detents & Drag Resolution -----------------------------------

    @Test
    fun resolveDetentAfterDrag_stepsCleanlyAndIgnoresSmallJitter() {
        assertEquals(LivePanelDetent.HALF, resolveDetentAfterDrag(LivePanelDetent.COLLAPSED, -60f, 48f))
        assertEquals(LivePanelDetent.EXPANDED, resolveDetentAfterDrag(LivePanelDetent.HALF, -60f, 48f))
        assertEquals(LivePanelDetent.HALF, resolveDetentAfterDrag(LivePanelDetent.EXPANDED, 60f, 48f))
        assertEquals(LivePanelDetent.COLLAPSED, resolveDetentAfterDrag(LivePanelDetent.HALF, 60f, 48f))
        assertEquals(LivePanelDetent.HALF, resolveDetentAfterDrag(LivePanelDetent.HALF, 20f, 48f))
        assertEquals(LivePanelDetent.HALF, LivePanelDetent.COLLAPSED.nextOnHandleTap())
        assertEquals(LivePanelDetent.EXPANDED, LivePanelDetent.HALF.nextOnHandleTap())
        assertEquals(LivePanelDetent.COLLAPSED, LivePanelDetent.EXPANDED.nextOnHandleTap())
    }

    // ---- 1 Hz Throttling ---------------------------------------------------

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun throttleLatest_emitsFirstImmediatelyAndCoalescesBurstToLatestAt1Hz() = runTest {
        val source = flow {
            emit(1)
            delay(200L)
            emit(2)
            delay(200L)
            emit(3)
            delay(200L)
            emit(4)
            delay(600L) // crosses 1000ms window
            emit(5)
        }

        val collected = source
            .throttleLatest(intervalMs = 1000L, clockMs = { currentTime })
            .toList()

        assertEquals(listOf(1, 4, 5), collected)
    }

    // ---- State Mapping & Aggregates ----------------------------------------

    @Test
    fun buildLiveRecordingPanelState_producesCompactSingleLineValuesAndPausedBadge() {
        val s1 = sample(id = 1, timestamp = 0L, lat = 13.7563, lon = 100.5018, speedKmh = 0f, rsrp = -82, sinr = 14.2, nr = true)
        val s2 = sample(id = 2, timestamp = 60_000L, lat = 13.756372, lon = 100.5018, speedKmh = 36.4f, rsrp = -82, sinr = -2.5, nr = true)
        val agg = computePanelRouteAggregates(listOf(s1, s2))
        val session = DriveTestSession(
            id = 12L,
            sessionNumber = 12,
            name = "Session #12 (2026-12-04 14:49)",
            isRecording = true,
            sampleCount = 2,
            samples = listOf(s1, s2)
        )
        val snapshot = RawLiveTelemetrySnapshot(
            session = session,
            latestSample = s2,
            liveMetrics = s2.metrics,
            sampleCount = 2,
            lastSampleTimestamp = s2.timestamp,
            isGpsStale = false,
            distanceMeters = agg.distanceMeters,
            durationMs = agg.durationMs,
            avgRsrp = agg.avgRsrp,
            avgSinr = agg.avgSinr
        )
        val uiState = buildLiveRecordingPanelState(
            snapshot = snapshot,
            isRecording = true,
            isPaused = true,
            hasLocationPermission = true,
            selectedMode = RouteColorMode.RSRP,
            markerCount = 1,
            locale = Locale.US,
            fallbackTitle = "Route Map",
            naLabel = "N/A",
            meterUnit = "m",
            kmUnit = "km",
            kmhUnit = "km/h",
            dbmUnit = "dBm",
            dbUnit = "dB",
            mbpsUnit = "Mbps",
            msUnit = "ms",
            ratLabels = mapOf(
                RatCategory.NR_SA to "5G SA",
                RatCategory.NR_NSA to "5G NSA",
                RatCategory.LTE to "LTE",
                RatCategory.UNKNOWN to "No Signal"
            )
        )

        assertEquals(RecordingBadgeState.PAUSED, uiState.badgeState)
        assertEquals("Session #12", uiState.sessionTitle)
        assertEquals("2026-12-04 14:49", uiState.sessionTimestamp)
        assertEquals("36.4", uiState.speedValue)
        assertEquals("-82", uiState.rsrpReading.formattedValue)
        assertEquals(SignalSeverity.FAIR, uiState.rsrpReading.severity)
        assertEquals("-2.5", uiState.sinrReading.formattedValue)
        assertEquals(SignalSeverity.BAD, uiState.sinrReading.severity)
        assertEquals("8 m", uiState.formattedDistance)
        assertEquals("1:00", uiState.formattedDuration)
        assertEquals("-82 dBm", uiState.formattedAvgRsrp)
        assertEquals(GpsFixStatus.LOCKED, uiState.gpsStatus)
        assertTrue(uiState.canAddMarker)
        assertEquals(1, uiState.markerCount)
    }

    @Test
    fun buildLiveRecordingPanelState_idleWithoutSessionDisablesMarker() {
        val snapshot = RawLiveTelemetrySnapshot(
            session = null,
            latestSample = null,
            liveMetrics = null,
            sampleCount = 0,
            lastSampleTimestamp = null,
            isGpsStale = false,
            distanceMeters = 0.0,
            durationMs = 0L,
            avgRsrp = null,
            avgSinr = null
        )
        val uiState = buildLiveRecordingPanelState(
            snapshot = snapshot,
            isRecording = false,
            isPaused = false,
            hasLocationPermission = false,
            selectedMode = RouteColorMode.SINR,
            markerCount = 0,
            locale = Locale.US,
            fallbackTitle = "Route Map",
            naLabel = "N/A",
            meterUnit = "m",
            kmUnit = "km",
            kmhUnit = "km/h",
            dbmUnit = "dBm",
            dbUnit = "dB",
            mbpsUnit = "Mbps",
            msUnit = "ms",
            ratLabels = emptyMap()
        )

        assertEquals(RecordingBadgeState.IDLE, uiState.badgeState)
        assertEquals("Route Map", uiState.sessionTitle)
        assertEquals(GpsFixStatus.NO_PERMISSION, uiState.gpsStatus)
        assertFalse(uiState.canAddMarker)
        assertFalse(uiState.hasStats)
    }
}
