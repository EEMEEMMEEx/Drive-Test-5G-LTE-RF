package com.drivetest.lte5g.ui.qos

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivetest.lte5g.R
import com.drivetest.lte5g.model.ActiveQosConfig
import com.drivetest.lte5g.model.ActiveQosMode
import com.drivetest.lte5g.model.QosMetrics
import com.drivetest.lte5g.qos.QosEndpointState
import com.drivetest.lte5g.qos.QosRunErrorKind
import com.drivetest.lte5g.qos.QosRunState
import com.drivetest.lte5g.qos.QosUrlValidationError
import com.drivetest.lte5g.ui.map.formatLocaleDecimal
import java.util.Locale

/**
 * Redesigned Dashboard "ACTIVE QoS / THROUGHPUT" card.
 * Reactively observes [endpointState] so config warnings appear ONLY when the URL is genuinely
 * missing or invalid and disappear immediately on Save without restart.
 */
@Composable
fun QosDashboardCard(
    qosConfig: ActiveQosConfig,
    endpointState: QosEndpointState,
    latestQos: QosMetrics?,
    qosHistory: List<QosMetrics>,
    isQosRunning: Boolean,
    runState: QosRunState,
    isRecording: Boolean,
    sessionQosBytesUsed: Long,
    isQosDataCapReached: Boolean,
    onRunNow: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onClearStaleConfigWarning: () -> Unit,
    modifier: Modifier = Modifier
) {
    val configuration = LocalConfiguration.current
    val locale = remember(configuration) { configuration.locales[0] ?: Locale.getDefault() }
    val fontScale = LocalDensity.current.fontScale

    // Automatically clear any stale service config error the moment the endpoint becomes valid.
    LaunchedEffect(endpointState.isValid) {
        if (endpointState.isValid) {
            onClearStaleConfigWarning()
        }
    }

    val modeLabel = stringResource(
        when (qosConfig.mode) {
            ActiveQosMode.OFF -> R.string.qos_mode_off
            ActiveQosMode.PING_ONLY -> R.string.qos_mode_ping_only
            ActiveQosMode.PING_AND_THROUGHPUT -> R.string.qos_mode_ping_dl_ul_full
        }
    )
    val canRunNow = endpointState.isValid && !isQosRunning
    val runNowA11y = when {
        isQosRunning -> stringResource(R.string.qos_a11y_run_now_running)
        !endpointState.isValid -> stringResource(R.string.qos_a11y_run_now_disabled_url)
        else -> stringResource(R.string.qos_a11y_run_now_ready)
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = QosTokens.CardBg),
        shape = QosTokens.CardShape,
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, QosTokens.CardBorder, QosTokens.CardShape)
    ) {
        Column(
            modifier = Modifier.padding(QosTokens.Space14),
            verticalArrangement = Arrangement.spacedBy(QosTokens.Space10)
        ) {
            // Header row: icon + title/mode/host + Run Now button
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(QosTokens.Space8),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.Speed,
                    contentDescription = null,
                    tint = QosTokens.AccentCyan,
                    modifier = Modifier.size(20.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.qos_dashboard_title),
                        style = QosTokens.CardTitleStyle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subtitle = if (endpointState.host != null) {
                        stringResource(R.string.qos_dashboard_mode_with_host, modeLabel, endpointState.host)
                    } else {
                        stringResource(R.string.qos_dashboard_mode_only, modeLabel)
                    }
                    Text(
                        text = subtitle,
                        style = QosTokens.BadgeStyle,
                        color = if (qosConfig.mode == ActiveQosMode.OFF) QosTokens.TextMuted else QosTokens.AccentCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Button(
                    onClick = onRunNow,
                    enabled = canRunNow,
                    shape = QosTokens.ButtonShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = QosTokens.ActionPrimaryBg,
                        contentColor = Color.White,
                        disabledContainerColor = QosTokens.ActionDisabledBg,
                        disabledContentColor = QosTokens.ActionDisabledFg
                    ),
                    contentPadding = PaddingValues(horizontal = QosTokens.Space12, vertical = QosTokens.Space8),
                    modifier = Modifier
                        .heightIn(min = QosTokens.MinTouchTarget)
                        .semantics { contentDescription = runNowA11y }
                ) {
                    if (isQosRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = QosTokens.AccentCyan
                        )
                        Spacer(modifier = Modifier.width(QosTokens.Space6))
                        Text(
                            text = stringResource(R.string.qos_action_testing),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(QosTokens.Space4))
                        Text(
                            text = stringResource(R.string.qos_action_run_now),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            // Config warning banner (ONLY shown when URL is genuinely missing or invalid)
            if (!endpointState.isValid) {
                QosInvalidConfigBanner(
                    error = endpointState.customUrlError,
                    onGoToSettings = onNavigateToSettings
                )
            } else {
                // Live run progress / success / error status indicator
                QosRunStatusBanner(
                    isRunning = isQosRunning,
                    runState = runState,
                    locale = locale
                )
            }

            // Equal-height DL / UL / Ping-Jitter metric tiles
            QosMetricTilesGrid(
                latestQos = latestQos,
                locale = locale,
                stackVertically = fontScale >= 1.5f
            )

            // Last-run timestamp + sparkline history
            val lastRunFormatted = formatQosTimestamp(latestQos?.measuredAt, locale)
            if (lastRunFormatted != null || qosHistory.size >= 2) {
                QosHistoryFooter(
                    lastRunTime = lastRunFormatted,
                    serverLabel = latestQos?.serverLabel ?: endpointState.host,
                    history = qosHistory,
                    locale = locale
                )
            }

            // Fixed Session QoS Data Progress Bar (starts cleanly at left, percentage label, near-cap warning)
            if (isRecording || sessionQosBytesUsed > 0L) {
                val capProgress = evaluateDataCapProgress(
                    usedBytes = sessionQosBytesUsed,
                    capMb = qosConfig.sessionDataCapMb,
                    capReachedFlag = isQosDataCapReached
                )
                QosSessionDataCapSection(
                    progress = capProgress,
                    locale = locale
                )
            }
        }
    }
}

@Composable
private fun QosInvalidConfigBanner(
    error: QosUrlValidationError?,
    onGoToSettings: () -> Unit
) {
    val reasonText = stringResource(
        when (error) {
            QosUrlValidationError.INVALID_SCHEME -> R.string.qos_warning_invalid_scheme
            QosUrlValidationError.INVALID_URL -> R.string.qos_warning_invalid_url
            QosUrlValidationError.EMPTY, null -> R.string.qos_warning_configure_url
        }
    )
    val goToSettingsText = stringResource(R.string.qos_action_go_to_settings)
    val bannerA11y = "$reasonText. $goToSettingsText"

    Surface(
        color = QosTokens.FairBg,
        shape = QosTokens.TileShape,
        border = BorderStroke(1.dp, QosTokens.FairBorder),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = QosTokens.MinTouchTarget)
            .clip(QosTokens.TileShape)
            .clickable(role = Role.Button, onClick = onGoToSettings)
            .semantics(mergeDescendants = true) {
                contentDescription = bannerA11y
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QosTokens.Space10, vertical = QosTokens.Space8),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(QosTokens.Space8)
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = QosTokens.FairFg,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = reasonText,
                    style = QosTokens.BadgeStyle,
                    color = QosTokens.TextPrimary
                )
                Text(
                    text = stringResource(R.string.qos_warning_run_disabled_hint),
                    style = QosTokens.TileSubStyle,
                    color = QosTokens.FairFg
                )
            }
            Surface(
                color = QosTokens.TileBg,
                shape = QosTokens.BadgeShape,
                border = BorderStroke(1.dp, QosTokens.FairBorder)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QosTokens.Space4),
                    modifier = Modifier.padding(horizontal = QosTokens.Space8, vertical = QosTokens.Space6)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = null,
                        tint = QosTokens.FairFg,
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = goToSettingsText,
                        style = QosTokens.BadgeStyle,
                        color = QosTokens.FairFg,
                        maxLines = 1,
                        softWrap = false
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = QosTokens.FairFg,
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun QosRunStatusBanner(
    isRunning: Boolean,
    runState: QosRunState,
    locale: Locale
) {
    when {
        isRunning || runState is QosRunState.Running -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite },
                verticalArrangement = Arrangement.spacedBy(QosTokens.Space4)
            ) {
                Text(
                    text = stringResource(R.string.qos_run_in_progress),
                    style = QosTokens.TileSubStyle,
                    color = QosTokens.AccentCyan
                )
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(QosTokens.TrackShape),
                    color = QosTokens.AccentCyan,
                    trackColor = QosTokens.TrackBg
                )
            }
        }
        runState is QosRunState.Error && runState.kind != QosRunErrorKind.CONFIG_REQUIRED -> {
            val detail = runState.detail.orEmpty()
            val errorText = when (runState.kind) {
                QosRunErrorKind.PROBE_FAILED -> stringResource(R.string.qos_run_error_probe, detail.ifBlank { "-" })
                QosRunErrorKind.NETWORK_ERROR -> stringResource(R.string.qos_run_error_network, detail.ifBlank { "-" })
                QosRunErrorKind.CONFIG_REQUIRED -> stringResource(R.string.qos_warning_configure_url)
            }
            Surface(
                color = QosTokens.PoorBg,
                shape = QosTokens.BadgeShape,
                border = BorderStroke(1.dp, QosTokens.PoorBorder),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { liveRegion = LiveRegionMode.Polite }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QosTokens.Space6),
                    modifier = Modifier.padding(horizontal = QosTokens.Space10, vertical = QosTokens.Space6)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Error,
                        contentDescription = null,
                        tint = QosTokens.PoorFg,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = errorText,
                        style = QosTokens.TileSubStyle,
                        color = QosTokens.TextPrimary
                    )
                }
            }
        }
        runState is QosRunState.Success -> {
            val completedAt = formatQosTimestamp(runState.metrics.measuredAt, locale) ?: "--"
            val host = runState.metrics.serverLabel.orEmpty()
            val successText = if (host.isNotBlank()) {
                stringResource(R.string.qos_run_success_host, completedAt, host)
            } else {
                stringResource(R.string.qos_run_success, completedAt)
            }
            Surface(
                color = QosTokens.GoodBg,
                shape = QosTokens.BadgeShape,
                border = BorderStroke(1.dp, QosTokens.GoodBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QosTokens.Space6),
                    modifier = Modifier.padding(horizontal = QosTokens.Space10, vertical = QosTokens.Space6)
                ) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = null,
                        tint = QosTokens.GoodFg,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = successText,
                        style = QosTokens.TileSubStyle,
                        color = QosTokens.GoodFg,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun QosMetricTilesGrid(
    latestQos: QosMetrics?,
    locale: Locale,
    stackVertically: Boolean
) {
    val placeholder = stringResource(R.string.qos_placeholder_dash)
    val mbpsUnit = stringResource(R.string.map_unit_mbps)
    val msUnit = stringResource(R.string.map_unit_ms)

    val dlStatus = evaluateDlStatus(latestQos?.downloadMbps)
    val ulStatus = evaluateUlStatus(latestQos?.uploadMbps)
    val pingStatus = evaluatePingStatus(latestQos?.pingMs)

    val dlSpec = qosStatusVisualSpec(dlStatus)
    val ulSpec = qosStatusVisualSpec(ulStatus)
    val pingSpec = qosStatusVisualSpec(pingStatus)

    val dlText = latestQos?.downloadMbps?.let {
        "${formatLocaleDecimal(it, decimals = 1, locale = locale)} $mbpsUnit"
    } ?: "$placeholder $mbpsUnit"
    val ulText = latestQos?.uploadMbps?.let {
        "${formatLocaleDecimal(it, decimals = 1, locale = locale)} $mbpsUnit"
    } ?: "$placeholder $mbpsUnit"
    val pingText = latestQos?.pingMs?.let {
        "${formatLocaleDecimal(it, decimals = 1, locale = locale)} $msUnit"
    } ?: "$placeholder $msUnit"

    val jitVal = latestQos?.jitterMs?.let { "${formatLocaleDecimal(it, decimals = 1, locale = locale)}$msUnit" } ?: placeholder
    val lossVal = latestQos?.packetLossPct?.let { "${formatLocaleDecimal(it, decimals = 0, locale = locale)}%" } ?: placeholder
    val pingSubText = stringResource(R.string.qos_ping_jitter_loss_fmt, jitVal, lossVal)

    val dlTile: @Composable (Modifier) -> Unit = { mod ->
        QosMetricTile(
            label = stringResource(R.string.qos_tile_dl_speed),
            valueText = dlText,
            secondaryText = stringResource(dlSpec.labelResId),
            statusSpec = dlSpec,
            hasValue = latestQos?.downloadMbps != null,
            modifier = mod
        )
    }
    val ulTile: @Composable (Modifier) -> Unit = { mod ->
        QosMetricTile(
            label = stringResource(R.string.qos_tile_ul_speed),
            valueText = ulText,
            secondaryText = stringResource(ulSpec.labelResId),
            statusSpec = ulSpec,
            hasValue = latestQos?.uploadMbps != null,
            modifier = mod
        )
    }
    val pingTile: @Composable (Modifier) -> Unit = { mod ->
        QosMetricTile(
            label = stringResource(R.string.qos_tile_ping_jitter),
            valueText = pingText,
            secondaryText = pingSubText,
            statusSpec = pingSpec,
            hasValue = latestQos?.pingMs != null,
            modifier = mod
        )
    }

    if (stackVertically) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(QosTokens.Space8)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(QosTokens.Space8)
            ) {
                dlTile(Modifier.weight(1f).fillMaxHeight())
                ulTile(Modifier.weight(1f).fillMaxHeight())
            }
            pingTile(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(QosTokens.Space8)
        ) {
            dlTile(Modifier.weight(1f).fillMaxHeight())
            ulTile(Modifier.weight(1f).fillMaxHeight())
            pingTile(Modifier.weight(1.15f).fillMaxHeight())
        }
    }
}

