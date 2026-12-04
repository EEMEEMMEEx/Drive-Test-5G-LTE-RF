package com.drivetest.lte5g.export

import com.drivetest.lte5g.model.CellMetrics
import com.drivetest.lte5g.model.DriveTestSample
import com.drivetest.lte5g.ui.map.RouteColorMode
import com.drivetest.lte5g.ui.map.legendEntries
import com.drivetest.lte5g.ui.map.legendKeyFor
import com.drivetest.lte5g.ui.map.rsrpOf
import com.drivetest.lte5g.ui.map.sinrOf

/**
 * Configuration for Google Earth KMZ/KML exports.
 * Defaults preserve standard RSRP coloring while enabling percentage summaries
 * and toggleable RF analysis layers.
 */
data class KmlExportOptions(
    val colorMode: RouteColorMode = RouteColorMode.RSRP,
    val includeWeakSignalLayer: Boolean = true,
    val includeHandoverLayer: Boolean = true,
    val weakSignalThresholdDbm: Int = -105,
    val eventLayersVisibleByDefault: Boolean = false,
    val cellSites: List<CellSiteRecord> = emptyList(),
    val includeServingLines: Boolean = true
)

/** Per-tier color palette entry with exact HTML hex, KML aabbggrr, and ARGB int values. */
data class KmlColorSpec(
    val key: Int,
    val label: String,
    val htmlHex: String,
    val kmlColor: String,
    val argb: Int
)

/** Per-tier distribution statistics across SIM 1 and optional SIM 2. */
data class KmlTierStat(
    val key: Int,
    val label: String,
    val htmlHex: String,
    val kmlColor: String,
    val argb: Int,
    val sim1Count: Int,
    val sim1Percent: Double,
    val sim2Count: Int,
    val sim2Percent: Double
)

/** Aggregated KPI summary embedded in each SIM folder description. */
data class KmlSimSummary(
    val simIndex: Int,
    val label: String,
    val sampleCount: Int,
    val avgRsrp: Double?,
    val avgSinr: Double?,
    val weakHotspotCount: Int,
    val handoverCount: Int
)

/** Clustered weak-signal run (RSRP < threshold), anchored at the worst sample. */
data class KmlWeakHotspot(
    val worstSample: DriveTestSample,
    val worstRsrp: Int,
    val sampleCount: Int,
    val startTimestamp: Long,
    val endTimestamp: Long
)

/** Detected PCI transition (serving cell handover) for a single SIM. */
data class KmlHandoverEvent(
    val sample: DriveTestSample,
    val fromPci: Int,
    val toPci: Int,
    val fromRat: String,
    val toRat: String,
    val fromBand: Int,
    val toBand: Int,
    val fromRsrp: Int?,
    val toRsrp: Int?
)

/** Pure-Kotlin palette mapping and RF analytics for KMZ/KML exports. */
object KmlAnalytics {

    fun paletteFor(mode: RouteColorMode): List<KmlColorSpec> {
        return legendEntries(mode).map { (key, label) ->
            val (hex, kml, argb) = colorTriplet(mode, key)
            KmlColorSpec(
                key = key,
                label = label,
                htmlHex = hex,
                kmlColor = kml,
                argb = argb
            )
        }
    }

    fun colorSpecFor(mode: RouteColorMode, key: Int): KmlColorSpec {
        val entries = paletteFor(mode)
        return entries.firstOrNull { it.key == key } ?: entries.last()
    }

    fun computeTierStats(
        samples: List<DriveTestSample>,
        mode: RouteColorMode,
        hasSim2: Boolean
    ): List<KmlTierStat> {
        val palette = paletteFor(mode)
        val sim1Counts = mutableMapOf<Int, Int>()
        val sim2Counts = mutableMapOf<Int, Int>()
        var sim1Total = 0
        var sim2Total = 0

        for (sample in samples) {
            val k1 = legendKeyFor(sample, mode, simIndex = 1)
            if (k1 != null) {
                sim1Counts[k1] = (sim1Counts[k1] ?: 0) + 1
                sim1Total++
            }
            if (hasSim2) {
                val k2 = legendKeyFor(sample, mode, simIndex = 2)
                if (k2 != null) {
                    sim2Counts[k2] = (sim2Counts[k2] ?: 0) + 1
                    sim2Total++
                }
            }
        }

        return palette.map { spec ->
            val c1 = sim1Counts[spec.key] ?: 0
            val c2 = sim2Counts[spec.key] ?: 0
            val p1 = if (sim1Total > 0) (c1 * 100.0) / sim1Total else 0.0
            val p2 = if (sim2Total > 0) (c2 * 100.0) / sim2Total else 0.0
            KmlTierStat(
                key = spec.key,
                label = spec.label,
                htmlHex = spec.htmlHex,
                kmlColor = spec.kmlColor,
                argb = spec.argb,
                sim1Count = c1,
                sim1Percent = p1,
                sim2Count = c2,
                sim2Percent = p2
            )
        }
    }

