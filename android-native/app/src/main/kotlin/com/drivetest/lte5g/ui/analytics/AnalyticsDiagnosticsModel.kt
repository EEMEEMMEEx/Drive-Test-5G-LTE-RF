package com.drivetest.lte5g.ui.analytics

import androidx.compose.runtime.Immutable
import com.drivetest.lte5g.data.analytics.MobilityEvent
import com.drivetest.lte5g.data.analytics.ProblemSeverity
import com.drivetest.lte5g.data.analytics.RfProblemArea
import com.drivetest.lte5g.data.analytics.RfProblemType
import com.drivetest.lte5g.data.analytics.RfSessionAnalytics
import java.util.Locale

enum class RsrpTier {
    GOOD,    // >= -80 dBm
    FAIR,    // -100 to -81 dBm
    POOR,    // < -100 dBm
    UNKNOWN
}

enum class SinrTier {
    SEVERE_INTERFERENCE,   // < 0.0 dB
    MODERATE_INTERFERENCE, // 0.0 to < 5.0 dB
    ACCEPTABLE,            // >= 5.0 dB
    UNKNOWN
}

enum class SeverityFilter {
    ALL,
    CRITICAL,
    WARNING,
    INFO;

    fun matches(severity: ProblemSeverity): Boolean = when (this) {
        ALL -> true
        CRITICAL -> severity == ProblemSeverity.HIGH
        WARNING -> severity == ProblemSeverity.MEDIUM
        INFO -> severity == ProblemSeverity.LOW
    }
}

enum class CategoryFilter {
    ALL,
    COVERAGE,
    INTERFERENCE,
    HANDOVER;

    fun matchesProblem(type: RfProblemType): Boolean = when (this) {
        ALL -> true
        COVERAGE -> type == RfProblemType.COVERAGE_HOLE
        INTERFERENCE -> type == RfProblemType.PILOT_POLLUTION_INTERFERENCE ||
            type == RfProblemType.WEAK_DOMINANCE ||
            type == RfProblemType.OVERSHOOTING
        HANDOVER -> false
    }

    fun includesMobility(): Boolean = this == ALL || this == HANDOVER
}

enum class FindingsSortOption {
    SEVERITY,
    TIME,
    SINR
}

@Immutable
data class MetricRangeStats(
    val min: Double,
    val avg: Double,
    val max: Double
)

@Immutable
data class FindingOccurrenceUiModel(
    val id: String,
    val type: RfProblemType,
    val severity: ProblemSeverity,
    val latitude: Double,
    val longitude: Double,
    val timestamp: Long,
    val rsrpDbm: Int?,
    val sinrDb: Double?,
    val servingPci: Int?,
    val neighborCount: Int,
    val rsrpTier: RsrpTier,
    val sinrTier: SinrTier,
    val rawMetricSummary: String
)

@Immutable
data class FindingGroupUiModel(
    val type: RfProblemType,
    val worstSeverity: ProblemSeverity,
    val occurrences: List<FindingOccurrenceUiModel>,
    val worstOccurrence: FindingOccurrenceUiModel,
    val latestTimestamp: Long,
    val rsrpStats: MetricRangeStats?,
    val sinrStats: MetricRangeStats?
) {
    val count: Int get() = occurrences.size
}

@Immutable
data class DiagnosticsSummaryUiModel(
    val totalFindings: Int,
    val criticalCount: Int,
    val warningCount: Int,
    val infoCount: Int,
    val coverageCount: Int,
    val interferenceCount: Int,
    val handoverCount: Int,
    val worstSinrDb: Double?,
    val worstRsrpDbm: Double?
)

sealed interface AnalyticsUiState {
    data object Loading : AnalyticsUiState
    data object EmptyNoSession : AnalyticsUiState
    data class Error(val message: String?) : AnalyticsUiState
    data class Ready(
        val analytics: RfSessionAnalytics,
        val summary: DiagnosticsSummaryUiModel
    ) : AnalyticsUiState
}

