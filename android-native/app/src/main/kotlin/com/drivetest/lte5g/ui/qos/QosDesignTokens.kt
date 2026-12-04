package com.drivetest.lte5g.ui.qos

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivetest.lte5g.R
import com.drivetest.lte5g.qos.ActiveQosEngine
import com.drivetest.lte5g.ui.theme.TelemetryCardBg
import com.drivetest.lte5g.ui.theme.TelemetryCardStroke
import com.drivetest.lte5g.ui.theme.TelemetryDarkBg
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Shared design tokens for Active QoS Dashboard & Settings UI.
 * Preserves the existing dark telemetry theme with WCAG AA >= 4.5:1 contrast,
 * 48dp minimum touch targets, and tabular numerals (`tnum`).
 */
object QosTokens {
    val Space4 = 4.dp
    val Space6 = 6.dp
    val Space8 = 8.dp
    val Space10 = 10.dp
    val Space12 = 12.dp
    val Space14 = 14.dp
    val Space16 = 16.dp
    val MinTouchTarget = 48.dp

    val CardShape = RoundedCornerShape(14.dp)
    val TileShape = RoundedCornerShape(10.dp)
    val SegmentShape = RoundedCornerShape(10.dp)
    val BadgeShape = RoundedCornerShape(6.dp)
    val ButtonShape = RoundedCornerShape(10.dp)
    val TrackShape = RoundedCornerShape(999.dp)

    // Dark telemetry surfaces
    val CardBg = TelemetryCardBg
    val CardBorder = TelemetryCardStroke
    val TileBg = Color(0xFF0E1729)
    val TileBorder = Color(0xFF22324D)
    val TrackBg = Color(0xFF1E293B)
    val InputBg = TelemetryDarkBg

    // Segmented button palette
    val SegmentSelectedBg = Color(0xFF1E3A8A)
    val SegmentSelectedBorder = Color(0xFF38BDF8)
    val SegmentSelectedFg = Color(0xFFF8FAFC)
    val SegmentUnselectedBg = Color(0xFF0F172A)
    val SegmentUnselectedBorder = Color(0xFF334155)
    val SegmentUnselectedFg = Color(0xFFCBD5E1)

    // WCAG AA >= 4.5:1 foreground colors on #0E1729 / #131C2E
    val TextPrimary = Color(0xFFF8FAFC)      // ~17.0:1
    val TextSecondary = Color(0xFFCBD5E1)    // ~11.8:1
    val TextMuted = Color(0xFF94A3B8)        // ~6.2:1
    val TextPlaceholder = Color(0xFF64748B)  // clearly dimmed hint (not mistaken for value)
    val AccentCyan = Color(0xFF67E8F9)       // ~13.0:1
    val AccentBlue = Color(0xFF93C5FD)       // ~10.2:1

    // Button fills (>= 4.5:1 with white text)
    val ActionPrimaryBg = Color(0xFF0369A1)  // 5.9:1 with white
    val ActionDisabledBg = Color(0xFF1E293B)
    val ActionDisabledFg = Color(0xFF94A3B8)

    // Semantic status colors (all foregrounds >= 6.5:1 on dark surfaces)
    val GoodFg = Color(0xFF34D399)
    val GoodBg = Color(0x2B10B981)
    val GoodBorder = Color(0x8010B981)

    val FairFg = Color(0xFFFBBF24)
    val FairBg = Color(0x2BF59E0B)
    val FairBorder = Color(0x80F59E0B)

    val PoorFg = Color(0xFFF87171)
    val PoorBg = Color(0x2BEF4444)
    val PoorBorder = Color(0x80EF4444)

    val NeutralFg = Color(0xFFCBD5E1)
    val NeutralBg = Color(0x2664748B)
    val NeutralBorder = Color(0x6664748B)

    // Typography
    val CardTitleStyle = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Bold,
        color = TextPrimary,
        letterSpacing = 0.3.sp
    )
    val SectionLabelStyle = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        color = TextSecondary
    )
    val BodyStyle = TextStyle(
        fontSize = 12.sp,
        lineHeight = 17.sp,
        fontWeight = FontWeight.Normal,
        color = TextMuted
    )
    val TileLabelStyle = TextStyle(
        fontSize = 10.sp,
        lineHeight = 13.sp,
        fontWeight = FontWeight.Bold,
        color = TextMuted,
        letterSpacing = 0.3.sp
    )
    val TileValueStyle = TextStyle(
        fontSize = 16.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.ExtraBold,
        color = TextPrimary,
        fontFeatureSettings = "tnum"
    )
    val TileSubStyle = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        color = TextSecondary,
        fontFeatureSettings = "tnum"
    )
    val SegmentTextStyle = TextStyle(
        fontSize = 12.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum"
    )
    val BadgeStyle = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.SemiBold,
        fontFeatureSettings = "tnum"
    )
}

