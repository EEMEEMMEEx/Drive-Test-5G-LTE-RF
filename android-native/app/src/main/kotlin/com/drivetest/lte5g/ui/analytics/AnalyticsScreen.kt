package com.drivetest.lte5g.ui.analytics

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drivetest.lte5g.R
import com.drivetest.lte5g.ai.GeminiAdvisorState
import com.drivetest.lte5g.ai.GeminiRfAdvisor
import com.drivetest.lte5g.data.SessionRepository
import com.drivetest.lte5g.data.analytics.MapFocusPoint
import com.drivetest.lte5g.data.analytics.MobilityEvent
import com.drivetest.lte5g.data.analytics.MobilityEventType
import com.drivetest.lte5g.data.analytics.ProblemSeverity
import com.drivetest.lte5g.data.analytics.RfAnalyticsEngine
import com.drivetest.lte5g.export.PdfReportExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.coroutines.resume

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnalyticsScreen(
    modifier: Modifier = Modifier,
    onNavigateToMap: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val coroutineScope = rememberCoroutineScope()

    val activeSession by SessionRepository.activeSession.collectAsStateWithLifecycle()
    val allSessions by SessionRepository.sessions.collectAsStateWithLifecycle()
    val selectedSessionForMap by SessionRepository.selectedSessionForMap.collectAsStateWithLifecycle()
    val geminiState by GeminiRfAdvisor.state.collectAsStateWithLifecycle()

    var targetedSessionId by rememberSaveable {
        mutableStateOf<Long?>(selectedSessionForMap?.id ?: activeSession?.id ?: allSessions.firstOrNull()?.id)
    }

    val currentSession = remember(targetedSessionId, activeSession, allSessions, selectedSessionForMap) {
        if (targetedSessionId != null) {
            if (activeSession?.id == targetedSessionId) activeSession
            else allSessions.find { it.id == targetedSessionId } ?: selectedSessionForMap
        } else {
            activeSession ?: allSessions.firstOrNull()
        }
    }

    var uiState by remember { mutableStateOf<AnalyticsUiState>(AnalyticsUiState.Loading) }
    var retryNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(currentSession?.id, currentSession?.samples?.size, currentSession?.sampleCount, retryNonce) {
        val session = currentSession
        if (session == null) {
            uiState = AnalyticsUiState.EmptyNoSession
            return@LaunchedEffect
        }

        if (session.samples.isEmpty() && session.sampleCount == 0) {
            uiState = AnalyticsUiState.EmptyNoSession
            return@LaunchedEffect
        }

        if (session.samples.isEmpty() && session.sampleCount > 0) {
            uiState = AnalyticsUiState.Loading
            val (hydrated, loadError) = suspendCancellableCoroutine { cont ->
                var errorCaptured: Throwable? = null
                SessionRepository.loadSessionSamplesAsync(
                    sessionId = session.id,
                    onLoaded = { loaded ->
                        if (cont.isActive) cont.resume(loaded to errorCaptured)
                    },
                    onError = { err ->
                        errorCaptured = err
                    }
                )
            }
            if (loadError != null) {
                uiState = AnalyticsUiState.Error(loadError.message)
                return@LaunchedEffect
            }
            if (hydrated == null || hydrated.samples.isEmpty()) {
                uiState = AnalyticsUiState.EmptyNoSession
                return@LaunchedEffect
            }
            try {
                val ready = withContext(Dispatchers.Default) {
                    val result = RfAnalyticsEngine.analyze(hydrated)
                    val summary = AnalyticsDiagnosticsPresenter.buildSummary(result)
                    AnalyticsUiState.Ready(result, summary)
                }
                uiState = ready
            } catch (e: Exception) {
                uiState = AnalyticsUiState.Error(e.message)
            }
            return@LaunchedEffect
        }

        // Compute analytics off the main thread for smooth 60fps UI
        val existingReady = uiState as? AnalyticsUiState.Ready
        if (existingReady == null || existingReady.analytics.sessionId != session.id) {
            uiState = AnalyticsUiState.Loading
        }
        try {
            val ready = withContext(Dispatchers.Default) {
                val result = RfAnalyticsEngine.analyze(session)
                val summary = AnalyticsDiagnosticsPresenter.buildSummary(result)
                AnalyticsUiState.Ready(result, summary)
            }
            uiState = ready
        } catch (e: Exception) {
            uiState = AnalyticsUiState.Error(e.message)
        }
    }

    var showSessionPicker by rememberSaveable { mutableStateOf(false) }
    var selectedSeverity by rememberSaveable { mutableStateOf(SeverityFilter.ALL) }
    var selectedCategory by rememberSaveable { mutableStateOf(CategoryFilter.ALL) }
    var selectedSort by rememberSaveable { mutableStateOf(FindingsSortOption.SEVERITY) }

    val readyAnalytics = (uiState as? AnalyticsUiState.Ready)?.analytics

    val pdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val session = currentSession
        val analytics = readyAnalytics
        if (uri != null && session != null && analytics != null) {
            try {
                val aiReport = (geminiState as? GeminiAdvisorState.Success)?.report
                context.contentResolver.openOutputStream(uri)?.use { os ->
                    PdfReportExporter.exportPdfReport(session, analytics, aiReport, os)
                }
                Toast.makeText(
                    context,
                    resources.getString(R.string.analytics_pdf_export_success),
                    Toast.LENGTH_LONG
                ).show()
            } catch (e: Exception) {
                Toast.makeText(
                    context,
                    resources.getString(R.string.analytics_pdf_export_failed, e.message ?: ""),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun launchPdfExport() {
        val session = currentSession ?: return
        val cleanName = session.name
            .replace(Regex("[^a-zA-Z0-9_-]"), "_")
            .ifBlank { "drivetest_${session.id}" }
        pdfLauncher.launch("${cleanName}_${session.id}_acceptance.pdf")
    }

    fun copyCoordinates(lat: Double, lon: Double) {
        val coords = AnalyticsDiagnosticsPresenter.formatCoords(lat, lon)
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("RF Coordinates", coords))
        Toast.makeText(
            context,
            resources.getString(R.string.analytics_coords_copied, coords),
            Toast.LENGTH_SHORT
        ).show()
    }

    fun openPointOnMap(
        sessionId: Long,
        lat: Double,
        lon: Double,
        title: String,
        metricsSummary: String,
        severity: ProblemSeverity
    ) {
        SessionRepository.focusMapOnPoint(
            MapFocusPoint(
                sessionId = sessionId,
                latitude = lat,
                longitude = lon,
                title = title,
                metricsSummary = metricsSummary,
                severity = severity
            )
        )
        onNavigateToMap?.invoke()
    }

    fun shareFinding(
        occurrence: FindingOccurrenceUiModel,
        title: String,
        severityLabel: String,
        description: String,
        recommendation: String
    ) {
        val coords = AnalyticsDiagnosticsPresenter.formatCoords(occurrence.latitude, occurrence.longitude)
        val mapQuery = String.format(Locale.US, "%.6f,%.6f", occurrence.latitude, occurrence.longitude)
        val metrics = AnalyticsDiagnosticsPresenter.formatCompactMetrics(occurrence.rsrpDbm, occurrence.sinrDb)
            .ifBlank { occurrence.rawMetricSummary }
        val shareBody = resources.getString(
            R.string.analytics_share_template,
            title,
            severityLabel,
            description,
            metrics,
            coords,
            mapQuery,
            recommendation
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "$title [$severityLabel]")
            putExtra(Intent.EXTRA_TEXT, shareBody)
        }
        val chooser = Intent.createChooser(
            sendIntent,
            resources.getString(R.string.analytics_share_chooser_title)
        )
        context.startActivity(chooser)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = stringResource(R.string.analytics_screen_title),
                            style = AnalyticsTokens.ScreenTitleStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = currentSession?.name ?: stringResource(R.string.analytics_no_session_selected),
                            style = AnalyticsTokens.LabelStyle,
                            color = AnalyticsTokens.AccentCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    if (currentSession != null && readyAnalytics != null && readyAnalytics.totalSamples > 0) {
                        IconButton(
                            onClick = ::launchPdfExport,
                            modifier = Modifier.sizeIn(
                                minWidth = AnalyticsTokens.MinTouchTarget,
                                minHeight = AnalyticsTokens.MinTouchTarget
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Default.PictureAsPdf,
                                contentDescription = stringResource(R.string.analytics_action_export_pdf),
                                tint = AnalyticsTokens.AccentCyan
                            )
                        }
                    }
                    IconButton(
                        onClick = { showSessionPicker = true },
                        modifier = Modifier.sizeIn(
                            minWidth = AnalyticsTokens.MinTouchTarget,
                            minHeight = AnalyticsTokens.MinTouchTarget
                        )
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.List,
                            contentDescription = stringResource(R.string.analytics_action_select_session),
                            tint = AnalyticsTokens.TextPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = AnalyticsTokens.TopBarBg)
            )
        },
        containerColor = AnalyticsTokens.ScreenBg
    ) { innerPadding ->
        when (val state = uiState) {
            AnalyticsUiState.Loading -> {
                AnalyticsLoadingSkeleton(
                    modifier = modifier.padding(innerPadding)
                )
            }

            AnalyticsUiState.EmptyNoSession -> {
                AnalyticsNoSessionEmptyState(
                    modifier = modifier.padding(innerPadding)
                )
            }

            is AnalyticsUiState.Error -> {
                AnalyticsErrorState(
                    errorMessage = state.message,
                    onRetry = { retryNonce++ },
                    modifier = modifier.padding(innerPadding)
                )
            }

            is AnalyticsUiState.Ready -> {
                val analytics = state.analytics
                val groupedFindings = remember(
                    analytics.problemAreas,
                    selectedSeverity,
                    selectedCategory,
                    selectedSort
                ) {
                    AnalyticsDiagnosticsPresenter.groupAndSortFindings(
                        problems = analytics.problemAreas,
                        severityFilter = selectedSeverity,
                        categoryFilter = selectedCategory,
                        sortOption = selectedSort
                    )
                }

                val filteredMobility = remember(
                    analytics.mobilityEvents,
                    selectedCategory,
                    selectedSeverity
                ) {
                    AnalyticsDiagnosticsPresenter.filterMobilityEvents(
                        events = analytics.mobilityEvents,
                        categoryFilter = selectedCategory,
                        severityFilter = selectedSeverity
                    )
                }

                val hasActiveFilter = selectedSeverity != SeverityFilter.ALL || selectedCategory != CategoryFilter.ALL

                LazyColumn(
                    modifier = modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(
                        horizontal = AnalyticsTokens.Space16,
                        vertical = AnalyticsTokens.Space12
                    ),
                    verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space12)
                ) {
                    // 1. Route Health Score Card
                    item(key = "route_health", contentType = "route_health") {
                        RouteHealthCard(
                            analytics = analytics,
                            onExportPdf = ::launchPdfExport
                        )
                    }

                    // 2. Gemini AI RF Optimization Advisor Card
                    item(key = "gemini_advisor", contentType = "gemini_advisor") {
                        val sessionForAi = currentSession
                        GeminiAdvisorCard(
                            geminiState = geminiState,
                            onAnalyzeClick = {
                                if (sessionForAi != null) {
                                    coroutineScope.launch {
                                        val payload = withContext(Dispatchers.Default) {
                                            RfAnalyticsEngine.buildGeminiPromptPayload(sessionForAi, analytics)
                                        }
                                        GeminiRfAdvisor.analyzeDriveTest(payload)
                                    }
                                }
                            },
                            onCopyClick = { report ->
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Gemini RF Report", report))
                                Toast.makeText(
                                    context,
                                    resources.getString(R.string.analytics_gemini_copied),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        )
                    }

                    // 3. CDF Distribution Card
                    analytics.rsrpCdf?.let { cdf ->
                        item(key = "cdf_chart", contentType = "cdf_chart") {
                            CdfDistributionCard(cdf = cdf, cdfSim2 = analytics.rsrpCdfSim2)
                        }
                    }

                    // 4. Diagnostics Summary Header + Severity / Category Filters + Sort
                    item(key = "diagnostics_summary", contentType = "diagnostics_summary") {
                        DiagnosticsSummaryHeader(
                            summary = state.summary,
                            selectedSeverity = selectedSeverity,
                            selectedCategory = selectedCategory,
                            selectedSort = selectedSort,
                            onSeverityChange = { selectedSeverity = it },
                            onCategoryChange = { selectedCategory = it },
                            onSortChange = { selectedSort = it }
                        )
                    }

                    // 5. Empty state for healthy route or unmatched filter
                    if (groupedFindings.isEmpty() && filteredMobility.isEmpty()) {
                        item(key = "empty_findings", contentType = "empty_findings") {
                            AnalyticsInlineEmptyFindingsCard(
                                hasActiveFilter = hasActiveFilter,
                                onResetFilters = {
                                    selectedSeverity = SeverityFilter.ALL
                                    selectedCategory = CategoryFilter.ALL
                                }
                            )
                        }
                    }

                    // 6. Grouped Expandable Finding Cards
                    items(
                        items = groupedFindings,
                        key = { "group_${it.type.name}" },
                        contentType = { "finding_group" }
                    ) { group ->
                        FindingGroupCard(
                            group = group,
                            onOpenMapPoint = { occ, localizedTitle ->
                                val compactMetrics = AnalyticsDiagnosticsPresenter.formatCompactMetrics(
                                    occ.rsrpDbm,
                                    occ.sinrDb
                                ).ifBlank { occ.rawMetricSummary }
                                openPointOnMap(
                                    sessionId = analytics.sessionId,
                                    lat = occ.latitude,
                                    lon = occ.longitude,
                                    title = localizedTitle,
                                    metricsSummary = compactMetrics,
                                    severity = occ.severity
                                )
                            },
                            onCopyCoordinates = ::copyCoordinates,
                            onShareFinding = ::shareFinding
                        )
                    }

                    // 7. Mobility & Handover Events
                    if (filteredMobility.isNotEmpty()) {
                        item(key = "mobility_header", contentType = "section_header") {
                            Spacer(modifier = Modifier.height(AnalyticsTokens.Space4))
                            Text(
                                text = stringResource(
                                    R.string.analytics_mobility_section_title,
                                    filteredMobility.size
                                ),
                                style = AnalyticsTokens.SectionTitleStyle
                            )
                        }

                        items(
                            items = filteredMobility,
                            key = { "mob_${it.type.name}_${it.timestamp}_${it.sourcePci}_${it.targetPci}" },
                            contentType = { "mobility_event" }
                        ) { event ->
                            MobilityEventCard(
                                event = event,
                                onOpenMap = { mob: MobilityEvent, localizedTitle: String ->
                                    val mobSeverity = when (mob.type) {
                                        MobilityEventType.PING_PONG_HO -> ProblemSeverity.HIGH
                                        MobilityEventType.MISSED_HO -> ProblemSeverity.MEDIUM
                                        MobilityEventType.HANDOVER -> ProblemSeverity.LOW
                                    }
                                    val pciSummary = "PCI ${mob.sourcePci ?: "--"} -> ${mob.targetPci ?: "--"}"
                                    openPointOnMap(
                                        sessionId = analytics.sessionId,
                                        lat = mob.latitude,
                                        lon = mob.longitude,
                                        title = localizedTitle,
                                        metricsSummary = pciSummary,
                                        severity = mobSeverity
                                    )
                                },
                                onCopyCoordinates = ::copyCoordinates
                            )
                        }
                    }

                    item(key = "bottom_spacer", contentType = "spacer") {
                        Spacer(modifier = Modifier.height(AnalyticsTokens.Space16))
                    }
                }
            }
        }

        if (showSessionPicker) {
            AlertDialog(
                onDismissRequest = { showSessionPicker = false },
                title = {
                    Text(
                        text = stringResource(R.string.analytics_session_picker_title),
                        style = AnalyticsTokens.SectionTitleStyle
                    )
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
                    ) {
                        activeSession?.let { live ->
                            SessionPickerItem(
                                title = live.name,
                                subtitle = stringResource(
                                    R.string.analytics_session_live_subtitle,
                                    maxOf(live.samples.size, live.sampleCount)
                                ),
                                isLive = true,
                                isSelected = targetedSessionId == live.id,
                                onClick = {
                                    targetedSessionId = live.id
                                    showSessionPicker = false
                                }
                            )
                        }
                        allSessions.forEach { sess ->
                            SessionPickerItem(
                                title = sess.name,
                                subtitle = stringResource(
                                    R.string.analytics_session_saved_subtitle,
                                    maxOf(sess.samples.size, sess.sampleCount),
                                    formatClockTime(sess.startTime)
                                ),
                                isLive = false,
                                isSelected = targetedSessionId == sess.id,
                                onClick = {
                                    targetedSessionId = sess.id
                                    showSessionPicker = false
                                }
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = { showSessionPicker = false },
                        modifier = Modifier.heightIn(min = AnalyticsTokens.MinTouchTarget)
                    ) {
                        Text(
                            text = stringResource(R.string.analytics_action_close),
                            color = AnalyticsTokens.AccentCyan,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                },
                containerColor = AnalyticsTokens.SurfaceElevated
            )
        }
    }
}

@Composable
private fun SessionPickerItem(
    title: String,
    subtitle: String,
    isLive: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        color = if (isSelected) AnalyticsTokens.ChipSelectedBg else AnalyticsTokens.SurfaceInset,
        shape = AnalyticsTokens.InsetShape,
        border = BorderStroke(
            width = 1.dp,
            color = if (isSelected) AnalyticsTokens.ChipSelectedBorder else AnalyticsTokens.ChipUnselectedBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = AnalyticsTokens.MinTouchTarget)
            .clickable(role = Role.RadioButton, onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AnalyticsTokens.Space12, vertical = AnalyticsTokens.Space12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
                ) {
                    if (isLive) {
                        Surface(
                            color = Color(0xFF991B1B),
                            shape = AnalyticsTokens.BadgeShape
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .background(Color(0xFFFCA5A5), CircleShape)
                                )
                                Text(
                                    text = stringResource(R.string.analytics_session_live_badge),
                                    fontSize = 10.sp,
                                    lineHeight = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = AnalyticsTokens.TextPrimary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }
                    Text(
                        text = title,
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = AnalyticsTokens.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                Text(
                    text = subtitle,
                    style = AnalyticsTokens.LabelStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (isSelected) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = AnalyticsTokens.AccentBlueText,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
