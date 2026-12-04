package com.drivetest.lte5g.ui.analytics

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.drivetest.lte5g.R
import com.drivetest.lte5g.data.analytics.ProblemSeverity
import com.drivetest.lte5g.ui.theme.TelemetryCardBg
import com.drivetest.lte5g.ui.theme.TelemetryCardStroke
import com.drivetest.lte5g.ui.theme.TelemetryCyan
import com.drivetest.lte5g.ui.theme.TelemetryDarkBg

/**
 * Shared visual tokens for the RF Analytics & AI Diagnostics screen.
 * Follows an 8dp spacing rhythm, 48dp minimum touch targets, and WCAG AA >= 4.5:1
 * contrast ratios against dark telemetry surfaces.
 */
object AnalyticsTokens {
    // 8dp Spacing Scale (with 4dp micro-step)
    val Space4 = 4.dp
    val Space8 = 8.dp
    val Space12 = 12.dp
    val Space16 = 16.dp
    val Space24 = 24.dp
    val MinTouchTarget = 48.dp
    val SeverityAccentBarWidth = 4.dp

    // Shapes
    val CardShape = RoundedCornerShape(12.dp)
    val InsetShape = RoundedCornerShape(8.dp)
    val ChipShape = RoundedCornerShape(8.dp)
    val BadgeShape = RoundedCornerShape(6.dp)

    // Surfaces (preserving existing dark telemetry theme)
    val ScreenBg = TelemetryDarkBg
    val TopBarBg = Color(0xFF0E1626)
    val CardBg = TelemetryCardBg
    val CardBorder = TelemetryCardStroke
    val SurfaceInset = Color(0xFF0B1220)
    val SurfaceInsetBorder = Color(0xFF1E293B)
    val SurfaceElevated = Color(0xFF1E293B)
    val ChipSelectedBg = Color(0xFF1E3A8A)
    val ChipSelectedBorder = Color(0xFF3B82F6)
    val ChipUnselectedBg = Color(0xFF0F172A)
    val ChipUnselectedBorder = Color(0xFF334155)
    val SkeletonBase = Color(0xFF1E293B)
    val SkeletonHighlight = Color(0xFF334155)

    // WCAG AA >= 4.5:1 Text Colors on CardBg (#131C2E) & SurfaceInset (#0B1220)
    val TextPrimary = Color(0xFFF8FAFC)       // ~16.5:1
    val TextSecondary = Color(0xFFCBD5E1)     // ~11.4:1
    val TextMuted = Color(0xFF94A3B8)         // ~6.1:1
    val AccentCyan = Color(0xFF22D3EE)        // ~10.4:1 on #131C2E
    val AccentCyanSolid = TelemetryCyan
    val AccentBlueText = Color(0xFF93C5FD)    // ~10.2:1 on #1E3A8A
    val AccentGreen = Color(0xFF34D399)       // ~9.9:1 on #131C2E
    val ActionPrimaryBg = Color(0xFF0284C7)
    val ActionAiBg = Color(0xFF2563EB)

    // Typography with controlled line heights to prevent vertical whitespace bloat & orphan wraps
    val ScreenTitleStyle = TextStyle(
        fontSize = 17.sp,
        lineHeight = 22.sp,
        fontWeight = FontWeight.Bold,
        color = TextPrimary
    )
    val SectionTitleStyle = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Bold,
        color = TextPrimary
    )
    val CardTitleStyle = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Bold,
        color = TextPrimary
    )
    val BodyStyle = TextStyle(
        fontSize = 13.sp,
        lineHeight = 18.sp,
        fontWeight = FontWeight.Normal,
        color = TextSecondary
    )
    val LabelStyle = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        color = TextMuted
    )
    val MetricMonoStyle = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.SemiBold,
        fontFamily = FontFamily.Monospace,
        color = AccentCyan
    )
    val BadgeStyle = TextStyle(
        fontSize = 11.sp,
        lineHeight = 14.sp,
        fontWeight = FontWeight.Bold
    )
}

@Immutable
data class SeverityVisualSpec(
    val accentBarColor: Color,
    val badgeContainerColor: Color,
    val badgeBorderColor: Color,
    val badgeTextColor: Color,
    val icon: ImageVector,
    val labelResId: Int
)

fun severityVisualSpec(severity: ProblemSeverity): SeverityVisualSpec = when (severity) {
    ProblemSeverity.HIGH -> SeverityVisualSpec(
        accentBarColor = Color(0xFFEF4444),
        badgeContainerColor = Color(0x38EF4444),
        badgeBorderColor = Color(0x88EF4444),
        badgeTextColor = Color(0xFFFCA5A5),
        icon = Icons.Filled.Error,
        labelResId = R.string.analytics_severity_critical
    )
    ProblemSeverity.MEDIUM -> SeverityVisualSpec(
        accentBarColor = Color(0xFFF97316),
        badgeContainerColor = Color(0x38F97316),
        badgeBorderColor = Color(0x88F97316),
        badgeTextColor = Color(0xFFFDBA74),
        icon = Icons.Filled.Warning,
        labelResId = R.string.analytics_severity_warning
    )
    ProblemSeverity.LOW -> SeverityVisualSpec(
        accentBarColor = Color(0xFF38BDF8),
        badgeContainerColor = Color(0x3338BDF8),
        badgeBorderColor = Color(0x8038BDF8),
        badgeTextColor = Color(0xFFBAE6FD),
        icon = Icons.Filled.Info,
        labelResId = R.string.analytics_severity_info
    )
}

fun routeScoreColor(score: Int): Color = when {
    score >= 85 -> Color(0xFF34D399)
    score >= 70 -> Color(0xFF4ADE80)
    score >= 50 -> Color(0xFFFACC15)
    else -> Color(0xFFF87171)
}