enum class QosMetricStatus {
    GOOD,
    FAIR,
    POOR,
    NONE
}

enum class QosDataCapLevel {
    NORMAL,
    WARNING,
    REACHED
}

@Immutable
data class QosDataCapProgress(
    val usedMb: Double,
    val capMb: Int,
    val fraction: Float,
    val percent: Int,
    val level: QosDataCapLevel
)

@Immutable
data class QosStatusVisualSpec(
    val foreground: Color,
    val container: Color,
    val border: Color,
    val icon: ImageVector,
    val labelResId: Int
)

fun evaluateDlStatus(dlMbps: Double?): QosMetricStatus = when {
    dlMbps == null || dlMbps.isNaN() -> QosMetricStatus.NONE
    dlMbps >= 50.0 -> QosMetricStatus.GOOD
    dlMbps >= 15.0 -> QosMetricStatus.FAIR
    else -> QosMetricStatus.POOR
}

fun evaluateUlStatus(ulMbps: Double?): QosMetricStatus = when {
    ulMbps == null || ulMbps.isNaN() -> QosMetricStatus.NONE
    ulMbps >= 20.0 -> QosMetricStatus.GOOD
    ulMbps >= 5.0 -> QosMetricStatus.FAIR
    else -> QosMetricStatus.POOR
}

fun evaluatePingStatus(pingMs: Double?): QosMetricStatus = when {
    pingMs == null || pingMs.isNaN() -> QosMetricStatus.NONE
    pingMs <= 30.0 -> QosMetricStatus.GOOD
    pingMs <= 80.0 -> QosMetricStatus.FAIR
    else -> QosMetricStatus.POOR
}

/**
 * Computes normalized data-cap progress starting cleanly at 0.0 (0%) on the left,
 * warning at >= 80% before auto-switching to Ping-Only at 100%.
 */
fun evaluateDataCapProgress(usedBytes: Long, capMb: Int, capReachedFlag: Boolean = false): QosDataCapProgress {
    val safeCapMb = capMb.coerceAtLeast(1)
    val safeBytes = usedBytes.coerceAtLeast(0L)
    val usedMb = safeBytes.toDouble() / ActiveQosEngine.BYTES_PER_MB.toDouble()
    val rawRatio = (usedMb / safeCapMb.toDouble()).coerceIn(0.0, 1.0)
    val fraction = if (safeBytes == 0L) 0f else rawRatio.toFloat()
    val percent = if (capReachedFlag) 100 else (rawRatio * 100.0).roundToInt().coerceIn(0, 100)
    val level = when {
        capReachedFlag || percent >= 100 -> QosDataCapLevel.REACHED
        percent >= 80 -> QosDataCapLevel.WARNING
        else -> QosDataCapLevel.NORMAL
    }
    return QosDataCapProgress(
        usedMb = usedMb,
        capMb = safeCapMb,
        fraction = if (capReachedFlag) 1f else fraction,
        percent = percent,
        level = level
    )
}

/** True when the trimmed/normalized URL input differs from the persisted custom QoS URL. */
fun hasUnsavedQosUrlChanges(inputRaw: String, persistedCustomUrl: String): Boolean {
    val normalizedInput = ActiveQosEngine.normalizeInputUrl(inputRaw)
    val normalizedPersisted = ActiveQosEngine.normalizeInputUrl(persistedCustomUrl)
    if (normalizedInput == normalizedPersisted) return false
    val resolvedInput = ActiveQosEngine.validateBaseUrl(normalizedInput)
    if (resolvedInput is com.drivetest.lte5g.qos.QosUrlValidationResult.Valid &&
        resolvedInput.normalizedUrl == normalizedPersisted
    ) {
        return false
    }
    return true
}

/** Formats a QoS measurement timestamp as `HH:mm:ss` using the active locale. */
fun formatQosTimestamp(measuredAtMs: Long?, locale: Locale = Locale.getDefault()): String? {
    val ts = measuredAtMs?.takeIf { it > 0L } ?: return null
    return SimpleDateFormat("HH:mm:ss", locale).format(Date(ts))
}

