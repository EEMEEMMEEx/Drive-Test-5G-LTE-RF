package com.drivetest.lte5g.ui.map

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivetest.lte5g.R
import com.drivetest.lte5g.export.ServingCellLink
import com.drivetest.lte5g.export.ServingLinkStatus
import java.util.Locale

/**
 * Single-line text that automatically scales down to fit tight horizontal slots
 * (e.g. stat cards and driving metric tiles at 200% font scale) without wrapping or jitter.
 */
@Composable
fun AutoSizeSingleLineText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    minFontSize: TextUnit = 10.sp
) {
    val maxSize = if (style.fontSize != TextUnit.Unspecified) style.fontSize else 14.sp
    val effectiveMin = if (minFontSize.value < maxSize.value) minFontSize else maxSize
    BasicText(
        text = text,
        modifier = modifier,
        style = style.copy(color = color),
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        autoSize = TextAutoSize.StepBased(
            minFontSize = effectiveMin,
            maxFontSize = maxSize,
            stepSize = 0.5.sp
        )
    )
}

/**
 * Fixed non-wrapping speed display (`0.0 km/h`) with tabular numerals and smaller unit
 * rendered inside a single Text so it can never collapse to one character per line.
 */
@Composable
fun SpeedBadgeSlot(
    speedValue: String,
    unitLabel: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val valueStyle = if (compact) {
        MapPanelTokens.SpeedSlotValueStyle.copy(fontSize = 15.sp, lineHeight = 18.sp)
    } else {
        MapPanelTokens.SpeedSlotValueStyle
    }
    val unitStyle = if (compact) {
        MapPanelTokens.SpeedSlotUnitStyle.copy(fontSize = 10.sp, lineHeight = 13.sp)
    } else {
        MapPanelTokens.SpeedSlotUnitStyle
    }
    val annotated = remember(speedValue, unitLabel, valueStyle, unitStyle) {
        buildAnnotatedString {
            withStyle(
                SpanStyle(
                    fontSize = valueStyle.fontSize,
                    fontWeight = valueStyle.fontWeight,
                    color = valueStyle.color,
                    fontFeatureSettings = "tnum"
                )
            ) {
                append(speedValue)
            }
            append(" ")
            withStyle(
                SpanStyle(
                    fontSize = unitStyle.fontSize,
                    fontWeight = unitStyle.fontWeight,
                    color = unitStyle.color
                )
            ) {
                append(unitLabel)
            }
        }
    }
    val speedA11y = stringResource(R.string.map_a11y_speed_value, speedValue, unitLabel)
    Surface(
        color = MapPanelTokens.CardInsetBg,
        shape = MapPanelTokens.BadgeShape,
        border = BorderStroke(1.dp, MapPanelTokens.CardBorder),
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = speedA11y
        }
    ) {
        Text(
            text = annotated,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            modifier = Modifier.padding(horizontal = MapPanelTokens.Space8, vertical = MapPanelTokens.Space4)
        )
    }
}

