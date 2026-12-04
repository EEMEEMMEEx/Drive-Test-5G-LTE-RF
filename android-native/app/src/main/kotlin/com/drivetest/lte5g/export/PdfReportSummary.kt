package com.drivetest.lte5g.export

import com.drivetest.lte5g.model.DriveTestSample
import com.drivetest.lte5g.model.DriveTestSession
import com.drivetest.lte5g.ui.map.RouteColorMode
import kotlin.math.ceil
import kotlin.math.round

data class PdfQosSummary(
    val probeCount: Int,
    val throughputCount: Int,
    val avgPingMs: Double?,
    val p95PingMs: Double?,
    val avgJitterMs: Double?,
    val avgLossPct: Double?,
    val avgDlMbps: Double?,
    val peakDlMbps: Double?,
    val avgUlMbps: Double?,
    val peakUlMbps: Double?,
    val bytesUsed: Long
)

/**
 * Pure-Kotlin report summary shared between [PdfReportExporter] and JVM unit tests.
 * Uses [KmlAnalytics] directly so PDF percentages, weak-signal hotspots, and PCI handover
 * counts match KMZ exports 100%.
 */
data class PdfReportSummary(
    val hasSim2: Boolean,
    val sim1Label: String,
    val sim2Label: String?,
    val rsrpTiers: List<KmlTierStat>,
    val sim1WeakHotspots: Int,
    val sim1WorstWeakRsrp: Int?,
    val sim2WeakHotspots: Int,
    val sim2WorstWeakRsrp: Int?,
    val sim1Handovers: Int,
    val sim2Handovers: Int,
    val qosSummary: PdfQosSummary? = null
) {
    companion object {
        fun computeQosSummary(samples: List<DriveTestSample>, fallbackBytesUsed: Long = 0L): PdfQosSummary? {
            val seenPingKeys = HashSet<Long>()
            val seenTpKeys = HashSet<Long>()
            val pings = mutableListOf<Double>()
            val jitters = mutableListOf<Double>()
            val losses = mutableListOf<Double>()
            val dls = mutableListOf<Double>()
            val uls = mutableListOf<Double>()
            var bytesUsed = 0L

            for (s in samples) {
                val q = s.qos ?: continue
                val pingKey = if (q.measuredAt > 0L) q.measuredAt else s.timestamp
                if (seenPingKeys.add(pingKey)) {
                    q.pingMs?.let { pings.add(it) }
                    q.jitterMs?.let { jitters.add(it) }
                    q.packetLossPct?.let { losses.add(it) }
                    if (q.bytesUsedThisTest > 0L) bytesUsed += q.bytesUsedThisTest
                }
                val tpKey = q.throughputMeasuredAt ?: pingKey
                if ((q.downloadMbps != null || q.uploadMbps != null) && seenTpKeys.add(tpKey)) {
                    q.downloadMbps?.let { dls.add(it) }
                    q.uploadMbps?.let { uls.add(it) }
                }
            }

            if (pings.isEmpty() && dls.isEmpty() && uls.isEmpty()) return null

            val sortedPings = pings.sorted()
            val p95Ping = if (sortedPings.isNotEmpty()) {
                val idx = (ceil(sortedPings.size * 0.95).toInt() - 1).coerceIn(0, sortedPings.lastIndex)
                round1(sortedPings[idx])
            } else null

            return PdfQosSummary(
                probeCount = pings.size,
                throughputCount = maxOf(dls.size, uls.size),
                avgPingMs = pings.takeIf { it.isNotEmpty() }?.average()?.let(::round1),
                p95PingMs = p95Ping,
                avgJitterMs = jitters.takeIf { it.isNotEmpty() }?.average()?.let(::round1),
                avgLossPct = losses.takeIf { it.isNotEmpty() }?.average()?.let(::round1),
                avgDlMbps = dls.takeIf { it.isNotEmpty() }?.average()?.let(::round1),
                peakDlMbps = dls.maxOrNull()?.let(::round1),
                avgUlMbps = uls.takeIf { it.isNotEmpty() }?.average()?.let(::round1),
                peakUlMbps = uls.maxOrNull()?.let(::round1),
                bytesUsed = maxOf(bytesUsed, fallbackBytesUsed)
            )
        }

        private fun round1(v: Double): Double = round(v * 10.0) / 10.0

        fun from(
            session: DriveTestSession,
            weakThresholdDbm: Int = -105
        ): PdfReportSummary {
            val samples = session.samples
            val hasSim2 = samples.any { it.metricsSim2 != null }
            val sim1Label = KmlExporter.simLayerLabel(samples, 1)
            val sim2Label = if (hasSim2) KmlExporter.simLayerLabel(samples, 2) else null
            val tiers = KmlAnalytics.computeTierStats(samples, RouteColorMode.RSRP, hasSim2)

            val s1Weak = KmlAnalytics.detectWeakHotspots(samples, simIndex = 1, thresholdDbm = weakThresholdDbm)
            val s2Weak = if (hasSim2) {
                KmlAnalytics.detectWeakHotspots(samples, simIndex = 2, thresholdDbm = weakThresholdDbm)
            } else {
                emptyList()
            }
            val s1Ho = KmlAnalytics.detectHandovers(samples, simIndex = 1)
            val s2Ho = if (hasSim2) KmlAnalytics.detectHandovers(samples, simIndex = 2) else emptyList()
            val qosSummary = computeQosSummary(samples, session.qosBytesUsed)

            return PdfReportSummary(
                hasSim2 = hasSim2,
                sim1Label = sim1Label,
                sim2Label = sim2Label,
                rsrpTiers = tiers,
                sim1WeakHotspots = s1Weak.size,
                sim1WorstWeakRsrp = s1Weak.minOfOrNull { it.worstRsrp },
                sim2WeakHotspots = s2Weak.size,
                sim2WorstWeakRsrp = s2Weak.minOfOrNull { it.worstRsrp },
                sim1Handovers = s1Ho.size,
                sim2Handovers = s2Ho.size,
                qosSummary = qosSummary
            )
        }
    }
}
