package com.drivetest.lte5g.ui.analytics

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivetest.lte5g.R
import com.drivetest.lte5g.data.analytics.ProblemSeverity
import com.drivetest.lte5g.data.analytics.RfProblemType
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val INITIAL_VISIBLE_LOCATIONS = 5
private const val LOCATIONS_PAGE_STEP = 10

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FindingGroupCard(
    group: FindingGroupUiModel,
    onOpenMapPoint: (FindingOccurrenceUiModel, String) -> Unit,
    onCopyCoordinates: (Double, Double) -> Unit,
    onShareFinding: (FindingOccurrenceUiModel, String, String, String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val spec = severityVisualSpec(group.worstSeverity)
    val title = stringResource(problemTitleRes(group.type))
    val severityLabel = stringResource(spec.labelResId)
    val description = metricAwareDescription(group.worstOccurrence)
    val recommendation = stringResource(recommendedActionRes(group.type))

    var expanded by rememberSaveable(group.type.name) { mutableStateOf(false) }
    var visibleLocations by rememberSaveable(group.type.name) { mutableIntStateOf(INITIAL_VISIBLE_LOCATIONS) }

    Card(
        colors = CardDefaults.cardColors(containerColor = AnalyticsTokens.CardBg),
        border = BorderStroke(1.dp, AnalyticsTokens.CardBorder),
        shape = AnalyticsTokens.CardShape,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
        ) {
            // 4dp left severity color bar
            Box(
                modifier = Modifier
                    .width(AnalyticsTokens.SeverityAccentBarWidth)
                    .fillMaxHeight()
                    .background(spec.accentBarColor)
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(AnalyticsTokens.Space16),
                verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
            ) {
                // 1. Compact header: 24dp icon + concise title + count badge + colorblind-safe severity badge
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
                ) {
                    Icon(
                        imageVector = spec.icon,
                        contentDescription = stringResource(R.string.analytics_severity_cd, severityLabel),
                        tint = spec.accentBarColor,
                        modifier = Modifier.size(24.dp)
                    )
                    Text(
                        text = title,
                        style = AnalyticsTokens.CardTitleStyle,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (group.count > 1) {
                        Surface(
                            color = AnalyticsTokens.SurfaceElevated,
                            shape = AnalyticsTokens.BadgeShape,
                            border = BorderStroke(1.dp, AnalyticsTokens.ChipUnselectedBorder)
                        ) {
                            Text(
                                text = stringResource(R.string.analytics_finding_count_badge, group.count),
                                style = AnalyticsTokens.BadgeStyle,
                                color = AnalyticsTokens.TextPrimary,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = AnalyticsTokens.Space8, vertical = AnalyticsTokens.Space4)
                            )
                        }
                    }
                    SeverityBadge(severity = group.worstSeverity)
                }

                // 2. Metric value chips (SINR & RSRP) in FlowRow so units like "dB" never wrap onto their own line
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8),
                    verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space4)
                ) {
                    group.worstOccurrence.sinrDb?.let { sinr ->
                        MetricChip(
                            text = stringResource(
                                R.string.analytics_chip_sinr,
                                String.format(Locale.US, "%.1f", sinr)
                            ),
                            accentColor = if (sinr < 0.0) spec.badgeTextColor else AnalyticsTokens.AccentCyan
                        )
                    }
                    group.worstOccurrence.rsrpDbm?.let { rsrp ->
                        MetricChip(
                            text = stringResource(R.string.analytics_chip_rsrp, rsrp.toString()),
                            accentColor = if (rsrp < -100) spec.badgeTextColor else AnalyticsTokens.AccentCyan
                        )
                    }
                }

                // 3. Metric-aware description (driven by real RSRP / SINR thresholds)
                Text(
                    text = description,
                    style = AnalyticsTokens.BodyStyle
                )

                // 4. Short recommended action callout
                Surface(
                    color = AnalyticsTokens.SurfaceInset,
                    shape = AnalyticsTokens.InsetShape,
                    border = BorderStroke(1.dp, AnalyticsTokens.SurfaceInsetBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(AnalyticsTokens.Space12),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Build,
                            contentDescription = null,
                            tint = AnalyticsTokens.AccentCyan,
                            modifier = Modifier
                                .size(16.dp)
                                .padding(top = 2.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.analytics_action_label),
                                style = AnalyticsTokens.BadgeStyle,
                                color = AnalyticsTokens.AccentCyan
                            )
                            Text(
                                text = recommendation,
                                style = AnalyticsTokens.BodyStyle,
                                color = AnalyticsTokens.TextPrimary
                            )
                        }
                    }
                }

                // 5. Min / Avg / Max RSRP & SINR summary grid
                if (group.rsrpStats != null || group.sinrStats != null) {
                    Surface(
                        color = AnalyticsTokens.SurfaceInset,
                        shape = AnalyticsTokens.InsetShape,
                        border = BorderStroke(1.dp, AnalyticsTokens.SurfaceInsetBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = AnalyticsTokens.Space12, vertical = AnalyticsTokens.Space8),
                            verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space4)
                        ) {
                            group.rsrpStats?.let { stats ->
                                StatsSummaryRow(
                                    label = stringResource(R.string.analytics_stats_rsrp_label),
                                    value = stringResource(
                                        R.string.analytics_stats_min_avg_max,
                                        String.format(Locale.US, "%.0f", stats.min),
                                        String.format(Locale.US, "%.0f", stats.avg),
                                        String.format(Locale.US, "%.0f", stats.max)
                                    )
                                )
                            }
                            group.sinrStats?.let { stats ->
                                StatsSummaryRow(
                                    label = stringResource(R.string.analytics_stats_sinr_label),
                                    value = stringResource(
                                        R.string.analytics_stats_min_avg_max,
                                        String.format(Locale.US, "%.1f", stats.min),
                                        String.format(Locale.US, "%.1f", stats.avg),
                                        String.format(Locale.US, "%.1f", stats.max)
                                    )
                                )
                            }
                        }
                    }
                }

                // 6. Worst-point tappable coordinates + Copy & Share actions
                CoordinateActionRow(
                    occurrence = group.worstOccurrence,
                    onOpenMap = { onOpenMapPoint(group.worstOccurrence, title) },
                    onCopy = { onCopyCoordinates(group.worstOccurrence.latitude, group.worstOccurrence.longitude) },
                    onShare = {
                        onShareFinding(
                            group.worstOccurrence,
                            title,
                            severityLabel,
                            description,
                            recommendation
                        )
                    }
                )

                // 7. Expand / collapse location list when multiple occurrences exist (or for timestamp detail)
                if (group.count > 1) {
                    HorizontalDivider(color = AnalyticsTokens.SurfaceInsetBorder, thickness = 1.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = AnalyticsTokens.MinTouchTarget)
                            .clip(AnalyticsTokens.InsetShape)
                            .clickable(role = Role.Button) { expanded = !expanded }
                            .padding(horizontal = AnalyticsTokens.Space8),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(
                                if (expanded) R.string.analytics_locations_collapse
                                else R.string.analytics_locations_expand,
                                group.count
                            ),
                            style = AnalyticsTokens.LabelStyle,
                            fontWeight = FontWeight.SemiBold,
                            color = AnalyticsTokens.AccentCyan
                        )
                        Icon(
                            imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = AnalyticsTokens.AccentCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    AnimatedVisibility(
                        visible = expanded,
                        enter = expandVertically(),
                        exit = shrinkVertically()
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
                        ) {
                            val shown = group.occurrences.take(visibleLocations)
                            shown.forEach { occ ->
                                val occSeverityLabel = stringResource(severityVisualSpec(occ.severity).labelResId)
                                val occDesc = metricAwareDescription(occ)
                                OccurrenceLocationRow(
                                    occurrence = occ,
                                    onOpenMap = { onOpenMapPoint(occ, title) },
                                    onCopy = { onCopyCoordinates(occ.latitude, occ.longitude) },
                                    onShare = {
                                        onShareFinding(occ, title, occSeverityLabel, occDesc, recommendation)
                                    }
                                )
                            }

                            val remaining = group.occurrences.size - shown.size
                            if (remaining > 0) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
                                ) {
                                    val nextStep = minOf(remaining, LOCATIONS_PAGE_STEP)
                                    OutlinedButton(
                                        onClick = { visibleLocations += LOCATIONS_PAGE_STEP },
                                        border = BorderStroke(1.dp, AnalyticsTokens.ChipUnselectedBorder),
                                        shape = AnalyticsTokens.InsetShape,
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = AnalyticsTokens.MinTouchTarget)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.analytics_locations_show_more, nextStep),
                                            color = AnalyticsTokens.TextPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (remaining > LOCATIONS_PAGE_STEP) {
                                        TextButton(
                                            onClick = { visibleLocations = group.occurrences.size },
                                            modifier = Modifier.heightIn(min = AnalyticsTokens.MinTouchTarget)
                                        ) {
                                            Text(
                                                text = stringResource(R.string.analytics_locations_show_all, group.occurrences.size),
                                                color = AnalyticsTokens.AccentCyan,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SeverityBadge(
    severity: ProblemSeverity,
    modifier: Modifier = Modifier
) {
    val spec = severityVisualSpec(severity)
    val label = stringResource(spec.labelResId)
    Surface(
        color = spec.badgeContainerColor,
        shape = AnalyticsTokens.BadgeShape,
        border = BorderStroke(1.dp, spec.badgeBorderColor),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AnalyticsTokens.Space8, vertical = AnalyticsTokens.Space4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space4)
        ) {
            Icon(
                imageVector = spec.icon,
                contentDescription = null,
                tint = spec.badgeTextColor,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = label,
                style = AnalyticsTokens.BadgeStyle,
                color = spec.badgeTextColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun MetricChip(
    text: String,
    accentColor: Color
) {
    Surface(
        color = AnalyticsTokens.SurfaceInset,
        shape = AnalyticsTokens.BadgeShape,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.45f))
    ) {
        Text(
            text = text,
            style = AnalyticsTokens.MetricMonoStyle,
            color = accentColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = AnalyticsTokens.Space8, vertical = AnalyticsTokens.Space4)
        )
    }
}

@Composable
private fun StatsSummaryRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = AnalyticsTokens.LabelStyle,
            maxLines = 1,
            softWrap = false
        )
        Spacer(modifier = Modifier.width(AnalyticsTokens.Space8))
        Text(
            text = value,
            style = AnalyticsTokens.MetricMonoStyle,
            color = AnalyticsTokens.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CoordinateActionRow(
    occurrence: FindingOccurrenceUiModel,
    onOpenMap: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit
) {
    val coordsText = AnalyticsDiagnosticsPresenter.formatCoords(occurrence.latitude, occurrence.longitude)
    val openMapCd = stringResource(R.string.analytics_action_open_map)
    val copyCd = stringResource(R.string.analytics_action_copy_coords)
    val shareCd = stringResource(R.string.analytics_action_share)

    Surface(
        color = AnalyticsTokens.SurfaceInset,
        shape = AnalyticsTokens.InsetShape,
        border = BorderStroke(1.dp, AnalyticsTokens.SurfaceInsetBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = AnalyticsTokens.MinTouchTarget)
                    .semantics { contentDescription = "$openMapCd: $coordsText" }
                    .clickable(role = Role.Button, onClick = onOpenMap)
                    .padding(horizontal = AnalyticsTokens.Space12, vertical = AnalyticsTokens.Space8),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
            ) {
                Icon(
                    imageVector = Icons.Default.Map,
                    contentDescription = null,
                    tint = AnalyticsTokens.AccentCyan,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = coordsText,
                        style = AnalyticsTokens.MetricMonoStyle,
                        color = AnalyticsTokens.AccentCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = openMapCd,
                        style = AnalyticsTokens.LabelStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = onCopy,
                modifier = Modifier.sizeIn(
                    minWidth = AnalyticsTokens.MinTouchTarget,
                    minHeight = AnalyticsTokens.MinTouchTarget
                )
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = copyCd,
                    tint = AnalyticsTokens.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }

            IconButton(
                onClick = onShare,
                modifier = Modifier.sizeIn(
                    minWidth = AnalyticsTokens.MinTouchTarget,
                    minHeight = AnalyticsTokens.MinTouchTarget
                )
            ) {
                Icon(
                    imageVector = Icons.Default.Share,
                    contentDescription = shareCd,
                    tint = AnalyticsTokens.TextSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun OccurrenceLocationRow(
    occurrence: FindingOccurrenceUiModel,
    onOpenMap: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit
) {
    val spec = severityVisualSpec(occurrence.severity)
    val coordsText = AnalyticsDiagnosticsPresenter.formatCoords(occurrence.latitude, occurrence.longitude)
    val metricsText = AnalyticsDiagnosticsPresenter.formatCompactMetrics(occurrence.rsrpDbm, occurrence.sinrDb)
        .ifBlank { occurrence.rawMetricSummary }
    val timeText = remember(occurrence.timestamp) { formatClockTime(occurrence.timestamp) }

    Surface(
        color = AnalyticsTokens.SurfaceInset,
        shape = AnalyticsTokens.InsetShape,
        border = BorderStroke(1.dp, AnalyticsTokens.SurfaceInsetBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = AnalyticsTokens.Space12,
                        end = AnalyticsTokens.Space12,
                        top = AnalyticsTokens.Space8
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
            ) {
                Icon(
                    imageVector = spec.icon,
                    contentDescription = stringResource(spec.labelResId),
                    tint = spec.badgeTextColor,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = metricsText,
                    style = AnalyticsTokens.MetricMonoStyle,
                    color = AnalyticsTokens.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = timeText,
                    style = AnalyticsTokens.LabelStyle,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    softWrap = false
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = AnalyticsTokens.MinTouchTarget)
                        .clickable(role = Role.Button, onClick = onOpenMap)
                        .padding(horizontal = AnalyticsTokens.Space12),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
                ) {
                    Icon(
                        imageVector = Icons.Default.Place,
                        contentDescription = null,
                        tint = AnalyticsTokens.AccentCyan,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = coordsText,
                        style = AnalyticsTokens.MetricMonoStyle,
                        color = AnalyticsTokens.AccentCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onCopy,
                    modifier = Modifier.sizeIn(
                        minWidth = AnalyticsTokens.MinTouchTarget,
                        minHeight = AnalyticsTokens.MinTouchTarget
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = stringResource(R.string.analytics_action_copy_coords),
                        tint = AnalyticsTokens.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                IconButton(
                    onClick = onShare,
                    modifier = Modifier.sizeIn(
                        minWidth = AnalyticsTokens.MinTouchTarget,
                        minHeight = AnalyticsTokens.MinTouchTarget
                    )
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = stringResource(R.string.analytics_action_share),
                        tint = AnalyticsTokens.TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

fun problemTitleRes(type: RfProblemType): Int = when (type) {
    RfProblemType.COVERAGE_HOLE -> R.string.analytics_finding_title_coverage_hole
    RfProblemType.PILOT_POLLUTION_INTERFERENCE -> R.string.analytics_finding_title_pilot_pollution
    RfProblemType.OVERSHOOTING -> R.string.analytics_finding_title_overshooting
    RfProblemType.WEAK_DOMINANCE -> R.string.analytics_finding_title_weak_dominance
}

fun recommendedActionRes(type: RfProblemType): Int = when (type) {
    RfProblemType.PILOT_POLLUTION_INTERFERENCE -> R.string.analytics_rec_pilot_pollution
    RfProblemType.COVERAGE_HOLE -> R.string.analytics_rec_coverage_hole
    RfProblemType.WEAK_DOMINANCE -> R.string.analytics_rec_weak_dominance
    RfProblemType.OVERSHOOTING -> R.string.analytics_rec_overshooting
}

@Composable
fun metricAwareDescription(occurrence: FindingOccurrenceUiModel): String {
    val rsrp = occurrence.rsrpDbm
    val sinrStr = occurrence.sinrDb?.let { String.format(Locale.US, "%.1f", it) }

    return when (occurrence.type) {
        RfProblemType.PILOT_POLLUTION_INTERFERENCE -> {
            if (rsrp != null && sinrStr != null) {
                when (occurrence.rsrpTier) {
                    RsrpTier.GOOD -> stringResource(R.string.analytics_desc_pilot_pollution_good, rsrp, sinrStr)
                    RsrpTier.FAIR -> stringResource(R.string.analytics_desc_pilot_pollution_fair, rsrp, sinrStr)
                    RsrpTier.POOR, RsrpTier.UNKNOWN -> stringResource(R.string.analytics_desc_pilot_pollution_poor, rsrp, sinrStr)
                }
            } else {
                stringResource(R.string.analytics_desc_pilot_pollution_generic, sinrStr ?: "--")
            }
        }
        RfProblemType.COVERAGE_HOLE -> {
            val rsrpVal = rsrp ?: -115
            if (sinrStr != null && occurrence.sinrTier == SinrTier.SEVERE_INTERFERENCE) {
                stringResource(R.string.analytics_desc_coverage_hole_poor_sinr, rsrpVal, sinrStr)
            } else {
                stringResource(R.string.analytics_desc_coverage_hole_poor, rsrpVal)
            }
        }
        RfProblemType.WEAK_DOMINANCE -> {
            val count = occurrence.neighborCount.coerceAtLeast(2)
            val rsrpVal = rsrp ?: -95
            stringResource(R.string.analytics_desc_weak_dominance, count, rsrpVal)
        }
        RfProblemType.OVERSHOOTING -> {
            val rsrpVal = rsrp ?: -95
            stringResource(R.string.analytics_desc_overshooting, rsrpVal)
        }
    }
}

internal fun formatClockTime(millis: Long): String {
    val sdf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    return sdf.format(Date(millis))
}
