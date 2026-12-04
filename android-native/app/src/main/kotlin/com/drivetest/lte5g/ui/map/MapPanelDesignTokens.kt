package com.drivetest.lte5g.ui.map

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.GpsNotFixed
import androidx.compose.material.icons.filled.GpsOff
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivetest.lte5g.R
import com.drivetest.lte5g.ui.theme.SignalTier1
import com.drivetest.lte5g.ui.theme.SignalTier2
import com.drivetest.lte5g.ui.theme.SignalTier3
import com.drivetest.lte5g.ui.theme.SignalTier4
import com.drivetest.lte5g.ui.theme.SignalTier5
import com.drivetest.lte5g.ui.theme.SpeedTier1
import com.drivetest.lte5g.ui.theme.SpeedTier2
import com.drivetest.lte5g.ui.theme.SpeedTier3
import com.drivetest.lte5g.ui.theme.SpeedTier4
import com.drivetest.lte5g.ui.theme.SpeedTier5
import com.drivetest.lte5g.ui.theme.TechLte
import com.drivetest.lte5g.ui.theme.TechNrNsa
import com.drivetest.lte5g.ui.theme.TechNrSa
import com.drivetest.lte5g.ui.theme.TechUnknown
import com.drivetest.lte5g.ui.theme.TelemetryCardBg
import com.drivetest.lte5g.ui.theme.TelemetryCardStroke
import com.drivetest.lte5g.ui.theme.TelemetryDarkBg

/**
 * Centralized theme tokens for the Route Map live recording bottom sheet.
 * Preserves the app's dark telemetry theme while guaranteeing WCAG AA (>= 4.5:1)
 * contrast, 48dp minimum touch targets, and tabular numerals (`tnum`) to eliminate
 * horizontal jitter during 1 Hz telemetry updates.
 */
object MapPanelTokens {
    // Spacing rhythm
    val Space2 = 2.dp
    val Space4 = 4.dp
    val Space6 = 6.dp
    val Space8 = 8.dp
    val Space10 = 10.dp
    val Space12 = 12.dp
    val Space16 = 16.dp
    val MinTouchTarget = 48.dp

    // Sheet geometry constraints
    const val MAX_SHEET_HEIGHT_FRACTION = 0.35f
    const val HALF_SHEET_HEIGHT_FRACTION = 0.27f
    val DragHandleWidth = 36.dp
    val DragHandleHeight = 4.dp
    val MaxLandscapeSheetWidth = 600.dp

    // Shapes
    val SheetShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    val CardShape = RoundedCornerShape(10.dp)
    val ChipShape = RoundedCornerShape(10.dp)
    val BadgeShape = RoundedCornerShape(6.dp)
    val ButtonShape = RoundedCornerShape(12.dp)
    val HandleShape = RoundedCornerShape(999.dp)

    // Surfaces (dark telemetry theme)
    val SheetBg = TelemetryDarkBg.copy(alpha = 0.96f)
    val SheetSolidBg = TelemetryDarkBg
    val SheetBorder = TelemetryCardStroke
    val CardBg = TelemetryCardBg
    val CardInsetBg = Color(0xFF0E1729)
    val CardBorder = Color(0xFF23334F)
    val DragHandleColor = Color(0xFF64748B)

    // Chip colors
    val ChipSelectedBg = Color(0xFF1E3A8A)
    val ChipSelectedBorder = Color(0xFF38BDF8)
    val ChipSelectedText = Color(0xFFF8FAFC)
    val ChipUnselectedBg = Color(0xFF0F172A)
    val ChipUnselectedBorder = Color(0xFF334155)
    val ChipUnselectedText = Color(0xFFCBD5E1)

    // Text colors (all >= 4.5:1 on #0B101B and #131C2E)
    val TextPrimary = Color(0xFFF8FAFC)      // ~17.5:1
    val TextSecondary = Color(0xFFCBD5E1)    // ~12.0:1
    val TextMuted = Color(0xFF94A3B8)        // ~6.4:1
    val AccentCyan = Color(0xFF67E8F9)       // ~13.0:1
    val AccentBlue = Color(0xFF93C5FD)       // ~10.2:1

    // Status badges & action buttons (all button label contrasts >= 4.5:1 with #FFFFFF)
    val LiveBadgeBg = Color(0xFF991B1B)      // 8.5:1 with white
    val LiveBadgeBorder = Color(0xFFEF4444)
    val PausedBadgeBg = Color(0xFF92400E)    // 6.7:1 with white
    val PausedBadgeBorder = Color(0xFFF59E0B)
    val SavedBadgeBg = Color(0xFF1E293B)
    val SavedBadgeBorder = Color(0xFF475569)

    val ActionStartBg = Color(0xFF15803D)    // 5.1:1 with white
    val ActionStopBg = Color(0xFFB91C1C)     // 6.5:1 with white
    val ActionPauseBg = Color(0xFF1E293B)
    val ActionPauseBorder = Color(0xFF475569)
    val ActionMarkerBg = Color(0xFF1D4ED8)   // 6.7:1 with white

