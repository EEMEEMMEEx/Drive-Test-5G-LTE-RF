package com.drivetest.lte5g.export

import com.drivetest.lte5g.model.DriveTestSession
import com.drivetest.lte5g.ui.map.RouteColorMode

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
    val sim2Handovers: Int
) {
    companion object {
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
                sim2Handovers = s2Ho.size
            )
        }
    }
}