/** Non-wrapping status badge (`LIVE`, `PAUSED`, `SAVED`, `READY`) paired with a vector icon. */
@Composable
fun RecordingStatusBadge(
    badgeState: RecordingBadgeState,
    modifier: Modifier = Modifier
) {
    val (bg, border, fg, icon, labelRes) = when (badgeState) {
        RecordingBadgeState.LIVE -> BadgeVisual(
            bg = MapPanelTokens.LiveBadgeBg,
            border = MapPanelTokens.LiveBadgeBorder,
            fg = Color.White,
            icon = Icons.Filled.FiberManualRecord,
            labelRes = R.string.map_badge_live
        )
        RecordingBadgeState.PAUSED -> BadgeVisual(
            bg = MapPanelTokens.PausedBadgeBg,
            border = MapPanelTokens.PausedBadgeBorder,
            fg = Color.White,
            icon = Icons.Filled.Pause,
            labelRes = R.string.map_badge_paused
        )
        RecordingBadgeState.SAVED -> BadgeVisual(
            bg = MapPanelTokens.SavedBadgeBg,
            border = MapPanelTokens.SavedBadgeBorder,
            fg = MapPanelTokens.TextSecondary,
            icon = Icons.Filled.Bookmark,
            labelRes = R.string.map_badge_saved
        )
        RecordingBadgeState.IDLE -> BadgeVisual(
            bg = MapPanelTokens.SavedBadgeBg,
            border = MapPanelTokens.SavedBadgeBorder,
            fg = MapPanelTokens.TextSecondary,
            icon = Icons.Filled.RadioButtonUnchecked,
            labelRes = R.string.map_badge_ready
        )
    }
    val label = stringResource(labelRes)
    Surface(
        color = bg,
        shape = MapPanelTokens.BadgeShape,
        border = BorderStroke(1.dp, border),
        modifier = modifier
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MapPanelTokens.Space4),
            modifier = Modifier.padding(horizontal = MapPanelTokens.Space8, vertical = MapPanelTokens.Space4)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(10.dp)
            )
            Text(
                text = label,
                style = MapPanelTokens.BadgeTextStyle,
                color = fg,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

private data class BadgeVisual(
    val bg: Color,
    val border: Color,
    val fg: Color,
    val icon: ImageVector,
    val labelRes: Int
)

/**
 * Restructured flexible header:
 * - Leading: status badge (non-wrapping)
 * - Middle (`weight(1f)`): session title truncated with ellipsis + secondary timestamp & point count line
 * - Trailing: fixed non-wrapping speed slot + expand/collapse button (48dp touch target)
 */
@Composable
fun LivePanelHeader(
    state: LiveRecordingPanelUiState,
    detent: LivePanelDetent,
    onToggleDetent: () -> Unit,
    modifier: Modifier = Modifier
) {
    val kmhUnit = stringResource(R.string.map_unit_kmh)
    val ptsLabel = stringResource(R.string.map_points_short, state.formattedPointCount)
    val secondaryLine = remember(state.sessionTimestamp, ptsLabel, state.hasSession, state.isRecording) {
        when {
            !state.hasSession && !state.isRecording -> null
            state.sessionTimestamp != null -> "${state.sessionTimestamp} · $ptsLabel"
            else -> ptsLabel
        }
    }
    val toggleDesc = stringResource(
        if (detent == LivePanelDetent.EXPANDED) R.string.map_a11y_collapse_panel
        else R.string.map_a11y_expand_panel
    )

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MapPanelTokens.Space8)
    ) {
        RecordingStatusBadge(badgeState = state.badgeState)

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = state.sessionTitle,
                style = MapPanelTokens.HeaderTitleStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (secondaryLine != null) {
                Text(
                    text = secondaryLine,
                    style = MapPanelTokens.HeaderSubtitleStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        SpeedBadgeSlot(
            speedValue = state.speedValue,
            unitLabel = kmhUnit
        )

        IconButton(
            onClick = onToggleDetent,
            modifier = Modifier.size(MapPanelTokens.MinTouchTarget)
        ) {
            Icon(
                imageVector = if (detent == LivePanelDetent.EXPANDED) {
                    Icons.Filled.KeyboardArrowDown
                } else {
                    Icons.Filled.KeyboardArrowUp
                },
                contentDescription = toggleDesc,
                tint = MapPanelTokens.TextSecondary
            )
        }
    }
}

/**
 * Compact single-row summary shown in the [LivePanelDetent.COLLAPSED] state:
 * LIVE/PAUSED badge, active metric reading (color + icon + value), fixed speed slot, and expand action.
 */
@Composable
fun CollapsedPanelSummaryRow(
    state: LiveRecordingPanelUiState,
    onExpand: () -> Unit,
    onStartRecording: () -> Unit,
    modifier: Modifier = Modifier
) {
    val kmhUnit = stringResource(R.string.map_unit_kmh)
    val modeLabel = stringResource(routeModeChipLabelRes(state.selectedMode))
    val metricSpec = signalSeverityVisualSpec(state.selectedModeReading.severity)
    val metricDisplay = remember(state.selectedModeReading) {
        val r = state.selectedModeReading
        if (r.unit.isNotEmpty()) "${r.formattedValue} ${r.unit}" else r.formattedValue
    }
    val expandDesc = stringResource(R.string.map_a11y_expand_panel)

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MapPanelTokens.Space8)
    ) {
        RecordingStatusBadge(badgeState = state.badgeState)

        if (!state.isRecording && !state.hasSession) {
            Text(
                text = state.sessionTitle,
                style = MapPanelTokens.HeaderTitleStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Button(
                onClick = onStartRecording,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MapPanelTokens.ActionStartBg,
                    contentColor = Color.White
                ),
                shape = MapPanelTokens.ButtonShape,
                contentPadding = PaddingValues(horizontal = MapPanelTokens.Space12, vertical = MapPanelTokens.Space8),
                modifier = Modifier.heightIn(min = MapPanelTokens.MinTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(MapPanelTokens.Space4))
                Text(
                    text = stringResource(R.string.map_action_start_short),
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        } else {
            // Selected metric glanceable pill (never color-only: icon + label + value)
            val severityText = stringResource(metricSpec.labelResId)
            val metricA11y = stringResource(R.string.map_a11y_metric_reading, modeLabel, metricDisplay, severityText)
            Surface(
                color = metricSpec.container,
                shape = MapPanelTokens.BadgeShape,
                border = BorderStroke(1.dp, metricSpec.border),
                modifier = Modifier
                    .weight(1f)
                    .semantics(mergeDescendants = true) {
                        contentDescription = metricA11y
                    }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MapPanelTokens.Space4),
                    modifier = Modifier.padding(horizontal = MapPanelTokens.Space8, vertical = MapPanelTokens.Space6)
                ) {
                    Icon(
                        imageVector = metricSpec.icon,
                        contentDescription = null,
                        tint = metricSpec.foreground,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = modeLabel,
                        style = MapPanelTokens.StatCardLabelStyle,
                        color = MapPanelTokens.TextSecondary,
                        maxLines = 1,
                        softWrap = false
                    )
                    AutoSizeSingleLineText(
                        text = metricDisplay,
                        style = MapPanelTokens.StatCardValueStyle,
                        color = metricSpec.foreground,
                        minFontSize = 11.sp,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
            }

            SpeedBadgeSlot(
                speedValue = state.speedValue,
                unitLabel = kmhUnit,
                compact = true
            )
        }

        IconButton(
            onClick = onExpand,
            modifier = Modifier.size(MapPanelTokens.MinTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Filled.KeyboardArrowUp,
                contentDescription = expandDesc,
                tint = MapPanelTokens.TextSecondary
            )
        }
    }
}

/**
 * GPS and cellular network status indicators paired with vector icons and localized labels.
 */
@Composable
fun StatusIndicatorsStrip(
    state: LiveRecordingPanelUiState,
    modifier: Modifier = Modifier
) {
    val gpsSpec = gpsStatusVisualSpec(state.gpsStatus)
    val gpsBaseLabel = stringResource(gpsSpec.labelResId)
    val gpsLabel = if (state.gpsStatus == GpsFixStatus.LOCKED && state.gpsAccuracyMeters != null) {
        stringResource(R.string.map_gps_ok_accuracy, state.gpsAccuracyMeters)
    } else {
        gpsBaseLabel
    }

    val ratText = stringResource(
        when (state.ratCategory) {
            RatCategory.NR_SA -> R.string.map_rat_nr_sa
            RatCategory.NR_NSA -> R.string.map_rat_nr_nsa
            RatCategory.LTE -> R.string.map_rat_lte
            RatCategory.UNKNOWN -> R.string.map_rat_unknown
        }
    )
    val networkLabel = if (state.operatorLabel != null && state.ratCategory != RatCategory.UNKNOWN) {
        "$ratText · ${state.operatorLabel}"
    } else {
        ratText
    }
    val networkColor = if (state.ratCategory == RatCategory.UNKNOWN) {
        MapPanelTokens.SeverityUnknownFg
    } else {
        MapPanelTokens.AccentCyan
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(MapPanelTokens.Space6),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StatusPillChip(
            icon = gpsSpec.icon,
            label = gpsLabel,
            foreground = gpsSpec.foreground,
            container = gpsSpec.container,
            border = gpsSpec.border,
            a11yLabel = stringResource(R.string.map_a11y_gps_status, gpsLabel)
        )
        StatusPillChip(
            icon = NetworkStatusIcon,
            label = networkLabel,
            foreground = networkColor,
            container = MapPanelTokens.CardInsetBg,
            border = MapPanelTokens.CardBorder,
            a11yLabel = stringResource(R.string.map_a11y_network_status, networkLabel)
        )
        if (state.markerCount > 0) {
            val markerText = stringResource(R.string.map_marker_count_chip, state.markerCount)
            StatusPillChip(
                icon = Icons.Filled.AddLocationAlt,
                label = markerText,
                foreground = MapPanelTokens.AccentBlue,
                container = MapPanelTokens.CardInsetBg,
                border = MapPanelTokens.ChipSelectedBorder.copy(alpha = 0.55f),
                a11yLabel = markerText
            )
        }
    }
}

@Composable
private fun StatusPillChip(
    icon: ImageVector,
    label: String,
    foreground: Color,
    container: Color,
    border: Color,
    a11yLabel: String
) {
    Surface(
        color = container,
        shape = MapPanelTokens.BadgeShape,
        border = BorderStroke(1.dp, border),
        modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = a11yLabel
        }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MapPanelTokens.Space4),
            modifier = Modifier.padding(horizontal = MapPanelTokens.Space8, vertical = MapPanelTokens.Space4)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = foreground,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                style = MapPanelTokens.LegendTextStyle,
                color = foreground,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Displays actionable empty, no-GPS-permission, or acquiring-GPS states inside the panel.
 */
@Composable
fun EmptyOrNoGpsBanner(
    state: LiveRecordingPanelUiState,
    onRequestLocationPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    when {
        state.gpsStatus == GpsFixStatus.NO_PERMISSION -> {
            val spec = gpsStatusVisualSpec(GpsFixStatus.NO_PERMISSION)
            Surface(
                color = spec.container,
                shape = MapPanelTokens.CardShape,
                border = BorderStroke(1.dp, spec.border),
                modifier = modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MapPanelTokens.Space8),
                    modifier = Modifier.padding(horizontal = MapPanelTokens.Space10, vertical = MapPanelTokens.Space8)
                ) {
                    Icon(
                        imageVector = spec.icon,
                        contentDescription = null,
                        tint = spec.foreground,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.map_state_no_gps_permission),
                        style = MapPanelTokens.LegendTextStyle,
                        color = MapPanelTokens.TextPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = onRequestLocationPermission,
                        border = BorderStroke(1.dp, spec.foreground),
                        contentPadding = PaddingValues(horizontal = MapPanelTokens.Space10, vertical = MapPanelTokens.Space4),
                        modifier = Modifier.heightIn(min = MapPanelTokens.MinTouchTarget)
                    ) {
                        Text(
                            text = stringResource(R.string.map_action_enable_gps),
                            color = spec.foreground,
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
        state.isRecording && (state.gpsStatus == GpsFixStatus.NO_FIX || state.gpsStatus == GpsFixStatus.WEAK) -> {
            val spec = gpsStatusVisualSpec(state.gpsStatus)
            val msgRes = if (state.gpsStatus == GpsFixStatus.NO_FIX) {
                R.string.map_state_waiting_gps
            } else {
                R.string.map_state_weak_gps
            }
            Surface(
                color = spec.container,
                shape = MapPanelTokens.CardShape,
                border = BorderStroke(1.dp, spec.border),
                modifier = modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MapPanelTokens.Space8),
                    modifier = Modifier.padding(horizontal = MapPanelTokens.Space10, vertical = MapPanelTokens.Space6)
                ) {
                    Icon(
                        imageVector = spec.icon,
                        contentDescription = null,
                        tint = spec.foreground,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(msgRes),
                        style = MapPanelTokens.LegendTextStyle,
                        color = MapPanelTokens.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        !state.isRecording && !state.hasSession -> {
            Surface(
                color = MapPanelTokens.CardInsetBg,
                shape = MapPanelTokens.CardShape,
                border = BorderStroke(1.dp, MapPanelTokens.CardBorder),
                modifier = modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.map_state_idle_hint),
                    style = MapPanelTokens.LegendTextStyle,
                    color = MapPanelTokens.TextSecondary,
                    modifier = Modifier.padding(horizontal = MapPanelTokens.Space10, vertical = MapPanelTokens.Space8)
                )
            }
        }
    }
}

/**
 * Glanceable driving-readable live metric strip: RSRP, SINR, and Speed in large high-contrast
 * tabular numerals. Severity colors are always paired with a vector icon and text label.
 */
@Composable
fun GlanceableMetricsRow(
    state: LiveRecordingPanelUiState,
    modifier: Modifier = Modifier
) {
    val kmhUnit = stringResource(R.string.map_unit_kmh)
    val speedLabel = stringResource(R.string.map_mode_speed)
    val rsrpLabel = stringResource(R.string.map_mode_rsrp)
    val sinrLabel = stringResource(R.string.map_mode_sinr)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(MapPanelTokens.Space8)
    ) {
        SeverityMetricTile(
            label = rsrpLabel,
            reading = state.rsrpReading,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
        SeverityMetricTile(
            label = sinrLabel,
            reading = state.sinrReading,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
        SpeedHeroTile(
            label = speedLabel,
            speedValue = state.speedValue,
            unit = kmhUnit,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
    }
}

@Composable
private fun SeverityMetricTile(
    label: String,
    reading: LiveMetricReading,
    modifier: Modifier = Modifier
) {
    val spec = signalSeverityVisualSpec(reading.severity)
    val severityLabel = stringResource(spec.labelResId)
    val valueWithUnit = if (reading.unit.isNotEmpty()) "${reading.formattedValue} ${reading.unit}" else reading.formattedValue
    val a11yText = stringResource(R.string.map_a11y_metric_reading, label, valueWithUnit, severityLabel)

    Surface(
        color = MapPanelTokens.CardBg,
        shape = MapPanelTokens.CardShape,
        border = BorderStroke(1.dp, spec.border),
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = a11yText
        }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = MapPanelTokens.Space8, vertical = MapPanelTokens.Space8),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = label,
                    style = MapPanelTokens.StatCardLabelStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = spec.icon,
                    contentDescription = null,
                    tint = spec.foreground,
                    modifier = Modifier.size(13.dp)
                )
            }
            Spacer(modifier = Modifier.height(MapPanelTokens.Space2))
            AutoSizeSingleLineText(
                text = valueWithUnit,
                style = MapPanelTokens.HeroMetricValueStyle,
                color = spec.foreground,
                minFontSize = 12.sp
            )
            Spacer(modifier = Modifier.height(MapPanelTokens.Space2))
            Text(
                text = severityLabel,
                style = MapPanelTokens.LegendTextStyle,
                color = spec.foreground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SpeedHeroTile(
    label: String,
    speedValue: String,
    unit: String,
    modifier: Modifier = Modifier
) {
    val combined = "$speedValue $unit"
    val a11yText = stringResource(R.string.map_a11y_speed_value, speedValue, unit)
    Surface(
        color = MapPanelTokens.CardBg,
        shape = MapPanelTokens.CardShape,
        border = BorderStroke(1.dp, MapPanelTokens.CardBorder),
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = a11yText
        }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = MapPanelTokens.Space8, vertical = MapPanelTokens.Space8),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = label,
                    style = MapPanelTokens.StatCardLabelStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.Filled.Speed,
                    contentDescription = null,
                    tint = MapPanelTokens.AccentCyan,
                    modifier = Modifier.size(13.dp)
                )
            }
            Spacer(modifier = Modifier.height(MapPanelTokens.Space2))
            AutoSizeSingleLineText(
                text = combined,
                style = MapPanelTokens.HeroMetricValueStyle,
                color = MapPanelTokens.AccentCyan,
                minFontSize = 12.sp
            )
            Spacer(modifier = Modifier.height(MapPanelTokens.Space2))
            Text(
                text = stringResource(R.string.map_speed_live_tag),
                style = MapPanelTokens.LegendTextStyle,
                color = MapPanelTokens.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Snap-scrolling metric selector chips (`RSRP`, `RSRQ`, `SINR`, `TECH`, `SPEED`, `DL MBPS`, `PING`)
 * with edge fade/peek cues, >= 48dp touch targets, and a compact inline color legend matching the map.
 */
@Composable
fun MetricChipSelectorWithLegend(
    selectedMode: RouteColorMode,
    onSelectMode: (RouteColorMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val listState = rememberLazyListState()
    val snapFling = rememberSnapFlingBehavior(lazyListState = listState)
    val fadeColor = MapPanelTokens.SheetSolidBg

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(MapPanelTokens.Space4)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawWithContent {
                    drawContent()
                    val fadePx = 24.dp.toPx()
                    if (listState.canScrollForward) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(Color.Transparent, fadeColor),
                                startX = size.width - fadePx,
                                endX = size.width
                            ),
                            topLeft = Offset(size.width - fadePx, 0f),
                            size = Size(fadePx, size.height)
                        )
                    }
                    if (listState.canScrollBackward) {
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(fadeColor, Color.Transparent),
                                startX = 0f,
                                endX = fadePx
                            ),
                            topLeft = Offset.Zero,
                            size = Size(fadePx, size.height)
                        )
                    }
                }
        ) {
            LazyRow(
                state = listState,
                flingBehavior = snapFling,
                horizontalArrangement = Arrangement.spacedBy(MapPanelTokens.Space6),
                contentPadding = PaddingValues(end = MapPanelTokens.Space16),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(
                    items = RouteColorMode.entries,
                    key = { it.name }
                ) { mode ->
                    MetricSelectorChip(
                        mode = mode,
                        selected = mode == selectedMode,
                        onClick = { onSelectMode(mode) }
                    )
                }
            }
        }

        InlineRouteColorLegend(selectedMode = selectedMode)
    }
}