@Composable
private fun QosMetricTile(
    label: String,
    valueText: String,
    secondaryText: String,
    statusSpec: QosStatusVisualSpec,
    hasValue: Boolean,
    modifier: Modifier = Modifier
) {
    val statusWord = stringResource(statusSpec.labelResId)
    val a11yText = stringResource(R.string.qos_a11y_tile_metric, label, valueText, statusWord, secondaryText)
    val valueColor = if (hasValue) statusSpec.foreground else QosTokens.TextMuted

    Surface(
        color = QosTokens.TileBg,
        shape = QosTokens.TileShape,
        border = BorderStroke(1.dp, if (hasValue) statusSpec.border else QosTokens.TileBorder),
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = a11yText
        }
    ) {
        Column(
            modifier = Modifier.padding(QosTokens.Space10),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = QosTokens.TileLabelStyle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = statusSpec.icon,
                    contentDescription = null,
                    tint = if (hasValue) statusSpec.foreground else QosTokens.TextMuted,
                    modifier = Modifier.size(13.dp)
                )
            }
            Spacer(modifier = Modifier.height(QosTokens.Space4))
            QosAutoSizeSingleLineText(
                text = valueText,
                style = QosTokens.TileValueStyle,
                color = valueColor,
                minFontSize = 11.sp
            )
            Spacer(modifier = Modifier.height(QosTokens.Space4))
            Text(
                text = secondaryText,
                style = QosTokens.TileSubStyle,
                color = if (hasValue) statusSpec.foreground else QosTokens.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun QosHistoryFooter(
    lastRunTime: String?,
    serverLabel: String?,
    history: List<QosMetrics>,
    locale: Locale
) {
    val dlPoints = remember(history) { history.mapNotNull { it.downloadMbps } }
    val pingPoints = remember(history) { history.mapNotNull { it.pingMs } }
    val sparkValues = if (dlPoints.size >= 2) dlPoints else pingPoints
    val isDlSpark = dlPoints.size >= 2
    val sparkColor = if (isDlSpark) QosTokens.GoodFg else QosTokens.AccentCyan
    val sparkUnit = stringResource(if (isDlSpark) R.string.map_unit_mbps else R.string.map_unit_ms)

    Surface(
        color = QosTokens.TileBg,
        shape = QosTokens.TileShape,
        border = BorderStroke(1.dp, QosTokens.TileBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(horizontal = QosTokens.Space10, vertical = QosTokens.Space8),
            verticalArrangement = Arrangement.spacedBy(QosTokens.Space6)
        ) {
            if (lastRunTime != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(QosTokens.Space4)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Schedule,
                            contentDescription = null,
                            tint = QosTokens.TextMuted,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = stringResource(R.string.qos_last_run_fmt, lastRunTime),
                            style = QosTokens.TileSubStyle,
                            color = QosTokens.TextSecondary
                        )
                    }
                    if (!serverLabel.isNullOrBlank()) {
                        Text(
                            text = serverLabel,
                            style = QosTokens.TileSubStyle,
                            color = QosTokens.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            if (sparkValues.size >= 2) {
                val minVal = sparkValues.min()
                val maxVal = sparkValues.max()
                val sparkTitle = stringResource(
                    if (isDlSpark) R.string.qos_sparkline_dl_title else R.string.qos_sparkline_ping_title,
                    sparkValues.size
                )
                val rangeLabel = "${formatLocaleDecimal(minVal, 1, locale)}–${formatLocaleDecimal(maxVal, 1, locale)} $sparkUnit"
                val sparkA11y = "$sparkTitle: $rangeLabel"

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) { contentDescription = sparkA11y },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(QosTokens.Space8)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = sparkTitle,
                            style = QosTokens.TileLabelStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = rangeLabel,
                            style = QosTokens.TileSubStyle,
                            color = sparkColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    QosSparklineChart(
                        values = sparkValues,
                        lineColor = sparkColor,
                        modifier = Modifier
                            .width(120.dp)
                            .height(28.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun QosSparklineChart(
    values: List<Double>,
    lineColor: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        if (values.size < 2) return@Canvas
        val minV = values.min()
        val maxV = values.max()
        val span = (maxV - minV).takeIf { it > 0.0001 } ?: 1.0
        val padY = 3.dp.toPx()
        val usableH = (size.height - padY * 2).coerceAtLeast(1f)
        val stepX = size.width / (values.size - 1).coerceAtLeast(1)

        val path = Path()
        values.forEachIndexed { idx, v ->
            val x = idx * stepX
            val normalized = ((v - minV) / span).toFloat().coerceIn(0f, 1f)
            val y = size.height - padY - (normalized * usableH)
            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        val lastNorm = ((values.last() - minV) / span).toFloat().coerceIn(0f, 1f)
        val lastY = size.height - padY - (lastNorm * usableH)
        drawCircle(
            color = lineColor,
            radius = 3.dp.toPx(),
            center = Offset(size.width, lastY)
        )
    }
}

@Composable
private fun QosSessionDataCapSection(
    progress: QosDataCapProgress,
    locale: Locale
) {
    val barColor = when (progress.level) {
        QosDataCapLevel.REACHED -> QosTokens.PoorFg
        QosDataCapLevel.WARNING -> QosTokens.FairFg
        QosDataCapLevel.NORMAL -> QosTokens.AccentCyan
    }
    val labelRes = when (progress.level) {
        QosDataCapLevel.REACHED -> R.string.qos_cap_reached_label
        QosDataCapLevel.WARNING -> R.string.qos_cap_near_label
        QosDataCapLevel.NORMAL -> R.string.qos_cap_session_label
    }
    val usedFormatted = formatLocaleDecimal(progress.usedMb, decimals = 1, locale = locale)
    val usageSummary = stringResource(R.string.qos_cap_usage_fmt, usedFormatted, progress.capMb, progress.percent)
    val sectionA11y = "${stringResource(labelRes)}, $usageSummary"

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { contentDescription = sectionA11y },
        verticalArrangement = Arrangement.spacedBy(QosTokens.Space6)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(QosTokens.Space4),
                modifier = Modifier.weight(1f)
            ) {
                if (progress.level != QosDataCapLevel.NORMAL) {
                    Icon(
                        imageVector = if (progress.level == QosDataCapLevel.REACHED) Icons.Filled.Error else Icons.Filled.Warning,
                        contentDescription = null,
                        tint = barColor,
                        modifier = Modifier.size(14.dp)
                    )
                }
                Text(
                    text = stringResource(labelRes),
                    style = QosTokens.TileSubStyle,
                    color = if (progress.level == QosDataCapLevel.NORMAL) QosTokens.TextSecondary else barColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(QosTokens.Space8))
            Text(
                text = usageSummary,
                style = QosTokens.BadgeStyle,
                color = QosTokens.TextPrimary,
                maxLines = 1,
                softWrap = false
            )
        }

        // Custom left-anchored progress track (never draws Material3's stray right-hand stop indicator dot at 0%)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(QosTokens.TrackShape)
                .background(QosTokens.TrackBg)
        ) {
            if (progress.fraction > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.fraction.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .clip(QosTokens.TrackShape)
                        .background(barColor)
                )
            }
        }

        if (progress.level == QosDataCapLevel.WARNING) {
            Text(
                text = stringResource(R.string.qos_cap_near_hint),
                style = QosTokens.TileSubStyle,
                color = QosTokens.FairFg
            )
        }
    }
}
