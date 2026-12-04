package com.drivetest.lte5g.ui.map

import android.content.res.Configuration
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.drivetest.lte5g.R
import com.drivetest.lte5g.export.ServingCellLink
import java.util.Locale

/**
 * Collapsible 3-detent bottom sheet (`COLLAPSED`, `HALF`, `EXPANDED`) for the Route Map live
 * recording panel. Capped at ~35% of screen height so the map remains clearly visible at all times,
 * with smooth spring height animations, vertical drag & tap-handle gestures, landscape adaptation,
 * and internal vertical scroll so 200% font scaling never clips.
 */
@Composable
fun LiveRecordingBottomSheet(
    state: LiveRecordingPanelUiState,
    detent: LivePanelDetent,
    onDetentChange: (LivePanelDetent) -> Unit,
    onSelectMode: (RouteColorMode) -> Unit,
    onStartRecording: () -> Unit,
    onTogglePause: () -> Unit,
    onAddMarker: () -> Unit,
    onRequestStop: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    hasSim2Data: Boolean,
    showSim1: Boolean,
    showSim2: Boolean,
    showCellSites: Boolean,
    cellSiteCount: Int,
    onToggleSim1: () -> Unit,
    onToggleSim2: () -> Unit,
    onToggleOrImportCellSites: () -> Unit,
    activeFieldAlert: ServingCellLink?,
    locale: Locale,
    modifier: Modifier = Modifier
) {
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current
    val containerSize = LocalWindowInfo.current.containerSize
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
        containerSize.width > containerSize.height
    val screenHeightDp = with(density) { containerSize.height.toDp().value }.coerceAtLeast(320f)

    // Keep maximum sheet height <= ~35% of screen height so >= 65% of the map stays visible.
    // On very short landscape screens, preserve a minimal floor for the collapsed header bar.
    val collapsedCapDp = 92.dp
    val maxExpandedCapDp = (screenHeightDp * MapPanelTokens.MAX_SHEET_HEIGHT_FRACTION)
        .dp
        .coerceAtLeast(if (isLandscape) 140.dp else 220.dp)
    val halfCapDp = (screenHeightDp * MapPanelTokens.HALF_SHEET_HEIGHT_FRACTION)
        .dp
        .coerceIn(collapsedCapDp + 24.dp, maxExpandedCapDp)

    var dragAccumulatedPx by remember { mutableFloatStateOf(0f) }
    val dragThresholdPx = with(density) { 40.dp.toPx() }
    val dragPreviewDp = with(density) { (-dragAccumulatedPx * 0.35f).toDp() }

    val baseTargetMaxHeight = when (detent) {
        LivePanelDetent.COLLAPSED -> collapsedCapDp
        LivePanelDetent.HALF -> halfCapDp
        LivePanelDetent.EXPANDED -> maxExpandedCapDp
    }
    val animatedMaxHeight by animateDpAsState(
        targetValue = (baseTargetMaxHeight + dragPreviewDp).coerceIn(collapsedCapDp, maxExpandedCapDp),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "liveSheetMaxHeight"
    )

    val handleA11y = stringResource(
        when (detent) {
            LivePanelDetent.COLLAPSED -> R.string.map_a11y_sheet_collapsed
            LivePanelDetent.HALF -> R.string.map_a11y_sheet_half
            LivePanelDetent.EXPANDED -> R.string.map_a11y_sheet_expanded
        }
    )

    val containerModifier = if (isLandscape) {
        modifier
            .widthIn(max = MapPanelTokens.MaxLandscapeSheetWidth)
            .fillMaxWidth()
    } else {
        modifier.fillMaxWidth()
    }

    Surface(
        color = MapPanelTokens.SheetBg,
        shape = MapPanelTokens.SheetShape,
        border = BorderStroke(1.dp, MapPanelTokens.SheetBorder),
        shadowElevation = 10.dp,
        modifier = containerModifier
            .heightIn(max = animatedMaxHeight)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MapPanelTokens.Space12)
                .padding(bottom = MapPanelTokens.Space10)
        ) {
            // Drag Handle (tap cycles detents; vertical drag steps smoothly between Collapsed/Half/Expanded)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
                    .pointerInput(detent) {
                        detectVerticalDragGestures(
                            onDragStart = { dragAccumulatedPx = 0f },
                            onVerticalDrag = { _, dragAmount ->
                                dragAccumulatedPx += dragAmount
                            },
                            onDragEnd = {
                                val next = resolveDetentAfterDrag(detent, dragAccumulatedPx, dragThresholdPx)
                                dragAccumulatedPx = 0f
                                if (next != detent) onDetentChange(next)
                            },
                            onDragCancel = { dragAccumulatedPx = 0f }
                        )
                    }
                    .clickable(role = Role.Button) {
                        onDetentChange(detent.nextOnHandleTap())
                    }
                    .semantics(mergeDescendants = true) {
                        contentDescription = handleA11y
                    }
            ) {
                Box(
                    modifier = Modifier
                        .width(MapPanelTokens.DragHandleWidth)
                        .height(MapPanelTokens.DragHandleHeight)
                        .background(MapPanelTokens.DragHandleColor, MapPanelTokens.HandleShape)
                )
            }

            AnimatedContent(
                targetState = detent == LivePanelDetent.COLLAPSED,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "sheetDetentMode"
            ) { isCollapsed ->
                if (isCollapsed) {
                    CollapsedPanelSummaryRow(
                        state = state,
                        onExpand = { onDetentChange(LivePanelDetent.HALF) },
                        onStartRecording = onStartRecording
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(MapPanelTokens.Space8)
                    ) {
                        LivePanelHeader(
                            state = state,
                            detent = detent,
                            onToggleDetent = {
                                onDetentChange(
                                    if (detent == LivePanelDetent.EXPANDED) LivePanelDetent.COLLAPSED
                                    else LivePanelDetent.EXPANDED
                                )
                            }
                        )

                        StatusIndicatorsStrip(state = state)

                        EmptyOrNoGpsBanner(
                            state = state,
                            onRequestLocationPermission = onRequestLocationPermission
                        )

                        if (state.isRecording || state.hasSession) {
                            GlanceableMetricsRow(state = state)

                            MetricChipSelectorWithLegend(
                                selectedMode = state.selectedMode,
                                onSelectMode = onSelectMode
                            )
                        }

                        if (showCellSites && activeFieldAlert != null) {
                            FieldDiagnosticAlertBanner(
                                alert = activeFieldAlert,
                                locale = locale
                            )
                        }

                        AnimatedVisibility(
                            visible = detent == LivePanelDetent.EXPANDED || (!state.isRecording && !state.hasSession),
                            enter = expandVertically() + fadeIn(),
                            exit = shrinkVertically() + fadeOut()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(MapPanelTokens.Space8)
                            ) {
                                if (state.hasStats) {
                                    EqualHeightStatCardsGrid(state = state)
                                }

                                RecordingControlsBar(
                                    state = state,
                                    onStartRecording = onStartRecording,
                                    onTogglePause = onTogglePause,
                                    onAddMarker = onAddMarker,
                                    onRequestStop = onRequestStop
                                )

                                MapLayerTogglesRow(
                                    hasSim2Data = hasSim2Data,
                                    showSim1 = showSim1,
                                    showSim2 = showSim2,
                                    showCellSites = showCellSites,
                                    cellSiteCount = cellSiteCount,
                                    onToggleSim1 = onToggleSim1,
                                    onToggleSim2 = onToggleSim2,
                                    onToggleOrImportCellSites = onToggleOrImportCellSites
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(MapPanelTokens.Space2))
                    }
                }
            }
        }
    }
}
