package com.drivetest.lte5g.ui.analytics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivetest.lte5g.R
import com.drivetest.lte5g.ai.GeminiAdvisorState
import com.drivetest.lte5g.ai.GeminiRfAdvisor
import com.drivetest.lte5g.data.analytics.CdfDistribution
import com.drivetest.lte5g.data.analytics.MobilityEvent
import com.drivetest.lte5g.data.analytics.MobilityEventType
import com.drivetest.lte5g.data.analytics.RfSessionAnalytics
import com.drivetest.lte5g.ui.theme.Sim2Tier1
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RouteHealthCard(
    analytics: RfSessionAnalytics,
    onExportPdf: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val scoreColor = routeScoreColor(analytics.routeHealthScore)
    val gradeText = when (analytics.scoreGrade) {
        "Excellent" -> stringResource(R.string.analytics_grade_excellent)
        "Good" -> stringResource(R.string.analytics_grade_good)
        "Fair" -> stringResource(R.string.analytics_grade_fair)
        "Poor" -> stringResource(R.string.analytics_grade_poor)
        else -> stringResource(R.string.analytics_grade_na)
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = AnalyticsTokens.CardBg),
        border = BorderStroke(1.dp, AnalyticsTokens.CardBorder),
        shape = AnalyticsTokens.CardShape,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(AnalyticsTokens.Space16),
            verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space12)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.analytics_route_health_title),
                        style = AnalyticsTokens.LabelStyle
                    )
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = "${analytics.routeHealthScore}",
                            fontSize = 32.sp,
                            lineHeight = 36.sp,
                            fontWeight = FontWeight.Bold,
                            color = scoreColor
                        )
                        Text(
                            text = " / 100",
                            fontSize = 14.sp,
                            lineHeight = 18.sp,
                            color = AnalyticsTokens.TextMuted,
                            modifier = Modifier.padding(bottom = 4.dp, start = 2.dp)
                        )
                        Spacer(modifier = Modifier.width(AnalyticsTokens.Space8))
                        Surface(
                            color = scoreColor.copy(alpha = 0.18f),
                            shape = AnalyticsTokens.BadgeShape,
                            modifier = Modifier.padding(bottom = 4.dp)
                        ) {
                            Text(
                                text = gradeText,
                                style = AnalyticsTokens.BadgeStyle,
                                color = scoreColor,
                                modifier = Modifier.padding(horizontal = AnalyticsTokens.Space8, vertical = 3.dp)
                            )
                        }
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = stringResource(
                            R.string.analytics_samples_distance,
                            analytics.totalSamples,
                            String.format(Locale.US, "%.2f", analytics.distanceMeters / 1000.0)
                        ),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Medium,
                        color = AnalyticsTokens.TextPrimary
                    )
                    Text(
                        text = formatDuration(analytics.durationSeconds),
                        style = AnalyticsTokens.LabelStyle
                    )
                }
            }

            HorizontalDivider(color = AnalyticsTokens.SurfaceInsetBorder, thickness = 1.dp)

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
            ) {
                MetricPill(
                    label = stringResource(R.string.analytics_metric_rsrp_p10),
                    value = "${analytics.rsrpCdf?.p10?.let { String.format(Locale.US, "%.0f", it) } ?: "-"} dBm"
                )
                MetricPill(
                    label = stringResource(R.string.analytics_metric_rsrp_p50),
                    value = "${analytics.rsrpCdf?.p50?.let { String.format(Locale.US, "%.0f", it) } ?: "-"} dBm"
                )
                MetricPill(
                    label = stringResource(R.string.analytics_metric_sinr_p50),
                    value = "${analytics.sinrCdf?.p50?.let { String.format(Locale.US, "%.1f", it) } ?: "-"} dB"
                )
                MetricPill(
                    label = stringResource(R.string.analytics_metric_ping_pong),
                    value = "${analytics.mobilityEvents.count { it.type == MobilityEventType.PING_PONG_HO }}"
                )
            }

            analytics.dualSimSummary?.let { dual ->
                Text(
                    text = dual,
                    style = AnalyticsTokens.MetricMonoStyle
                )
            }

            if (onExportPdf != null) {
                Button(
                    onClick = onExportPdf,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AnalyticsTokens.ActionPrimaryBg,
                        contentColor = AnalyticsTokens.TextPrimary
                    ),
                    shape = AnalyticsTokens.InsetShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = AnalyticsTokens.MinTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Default.PictureAsPdf,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(AnalyticsTokens.Space8))
                    Text(
                        text = stringResource(R.string.analytics_export_pdf_button),
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun MetricPill(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = AnalyticsTokens.LabelStyle,
            maxLines = 1,
            softWrap = false
        )
        Text(
            text = value,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace,
            color = AnalyticsTokens.TextPrimary,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
fun GeminiAdvisorCard(
    geminiState: GeminiAdvisorState,
    onAnalyzeClick: () -> Unit,
    onCopyClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF121E36)),
        border = BorderStroke(1.5.dp, Color(0xFF1E3A8A)),
        shape = AnalyticsTokens.CardShape,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(AnalyticsTokens.Space16),
            verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space12)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = AnalyticsTokens.AccentBlueText,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = stringResource(R.string.analytics_gemini_title),
                    style = AnalyticsTokens.CardTitleStyle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    color = AnalyticsTokens.SurfaceElevated,
                    shape = AnalyticsTokens.BadgeShape
                ) {
                    Text(
                        text = GeminiRfAdvisor.MODEL_NAME,
                        style = AnalyticsTokens.BadgeStyle,
                        color = AnalyticsTokens.AccentBlueText,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = AnalyticsTokens.Space8, vertical = 3.dp)
                    )
                }
            }

            when (geminiState) {
                is GeminiAdvisorState.Idle -> {
                    Text(
                        text = stringResource(R.string.analytics_gemini_idle_desc),
                        style = AnalyticsTokens.BodyStyle
                    )
                    Button(
                        onClick = onAnalyzeClick,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AnalyticsTokens.ActionAiBg,
                            contentColor = AnalyticsTokens.TextPrimary
                        ),
                        shape = AnalyticsTokens.InsetShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = AnalyticsTokens.MinTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(AnalyticsTokens.Space8))
                        Text(
                            text = stringResource(R.string.analytics_gemini_analyze_btn),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }

                is GeminiAdvisorState.Analyzing -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = AnalyticsTokens.Space12),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        CircularProgressIndicator(
                            color = AnalyticsTokens.AccentBlueText,
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.5.dp
                        )
                        Spacer(modifier = Modifier.width(AnalyticsTokens.Space12))
                        Text(
                            text = stringResource(R.string.analytics_gemini_analyzing, GeminiRfAdvisor.MODEL_NAME),
                            style = AnalyticsTokens.BodyStyle,
                            color = AnalyticsTokens.AccentBlueText,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                is GeminiAdvisorState.Success -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.analytics_gemini_report_heading),
                            style = AnalyticsTokens.LabelStyle,
                            color = AnalyticsTokens.AccentBlueText,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Row {
                            IconButton(
                                onClick = { onCopyClick(geminiState.report) },
                                modifier = Modifier.sizeIn(
                                    minWidth = AnalyticsTokens.MinTouchTarget,
                                    minHeight = AnalyticsTokens.MinTouchTarget
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = stringResource(R.string.analytics_gemini_copy_cd),
                                    tint = AnalyticsTokens.TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = onAnalyzeClick,
                                modifier = Modifier.sizeIn(
                                    minWidth = AnalyticsTokens.MinTouchTarget,
                                    minHeight = AnalyticsTokens.MinTouchTarget
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = stringResource(R.string.analytics_gemini_retry_cd),
                                    tint = AnalyticsTokens.TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        color = AnalyticsTokens.SurfaceInset,
                        shape = AnalyticsTokens.InsetShape,
                        border = BorderStroke(1.dp, AnalyticsTokens.SurfaceInsetBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = geminiState.report,
                            style = AnalyticsTokens.BodyStyle,
                            color = AnalyticsTokens.TextPrimary,
                            modifier = Modifier.padding(AnalyticsTokens.Space12)
                        )
                    }
                }

                is GeminiAdvisorState.Error -> {
                    Surface(
                        color = Color(0xFF450A0A),
                        shape = AnalyticsTokens.InsetShape,
                        border = BorderStroke(1.dp, Color(0xFF7F1D1D)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(AnalyticsTokens.Space12),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = Color(0xFFFCA5A5),
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = geminiState.message,
                                style = AnalyticsTokens.BodyStyle,
                                color = Color(0xFFFEE2E2),
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Button(
                        onClick = onAnalyzeClick,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AnalyticsTokens.ActionAiBg,
                            contentColor = AnalyticsTokens.TextPrimary
                        ),
                        shape = AnalyticsTokens.InsetShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = AnalyticsTokens.MinTouchTarget)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(AnalyticsTokens.Space8))
                        Text(
                            text = stringResource(R.string.analytics_gemini_retry_btn),
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CdfDistributionCard(
    cdf: CdfDistribution,
    cdfSim2: CdfDistribution? = null,
    modifier: Modifier = Modifier
) {
    val combinedMin = minOf(cdf.min, cdfSim2?.min ?: cdf.min).toFloat()
    val combinedMax = maxOf(cdf.max, cdfSim2?.max ?: cdf.max).toFloat()
    val range = if (combinedMax > combinedMin) combinedMax - combinedMin else 1f
    val midVal = (combinedMin + combinedMax) / 2f

    Card(
        colors = CardDefaults.cardColors(containerColor = AnalyticsTokens.CardBg),
        border = BorderStroke(1.dp, AnalyticsTokens.CardBorder),
        shape = AnalyticsTokens.CardShape,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(AnalyticsTokens.Space16),
            verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.analytics_cdf_title),
                    style = AnalyticsTokens.CardTitleStyle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = stringResource(R.string.analytics_cdf_axis_unit),
                    style = AnalyticsTokens.LabelStyle,
                    fontWeight = FontWeight.SemiBold,
                    color = AnalyticsTokens.AccentCyan,
                    maxLines = 1,
                    softWrap = false
                )
            }

            if (cdfSim2 != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space12),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CdfLegendItem(color = AnalyticsTokens.AccentCyan, label = stringResource(R.string.analytics_cdf_sim1))
                    CdfLegendItem(color = Sim2Tier1, label = stringResource(R.string.analytics_cdf_sim2))
                }
            }

            Surface(
                color = AnalyticsTokens.AccentCyanSolid.copy(alpha = 0.16f),
                shape = AnalyticsTokens.BadgeShape,
                border = BorderStroke(1.dp, AnalyticsTokens.AccentCyanSolid.copy(alpha = 0.45f))
            ) {
                Text(
                    text = stringResource(
                        R.string.analytics_cdf_p50_marker,
                        String.format(Locale.US, "%.0f", cdf.p50)
                    ),
                    style = AnalyticsTokens.BadgeStyle,
                    color = AnalyticsTokens.AccentCyan,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.padding(horizontal = AnalyticsTokens.Space8, vertical = AnalyticsTokens.Space4)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AnalyticsTokens.SurfaceInset, AnalyticsTokens.InsetShape)
                    .padding(AnalyticsTokens.Space12)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(130.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .padding(end = AnalyticsTokens.Space8),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.End
                    ) {
                        Text("100%", fontSize = 10.sp, color = AnalyticsTokens.TextMuted, maxLines = 1, softWrap = false)
                        Text("50%", fontSize = 10.sp, color = AnalyticsTokens.TextMuted, maxLines = 1, softWrap = false)
                        Text("0%", fontSize = 10.sp, color = AnalyticsTokens.TextMuted, maxLines = 1, softWrap = false)
                    }

                    Canvas(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        val width = size.width
                        val height = size.height

                        drawLine(AnalyticsTokens.SurfaceInsetBorder, Offset(0f, 0f), Offset(width, 0f), strokeWidth = 1f)
                        drawLine(AnalyticsTokens.SurfaceInsetBorder, Offset(0f, height * 0.5f), Offset(width, height * 0.5f), strokeWidth = 1f)
                        drawLine(AnalyticsTokens.SurfaceInsetBorder, Offset(0f, height), Offset(width, height), strokeWidth = 1f)

                        fun drawCdfCurve(dist: CdfDistribution, curveColor: Color, markerColor: Color) {
                            val path = Path()
                            var isFirst = true
                            dist.points.forEach { (valD, pctD) ->
                                val x = (((valD.toFloat() - combinedMin) / range) * width).coerceIn(0f, width)
                                val y = (height - (pctD.toFloat() / 100f * height)).coerceIn(0f, height)
                                if (isFirst) {
                                    path.moveTo(x, y)
                                    isFirst = false
                                } else {
                                    path.lineTo(x, y)
                                }
                            }
                            drawPath(
                                path = path,
                                color = curveColor,
                                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                            )
                            val p50X = (((dist.p50.toFloat() - combinedMin) / range) * width).coerceIn(0f, width)
                            drawCircle(color = markerColor, radius = 4.5.dp.toPx(), center = Offset(p50X, height * 0.5f))
                        }

                        drawCdfCurve(cdf, AnalyticsTokens.AccentCyanSolid, AnalyticsTokens.AccentCyan)
                        if (cdfSim2 != null) {
                            drawCdfCurve(cdfSim2, Sim2Tier1, Sim2Tier1)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(AnalyticsTokens.Space4))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 32.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("${String.format(Locale.US, "%.0f", combinedMin)} dBm", fontSize = 10.sp, color = AnalyticsTokens.TextMuted, maxLines = 1, softWrap = false)
                    Text("${String.format(Locale.US, "%.0f", midVal)} dBm", fontSize = 10.sp, color = AnalyticsTokens.TextMuted, maxLines = 1, softWrap = false)
                    Text("${String.format(Locale.US, "%.0f", combinedMax)} dBm", fontSize = 10.sp, color = AnalyticsTokens.TextMuted, maxLines = 1, softWrap = false)
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8),
                verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
            ) {
                CdfStatChip(stringResource(R.string.analytics_cdf_min, String.format(Locale.US, "%.0f", cdf.min)), AnalyticsTokens.TextSecondary)
                CdfStatChip(stringResource(R.string.analytics_cdf_p10, String.format(Locale.US, "%.0f", cdf.p10)), Color(0xFFFDE047))
                CdfStatChip(stringResource(R.string.analytics_cdf_p50, String.format(Locale.US, "%.0f", cdf.p50)), AnalyticsTokens.AccentCyan)
                CdfStatChip(stringResource(R.string.analytics_cdf_p90, String.format(Locale.US, "%.0f", cdf.p90)), AnalyticsTokens.AccentGreen)
                CdfStatChip(stringResource(R.string.analytics_cdf_max, String.format(Locale.US, "%.0f", cdf.max)), AnalyticsTokens.TextSecondary)
            }
        }
    }
}