object AnalyticsDiagnosticsPresenter {
    private val RSRP_REGEX = Regex("""RSRP:\s*(-?\d+(?:\.\d+)?)\s*dBm""", RegexOption.IGNORE_CASE)
    private val SINR_REGEX = Regex("""SINR:\s*(-?\d+(?:\.\d+)?)\s*dB""", RegexOption.IGNORE_CASE)

    fun classifyRsrp(rsrpDbm: Int?): RsrpTier = when {
        rsrpDbm == null -> RsrpTier.UNKNOWN
        rsrpDbm >= -80 -> RsrpTier.GOOD
        rsrpDbm >= -100 -> RsrpTier.FAIR
        else -> RsrpTier.POOR
    }

    fun classifySinr(sinrDb: Double?): SinrTier = when {
        sinrDb == null -> SinrTier.UNKNOWN
        sinrDb < 0.0 -> SinrTier.SEVERE_INTERFERENCE
        sinrDb < 5.0 -> SinrTier.MODERATE_INTERFERENCE
        else -> SinrTier.ACCEPTABLE
    }

    fun severityRank(severity: ProblemSeverity): Int = when (severity) {
        ProblemSeverity.HIGH -> 3
        ProblemSeverity.MEDIUM -> 2
        ProblemSeverity.LOW -> 1
    }

    fun buildSummary(analytics: RfSessionAnalytics): DiagnosticsSummaryUiModel {
        val problems = analytics.problemAreas
        val critical = problems.count { it.severity == ProblemSeverity.HIGH }
        val warning = problems.count { it.severity == ProblemSeverity.MEDIUM }
        val info = problems.count { it.severity == ProblemSeverity.LOW }
        val coverage = problems.count { it.type == RfProblemType.COVERAGE_HOLE }
        val interference = problems.count {
            it.type == RfProblemType.PILOT_POLLUTION_INTERFERENCE ||
                it.type == RfProblemType.WEAK_DOMINANCE ||
                it.type == RfProblemType.OVERSHOOTING
        }

        val findingWorstSinr = problems.mapNotNull { resolveSinr(it) }.minOrNull()
        val findingWorstRsrp = problems.mapNotNull { resolveRsrp(it)?.toDouble() }.minOrNull()

        return DiagnosticsSummaryUiModel(
            totalFindings = problems.size,
            criticalCount = critical,
            warningCount = warning,
            infoCount = info,
            coverageCount = coverage,
            interferenceCount = interference,
            handoverCount = analytics.mobilityEvents.size,
            worstSinrDb = analytics.sinrCdf?.min ?: findingWorstSinr,
            worstRsrpDbm = analytics.rsrpCdf?.min ?: findingWorstRsrp
        )
    }

    fun groupAndSortFindings(
        problems: List<RfProblemArea>,
        severityFilter: SeverityFilter,
        categoryFilter: CategoryFilter,
        sortOption: FindingsSortOption
    ): List<FindingGroupUiModel> {
        val filtered = problems.filter { p ->
            severityFilter.matches(p.severity) && categoryFilter.matchesProblem(p.type)
        }
        if (filtered.isEmpty()) return emptyList()

        val occurrences = filtered.mapIndexed { index, problem ->
            val rsrp = resolveRsrp(problem)
            val sinr = resolveSinr(problem)
            FindingOccurrenceUiModel(
                id = "${problem.type.name}_${problem.timestamp}_$index",
                type = problem.type,
                severity = problem.severity,
                latitude = problem.latitude,
                longitude = problem.longitude,
                timestamp = problem.timestamp,
                rsrpDbm = rsrp,
                sinrDb = sinr,
                servingPci = problem.servingPci,
                neighborCount = problem.neighborCount,
                rsrpTier = classifyRsrp(rsrp),
                sinrTier = classifySinr(sinr),
                rawMetricSummary = problem.metricSummary
            )
        }

        val groups = occurrences.groupBy { it.type }.map { (type, items) ->
            val sortedItems = sortOccurrences(items, sortOption)
            val worstSeverity = items.maxByOrNull { severityRank(it.severity) }?.severity ?: ProblemSeverity.LOW
            val worstOccurrence = pickWorstOccurrence(items)
            val latestTs = items.maxOf { it.timestamp }
            val rsrpVals = items.mapNotNull { it.rsrpDbm?.toDouble() }
            val sinrVals = items.mapNotNull { it.sinrDb }

            FindingGroupUiModel(
                type = type,
                worstSeverity = worstSeverity,
                occurrences = sortedItems,
                worstOccurrence = worstOccurrence,
                latestTimestamp = latestTs,
                rsrpStats = rsrpVals.toRangeStats(),
                sinrStats = sinrVals.toRangeStats()
            )
        }

        return when (sortOption) {
            FindingsSortOption.SEVERITY -> groups.sortedWith(
                compareByDescending<FindingGroupUiModel> { severityRank(it.worstSeverity) }
                    .thenBy { it.sinrStats?.min ?: Double.POSITIVE_INFINITY }
                    .thenByDescending { it.count }
            )
            FindingsSortOption.TIME -> groups.sortedWith(
                compareByDescending<FindingGroupUiModel> { it.latestTimestamp }
                    .thenByDescending { severityRank(it.worstSeverity) }
            )
            FindingsSortOption.SINR -> groups.sortedWith(
                compareBy<FindingGroupUiModel> { it.sinrStats?.min ?: Double.POSITIVE_INFINITY }
                    .thenByDescending { severityRank(it.worstSeverity) }
            )
        }
    }