@Composable
private fun MetricSelectorChip(
    mode: RouteColorMode,
    selected: Boolean,
    onClick: () -> Unit
) {
    val label = stringResource(routeModeChipLabelRes(mode))
    val chipBg = if (selected) MapPanelTokens.ChipSelectedBg else MapPanelTokens.ChipUnselectedBg
    val chipBorder = if (selected) MapPanelTokens.ChipSelectedBorder else MapPanelTokens.ChipUnselectedBorder
    val chipText = if (selected) MapPanelTokens.ChipSelectedText else MapPanelTokens.ChipUnselectedText
    val a11yLabel = stringResource(
        if (selected) R.string.map_a11y_chip_selected else R.string.map_a11y_chip_unselected,
        label
    )

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .defaultMinSize(minWidth = MapPanelTokens.MinTouchTarget, minHeight = MapPanelTokens.MinTouchTarget)
            .clip(MapPanelTokens.ChipShape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) {
                this.selected = selected
                contentDescription = a11yLabel
            }
    ) {
        Surface(
            color = chipBg,
            shape = MapPanelTokens.ChipShape,
            border = BorderStroke(if (selected) 1.5.dp else 1.dp, chipBorder)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MapPanelTokens.Space4),
                modifier = Modifier.padding(horizontal = MapPanelTokens.Space12, vertical = MapPanelTokens.Space8)
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        tint = MapPanelTokens.AccentCyan,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Text(
                    text = label,
                    style = MapPanelTokens.ChipTextStyle,
                    color = chipText,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/**
 * Compact horizontal color legend directly under the metric selector chips, using the exact
 * [routeColorFor] swatches painted onto the map polylines.
 */
@Composable
fun InlineRouteColorLegend(
    selectedMode: RouteColorMode,
    modifier: Modifier = Modifier
) {
    val entries = remember(selectedMode) { legendEntries(selectedMode) }
    val legendTitle = stringResource(routeModeChipLabelRes(selectedMode))
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .semantics(mergeDescendants = true) {
                contentDescription = legendTitle
            },
        horizontalArrangement = Arrangement.spacedBy(MapPanelTokens.Space8),
        verticalAlignment = Alignment.CenterVertically
    ) {
        entries.forEach { (key, _) ->
            val swatchColor = routeColorFor(selectedMode, key)
            val label = stringResource(compactLegendLabelRes(selectedMode, key))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MapPanelTokens.Space4)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(swatchColor, CircleShape)
                        .border(0.5.dp, Color.White.copy(alpha = 0.5f), CircleShape)
                )
                Text(
                    text = label,
                    style = MapPanelTokens.LegendTextStyle,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/**
 * Equal-height responsive grid of session stat cards (`DIST`, `TIME`, `RSRP AVG`, `SINR AVG`).
 * Uses [IntrinsicSize.Min] + [AutoSizeSingleLineText] so value and unit never wrap onto 2 lines
 * and switches to a 2-column layout on compact screens or >= 135% font scaling.
 */
@Composable
fun EqualHeightStatCardsGrid(
    state: LiveRecordingPanelUiState,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val containerWidthDp = with(density) { LocalWindowInfo.current.containerSize.width.toDp().value }
    val fontScale = density.fontScale
    val useTwoColumnGrid = containerWidthDp < 360f || fontScale >= 1.35f

    val distCard = StatCardModel(
        label = stringResource(R.string.map_stat_dist),
        value = state.formattedDistance,
        valueColor = MapPanelTokens.AccentCyan,
        severity = null
    )
    val timeCard = StatCardModel(
        label = stringResource(R.string.map_stat_time),
        value = state.formattedDuration,
        valueColor = MapPanelTokens.TextPrimary,
        severity = null
    )
    val rsrpAvgCard = StatCardModel(
        label = stringResource(R.string.map_stat_rsrp_avg),
        value = state.formattedAvgRsrp,
        valueColor = signalSeverityVisualSpec(state.avgRsrpSeverity).foreground,
        severity = state.avgRsrpSeverity
    )
    val sinrAvgCard = StatCardModel(
        label = stringResource(R.string.map_stat_sinr_avg),
        value = state.formattedAvgSinr,
        valueColor = signalSeverityVisualSpec(state.avgSinrSeverity).foreground,
        severity = state.avgSinrSeverity
    )

    if (useTwoColumnGrid) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(MapPanelTokens.Space6)
        ) {
            EqualHeightStatRow(listOf(distCard, timeCard))
            EqualHeightStatRow(listOf(rsrpAvgCard, sinrAvgCard))
        }
    } else {
        EqualHeightStatRow(
            cards = listOf(distCard, timeCard, rsrpAvgCard, sinrAvgCard),
            modifier = modifier
        )
    }
}

private data class StatCardModel(
    val label: String,
    val value: String,
    val valueColor: Color,
    val severity: SignalSeverity?
)

@Composable
private fun EqualHeightStatRow(
    cards: List<StatCardModel>,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(MapPanelTokens.Space6)
    ) {
        cards.forEach { card ->
            StatMetricCard(
                model = card,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
            )
        }
    }
}

