package com.drivetest.lte5g.ui.analytics

import com.drivetest.lte5g.data.analytics.CdfDistribution
import com.drivetest.lte5g.data.analytics.MobilityEvent
import com.drivetest.lte5g.data.analytics.MobilityEventType
import com.drivetest.lte5g.data.analytics.ProblemSeverity
import com.drivetest.lte5g.data.analytics.RfProblemArea
import com.drivetest.lte5g.data.analytics.RfProblemType
import com.drivetest.lte5g.data.analytics.RfSessionAnalytics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalyticsDiagnosticsModelTest {

    @Test
    fun classifyRsrp_respectsRealSignalThresholds() {
        assertEquals(RsrpTier.GOOD, AnalyticsDiagnosticsPresenter.classifyRsrp(-75))
        assertEquals(RsrpTier.GOOD, AnalyticsDiagnosticsPresenter.classifyRsrp(-80))
        assertEquals(RsrpTier.FAIR, AnalyticsDiagnosticsPresenter.classifyRsrp(-81))
        assertEquals(RsrpTier.FAIR, AnalyticsDiagnosticsPresenter.classifyRsrp(-93))
        assertEquals(RsrpTier.FAIR, AnalyticsDiagnosticsPresenter.classifyRsrp(-100))
        assertEquals(RsrpTier.POOR, AnalyticsDiagnosticsPresenter.classifyRsrp(-101))
        assertEquals(RsrpTier.POOR, AnalyticsDiagnosticsPresenter.classifyRsrp(-115))
        assertEquals(RsrpTier.UNKNOWN, AnalyticsDiagnosticsPresenter.classifyRsrp(null))
    }

    @Test
    fun classifySinr_respectsInterferenceThresholds() {
        assertEquals(SinrTier.SEVERE_INTERFERENCE, AnalyticsDiagnosticsPresenter.classifySinr(-4.0))
        assertEquals(SinrTier.SEVERE_INTERFERENCE, AnalyticsDiagnosticsPresenter.classifySinr(-0.1))
        assertEquals(SinrTier.MODERATE_INTERFERENCE, AnalyticsDiagnosticsPresenter.classifySinr(0.0))
        assertEquals(SinrTier.MODERATE_INTERFERENCE, AnalyticsDiagnosticsPresenter.classifySinr(4.9))
        assertEquals(SinrTier.ACCEPTABLE, AnalyticsDiagnosticsPresenter.classifySinr(5.0))
        assertEquals(SinrTier.UNKNOWN, AnalyticsDiagnosticsPresenter.classifySinr(null))
    }

    @Test
    fun groupAndSortFindings_aggregatesRepeatedTypeWithMinAvgMaxStats() {
        val problems = listOf(
            RfProblemArea(
                type = RfProblemType.PILOT_POLLUTION_INTERFERENCE,
                severity = ProblemSeverity.HIGH,
                latitude = 13.78095,
                longitude = 100.44614,
                timestamp = 1000L,
                title = "Pilot Pollution",
                description = "",
                metricSummary = "RSRP: -93 dBm, SINR: -4.0 dB",
                rsrpDbm = -93,
                sinrDb = -4.0
            ),
            RfProblemArea(
                type = RfProblemType.PILOT_POLLUTION_INTERFERENCE,
                severity = ProblemSeverity.MEDIUM,
                latitude = 13.78008,
                longitude = 100.43746,
                timestamp = 2000L,
                title = "Pilot Pollution",
                description = "",
                metricSummary = "RSRP: -78 dBm, SINR: -2.0 dB",
                rsrpDbm = -78,
                sinrDb = -2.0
            ),
            RfProblemArea(
                type = RfProblemType.COVERAGE_HOLE,
                severity = ProblemSeverity.MEDIUM,
                latitude = 13.77000,
                longitude = 100.43000,
                timestamp = 3000L,
                title = "Coverage Hole",
                description = "",
                metricSummary = "RSRP: -114 dBm, SINR: 1.5 dB",
                rsrpDbm = -114,
                sinrDb = 1.5
            )
        )

        val groups = AnalyticsDiagnosticsPresenter.groupAndSortFindings(
            problems = problems,
            severityFilter = SeverityFilter.ALL,
            categoryFilter = CategoryFilter.ALL,
            sortOption = FindingsSortOption.SEVERITY
        )

        assertEquals(2, groups.size)
        val pilotGroup = groups[0]
        assertEquals(RfProblemType.PILOT_POLLUTION_INTERFERENCE, pilotGroup.type)
        assertEquals(ProblemSeverity.HIGH, pilotGroup.worstSeverity)
        assertEquals(2, pilotGroup.count)
        assertEquals(-93, pilotGroup.worstOccurrence.rsrpDbm)
        assertEquals(RsrpTier.FAIR, pilotGroup.worstOccurrence.rsrpTier)
        assertEquals(SinrTier.SEVERE_INTERFERENCE, pilotGroup.worstOccurrence.sinrTier)

        val rsrpStats = requireNotNull(pilotGroup.rsrpStats)
        assertEquals(-93.0, rsrpStats.min, 0.001)
        assertEquals(-85.5, rsrpStats.avg, 0.001)
        assertEquals(-78.0, rsrpStats.max, 0.001)

        val sinrStats = requireNotNull(pilotGroup.sinrStats)
        assertEquals(-4.0, sinrStats.min, 0.001)
        assertEquals(-3.0, sinrStats.avg, 0.001)
        assertEquals(-2.0, sinrStats.max, 0.001)
    }

    @Test
    fun groupAndSortFindings_filtersAndSortsByTimeAndSinr() {
        val problems = listOf(
            RfProblemArea(
                type = RfProblemType.WEAK_DOMINANCE,
                severity = ProblemSeverity.LOW,
                latitude = 13.70,
                longitude = 100.40,
                timestamp = 5000L,
                title = "Weak Dominance",
                description = "",
                metricSummary = "RSRP: -88 dBm, SINR: 3.0 dB"
            ),
            RfProblemArea(
                type = RfProblemType.PILOT_POLLUTION_INTERFERENCE,
                severity = ProblemSeverity.HIGH,
                latitude = 13.71,
                longitude = 100.41,
                timestamp = 1000L,
                title = "Pilot Pollution",
                description = "",
                metricSummary = "RSRP: -93 dBm, SINR: -4.5 dB"
            )
        )

        val byTime = AnalyticsDiagnosticsPresenter.groupAndSortFindings(
            problems = problems,
            severityFilter = SeverityFilter.ALL,
            categoryFilter = CategoryFilter.ALL,
            sortOption = FindingsSortOption.TIME
        )
        assertEquals(RfProblemType.WEAK_DOMINANCE, byTime.first().type)

        val bySinr = AnalyticsDiagnosticsPresenter.groupAndSortFindings(
            problems = problems,
            severityFilter = SeverityFilter.ALL,
            categoryFilter = CategoryFilter.ALL,
            sortOption = FindingsSortOption.SINR
        )
        assertEquals(RfProblemType.PILOT_POLLUTION_INTERFERENCE, bySinr.first().type)
        // Legacy fallback parsing from metricSummary when rsrpDbm/sinrDb are null
        assertEquals(-93, bySinr.first().worstOccurrence.rsrpDbm)
        assertEquals(-4.5, bySinr.first().worstOccurrence.sinrDb!!, 0.001)

        val criticalOnly = AnalyticsDiagnosticsPresenter.groupAndSortFindings(
            problems = problems,
            severityFilter = SeverityFilter.CRITICAL,
            categoryFilter = CategoryFilter.ALL,
            sortOption = FindingsSortOption.SEVERITY
        )
        assertEquals(1, criticalOnly.size)
        assertEquals(RfProblemType.PILOT_POLLUTION_INTERFERENCE, criticalOnly.first().type)
    }

    @Test
    fun buildSummary_computesSeverityCountsAndWorstMetrics() {
        val analytics = RfSessionAnalytics(
            sessionId = 10L,
            sessionName = "Session #10",
            totalSamples = 50,
            durationSeconds = 300,
            distanceMeters = 2500.0,
            rsrpCdf = CdfDistribution(-112.0, -92.0, -78.0, -118.0, -72.0, -91.0, emptyList()),
            rsrqCdf = null,
            sinrCdf = CdfDistribution(-3.5, 4.0, 14.0, -5.2, 18.0, 5.1, emptyList()),
            ratDistribution = emptyMap(),
            bandDistribution = emptyMap(),
            problemAreas = listOf(
                RfProblemArea(RfProblemType.PILOT_POLLUTION_INTERFERENCE, ProblemSeverity.HIGH, 13.7, 100.4, 1L, "", "", "", -93, -4.0),
                RfProblemArea(RfProblemType.PILOT_POLLUTION_INTERFERENCE, ProblemSeverity.MEDIUM, 13.7, 100.4, 2L, "", "", "", -78, -2.0),
                RfProblemArea(RfProblemType.WEAK_DOMINANCE, ProblemSeverity.LOW, 13.7, 100.4, 3L, "", "", "", -85, 2.0)
            ),
            mobilityEvents = listOf(
                MobilityEvent(MobilityEventType.HANDOVER, 13.7, 100.4, 4L, 100, 101, "")
            ),
            routeHealthScore = 76,
            scoreGrade = "Good"
        )

        val summary = AnalyticsDiagnosticsPresenter.buildSummary(analytics)
        assertEquals(3, summary.totalFindings)
        assertEquals(1, summary.criticalCount)
        assertEquals(1, summary.warningCount)
        assertEquals(1, summary.infoCount)
        assertEquals(0, summary.coverageCount)
        assertEquals(3, summary.interferenceCount)
        assertEquals(1, summary.handoverCount)
        assertEquals(-5.2, summary.worstSinrDb!!, 0.001)
        assertEquals(-118.0, summary.worstRsrpDbm!!, 0.001)
        assertTrue(AnalyticsDiagnosticsPresenter.formatCoords(13.78095, 100.44614) == "13.78095, 100.44614")
    }
}