    // Field alert banner colors
    val AlertSwapBg = Color(0xFF450A0A)
    val AlertSwapAccent = Color(0xFFFCA5A5)
    val AlertOvershootBg = Color(0xFF431407)
    val AlertOvershootAccent = Color(0xFFFDBA74)

    // Severity foreground & pill colors (all text colors >= 6.5:1 on dark surfaces)
    val SeverityGoodFg = Color(0xFF34D399)
    val SeverityGoodBg = Color(0x2B10B981)
    val SeverityGoodBorder = Color(0x8010B981)

    val SeverityFairFg = Color(0xFFFBBF24)
    val SeverityFairBg = Color(0x2BF59E0B)
    val SeverityFairBorder = Color(0x80F59E0B)

    val SeverityPoorFg = Color(0xFFF87171)
    val SeverityPoorBg = Color(0x2BEF4444)
    val SeverityPoorBorder = Color(0x80EF4444)

    val SeverityUnknownFg = Color(0xFFCBD5E1)
    val SeverityUnknownBg = Color(0x2664748B)
    val SeverityUnknownBorder = Color(0x6664748B)

    // Typography (tabular numerals on all dynamic metrics)
    val HeaderTitleStyle = TextStyle(
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Bold,
        color = TextPrimary
    )
    val HeaderSubtitleStyle = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Medium,
        color = TextMuted,
        fontFeatureSettings = "tnum"
    )
    val SpeedSlotValueStyle = TextStyle(
        fontSize = 18.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.ExtraBold,
        color = AccentCyan,
        fontFeatureSettings = "tnum"
    )
    val SpeedSlotUnitStyle = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = TextSecondary
    )
    val HeroMetricValueStyle = TextStyle(
        fontSize = 21.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.ExtraBold,
        fontFeatureSettings = "tnum"
    )
    val HeroMetricUnitStyle = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = TextSecondary
    )
    val StatCardLabelStyle = TextStyle(
        fontSize = 10.sp,
        lineHeight = 13.sp,
        fontWeight = FontWeight.Bold,
        color = TextMuted,
        letterSpacing = 0.4.sp
    )
    val StatCardValueStyle = TextStyle(
        fontSize = 14.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Bold,
        color = TextPrimary,
        fontFeatureSettings = "tnum"
    )
    val ChipTextStyle = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold
    )
    val LegendTextStyle = TextStyle(
        fontSize = 10.sp,
        lineHeight = 13.sp,
        fontWeight = FontWeight.Medium,
        color = TextSecondary,
        fontFeatureSettings = "tnum"
    )
    val BadgeTextStyle = TextStyle(
        fontSize = 10.sp,
        lineHeight = 13.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.3.sp
    )
}

@Immutable
data class SignalSeverityVisualSpec(
    val foreground: Color,
    val container: Color,
    val border: Color,
    val icon: ImageVector,
    val labelResId: Int
)

fun signalSeverityVisualSpec(severity: SignalSeverity): SignalSeverityVisualSpec = when (severity) {
    SignalSeverity.GOOD -> SignalSeverityVisualSpec(
        foreground = MapPanelTokens.SeverityGoodFg,
        container = MapPanelTokens.SeverityGoodBg,
        border = MapPanelTokens.SeverityGoodBorder,
        icon = Icons.Filled.CheckCircle,
        labelResId = R.string.map_severity_good
    )
    SignalSeverity.FAIR -> SignalSeverityVisualSpec(
        foreground = MapPanelTokens.SeverityFairFg,
        container = MapPanelTokens.SeverityFairBg,
        border = MapPanelTokens.SeverityFairBorder,
        icon = Icons.Filled.Warning,
        labelResId = R.string.map_severity_fair
    )
    SignalSeverity.POOR -> SignalSeverityVisualSpec(
        foreground = MapPanelTokens.SeverityPoorFg,
        container = MapPanelTokens.SeverityPoorBg,
        border = MapPanelTokens.SeverityPoorBorder,
        icon = Icons.Filled.Error,
        labelResId = R.string.map_severity_poor
    )
    SignalSeverity.BAD -> SignalSeverityVisualSpec(
        foreground = MapPanelTokens.SeverityPoorFg,
        container = MapPanelTokens.SeverityPoorBg,
        border = MapPanelTokens.SeverityPoorBorder,
        icon = Icons.Filled.Error,
        labelResId = R.string.map_severity_bad
    )
    SignalSeverity.UNKNOWN -> SignalSeverityVisualSpec(
        foreground = MapPanelTokens.SeverityUnknownFg,
        container = MapPanelTokens.SeverityUnknownBg,
        border = MapPanelTokens.SeverityUnknownBorder,
        icon = Icons.Filled.RemoveCircleOutline,
        labelResId = R.string.map_severity_na
    )
}

@Immutable
data class GpsStatusVisualSpec(
    val foreground: Color,
    val container: Color,
    val border: Color,
    val icon: ImageVector,
    val labelResId: Int
)