@Composable
private fun StatMetricCard(
    model: StatCardModel,
    modifier: Modifier = Modifier
) {
    val severitySpec = model.severity?.let(::signalSeverityVisualSpec)
    val a11yText = if (severitySpec != null) {
        stringResource(R.string.map_a11y_metric_reading, model.label, model.value, stringResource(severitySpec.labelResId))
    } else {
        "${model.label} ${model.value}"
    }
    Surface(
        color = MapPanelTokens.CardBg,
        shape = MapPanelTokens.CardShape,
        border = BorderStroke(1.dp, MapPanelTokens.CardBorder),
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = a11yText
        }
    ) {
        Column(
            modifier = Modifier.padding(horizontal = MapPanelTokens.Space8, vertical = MapPanelTokens.Space6),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MapPanelTokens.Space4)
            ) {
                Text(
                    text = model.label,
                    style = MapPanelTokens.StatCardLabelStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (severitySpec != null) {
                    Icon(
                        imageVector = severitySpec.icon,
                        contentDescription = null,
                        tint = severitySpec.foreground,
                        modifier = Modifier.size(11.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(MapPanelTokens.Space2))
            AutoSizeSingleLineText(
                text = model.value,
                style = MapPanelTokens.StatCardValueStyle,
                color = model.valueColor,
                minFontSize = 10.sp
            )
        }
    }
}

/**
 * Primary recording controls bar (Start, Pause/Resume, Add Marker, Stop & Save) with >= 48dp height.
 */
@Composable
fun RecordingControlsBar(
    state: LiveRecordingPanelUiState,
    onStartRecording: () -> Unit,
    onTogglePause: () -> Unit,
    onAddMarker: () -> Unit,
    onRequestStop: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!state.isRecording) {
        Button(
            onClick = onStartRecording,
            colors = ButtonDefaults.buttonColors(
                containerColor = MapPanelTokens.ActionStartBg,
                contentColor = Color.White
            ),
            shape = MapPanelTokens.ButtonShape,
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = MapPanelTokens.MinTouchTarget)
        ) {
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(MapPanelTokens.Space6))
            Text(
                text = stringResource(R.string.map_action_start_recording),
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    } else {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(MapPanelTokens.Space8),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Pause / Resume
            OutlinedButton(
                onClick = onTogglePause,
                border = BorderStroke(
                    1.dp,
                    if (state.isPaused) MapPanelTokens.PausedBadgeBorder else MapPanelTokens.ActionPauseBorder
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    containerColor = if (state.isPaused) MapPanelTokens.PausedBadgeBg else MapPanelTokens.ActionPauseBg,
                    contentColor = Color.White
                ),
                shape = MapPanelTokens.ButtonShape,
                contentPadding = PaddingValues(horizontal = MapPanelTokens.Space8, vertical = MapPanelTokens.Space8),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = MapPanelTokens.MinTouchTarget)
            ) {
                Icon(
                    imageVector = if (state.isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(MapPanelTokens.Space4))
                AutoSizeSingleLineText(
                    text = stringResource(
                        if (state.isPaused) R.string.map_action_resume else R.string.map_action_pause
                    ),
                    style = MapPanelTokens.ChipTextStyle.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    minFontSize = 10.sp
                )
            }

            // Add Marker
            Button(
                onClick = onAddMarker,
                enabled = state.canAddMarker,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MapPanelTokens.ActionMarkerBg,
                    contentColor = Color.White,
                    disabledContainerColor = MapPanelTokens.ChipUnselectedBg,
                    disabledContentColor = MapPanelTokens.TextMuted
                ),
                shape = MapPanelTokens.ButtonShape,
                contentPadding = PaddingValues(horizontal = MapPanelTokens.Space8, vertical = MapPanelTokens.Space8),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = MapPanelTokens.MinTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Filled.AddLocationAlt,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(MapPanelTokens.Space4))
                AutoSizeSingleLineText(
                    text = if (state.markerCount > 0) {
                        stringResource(R.string.map_action_marker_with_count, state.markerCount)
                    } else {
                        stringResource(R.string.map_action_add_marker)
                    },
                    style = MapPanelTokens.ChipTextStyle.copy(fontWeight = FontWeight.Bold),
                    color = if (state.canAddMarker) Color.White else MapPanelTokens.TextMuted,
                    minFontSize = 10.sp
                )
            }

            // Stop & Save (opens confirmation dialog)
            Button(
                onClick = onRequestStop,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MapPanelTokens.ActionStopBg,
                    contentColor = Color.White
                ),
                shape = MapPanelTokens.ButtonShape,
                contentPadding = PaddingValues(horizontal = MapPanelTokens.Space8, vertical = MapPanelTokens.Space8),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = MapPanelTokens.MinTouchTarget)
            ) {
                Icon(
                    imageVector = Icons.Filled.Stop,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(MapPanelTokens.Space4))
                AutoSizeSingleLineText(
                    text = stringResource(R.string.map_action_stop_save),
                    style = MapPanelTokens.ChipTextStyle.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    minFontSize = 10.sp
                )
            }
        }
    }
}

