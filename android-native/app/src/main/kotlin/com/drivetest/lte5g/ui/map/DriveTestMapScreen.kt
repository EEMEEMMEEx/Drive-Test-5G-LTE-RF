package com.drivetest.lte5g.ui.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drivetest.lte5g.R
import com.drivetest.lte5g.data.CellSiteRepository
import com.drivetest.lte5g.data.SessionRepository
import com.drivetest.lte5g.data.analytics.ProblemSeverity
import com.drivetest.lte5g.export.CellSiteOverlay
import com.drivetest.lte5g.export.ServingLinkStatus
import com.drivetest.lte5g.service.DriveTestForegroundService
import com.drivetest.lte5g.ui.theme.*
import com.google.android.gms.location.LocationServices
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.*
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import java.util.Locale

/** Resolves the quality tier (1..5) to a color, shared by RSRP / RSRQ / SINR modes. */
private fun qualityColorFor(key: Int): Color = when (key) {
    1 -> SignalTier1
    2 -> SignalTier2
    3 -> SignalTier3
    4 -> SignalTier4
    else -> SignalTier5
}

/** Maps a legend key to a map color under the selected [RouteColorMode]. */
@Composable
private fun routeColorFor(mode: RouteColorMode, key: Int): Color = when (mode) {
    RouteColorMode.RSRP, RouteColorMode.RSRQ, RouteColorMode.SINR,
    RouteColorMode.THROUGHPUT, RouteColorMode.LATENCY -> qualityColorFor(key)
    RouteColorMode.TECHNOLOGY -> when (key) {
        1 -> TechNrSa
        2 -> TechNrNsa
        3 -> TechLte
        else -> TechUnknown
    }
    RouteColorMode.SPEED -> when (key) {
        1 -> SpeedTier1
        2 -> SpeedTier2
        3 -> SpeedTier3
        4 -> SpeedTier4
        else -> SpeedTier5
    }
}

@Composable
private fun circleMarkerIcon(tint: Color): BitmapDescriptor {
    val argb = tint.toArgb()
    val bitmap = remember(argb) {
        val size = 48
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = argb
            style = Paint.Style.FILL
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f - 5f, fill)
        canvas.drawCircle(size / 2f, size / 2f, size / 2f - 5f, stroke)
        bmp
    }
    return remember(bitmap) { BitmapDescriptorFactory.fromBitmap(bitmap) }
}

