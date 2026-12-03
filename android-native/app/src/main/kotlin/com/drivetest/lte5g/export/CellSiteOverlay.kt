package com.drivetest.lte5g.export

import com.drivetest.lte5g.model.DriveTestSample
import java.io.Writer
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Parsed cell tower / sector record imported from an RF cell database CSV. */
data class CellSiteRecord(
    val siteName: String,
    val latitude: Double,
    val longitude: Double,
    val azimuth: Double,
    val pci: Int?,
    val beamwidth: Double = 65.0,
    val radiusMeters: Double = 400.0,
    val band: String = "",
    val operator: String = ""
)

enum class ServingLinkStatus {
    NORMAL,
    OVERSHOOT,
    SWAP
}

data class ServingCellLink(
    val site: CellSiteRecord,
    val sample: DriveTestSample,
    val simIndex: Int,
    val pci: Int,
    val distanceMeters: Double,
    val bearingDegrees: Double,
    val angleDiffDegrees: Double,
    val status: ServingLinkStatus
)

data class CellSiteParseResult(
    val sites: List<CellSiteRecord>,
    val skipped: Int,
    val error: String? = null
)

data class ServingLinkAnalysis(
    val links: List<ServingCellLink>,
    val matchedCount: Int,
    val normalCount: Int,
    val overshootCount: Int,
    val swapCount: Int
)

/**
 * Pure-Kotlin Cell Site / Sector Overlay parser, geodesic geometry builder,
 * Overshooting / Swap-Sector analyzer, and KML serializer.
 * Mirrors noc-dashboard/cell-sites.js rules 1-to-1.
 */
object CellSiteOverlay {

    private const val EARTH_RADIUS_M = 6371000.0
    private const val DEG_TO_RAD = PI / 180.0
    private const val RAD_TO_DEG = 180.0 / PI

    private val SITE_NAME_ALIASES = setOf(
        "site_name", "sitename", "site", "name", "cell_name", "cellname",
        "cell", "sector_name", "sector", "enodeb_name", "gnodeb_name"
    )
    private val LAT_ALIASES = setOf("lat", "latitude", "site_lat", "y")
    private val LON_ALIASES = setOf("lon", "lng", "long", "longitude", "site_lon", "site_lng", "x")
    private val AZIMUTH_ALIASES = setOf(
        "azimuth", "az", "bearing", "dir", "direction", "ant_azimuth", "ant_dir", "antenna_azimuth"
    )
    private val PCI_ALIASES = setOf("pci", "psc", "phycellid", "phys_cell_id", "physical_cell_id")
    private val BEAMWIDTH_ALIASES = setOf("beamwidth", "hbw", "beam_width", "h_beamwidth", "ant_beamwidth")
    private val RADIUS_ALIASES = setOf("radius_m", "radius", "sector_radius", "range_m", "beam_radius")
    private val BAND_ALIASES = setOf("band", "freq_band", "lte_band", "nr_band", "frequency")
    private val OPERATOR_ALIASES = setOf("operator", "carrier", "plmn", "network", "provider")