fun gpsStatusVisualSpec(status: GpsFixStatus): GpsStatusVisualSpec = when (status) {
    GpsFixStatus.LOCKED -> GpsStatusVisualSpec(
        foreground = MapPanelTokens.SeverityGoodFg,
        container = MapPanelTokens.SeverityGoodBg,
        border = MapPanelTokens.SeverityGoodBorder,
        icon = Icons.Filled.GpsFixed,
        labelResId = R.string.map_gps_ok
    )
    GpsFixStatus.WEAK -> GpsStatusVisualSpec(
        foreground = MapPanelTokens.SeverityFairFg,
        container = MapPanelTokens.SeverityFairBg,
        border = MapPanelTokens.SeverityFairBorder,
        icon = Icons.Filled.GpsNotFixed,
        labelResId = R.string.map_gps_weak
    )
    GpsFixStatus.NO_FIX -> GpsStatusVisualSpec(
        foreground = MapPanelTokens.SeverityPoorFg,
        container = MapPanelTokens.SeverityPoorBg,
        border = MapPanelTokens.SeverityPoorBorder,
        icon = Icons.Filled.GpsOff,
        labelResId = R.string.map_gps_waiting
    )
    GpsFixStatus.NO_PERMISSION -> GpsStatusVisualSpec(
        foreground = MapPanelTokens.SeverityPoorFg,
        container = MapPanelTokens.SeverityPoorBg,
        border = MapPanelTokens.SeverityPoorBorder,
        icon = Icons.Filled.GpsOff,
        labelResId = R.string.map_gps_denied
    )
}

/** Shared quality tier (1..5) color resolver used by both map polylines and chip legend. */
fun qualityColorFor(key: Int): Color = when (key) {
    1 -> SignalTier1
    2 -> SignalTier2
    3 -> SignalTier3
    4 -> SignalTier4
    else -> SignalTier5
}

/** Shared color resolver matching route line colors on the map and the inline metric legend. */
fun routeColorFor(mode: RouteColorMode, key: Int): Color = when (mode) {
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

/** Localized short label resource for each [RouteColorMode] selector chip. */
fun routeModeChipLabelRes(mode: RouteColorMode): Int = when (mode) {
    RouteColorMode.RSRP -> R.string.map_mode_rsrp
    RouteColorMode.RSRQ -> R.string.map_mode_rsrq
    RouteColorMode.SINR -> R.string.map_mode_sinr
    RouteColorMode.TECHNOLOGY -> R.string.map_mode_tech
    RouteColorMode.SPEED -> R.string.map_mode_speed
    RouteColorMode.THROUGHPUT -> R.string.map_mode_throughput
    RouteColorMode.LATENCY -> R.string.map_mode_latency
}

/** Localized compact legend entries matching [routeColorFor] keys for the selected mode. */
fun compactLegendLabelRes(mode: RouteColorMode, key: Int): Int = when (mode) {
    RouteColorMode.RSRP -> when (key) {
        1 -> R.string.map_legend_rsrp_1
        2 -> R.string.map_legend_rsrp_2
        3 -> R.string.map_legend_rsrp_3
        4 -> R.string.map_legend_rsrp_4
        else -> R.string.map_legend_rsrp_5
    }
    RouteColorMode.RSRQ -> when (key) {
        1 -> R.string.map_legend_rsrq_1
        2 -> R.string.map_legend_rsrq_2
        3 -> R.string.map_legend_rsrq_3
        else -> R.string.map_legend_rsrq_5
    }
    RouteColorMode.SINR -> when (key) {
        1 -> R.string.map_legend_sinr_1
        2 -> R.string.map_legend_sinr_2
        3 -> R.string.map_legend_sinr_3
        4 -> R.string.map_legend_sinr_4
        else -> R.string.map_legend_sinr_5
    }
    RouteColorMode.TECHNOLOGY -> when (key) {
        1 -> R.string.map_rat_nr_sa
        2 -> R.string.map_rat_nr_nsa
        3 -> R.string.map_rat_lte
        else -> R.string.map_rat_unknown
    }
    RouteColorMode.SPEED -> when (key) {
        1 -> R.string.map_legend_speed_1
        2 -> R.string.map_legend_speed_2
        3 -> R.string.map_legend_speed_3
        4 -> R.string.map_legend_speed_4
        else -> R.string.map_legend_speed_5
    }
    RouteColorMode.THROUGHPUT -> when (key) {
        1 -> R.string.map_legend_dl_1
        2 -> R.string.map_legend_dl_2
        3 -> R.string.map_legend_dl_3
        4 -> R.string.map_legend_dl_4
        else -> R.string.map_legend_dl_5
    }
    RouteColorMode.LATENCY -> when (key) {
        1 -> R.string.map_legend_ping_1
        2 -> R.string.map_legend_ping_2
        3 -> R.string.map_legend_ping_3
        4 -> R.string.map_legend_ping_4
        else -> R.string.map_legend_ping_5
    }
}

val NetworkStatusIcon: ImageVector = Icons.Filled.CellTower