@SuppressLint("MissingPermission")
@Composable
fun DriveTestMapScreen(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isRecording by DriveTestForegroundService.isRecording.collectAsStateWithLifecycle()
    val latestSample by DriveTestForegroundService.latestSample.collectAsStateWithLifecycle()
    val isDualSimMode by DriveTestForegroundService.isDualSimMode.collectAsStateWithLifecycle()
    val activeSession by SessionRepository.activeSession.collectAsStateWithLifecycle()
    val selectedSession by SessionRepository.selectedSessionForMap.collectAsStateWithLifecycle()
    val mapFocusPoint by SessionRepository.mapFocusPoint.collectAsStateWithLifecycle()
    val cellSites by CellSiteRepository.sites.collectAsStateWithLifecycle()

    // Map UI state
    var colorMode by remember { mutableStateOf(RouteColorMode.RSRP) }
    var showSim1 by remember { mutableStateOf(true) }
    var showSim2 by remember { mutableStateOf(true) }
    var showCellSites by remember { mutableStateOf(true) }

    val cellSiteCsvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val csvText = context.contentResolver.openInputStream(uri)
                    ?.bufferedReader(Charsets.UTF_8)
                    ?.use { it.readText() }
                    .orEmpty()
                val parsed = CellSiteRepository.importCsvAndSync(csvText, sourceLabel = "Android Map")
                if (parsed.error != null || parsed.sites.isEmpty()) {
                    Toast.makeText(context, parsed.error ?: "No valid cell sites in CSV", Toast.LENGTH_LONG).show()
                } else {
                    showCellSites = true
                    Toast.makeText(context, "Loaded & synced ${parsed.sites.size} sectors", Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to read CSV: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val displaySession = if (isRecording) activeSession else (selectedSession ?: activeSession)
    LaunchedEffect(displaySession?.id) {
        val sess = displaySession ?: return@LaunchedEffect
        if (sess.samples.isEmpty() && sess.sampleCount > 0) {
            SessionRepository.loadSessionSamplesAsync(sess.id)
        }
    }
    val displaySamples = displaySession?.samples ?: emptyList()
    val stats = remember(displaySamples) { routeStats(displaySamples) }
    val hasSim2Data = displaySamples.any { it.metricsSim2 != null } || isDualSimMode
    val currentSample = if (isRecording) latestSample else displaySamples.lastOrNull()

    val visibleCellSites = remember(cellSites, currentSample?.latitude, currentSample?.longitude) {
        if (cellSites.isEmpty()) {
            emptyList()
        } else {
            val refLat = currentSample?.latitude ?: 13.7563
            val refLon = currentSample?.longitude ?: 100.5018
            cellSites
                .map { site ->
                    site to CellSiteOverlay.haversineDistanceMeters(refLat, refLon, site.latitude, site.longitude)
                }
                .filter { (_, dist) -> dist <= 15000.0 }
                .sortedBy { (_, dist) -> dist }
                .take(60)
                .map { (site, _) -> site }
                .ifEmpty { cellSites.take(60) }
        }
    }

    val liveServingLinks = remember(currentSample, cellSites, showSim1, showSim2) {
        val sample = currentSample ?: return@remember emptyList()
        if (cellSites.isEmpty()) return@remember emptyList()
        buildList {
            if (showSim1) {
                CellSiteOverlay.matchSampleToSite(sample, simIndex = 1, sites = cellSites)?.let(::add)
            }
            if (showSim2 && sample.metricsSim2 != null) {
                CellSiteOverlay.matchSampleToSite(sample, simIndex = 2, sites = cellSites)?.let(::add)
            }
        }
    }
    val activeFieldAlert = liveServingLinks.firstOrNull { it.status != ServingLinkStatus.NORMAL }

    val fusedClient = remember { LocationServices.getFusedLocationProviderClient(context) }
    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        hasLocationPermission = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                                permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
    }

    LaunchedEffect(Unit) {
        if (!hasLocationPermission) {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    val bangkokDefault = LatLng(13.7563, 100.5018)
    val cameraPositionState = rememberCameraPositionState {
        position = CameraPosition.fromLatLngZoom(bangkokDefault, 14f)
    }

    // Auto-center on current GPS location on first load if not recording and no previous session loaded
    LaunchedEffect(hasLocationPermission) {
        if (hasLocationPermission && !isRecording && displaySamples.isEmpty()) {
            try {
                fusedClient.lastLocation.addOnSuccessListener { loc ->
                    if (loc != null) {
                        cameraPositionState.position = CameraPosition.fromLatLngZoom(
                            LatLng(loc.latitude, loc.longitude),
                            16f
                        )
                    }
                }
            } catch (_: Exception) {}
        }
    }

    // Focus camera on a coordinate tapped from RF Analytics
    LaunchedEffect(mapFocusPoint) {
        val focus = mapFocusPoint ?: return@LaunchedEffect
        cameraPositionState.position = CameraPosition.fromLatLngZoom(
            LatLng(focus.latitude, focus.longitude),
            17f
        )
    }

    // Auto-center map on new sample or when a session is selected (yields while a focus point is active)
    LaunchedEffect(latestSample, selectedSession, mapFocusPoint) {
        if (mapFocusPoint != null) return@LaunchedEffect
        val target = if (isRecording) {
            latestSample?.let { LatLng(it.latitude, it.longitude) }
        } else {
            displaySamples.lastOrNull()?.let { LatLng(it.latitude, it.longitude) }
                ?: displaySamples.firstOrNull()?.let { LatLng(it.latitude, it.longitude) }
        }

        if (target != null) {
            cameraPositionState.position = CameraPosition.fromLatLngZoom(target, 16f)
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        GoogleMap(
            modifier = Modifier.fillMaxSize(),
            cameraPositionState = cameraPositionState,
            properties = MapProperties(isMyLocationEnabled = hasLocationPermission),
            uiSettings = MapUiSettings(
                myLocationButtonEnabled = true,
                compassEnabled = true,
                zoomControlsEnabled = false
            )
        ) {
            // Draw route segments colored by the selected mode.
            // SIM 2 is drawn first (under SIM 1) with a wider stroke, mirroring the KMZ export.
            if (displaySamples.size >= 2) {
                if (showSim2 && hasSim2Data) {
                    for (i in 0 until displaySamples.size - 1) {
                        val p1 = displaySamples[i]
                        val p2 = displaySamples[i + 1]
                        val key = legendKeyFor(p1, colorMode, 2) ?: continue
                        Polyline(
                            points = listOf(
                                LatLng(p1.latitude, p1.longitude),
                                LatLng(p2.latitude, p2.longitude)
                            ),
                            color = routeColorFor(colorMode, key),
                            width = 16f
                        )
                    }
                }
                if (showSim1) {
                    for (i in 0 until displaySamples.size - 1) {
                        val p1 = displaySamples[i]
                        val p2 = displaySamples[i + 1]
                        val key = legendKeyFor(p1, colorMode, 1) ?: continue
                        Polyline(
                            points = listOf(
                                LatLng(p1.latitude, p1.longitude),
                                LatLng(p2.latitude, p2.longitude)
                            ),
                            color = routeColorFor(colorMode, key),
                            width = 12f
                        )
                    }
                }
            }

            // Cell Site Sector Wedges & Live Serving Cell Links
            if (showCellSites && visibleCellSites.isNotEmpty()) {
                val towerIcon = circleMarkerIcon(Color(0xFF0284C7))
                visibleCellSites.forEach { site ->
                    val polygonPts = remember(site) {
                        CellSiteOverlay.buildSectorPolygon(site, steps = 10)
                            .map { (lat, lon) -> LatLng(lat, lon) }
                    }
                    Polygon(
                        points = polygonPts,
                        fillColor = Color(0x2E38BDF8),
                        strokeColor = Color(0xCC38BDF8),
                        strokeWidth = 2.5f
                    )
                    Marker(
                        state = rememberUpdatedMarkerState(position = LatLng(site.latitude, site.longitude)),
                        title = site.siteName,
                        snippet = "PCI:${site.pci ?: "-"} | Az:${site.azimuth.toInt()}° | ${site.band.ifBlank { "RF" }}",
                        icon = towerIcon
                    )
                }

                liveServingLinks.forEach { link ->
                    val lineColor = when (link.status) {
                        ServingLinkStatus.SWAP -> Color(0xFFEF4444)
                        ServingLinkStatus.OVERSHOOT -> Color(0xFFF97316)
                        ServingLinkStatus.NORMAL -> Color(0xFF10B981)
                    }
                    val lineWidth = when (link.status) {
                        ServingLinkStatus.NORMAL -> 6f
                        ServingLinkStatus.OVERSHOOT -> 8f
                        ServingLinkStatus.SWAP -> 10f
                    }
                    Polyline(
                        points = listOf(
                            LatLng(link.site.latitude, link.site.longitude),
                            LatLng(link.sample.latitude, link.sample.longitude)
                        ),
                        color = lineColor,
                        width = lineWidth
                    )
                }
            }

            // Current Vehicle Marker (if recording) or Last Point Marker
            val markerSample = if (isRecording) latestSample else displaySamples.lastOrNull()
            markerSample?.let { s ->
                Marker(
                    state = rememberUpdatedMarkerState(position = LatLng(s.latitude, s.longitude)),
                    title = if (isRecording) "Vehicle Position" else "End Position",
                    snippet = "Speed: ${String.format("%.1f", s.speedKmh)} km/h | RSRP: ${s.metrics.nr?.ssRsrp ?: s.metrics.lte?.rsrp ?: "--"} dBm"
                )
            }

            // Start / End route markers (only when there is a real route)
            if (displaySamples.size >= 2) {
                val first = displaySamples.first()
                val last = displaySamples.last()
                Marker(
                    state = rememberUpdatedMarkerState(position = LatLng(first.latitude, first.longitude)),
                    title = "START",
                    snippet = "Route start",
                    icon = circleMarkerIcon(SignalTier1)
                )
                Marker(
                    state = rememberUpdatedMarkerState(position = LatLng(last.latitude, last.longitude)),
                    title = "END",
                    snippet = "Route end",
                    icon = circleMarkerIcon(SignalTier5)
                )
            }

            // Highlighted marker for a finding coordinate opened from RF Analytics
            mapFocusPoint?.let { focus ->
                val focusColor = when (focus.severity) {
                    ProblemSeverity.HIGH -> SignalTier5
                    ProblemSeverity.MEDIUM -> SignalTier4
                    ProblemSeverity.LOW -> TelemetryCyan
                }
                Marker(
                    state = rememberUpdatedMarkerState(position = LatLng(focus.latitude, focus.longitude)),
                    title = focus.title,
                    snippet = focus.metricsSummary,
                    icon = circleMarkerIcon(focusColor)
                )
            }
        }

        // Focused RF finding callout banner (dismissible)
        mapFocusPoint?.let { focus ->
            val accentColor = when (focus.severity) {
                ProblemSeverity.HIGH -> SignalTier5
                ProblemSeverity.MEDIUM -> SignalTier4
                ProblemSeverity.LOW -> TelemetryCyan
            }
            Surface(
                color = TelemetryCardBg.copy(alpha = 0.96f),
                shape = RoundedCornerShape(12.dp),
                border = androidx.compose.foundation.BorderStroke(1.5.dp, accentColor),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 16.dp, end = 16.dp, bottom = 92.dp)
                    .fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Place,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = focus.title,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${focus.metricsSummary} · ${String.format(Locale.US, "%.5f, %.5f", focus.latitude, focus.longitude)}",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = Color(0xFFCBD5E1),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { SessionRepository.clearMapFocusPoint() },
                        modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.analytics_map_focus_dismiss),
                            tint = Color(0xFFCBD5E1)
                        )
                    }
                }
            }
        }

        // Floating Signal Legend (Bottom-Left), driven by the selected color mode
        Card(
            colors = CardDefaults.cardColors(containerColor = TelemetryCardBg.copy(alpha = 0.92f)),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp)
                .border(1.dp, TelemetryCardStroke, RoundedCornerShape(10.dp))
        ) {
            Column(modifier = Modifier.padding(10.dp).widthIn(max = 220.dp)) {
                Text(
                    text = colorMode.legendTitle,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF94A3B8)
                )
                Spacer(modifier = Modifier.height(6.dp))
                legendEntries(colorMode).forEach { (key, label) ->
                    LegendRow(color = routeColorFor(colorMode, key), label = label)
                }
            }
        }

        // Quick Start / Stop Floating Button (Bottom-Right)
        FloatingActionButton(
            onClick = {
                if (isRecording) {
                    DriveTestForegroundService.stop(context)
                } else {
                    DriveTestForegroundService.start(context)
                }
            },
            containerColor = if (isRecording) SignalTier5 else Color(0xFF16A34A),
            contentColor = Color.White,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = null
                )
                Text(
                    text = if (isRecording) "STOP" else "START TEST",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }
        }

        // Top Floating Stats & Session Banner with color mode / layer controls
        Surface(
            color = TelemetryDarkBg.copy(alpha = 0.92f),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 16.dp, start = 12.dp, end = 12.dp)
                .border(1.dp, TelemetryCardStroke, RoundedCornerShape(10.dp))
        ) {
            Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        color = if (displaySession?.isRecording == true) Color(0xFF991B1B) else Color(0xFF1E293B),
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = if (displaySession?.isRecording == true) "● LIVE" else "SAVED",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (displaySession?.isRecording == true) Color.White else Color(0xFF94A3B8),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    Text(
                        text = displaySession?.name ?: "No Route Loaded",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 1
                    )

                    Text(
                        text = "${displaySamples.size} pts",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = TelemetryCyan
                    )

                    if (isRecording) {
                        Text(
                            text = "${latestSample?.let { String.format("%.1f", it.speedKmh) } ?: "0.0"} km/h",
                            fontSize = 12.sp,
                            color = Color(0xFFA5F3FC)
                        )
                    }
                }

                // Color mode selector + SIM / Cell Site layer toggles
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (displaySamples.isNotEmpty() || isRecording) {
                        RouteColorMode.entries.forEach { mode ->
                            FilterChip(
                                selected = colorMode == mode,
                                onClick = { colorMode = mode },
                                label = {
                                    Text(
                                        text = mode.label,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                },
                                modifier = Modifier.height(30.dp)
                            )
                        }
                        if (hasSim2Data) {
                            Spacer(modifier = Modifier.width(4.dp))
                            FilterChip(
                                selected = showSim1,
                                onClick = { showSim1 = !showSim1 },
                                label = { Text("SIM 1", fontSize = 10.sp) },
                                modifier = Modifier.height(30.dp)
                            )
                            FilterChip(
                                selected = showSim2,
                                onClick = { showSim2 = !showSim2 },
                                label = { Text("SIM 2", fontSize = 10.sp) },
                                modifier = Modifier.height(30.dp)
                            )
                        }
                    }
                    FilterChip(
                        selected = showCellSites && cellSites.isNotEmpty(),
                        onClick = {
                            if (cellSites.isEmpty()) {
                                cellSiteCsvLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*"))
                            } else {
                                showCellSites = !showCellSites
                            }
                        },
                        label = {
                            Text(
                                text = if (cellSites.isEmpty()) "+ SITES CSV" else "SITES (${cellSites.size})",
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        modifier = Modifier.height(30.dp)
                    )
                }

                // Real-time Overshooting / Swap-Sector Field Diagnostic Banner
                if (showCellSites && activeFieldAlert != null) {
                    val isSwap = activeFieldAlert.status == ServingLinkStatus.SWAP
                    val bannerBg = if (isSwap) Color(0xFF450A0A) else Color(0xFF431407)
                    val bannerAccent = if (isSwap) Color(0xFFF87171) else Color(0xFFFB923C)
                    val alertTag = if (isSwap) "SWAP / BACK-LOBE" else "OVERSHOOTING"
                    val distKm = String.format(Locale.US, "%.2f km", activeFieldAlert.distanceMeters / 1000.0)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(bannerBg, RoundedCornerShape(6.dp))
                            .border(1.dp, bannerAccent.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Warning,
                            contentDescription = null,
                            tint = bannerAccent,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "SIM ${activeFieldAlert.simIndex} · $alertTag: ${activeFieldAlert.site.siteName} (PCI ${activeFieldAlert.pci}) · $distKm · Δ${activeFieldAlert.angleDiffDegrees.toInt()}°",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }

                // Route stats chips (distance, duration, average RSRP)
                stats?.let { s ->
                    if (s.durationMs > 0L || s.distanceMeters > 0.0) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            StatsChip("DIST ${formatDistance(s.distanceMeters)}", modifier = Modifier.weight(1f))
                            StatsChip("TIME ${formatDuration(s.durationMs)}", modifier = Modifier.weight(1f))
                            StatsChip(
                                "RSRP AVG ${s.avgRsrp?.let { "$it dBm" } ?: "N/A"}",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatsChip(label: String, modifier: Modifier = Modifier) {
    Surface(
        color = Color(0xFF1E293B),
        shape = RoundedCornerShape(4.dp),
        modifier = modifier
    ) {
        Text(
            text = label,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            color = TelemetryCyan,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
        )
    }
}

@Composable
fun LegendRow(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(color, RoundedCornerShape(2.dp))
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(text = label, fontSize = 9.sp, color = Color.White)
    }
}
