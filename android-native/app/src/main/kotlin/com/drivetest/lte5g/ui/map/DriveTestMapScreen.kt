package com.drivetest.lte5g.ui.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drivetest.lte5g.R
import com.drivetest.lte5g.data.CellSiteRepository
import com.drivetest.lte5g.data.SessionRepository
import com.drivetest.lte5g.data.analytics.ProblemSeverity
import com.drivetest.lte5g.export.CellSiteOverlay
import com.drivetest.lte5g.export.ServingLinkStatus
import com.drivetest.lte5g.service.DriveTestForegroundService
import com.drivetest.lte5g.ui.theme.SignalTier1
import com.drivetest.lte5g.ui.theme.SignalTier4
import com.drivetest.lte5g.ui.theme.SignalTier5
import com.drivetest.lte5g.ui.theme.TelemetryCardBg
import com.drivetest.lte5g.ui.theme.TelemetryCyan
import com.google.android.gms.location.LocationServices
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.LatLng
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.Polygon
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberCameraPositionState
import com.google.maps.android.compose.rememberUpdatedMarkerState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import java.util.Locale

private val PinMarkerColor = Color(0xFFF59E0B)

@Composable
private fun circleMarkerIcon(tint: Color): BitmapDescriptor {
    val argb = tint.toArgb()
    val bitmap = remember(argb) {
        val size = 48
        val bmp = createBitmap(size, size)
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
    val resources = LocalResources.current
    val configuration = LocalConfiguration.current
    val activeLocale = remember(configuration) {
        configuration.locales[0] ?: Locale.getDefault()
    }

    // Discrete states (immediate UI responsiveness)
    val isRecording by DriveTestForegroundService.isRecording.collectAsStateWithLifecycle()
    val isPaused by DriveTestForegroundService.isPaused.collectAsStateWithLifecycle()
    val isDualSimMode by DriveTestForegroundService.isDualSimMode.collectAsStateWithLifecycle()
    val activeSession by SessionRepository.activeSession.collectAsStateWithLifecycle()
    val selectedSession by SessionRepository.selectedSessionForMap.collectAsStateWithLifecycle()
    val mapFocusPoint by SessionRepository.mapFocusPoint.collectAsStateWithLifecycle()
    val cellSites by CellSiteRepository.sites.collectAsStateWithLifecycle()

    // High-frequency live telemetry throttled to ~1 Hz off the main thread for 60fps UI stability.
    // The first combined flow emission passes through throttleLatest immediately without blocking.
    val throttledSnapshot by produceState(
        initialValue = RawLiveTelemetrySnapshot(
            session = if (isRecording) activeSession else (selectedSession ?: activeSession),
            latestSample = null,
            liveMetrics = null,
            sampleCount = (if (isRecording) activeSession else (selectedSession ?: activeSession))?.samples?.size ?: 0,
            lastSampleTimestamp = null,
            isGpsStale = false,
            distanceMeters = 0.0,
            durationMs = 0L,
            avgRsrp = null,
            avgSinr = null
        )
    ) {
        combine(
            DriveTestForegroundService.isRecording,
            SessionRepository.activeSession,
            SessionRepository.selectedSessionForMap,
            DriveTestForegroundService.latestSample,
            DriveTestForegroundService.liveMetrics,
            DriveTestForegroundService.isGpsStale
        ) { flows ->
            val rec = flows[0] as Boolean
            val active = flows[1] as com.drivetest.lte5g.model.DriveTestSession?
            val selected = flows[2] as com.drivetest.lte5g.model.DriveTestSession?
            val latest = flows[3] as com.drivetest.lte5g.model.DriveTestSample?
            val metrics = flows[4] as com.drivetest.lte5g.model.CellMetrics?
            val stale = flows[5] as Boolean
            val session = if (rec) active else (selected ?: active)
            val samples = session?.samples.orEmpty()
            val agg = computePanelRouteAggregates(samples)
            val effectiveSample = if (rec) latest else samples.lastOrNull()
            RawLiveTelemetrySnapshot(
                session = session,
                latestSample = effectiveSample,
                liveMetrics = metrics,
                sampleCount = samples.size,
                lastSampleTimestamp = effectiveSample?.timestamp,
                isGpsStale = stale,
                distanceMeters = agg.distanceMeters,
                durationMs = agg.durationMs,
                avgRsrp = agg.avgRsrp,
                avgSinr = agg.avgSinr
            )
        }
            .throttleLatest(intervalMs = 1000L)
            .flowOn(Dispatchers.Default)
            .collect { value = it }
    }

    // Map & sheet UI state
    var colorMode by rememberSaveable { mutableStateOf(RouteColorMode.RSRP) }
    var sheetDetent by rememberSaveable { mutableStateOf(LivePanelDetent.HALF) }
    var showStopConfirmDialog by rememberSaveable { mutableStateOf(false) }
    var showSim1 by rememberSaveable { mutableStateOf(true) }
    var showSim2 by rememberSaveable { mutableStateOf(true) }
    var showCellSites by rememberSaveable { mutableStateOf(true) }
    var routeMarkers by remember { mutableStateOf<List<RoutePinMarker>>(emptyList()) }

    val displaySession = if (isRecording) activeSession else (selectedSession ?: activeSession)
    LaunchedEffect(displaySession?.id) {
        // Scope in-session pinned markers to the active/displayed session
        routeMarkers = emptyList()
        val sess = displaySession ?: return@LaunchedEffect
        if (sess.samples.isEmpty() && sess.sampleCount > 0) {
            SessionRepository.loadSessionSamplesAsync(sess.id)
        }
    }

    val displaySamples = displaySession?.samples.orEmpty()
    val hasSim2Data = remember(displaySamples, isDualSimMode) {
        isDualSimMode || displaySamples.any { it.metricsSim2 != null }
    }
    val currentSample = throttledSnapshot.latestSample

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
                    Toast.makeText(
                        context,
                        parsed.error ?: resources.getString(R.string.map_sites_csv_empty),
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    showCellSites = true
                    Toast.makeText(
                        context,
                        resources.getString(R.string.map_sites_csv_loaded, parsed.sites.size),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } catch (e: Exception) {
                Toast.makeText(
                    context,
                    resources.getString(R.string.map_sites_csv_failed, e.message ?: ""),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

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
    val activeFieldAlert = remember(liveServingLinks) {
        liveServingLinks.firstOrNull { it.status != ServingLinkStatus.NORMAL }
    }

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
            } catch (_: Exception) {
            }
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

    // Auto-center map on throttled live sample or selected session (yields while focus point is active)
    LaunchedEffect(throttledSnapshot.lastSampleTimestamp, selectedSession?.id, mapFocusPoint) {
        if (mapFocusPoint != null) return@LaunchedEffect
        val target = if (isRecording) {
            throttledSnapshot.latestSample?.let { LatLng(it.latitude, it.longitude) }
        } else {
            displaySamples.lastOrNull()?.let { LatLng(it.latitude, it.longitude) }
                ?: displaySamples.firstOrNull()?.let { LatLng(it.latitude, it.longitude) }
        }
        if (target != null) {
            cameraPositionState.position = CameraPosition.fromLatLngZoom(target, 16f)
        }
    }

    // Localized units & labels resolved cleanly for the immutable UI state
    val fallbackTitle = stringResource(R.string.map_session_fallback_title)
    val naLabel = stringResource(R.string.map_severity_na)
    val meterUnit = stringResource(R.string.map_unit_m)
    val kmUnit = stringResource(R.string.map_unit_km)
    val kmhUnit = stringResource(R.string.map_unit_kmh)
    val dbmUnit = stringResource(R.string.map_unit_dbm)
    val dbUnit = stringResource(R.string.map_unit_db)
    val mbpsUnit = stringResource(R.string.map_unit_mbps)
    val msUnit = stringResource(R.string.map_unit_ms)
    val ratNrSa = stringResource(R.string.map_rat_nr_sa)
    val ratNrNsa = stringResource(R.string.map_rat_nr_nsa)
    val ratLte = stringResource(R.string.map_rat_lte)
    val ratUnknown = stringResource(R.string.map_rat_unknown)
    val ratLabels = remember(ratNrSa, ratNrNsa, ratLte, ratUnknown) {
        mapOf(
            RatCategory.NR_SA to ratNrSa,
            RatCategory.NR_NSA to ratNrNsa,
            RatCategory.LTE to ratLte,
            RatCategory.UNKNOWN to ratUnknown
        )
    }

    val panelState = remember(
        throttledSnapshot,
        isRecording,
        isPaused,
        hasLocationPermission,
        colorMode,
        routeMarkers.size,
        activeLocale,
        fallbackTitle,
        naLabel,
        meterUnit,
        kmUnit,
        kmhUnit,
        dbmUnit,
        dbUnit,
        mbpsUnit,
        msUnit,
        ratLabels
    ) {
        buildLiveRecordingPanelState(
            snapshot = throttledSnapshot,
            isRecording = isRecording,
            isPaused = isPaused,
            hasLocationPermission = hasLocationPermission,
            selectedMode = colorMode,
            markerCount = routeMarkers.size,
            locale = activeLocale,
            fallbackTitle = fallbackTitle,
            naLabel = naLabel,
            meterUnit = meterUnit,
            kmUnit = kmUnit,
            kmhUnit = kmhUnit,
            dbmUnit = dbmUnit,
            dbUnit = dbUnit,
            mbpsUnit = mbpsUnit,
            msUnit = msUnit,
            ratLabels = ratLabels
        )
    }

    // Stable callbacks so child composables skip unnecessary recompositions
    val onRequestLocationPermission = remember(permissionLauncher) {
        {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }
    val onStartRecording = remember(context) {
        {
            DriveTestForegroundService.start(context)
            sheetDetent = LivePanelDetent.HALF
        }
    }
    val onTogglePause = remember(context, isPaused) {
        {
            if (isPaused) {
                DriveTestForegroundService.resume(context)
            } else {
                DriveTestForegroundService.pause(context)
            }
        }
    }
    val onAddMarker = remember(context, resources, currentSample, routeMarkers) {
        {
            val s = currentSample
            if (s != null) {
                val nextIndex = routeMarkers.size + 1
                val pin = RoutePinMarker(
                    id = System.currentTimeMillis(),
                    index = nextIndex,
                    latitude = s.latitude,
                    longitude = s.longitude,
                    timestampMs = s.timestamp,
                    rsrpDbm = rsrpOf(s.metrics),
                    sinrDb = sinrOf(s.metrics),
                    ratCategory = ratCategoryOf(s.metrics)
                )
                routeMarkers = routeMarkers + pin
                Toast.makeText(
                    context,
                    resources.getString(R.string.map_marker_added_toast, nextIndex),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }
    val onToggleOrImportCellSites = remember(cellSites.isEmpty(), showCellSites, cellSiteCsvLauncher) {
        {
            if (cellSites.isEmpty()) {
                cellSiteCsvLauncher.launch(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "*/*"))
            } else {
                showCellSites = !showCellSites
            }
        }
    }

    val vehicleTitle = stringResource(R.string.map_vehicle_marker_title)
    val endTitle = stringResource(R.string.map_end_marker_title)
    val startTitle = stringResource(R.string.map_start_marker_title)
    val startSnippet = stringResource(R.string.map_start_marker_snippet)
    val endSnippet = stringResource(R.string.map_end_marker_snippet)

    Box(modifier = modifier.fillMaxSize()) {
        GoogleMap(
            modifier = Modifier.fillMaxSize(),
            cameraPositionState = cameraPositionState,
            contentPadding = PaddingValues(bottom = 84.dp),
            properties = MapProperties(isMyLocationEnabled = hasLocationPermission),
            uiSettings = MapUiSettings(
                myLocationButtonEnabled = true,
                compassEnabled = true,
                zoomControlsEnabled = false
            )
        ) {
            // Route polylines colored by the selected mode (SIM 2 underneath SIM 1)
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

            // User-dropped live waypoint markers
            if (routeMarkers.isNotEmpty()) {
                val pinIcon = circleMarkerIcon(PinMarkerColor)
                routeMarkers.forEach { pin ->
                    val rsrpTxt = pin.rsrpDbm?.let { "${formatLocaleInt(it, grouping = false, locale = activeLocale)} $dbmUnit" } ?: naLabel
                    val sinrTxt = pin.sinrDb?.let { "${formatLocaleDecimal(it, decimals = 1, locale = activeLocale)} $dbUnit" } ?: naLabel
                    Marker(
                        state = rememberUpdatedMarkerState(position = LatLng(pin.latitude, pin.longitude)),
                        title = resources.getString(R.string.map_marker_pin_title, pin.index),
                        snippet = "RSRP $rsrpTxt · SINR $sinrTxt",
                        icon = pinIcon
                    )
                }
            }

            // Current Vehicle Marker (if recording) or Last Point Marker
            currentSample?.let { s ->
                val speedTxt = formatLocaleDecimal(s.speedKmh.toDouble(), decimals = 1, locale = activeLocale)
                val rsrpTxt = rsrpOf(s.metrics)?.let { "${formatLocaleInt(it, grouping = false, locale = activeLocale)} $dbmUnit" } ?: naLabel
                Marker(
                    state = rememberUpdatedMarkerState(position = LatLng(s.latitude, s.longitude)),
                    title = if (isRecording) vehicleTitle else endTitle,
                    snippet = "$speedTxt $kmhUnit · RSRP $rsrpTxt"
                )
            }

            // Start / End route markers (only when there is a real route)
            if (displaySamples.size >= 2) {
                val first = displaySamples.first()
                val last = displaySamples.last()
                Marker(
                    state = rememberUpdatedMarkerState(position = LatLng(first.latitude, first.longitude)),
                    title = startTitle,
                    snippet = startSnippet,
                    icon = circleMarkerIcon(SignalTier1)
                )
                Marker(
                    state = rememberUpdatedMarkerState(position = LatLng(last.latitude, last.longitude)),
                    title = endTitle,
                    snippet = endSnippet,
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

        // Focused RF finding callout banner positioned cleanly at the top (never overlaps bottom sheet)
        mapFocusPoint?.let { focus ->
            val accentColor = when (focus.severity) {
                ProblemSeverity.HIGH -> SignalTier5
                ProblemSeverity.MEDIUM -> SignalTier4
                ProblemSeverity.LOW -> TelemetryCyan
            }
            Surface(
                color = TelemetryCardBg.copy(alpha = 0.96f),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.5.dp, accentColor),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 12.dp, start = 12.dp, end = 64.dp)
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
                            text = "${focus.metricsSummary} · ${String.format(activeLocale, "%.5f, %.5f", focus.latitude, focus.longitude)}",
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MapPanelTokens.TextSecondary,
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
                            tint = MapPanelTokens.TextSecondary
                        )
                    }
                }
            }
        }

        // Compact Collapsible Live Recording Bottom Sheet (max ~35% screen height)
        LiveRecordingBottomSheet(
            state = panelState,
            detent = sheetDetent,
            onDetentChange = { sheetDetent = it },
            onSelectMode = { colorMode = it },
            onStartRecording = onStartRecording,
            onTogglePause = onTogglePause,
            onAddMarker = onAddMarker,
            onRequestStop = { showStopConfirmDialog = true },
            onRequestLocationPermission = onRequestLocationPermission,
            hasSim2Data = hasSim2Data,
            showSim1 = showSim1,
            showSim2 = showSim2,
            showCellSites = showCellSites,
            cellSiteCount = cellSites.size,
            onToggleSim1 = { showSim1 = !showSim1 },
            onToggleSim2 = { showSim2 = !showSim2 },
            onToggleOrImportCellSites = onToggleOrImportCellSites,
            activeFieldAlert = activeFieldAlert,
            locale = activeLocale,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }

    if (showStopConfirmDialog) {
        StopRecordingConfirmDialog(
            state = panelState,
            onDismiss = { showStopConfirmDialog = false },
            onConfirmStop = {
                showStopConfirmDialog = false
                DriveTestForegroundService.stop(context)
            }
        )
    }
}