/**
 * Secondary layer toggles (SIM 1 / SIM 2 when dual-SIM, Cell Sites CSV / toggle) with >= 48dp touch height.
 */
@Composable
fun MapLayerTogglesRow(
    hasSim2Data: Boolean,
    showSim1: Boolean,
    showSim2: Boolean,
    showCellSites: Boolean,
    cellSiteCount: Int,
    onToggleSim1: () -> Unit,
    onToggleSim2: () -> Unit,
    onToggleOrImportCellSites: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(MapPanelTokens.Space6),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (hasSim2Data) {
            LayerToggleChip(
                label = stringResource(R.string.map_layer_sim1),
                selected = showSim1,
                onClick = onToggleSim1
            )
            LayerToggleChip(
                label = stringResource(R.string.map_layer_sim2),
                selected = showSim2,
                onClick = onToggleSim2
            )
        }
        val sitesLabel = if (cellSiteCount == 0) {
            stringResource(R.string.map_layer_sites_import)
        } else {
            stringResource(R.string.map_layer_sites_count, cellSiteCount)
        }
        LayerToggleChip(
            label = sitesLabel,
            selected = showCellSites && cellSiteCount > 0,
            icon = Icons.Filled.Layers,
            onClick = onToggleOrImportCellSites
        )
    }
}