fun qosStatusVisualSpec(status: QosMetricStatus): QosStatusVisualSpec = when (status) {
    QosMetricStatus.GOOD -> QosStatusVisualSpec(
        foreground = QosTokens.GoodFg,
        container = QosTokens.GoodBg,
        border = QosTokens.GoodBorder,
        icon = Icons.Filled.CheckCircle,
        labelResId = R.string.qos_status_good
    )
    QosMetricStatus.FAIR -> QosStatusVisualSpec(
        foreground = QosTokens.FairFg,
        container = QosTokens.FairBg,
        border = QosTokens.FairBorder,
        icon = Icons.Filled.Warning,
        labelResId = R.string.qos_status_fair
    )
    QosMetricStatus.POOR -> QosStatusVisualSpec(
        foreground = QosTokens.PoorFg,
        container = QosTokens.PoorBg,
        border = QosTokens.PoorBorder,
        icon = Icons.Filled.Error,
        labelResId = R.string.qos_status_poor
    )
    QosMetricStatus.NONE -> QosStatusVisualSpec(
        foreground = QosTokens.NeutralFg,
        container = QosTokens.NeutralBg,
        border = QosTokens.NeutralBorder,
        icon = Icons.Filled.RemoveCircleOutline,
        labelResId = R.string.qos_status_idle
    )
}

/** Single-line auto-sizing text that shrinks gracefully at up to 200% font scale without wrapping. */
@Composable
fun QosAutoSizeSingleLineText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    minFontSize: TextUnit = 10.sp,
    textAlign: TextAlign = TextAlign.Start
) {
    val maxSize = if (style.fontSize != TextUnit.Unspecified) style.fontSize else 14.sp
    val effectiveMin = if (minFontSize.value < maxSize.value) minFontSize else maxSize
    BasicText(
        text = text,
        modifier = modifier,
        style = style.copy(color = color, textAlign = textAlign),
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

@Immutable
data class SegmentedOption<T>(
    val value: T,
    val label: String,
    val contentDescription: String? = null
)

/**
 * Equal-width, equal-height segmented option selector with >= 48dp touch targets,
 * non-color-only checkmark selected indicator, and automatic 2-column wrapping on narrow
 * or high-font-scale viewports so labels like `"Ping+DL/UL"` or `"10/5 MB"` never truncate or wrap.
 */
@Composable
fun <T> QosSegmentedOptionGroup(
    title: String,
    options: List<SegmentedOption<T>>,
    selectedValue: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    maxColumnsPerRow: Int = options.size
) {
    val density = LocalDensity.current
    val containerWidthDp = with(density) { LocalWindowInfo.current.containerSize.width.toDp().value }
    val fontScale = density.fontScale
    val columnsPerRow = when {
        options.size >= 4 && (containerWidthDp < 380f || fontScale >= 1.25f) -> 2
        options.size == 3 && (containerWidthDp < 340f || fontScale >= 1.45f) -> 2
        else -> maxColumnsPerRow.coerceIn(1, options.size.coerceAtLeast(1))
    }
    val rows = options.chunked(columnsPerRow)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(QosTokens.Space6)
    ) {
        Text(
            text = title,
            style = QosTokens.SectionLabelStyle
        )
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(QosTokens.Space6)
            ) {
                rowItems.forEach { option ->
                    val isSelected = option.value == selectedValue
                    val a11yText = option.contentDescription ?: stringResource(
                        if (isSelected) R.string.qos_a11y_option_selected else R.string.qos_a11y_option_unselected,
                        title,
                        option.label
                    )
                    QosSegmentButton(
                        label = option.label,
                        selected = isSelected,
                        a11yDescription = a11yText,
                        onClick = { onSelect(option.value) },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }
                // Fill remaining cells in an uneven last row so widths stay strictly equal
                repeat(columnsPerRow - rowItems.size) {
                    Box(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun QosSegmentButton(
    label: String,
    selected: Boolean,
    a11yDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (selected) QosTokens.SegmentSelectedBg else QosTokens.SegmentUnselectedBg
    val border = if (selected) QosTokens.SegmentSelectedBorder else QosTokens.SegmentUnselectedBorder
    val fg = if (selected) QosTokens.SegmentSelectedFg else QosTokens.SegmentUnselectedFg

    Surface(
        color = bg,
        shape = QosTokens.SegmentShape,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, border),
        modifier = modifier
            .heightIn(min = QosTokens.MinTouchTarget)
            .clip(QosTokens.SegmentShape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) {
                this.selected = selected
                contentDescription = a11yDescription
            }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = QosTokens.Space8, vertical = QosTokens.Space8)
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    tint = QosTokens.AccentCyan,
                    modifier = Modifier.size(14.dp)
                )
                Box(modifier = Modifier.size(QosTokens.Space4))
            }
            QosAutoSizeSingleLineText(
                text = label,
                style = QosTokens.SegmentTextStyle.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                ),
                color = fg,
                minFontSize = 10.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}