    fun filterMobilityEvents(
        events: List<MobilityEvent>,
        categoryFilter: CategoryFilter,
        severityFilter: SeverityFilter
    ): List<MobilityEvent> {
        if (!categoryFilter.includesMobility()) return emptyList()
        if (severityFilter != SeverityFilter.ALL && categoryFilter != CategoryFilter.HANDOVER) {
            return emptyList()
        }
        return events
    }

    fun formatCoords(lat: Double, lon: Double): String =
        String.format(Locale.US, "%.5f, %.5f", lat, lon)

    fun formatCompactMetrics(rsrpDbm: Int?, sinrDb: Double?): String {
        val parts = mutableListOf<String>()
        if (rsrpDbm != null) parts.add("RSRP $rsrpDbm dBm")
        if (sinrDb != null) parts.add("SINR ${String.format(Locale.US, "%.1f", sinrDb)} dB")
        return parts.joinToString(" · ")
    }

    private fun sortOccurrences(
        items: List<FindingOccurrenceUiModel>,
        sortOption: FindingsSortOption
    ): List<FindingOccurrenceUiModel> = when (sortOption) {
        FindingsSortOption.SEVERITY -> items.sortedWith(
            compareByDescending<FindingOccurrenceUiModel> { severityRank(it.severity) }
                .thenBy { it.sinrDb ?: Double.POSITIVE_INFINITY }
                .thenBy { it.rsrpDbm ?: Int.MAX_VALUE }
        )
        FindingsSortOption.TIME -> items.sortedByDescending { it.timestamp }
        FindingsSortOption.SINR -> items.sortedWith(
            compareBy<FindingOccurrenceUiModel> { it.sinrDb ?: Double.POSITIVE_INFINITY }
                .thenBy { it.rsrpDbm ?: Int.MAX_VALUE }
        )
    }

    private fun pickWorstOccurrence(items: List<FindingOccurrenceUiModel>): FindingOccurrenceUiModel {
        return items.minWithOrNull(
            compareByDescending<FindingOccurrenceUiModel> { severityRank(it.severity) }
                .thenBy { it.sinrDb ?: Double.POSITIVE_INFINITY }
                .thenBy { it.rsrpDbm ?: Int.MAX_VALUE }
        ) ?: items.first()
    }

    private fun resolveRsrp(problem: RfProblemArea): Int? {
        problem.rsrpDbm?.let { return it }
        return RSRP_REGEX.find(problem.metricSummary)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.toInt()
    }

    private fun resolveSinr(problem: RfProblemArea): Double? {
        problem.sinrDb?.let { return it }
        return SINR_REGEX.find(problem.metricSummary)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
    }

    private fun List<Double>.toRangeStats(): MetricRangeStats? {
        if (isEmpty()) return null
        return MetricRangeStats(
            min = min(),
            avg = average(),
            max = max()
        )
    }
}