@Composable
private fun LayerToggleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector? = null
) {
    val bg = if (selected) MapPanelTokens.ChipSelectedBg else MapPanelTokens.ChipUnselectedBg
    val border = if (selected) MapPanelTokens.ChipSelectedBorder else MapPanelTokens.ChipUnselectedBorder
    val fg = if (selected) MapPanelTokens.ChipSelectedText else MapPanelTokens.ChipUnselectedText

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = MapPanelTokens.MinTouchTarget)
            .clip(MapPanelTokens.ChipShape)
            .clickable(role = Role.Checkbox, onClick = onClick)
            .semantics(mergeDescendants = true) {
                this.selected = selected
            }
    ) {
        Surface(
            color = bg,
            shape = MapPanelTokens.ChipShape,
            border = BorderStroke(1.dp, border)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MapPanelTokens.Space4),
                modifier = Modifier.padding(horizontal = MapPanelTokens.Space10, vertical = MapPanelTokens.Space6)
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = fg,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Text(
                    text = label,
                    style = MapPanelTokens.LegendTextStyle.copy(fontWeight = FontWeight.SemiBold),
                    color = fg,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/** Compact real-time overshooting / swap-sector alert banner. */
@Composable
fun FieldDiagnosticAlertBanner(
    alert: ServingCellLink,
    locale: Locale,
    modifier: Modifier = Modifier
) {
    val isSwap = alert.status == ServingLinkStatus.SWAP
    val bg = if (isSwap) MapPanelTokens.AlertSwapBg else MapPanelTokens.AlertOvershootBg
    val accent = if (isSwap) MapPanelTokens.AlertSwapAccent else MapPanelTokens.AlertOvershootAccent
    val tag = stringResource(if (isSwap) R.string.map_alert_swap else R.string.map_alert_overshoot)
    val distKm = formatLocaleDecimal(alert.distanceMeters / 1000.0, decimals = 2, locale = locale)
    val text = stringResource(
        R.string.map_alert_serving_detail,
        alert.simIndex,
        tag,
        alert.site.siteName,
        alert.pci,
        distKm,
        alert.angleDiffDegrees.toInt()
    )
    Surface(
        color = bg,
        shape = MapPanelTokens.BadgeShape,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
        modifier = modifier
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MapPanelTokens.Space6),
            modifier = Modifier.padding(horizontal = MapPanelTokens.Space8, vertical = MapPanelTokens.Space6)
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = text,
                style = MapPanelTokens.LegendTextStyle.copy(fontWeight = FontWeight.SemiBold),
                color = MapPanelTokens.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** Confirmation dialog shown before stopping and saving an active drive test recording. */
@Composable
fun StopRecordingConfirmDialog(
    state: LiveRecordingPanelUiState,
    onDismiss: () -> Unit,
    onConfirmStop: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MapPanelTokens.CardBg,
        titleContentColor = MapPanelTokens.TextPrimary,
        textContentColor = MapPanelTokens.TextSecondary,
        title = {
            Text(
                text = stringResource(R.string.map_stop_confirm_title),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(
                text = stringResource(
                    R.string.map_stop_confirm_message,
                    state.sessionTitle,
                    state.formattedPointCount,
                    state.formattedDistance,
                    state.formattedDuration
                )
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = MapPanelTokens.MinTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.map_action_cancel),
                    color = MapPanelTokens.TextSecondary,
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirmStop,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MapPanelTokens.ActionStopBg,
                    contentColor = Color.White
                ),
                shape = MapPanelTokens.ButtonShape,
                modifier = Modifier.heightIn(min = MapPanelTokens.MinTouchTarget)
            ) {
                Text(
                    text = stringResource(R.string.map_action_stop_save),
                    fontWeight = FontWeight.Bold
                )
            }
        }
    )
}