    fun parseCsv(csvText: String): CellSiteParseResult {
        val lines = csvText
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .split('\n')
            .filter { it.isNotBlank() }

        if (lines.size < 2) {
            return CellSiteParseResult(
                sites = emptyList(),
                skipped = 0,
                error = "CSV must include a header row and at least one cell site row."
            )
        }

        val headers = parseCsvLine(lines.first()).map { normalizeHeader(it) }
        val colName = headers.indexOfFirst { it in SITE_NAME_ALIASES }
        val colLat = headers.indexOfFirst { it in LAT_ALIASES }
        val colLon = headers.indexOfFirst { it in LON_ALIASES }
        val colAz = headers.indexOfFirst { it in AZIMUTH_ALIASES }
        val colPci = headers.indexOfFirst { it in PCI_ALIASES }
        val colBw = headers.indexOfFirst { it in BEAMWIDTH_ALIASES }
        val colRad = headers.indexOfFirst { it in RADIUS_ALIASES }
        val colBand = headers.indexOfFirst { it in BAND_ALIASES }
        val colOp = headers.indexOfFirst { it in OPERATOR_ALIASES }

        if (colLat < 0 || colLon < 0) {
            return CellSiteParseResult(
                sites = emptyList(),
                skipped = lines.size - 1,
                error = "Missing required latitude/longitude columns (lat, lon)."
            )
        }

        val sites = mutableListOf<CellSiteRecord>()
        var skipped = 0

        for (r in 1 until lines.size) {
            val fields = parseCsvLine(lines[r])
            val lat = fields.getOrNull(colLat)?.toDoubleOrNull()
            val lon = fields.getOrNull(colLon)?.toDoubleOrNull()
            if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
                skipped++
                continue
            }
            val rawAz = if (colAz >= 0) fields.getOrNull(colAz)?.toDoubleOrNull() else 0.0
            val azimuth = (((rawAz ?: 0.0) % 360.0) + 360.0) % 360.0
            val pci = if (colPci >= 0) fields.getOrNull(colPci)?.toDoubleOrNull()?.toInt() else null
            val rawBw = if (colBw >= 0) fields.getOrNull(colBw)?.toDoubleOrNull() else 65.0
            val beamwidth = if (rawBw != null && rawBw in 5.0..360.0) rawBw else 65.0
            val rawRad = if (colRad >= 0) fields.getOrNull(colRad)?.toDoubleOrNull() else 400.0
            val radius = if (rawRad != null && rawRad in 50.0..10000.0) rawRad else 400.0
            val name = (if (colName >= 0) fields.getOrNull(colName)?.trim() else null)
                ?.takeIf { it.isNotEmpty() }
                ?: "Site_${r}${if (pci != null) "_PCI$pci" else ""}"
            val band = if (colBand >= 0) fields.getOrNull(colBand)?.trim().orEmpty() else ""
            val operator = if (colOp >= 0) fields.getOrNull(colOp)?.trim().orEmpty() else ""

            sites.add(
                CellSiteRecord(
                    siteName = name,
                    latitude = lat,
                    longitude = lon,
                    azimuth = azimuth,
                    pci = pci,
                    beamwidth = beamwidth,
                    radiusMeters = radius,
                    band = band,
                    operator = operator
                )
            )
        }