    /**
     * Groups contiguous weak-signal samples (RSRP < [thresholdDbm]) into hotspots,
     * keeping the worst RSRP sample as the pin location for each contiguous weak zone.
     */
    fun detectWeakHotspots(
        samples: List<DriveTestSample>,
        simIndex: Int,
        thresholdDbm: Int = -105
    ): List<KmlWeakHotspot> {
        val hotspots = mutableListOf<KmlWeakHotspot>()
        var worstSample: DriveTestSample? = null
        var worstRsrp = Int.MAX_VALUE
        var runCount = 0
        var runStartTs = 0L
        var runEndTs = 0L

        fun flushRun() {
            val ws = worstSample ?: return
            hotspots.add(
                KmlWeakHotspot(
                    worstSample = ws,
                    worstRsrp = worstRsrp,
                    sampleCount = runCount,
                    startTimestamp = runStartTs,
                    endTimestamp = runEndTs
                )
            )
            worstSample = null
            worstRsrp = Int.MAX_VALUE
            runCount = 0
            runStartTs = 0L
            runEndTs = 0L
        }

        for (sample in samples) {
            val metrics = if (simIndex == 2) sample.metricsSim2 else sample.metrics
            val rsrp = rsrpOf(metrics)
            if (rsrp != null && rsrp < thresholdDbm) {
                if (runCount == 0) runStartTs = sample.timestamp
                runEndTs = sample.timestamp
                runCount++
                if (rsrp < worstRsrp) {
                    worstRsrp = rsrp
                    worstSample = sample
                }
            } else if (runCount > 0) {
                flushRun()
            }
        }
        flushRun()
        return hotspots
    }

    /** Detects serving-cell PCI transitions for the given SIM slot. */
    fun detectHandovers(
        samples: List<DriveTestSample>,
        simIndex: Int
    ): List<KmlHandoverEvent> {
        val events = mutableListOf<KmlHandoverEvent>()
        var prevPci: Int? = null
        var prevRat = "Unknown"
        var prevBand = 0
        var prevRsrp: Int? = null

        for (sample in samples) {
            val metrics = if (simIndex == 2) sample.metricsSim2 else sample.metrics
            if (metrics == null) continue
            val pci = pciOf(metrics)
            if (pci == null || pci <= 0) continue

            val rat = ratLabelOf(metrics)
            val band = metrics.nr?.band ?: metrics.lte?.band ?: 0
            val rsrp = rsrpOf(metrics)

            val previous = prevPci
            if (previous != null && previous != pci) {
                events.add(
                    KmlHandoverEvent(
                        sample = sample,
                        fromPci = previous,
                        toPci = pci,
                        fromRat = prevRat,
                        toRat = rat,
                        fromBand = prevBand,
                        toBand = band,
                        fromRsrp = prevRsrp,
                        toRsrp = rsrp
                    )
                )
            }
            prevPci = pci
            prevRat = rat
            prevBand = band
            prevRsrp = rsrp
        }
        return events
    }

    fun computeSimSummary(
        samples: List<DriveTestSample>,
        simIndex: Int,
        label: String,
        weakHotspotCount: Int,
        handoverCount: Int
    ): KmlSimSummary {
        var count = 0
        var rsrpSum = 0.0
        var rsrpCount = 0
        var sinrSum = 0.0
        var sinrCount = 0

        for (sample in samples) {
            val metrics = if (simIndex == 2) sample.metricsSim2 else sample.metrics
            if (metrics == null) continue
            count++
            rsrpOf(metrics)?.let {
                rsrpSum += it
                rsrpCount++
            }
            sinrOf(metrics)?.let {
                sinrSum += it
                sinrCount++
            }
        }

        return KmlSimSummary(
            simIndex = simIndex,
            label = label,
            sampleCount = count,
            avgRsrp = if (rsrpCount > 0) rsrpSum / rsrpCount else null,
            avgSinr = if (sinrCount > 0) sinrSum / sinrCount else null,
            weakHotspotCount = weakHotspotCount,
            handoverCount = handoverCount
        )
    }

    private fun pciOf(metrics: CellMetrics): Int? = metrics.nr?.pci ?: metrics.lte?.pci

    private fun ratLabelOf(metrics: CellMetrics): String = when {
        metrics.nr != null -> if (metrics.nr.isNsa) "5G NSA" else "5G SA"
        metrics.lte != null -> "LTE"
        else -> "Unknown"
    }

    private fun colorTriplet(mode: RouteColorMode, key: Int): Triple<String, String, Int> = when (mode) {
        RouteColorMode.RSRP, RouteColorMode.RSRQ, RouteColorMode.SINR,
        RouteColorMode.THROUGHPUT, RouteColorMode.LATENCY -> when (key) {
            1 -> Triple("#10b981", "ff81b910", 0xFF10B981.toInt())
            2 -> Triple("#22c55e", "ff5ec522", 0xFF22C55E.toInt())
            3 -> Triple("#eab308", "ff08b3ea", 0xFFEAB308.toInt())
            4 -> Triple("#f97316", "ff1673f9", 0xFFF97316.toInt())
            else -> Triple("#ef4444", "ff4444ef", 0xFFEF4444.toInt())
        }
        RouteColorMode.TECHNOLOGY -> when (key) {
            1 -> Triple("#10b981", "ff81b910", 0xFF10B981.toInt())
            2 -> Triple("#06b6d4", "ffd4b606", 0xFF06B6D4.toInt())
            3 -> Triple("#3b82f6", "fff6823b", 0xFF3B82F6.toInt())
            else -> Triple("#64748b", "ff8b7464", 0xFF64748B.toInt())
        }
        RouteColorMode.SPEED -> when (key) {
            1 -> Triple("#22d3ee", "ffeed322", 0xFF22D3EE.toInt())
            2 -> Triple("#34d399", "ff99d334", 0xFF34D399.toInt())
            3 -> Triple("#facc15", "ff15ccfa", 0xFFFACC15.toInt())
            4 -> Triple("#fb923c", "ff3c92fb", 0xFFFB923C.toInt())
            else -> Triple("#ef4444", "ff4444ef", 0xFFEF4444.toInt())
        }
    }
}