@Composable
private fun CdfLegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space4)) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(color, CircleShape)
        )
        Text(text = label, style = AnalyticsTokens.LabelStyle, color = AnalyticsTokens.TextSecondary, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun CdfStatChip(text: String, accentColor: Color) {
    Surface(
        color = accentColor.copy(alpha = 0.14f),
        shape = AnalyticsTokens.BadgeShape,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f))
    ) {
        Text(
            text = text,
            style = AnalyticsTokens.BadgeStyle,
            color = accentColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = AnalyticsTokens.Space8, vertical = AnalyticsTokens.Space4)
        )
    }
}

@Composable
fun MobilityEventCard(
    event: MobilityEvent,
    onOpenMap: (MobilityEvent, String) -> Unit,
    onCopyCoordinates: (Double, Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val (accentColor, titleRes) = when (event.type) {
        MobilityEventType.HANDOVER -> Pair(AnalyticsTokens.AccentGreen, R.string.analytics_mobility_handover)
        MobilityEventType.PING_PONG_HO -> Pair(Color(0xFFFCA5A5), R.string.analytics_mobility_ping_pong)
        MobilityEventType.MISSED_HO -> Pair(Color(0xFFFDBA74), R.string.analytics_mobility_missed_ho)
    }
    val title = stringResource(titleRes)
    val srcPci = event.sourcePci?.toString() ?: "--"
    val dstPci = event.targetPci?.toString() ?: "--"
    val description = when (event.type) {
        MobilityEventType.HANDOVER -> stringResource(R.string.analytics_mobility_desc_handover, srcPci, dstPci)
        MobilityEventType.PING_PONG_HO -> stringResource(R.string.analytics_mobility_desc_ping_pong, dstPci, srcPci)
        MobilityEventType.MISSED_HO -> stringResource(R.string.analytics_mobility_desc_missed_ho, dstPci, srcPci)
    }
    val timeText = remember(event.timestamp) { formatClockTime(event.timestamp) }
    val coordsText = AnalyticsDiagnosticsPresenter.formatCoords(event.latitude, event.longitude)

    Card(
        colors = CardDefaults.cardColors(containerColor = AnalyticsTokens.CardBg),
        border = BorderStroke(1.dp, AnalyticsTokens.CardBorder),
        shape = AnalyticsTokens.CardShape,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(AnalyticsTokens.Space16),
            verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.CompareArrows,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = title,
                    style = AnalyticsTokens.CardTitleStyle,
                    maxLines = 2,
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

            Text(
                text = description,
                style = AnalyticsTokens.BodyStyle
            )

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
                            .clickable(role = Role.Button) { onOpenMap(event, title) }
                            .padding(horizontal = AnalyticsTokens.Space12),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Map,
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
                        onClick = { onCopyCoordinates(event.latitude, event.longitude) },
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
                }
            }
        }
    }
}

internal fun formatDuration(seconds: Long): String {
    val hrs = seconds / 3600
    val mins = (seconds % 3600) / 60
    val secs = seconds % 60
    return if (hrs > 0) String.format(Locale.US, "%02d:%02d:%02d", hrs, mins, secs)
    else String.format(Locale.US, "%02d:%02d", mins, secs)
}