        return CellSiteParseResult(sites = sites, skipped = skipped)
    }

    fun haversineDistanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = (lat2 - lat1) * DEG_TO_RAD
        val dLon = (lon2 - lon1) * DEG_TO_RAD
        val sinLat = sin(dLat / 2.0)
        val sinLon = sin(dLon / 2.0)
        val a = sinLat * sinLat + cos(lat1 * DEG_TO_RAD) * cos(lat2 * DEG_TO_RAD) * sinLon * sinLon
        return 2.0 * EARTH_RADIUS_M * atan2(sqrt(a), sqrt(max(0.0, 1.0 - a)))
    }

    fun bearingDegrees(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val phi1 = lat1 * DEG_TO_RAD
        val phi2 = lat2 * DEG_TO_RAD
        val dLam = (lon2 - lon1) * DEG_TO_RAD
        val y = sin(dLam) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLam)
        return ((atan2(y, x) * RAD_TO_DEG) + 360.0) % 360.0
    }

    fun angularDeltaDegrees(a: Double, b: Double): Double {
        val diff = abs((((a - b) % 360.0) + 360.0) % 360.0)
        return if (diff > 180.0) 360.0 - diff else diff
    }

    fun destinationPoint(lat: Double, lon: Double, bearingDeg: Double, distanceMeters: Double): Pair<Double, Double> {
        val angDist = distanceMeters / EARTH_RADIUS_M
        val brng = bearingDeg * DEG_TO_RAD
        val lat1 = lat * DEG_TO_RAD
        val lon1 = lon * DEG_TO_RAD

        val sinLat2 = sin(lat1) * cos(angDist) + cos(lat1) * sin(angDist) * cos(brng)
        val lat2 = asin(max(-1.0, min(1.0, sinLat2)))
        val lon2 = lon1 + atan2(
            sin(brng) * sin(angDist) * cos(lat1),
            cos(angDist) - sin(lat1) * sin(lat2)
        )
        return (lat2 * RAD_TO_DEG) to (lon2 * RAD_TO_DEG)
    }

    fun buildSectorPolygon(site: CellSiteRecord, steps: Int = 12): List<Pair<Double, Double>> {
        val coords = mutableListOf<Pair<Double, Double>>()
        if (site.beamwidth >= 359.0) {
            val n = max(steps * 2, 24)
            for (i in 0..n) {
                coords.add(destinationPoint(site.latitude, site.longitude, (360.0 * i) / n, site.radiusMeters))
            }
            return coords
        }
        val startDeg = site.azimuth - site.beamwidth / 2.0
        coords.add(site.latitude to site.longitude)
        for (i in 0..steps) {
            val deg = startDeg + (site.beamwidth * i) / steps
            coords.add(destinationPoint(site.latitude, site.longitude, deg, site.radiusMeters))
        }
        coords.add(site.latitude to site.longitude)
        return coords
    }

    fun matchSampleToSite(
        sample: DriveTestSample,
        simIndex: Int,
        sites: List<CellSiteRecord>,
        maxDistanceMeters: Double = 25000.0,
        overshootMeters: Double = 3000.0,
        swapMinDistanceMeters: Double = 150.0,
        swapAngleDeg: Double = 90.0
    ): ServingCellLink? {
        if (sites.isEmpty()) return null
        val metrics = if (simIndex == 2) sample.metricsSim2 else sample.metrics
        val pci = metrics?.nr?.pci ?: metrics?.lte?.pci ?: return null
        if (pci <= 0) return null

        var bestSite: CellSiteRecord? = null
        var bestDist = Double.POSITIVE_INFINITY
        for (site in sites) {
            if (site.pci != pci) continue
            val d = haversineDistanceMeters(site.latitude, site.longitude, sample.latitude, sample.longitude)
            if (d <= maxDistanceMeters && d < bestDist) {
                bestDist = d
                bestSite = site
            }
        }
        val matched = bestSite ?: return null
        val bearing = bearingDegrees(matched.latitude, matched.longitude, sample.latitude, sample.longitude)
        val angleDiff = if (matched.beamwidth >= 359.0) 0.0 else angularDeltaDegrees(bearing, matched.azimuth)

        val status = when {
            bestDist > swapMinDistanceMeters && angleDiff > swapAngleDeg -> ServingLinkStatus.SWAP
            bestDist > overshootMeters -> ServingLinkStatus.OVERSHOOT
            else -> ServingLinkStatus.NORMAL
        }

        return ServingCellLink(
            site = matched,
            sample = sample,
            simIndex = simIndex,
            pci = pci,
            distanceMeters = bestDist,
            bearingDegrees = bearing,
            angleDiffDegrees = angleDiff,
            status = status
        )
    }

    fun analyzeServingLinks(
        samples: List<DriveTestSample>,
        sites: List<CellSiteRecord>,
        maxLinks: Int = 1500,
        overshootMeters: Double = 3000.0
    ): ServingLinkAnalysis {
        if (samples.isEmpty() || sites.isEmpty()) {
            return ServingLinkAnalysis(emptyList(), 0, 0, 0, 0)
        }
        val anomalies = mutableListOf<ServingCellLink>()
        val normals = mutableListOf<ServingCellLink>()
        var overshootCount = 0
        var swapCount = 0

        for (sample in samples) {
            val slots = if (sample.metricsSim2 != null) listOf(1, 2) else listOf(1)
            for (slot in slots) {
                val link = matchSampleToSite(sample, slot, sites, overshootMeters = overshootMeters) ?: continue
                when (link.status) {
                    ServingLinkStatus.NORMAL -> normals.add(link)
                    ServingLinkStatus.OVERSHOOT -> {
                        overshootCount++
                        anomalies.add(link)
                    }
                    ServingLinkStatus.SWAP -> {
                        swapCount++
                        anomalies.add(link)
                    }
                }
            }
        }

        val normalBudget = max(0, maxLinks - anomalies.size)
        val keptNormals = if (normals.size > normalBudget && normalBudget > 0) {
            val stride = (normals.size + normalBudget - 1) / normalBudget
            normals.filterIndexed { index, _ -> index % stride == 0 }
        } else if (normalBudget == 0) {
            emptyList()
        } else {
            normals
        }

        return ServingLinkAnalysis(
            links = anomalies + keptNormals,
            matchedCount = normals.size + anomalies.size,
            normalCount = normals.size,
            overshootCount = overshootCount,
            swapCount = swapCount
        )
    }

    fun kmlStylesXml(): String = """

    <!-- Cell Site Sector & Serving Link Styles -->
    <Style id="cell_sector_poly">
        <LineStyle><color>fff8bd38</color><width>2</width></LineStyle>
        <PolyStyle><color>40f8bd38</color></PolyStyle>
    </Style>
    <Style id="cell_tower_pin">
        <IconStyle>
            <color>fff8bd38</color>
            <scale>0.85</scale>
            <Icon><href>http://maps.google.com/mapfiles/kml/shapes/triangle.png</href></Icon>
        </IconStyle>
        <LabelStyle><scale>0.75</scale></LabelStyle>
    </Style>
    <Style id="serving_line_normal"><LineStyle><color>9981b910</color><width>1.5</width></LineStyle></Style>
    <Style id="serving_line_overshoot"><LineStyle><color>cc1673f9</color><width>2.5</width></LineStyle></Style>
    <Style id="serving_line_swap"><LineStyle><color>ee4444ef</color><width>3</width></LineStyle></Style>
"""

    fun writeCellSiteLayers(
        writer: Writer,
        sites: List<CellSiteRecord>,
        analysis: ServingLinkAnalysis?
    ) {
        if (sites.isEmpty()) return

        writer.write("""
    <Folder>
        <name>Cell Sites &amp; Sectors (${sites.size})</name>
""")
        for (site in sites) {
            val ring = buildSectorPolygon(site, 12).joinToString(" ") { (lat, lon) ->
                String.format(Locale.US, "%.6f,%.6f,0", lon, lat)
            }
            val safeName = escapeXml(site.siteName)
            val safeBand = escapeXml(site.band.ifBlank { "N/A" })
            val safeOp = escapeXml(site.operator.ifBlank { "N/A" })
            val desc = "Site: $safeName<br/>PCI: ${site.pci ?: "N/A"} | Azimuth: ${site.azimuth.toInt()}° | Beamwidth: ${site.beamwidth.toInt()}° | Band: $safeBand | Operator: $safeOp"

            writer.write("""
        <Placemark>
            <name>$safeName (PCI:${site.pci ?: "-"} · ${site.azimuth.toInt()}°)</name>
            <description><![CDATA[$desc]]></description>
            <styleUrl>#cell_sector_poly</styleUrl>
            <Polygon>
                <tessellate>1</tessellate>
                <altitudeMode>clampToGround</altitudeMode>
                <outerBoundaryIs><LinearRing><coordinates>$ring</coordinates></LinearRing></outerBoundaryIs>
            </Polygon>
        </Placemark>
        <Placemark>
            <name>$safeName</name>
            <description><![CDATA[$desc]]></description>
            <styleUrl>#cell_tower_pin</styleUrl>
            <Point><coordinates>${String.format(Locale.US, "%.6f,%.6f,0", site.longitude, site.latitude)}</coordinates></Point>
        </Placemark>""")
        }
        writer.write("""
    </Folder>
""")

        if (analysis != null && analysis.links.isNotEmpty()) {
            writer.write("""
    <Folder>
        <name>Serving Cell Links (${analysis.matchedCount} matched · ${analysis.overshootCount} overshoot · ${analysis.swapCount} swap)</name>
        <visibility>0</visibility>
""")
            for (link in analysis.links) {
                val styleId = when (link.status) {
                    ServingLinkStatus.SWAP -> "serving_line_swap"
                    ServingLinkStatus.OVERSHOOT -> "serving_line_overshoot"
                    ServingLinkStatus.NORMAL -> "serving_line_normal"
                }
                val tag = when (link.status) {
                    ServingLinkStatus.SWAP -> "SWAP/BACK-LOBE"
                    ServingLinkStatus.OVERSHOOT -> "OVERSHOOT"
                    ServingLinkStatus.NORMAL -> "SERVING"
                }
                val distKm = String.format(Locale.US, "%.2f", link.distanceMeters / 1000.0)
                val safeSite = escapeXml(link.site.siteName)
                writer.write("""
        <Placemark>
            <name>$tag: $safeSite PCI:${link.pci} ($distKm km, Δ${link.angleDiffDegrees.toInt()}°)</name>
            <visibility>0</visibility>
            <styleUrl>#$styleId</styleUrl>
            <LineString>
                <tessellate>1</tessellate>
                <altitudeMode>clampToGround</altitudeMode>
                <coordinates>${String.format(Locale.US, "%.6f,%.6f,0 %.6f,%.6f,0", link.site.longitude, link.site.latitude, link.sample.longitude, link.sample.latitude)}</coordinates>
            </LineString>
        </Placemark>""")
            }
            writer.write("""
    </Folder>
""")
        }
    }

    private fun parseCsvLine(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                inQuotes -> {
                    if (ch == '"' && i + 1 < line.length && line[i + 1] == '"') {
                        cur.append('"')
                        i++
                    } else if (ch == '"') {
                        inQuotes = false
                    } else {
                        cur.append(ch)
                    }
                }
                ch == '"' -> inQuotes = true
                ch == ',' -> {
                    out.add(cur.toString().trim())
                    cur.setLength(0)
                }
                else -> cur.append(ch)
            }
            i++
        }
        out.add(cur.toString().trim())
        return out
    }

    private fun normalizeHeader(raw: String): String = raw
        .removePrefix("\uFEFF")
        .trim()
        .lowercase(Locale.US)
        .replace(Regex("[\\s-]+"), "_")

    private fun escapeXml(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
}
