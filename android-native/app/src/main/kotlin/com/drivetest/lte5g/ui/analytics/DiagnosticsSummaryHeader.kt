package com.drivetest.lte5g.ui.analytics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiagnosticsSummaryHeader(
    summary: DiagnosticsSummaryUiModel,
    selectedSeverity: SeverityFilter,
    selectedCategory: CategoryFilter,
    selectedSort: FindingsSortOption,
    onSeverityChange: (SeverityFilter) -> Unit,
    onCategoryChange: (CategoryFilter) -> Unit,
    onSortChange: (FindingsSortOption) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space12)
    ) {
        Text(
            text = stringResource(R.string.analytics_diagnostics_section_title),
            style = AnalyticsTokens.SectionTitleStyle
        )

        // Summary Overview Card: Total Findings, Worst SINR/RSRP, Critical / Warning / Info counts
        Card(
            colors = CardDefaults.cardColors(containerColor = AnalyticsTokens.CardBg),
            border = BorderStroke(1.dp, AnalyticsTokens.CardBorder),
            shape = AnalyticsTokens.CardShape,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(AnalyticsTokens.Space16),
                verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space12)
            ) {
                // Top row: Total Findings + Worst SINR / Worst RSRP
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space12),
                    verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
                ) {
                    SummaryMetricTile(
                        label = stringResource(R.string.analytics_summary_total_findings),
                        value = summary.totalFindings.toString(),
                        valueColor = AnalyticsTokens.TextPrimary,
                        modifier = Modifier.weight(1f, fill = true)
                    )
                    SummaryMetricTile(
                        label = stringResource(R.string.analytics_summary_worst_sinr),
                        value = summary.worstSinrDb?.let {
                            String.format(Locale.US, "%.1f dB", it)
                        } ?: stringResource(R.string.analytics_metric_na),
                        valueColor = if ((summary.worstSinrDb ?: 10.0) < 0.0) {
                            severityVisualSpec(ProblemSeverity.HIGH).badgeTextColor
                        } else {
                            AnalyticsTokens.AccentCyan
                        },
                        modifier = Modifier.weight(1f, fill = true)
                    )
                    SummaryMetricTile(
                        label = stringResource(R.string.analytics_summary_worst_rsrp),
                        value = summary.worstRsrpDbm?.let {
                            String.format(Locale.US, "%.0f dBm", it)
                        } ?: stringResource(R.string.analytics_metric_na),
                        valueColor = if ((summary.worstRsrpDbm ?: -70.0) < -100.0) {
                            severityVisualSpec(ProblemSeverity.MEDIUM).badgeTextColor
                        } else {
                            AnalyticsTokens.AccentCyan
                        },
                        modifier = Modifier.weight(1f, fill = true)
                    )
                }

                // Severity breakdown row (colorblind-safe: icon + label + count, acts as quick filter)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
                ) {
                    SeverityCountTile(
                        severity = ProblemSeverity.HIGH,
                        count = summary.criticalCount,
                        selected = selectedSeverity == SeverityFilter.CRITICAL,
                        onClick = {
                            onSeverityChange(
                                if (selectedSeverity == SeverityFilter.CRITICAL) SeverityFilter.ALL
                                else SeverityFilter.CRITICAL
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                    SeverityCountTile(
                        severity = ProblemSeverity.MEDIUM,
                        count = summary.warningCount,
                        selected = selectedSeverity == SeverityFilter.WARNING,
                        onClick = {
                            onSeverityChange(
                                if (selectedSeverity == SeverityFilter.WARNING) SeverityFilter.ALL
                                else SeverityFilter.WARNING
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                    SeverityCountTile(
                        severity = ProblemSeverity.LOW,
                        count = summary.infoCount,
                        selected = selectedSeverity == SeverityFilter.INFO,
                        onClick = {
                            onSeverityChange(
                                if (selectedSeverity == SeverityFilter.INFO) SeverityFilter.ALL
                                else SeverityFilter.INFO
                            )
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // Severity filter chips + Sort selector
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
            ) {
                AnalyticsFilterChip(
                    label = stringResource(R.string.analytics_filter_all, summary.totalFindings),
                    selected = selectedSeverity == SeverityFilter.ALL,
                    onClick = { onSeverityChange(SeverityFilter.ALL) }
                )
                AnalyticsFilterChip(
                    label = stringResource(R.string.analytics_filter_critical, summary.criticalCount),
                    selected = selectedSeverity == SeverityFilter.CRITICAL,
                    onClick = { onSeverityChange(SeverityFilter.CRITICAL) }
                )
                AnalyticsFilterChip(
                    label = stringResource(R.string.analytics_filter_warning, summary.warningCount),
                    selected = selectedSeverity == SeverityFilter.WARNING,
                    onClick = { onSeverityChange(SeverityFilter.WARNING) }
                )
                AnalyticsFilterChip(
                    label = stringResource(R.string.analytics_filter_info, summary.infoCount),
                    selected = selectedSeverity == SeverityFilter.INFO,
                    onClick = { onSeverityChange(SeverityFilter.INFO) }
                )
            }

            SortDropdownButton(
                selectedSort = selectedSort,
                onSortChange = onSortChange
            )
        }

        // Compact Category filter chips (Coverage / Interference / Handover)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
        ) {
            AnalyticsFilterChip(
                label = stringResource(R.string.analytics_category_all),
                selected = selectedCategory == CategoryFilter.ALL,
                onClick = { onCategoryChange(CategoryFilter.ALL) }
            )
            AnalyticsFilterChip(
                label = stringResource(R.string.analytics_category_coverage, summary.coverageCount),
                selected = selectedCategory == CategoryFilter.COVERAGE,
                onClick = { onCategoryChange(CategoryFilter.COVERAGE) }
            )
            AnalyticsFilterChip(
                label = stringResource(R.string.analytics_category_interference, summary.interferenceCount),
                selected = selectedCategory == CategoryFilter.INTERFERENCE,
                onClick = { onCategoryChange(CategoryFilter.INTERFERENCE) }
            )
            AnalyticsFilterChip(
                label = stringResource(R.string.analytics_category_handover, summary.handoverCount),
                selected = selectedCategory == CategoryFilter.HANDOVER,
                onClick = { onCategoryChange(CategoryFilter.HANDOVER) }
            )
        }
    }
}

@Composable
private fun SummaryMetricTile(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = AnalyticsTokens.SurfaceInset,
        shape = AnalyticsTokens.InsetShape,
        border = BorderStroke(1.dp, AnalyticsTokens.SurfaceInsetBorder),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = AnalyticsTokens.Space12, vertical = AnalyticsTokens.Space8),
            verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space4)
        ) {
            Text(
                text = label,
                style = AnalyticsTokens.LabelStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = valueColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun SeverityCountTile(
    severity: ProblemSeverity,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val spec = severityVisualSpec(severity)
    val label = stringResource(spec.labelResId)
    val tileCd = "$label: $count"

    Surface(
        color = if (selected) spec.badgeContainerColor else AnalyticsTokens.SurfaceInset,
        shape = AnalyticsTokens.InsetShape,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) spec.accentBarColor else AnalyticsTokens.SurfaceInsetBorder
        ),
        modifier = modifier
            .heightIn(min = AnalyticsTokens.MinTouchTarget)
            .semantics { contentDescription = tileCd }
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AnalyticsTokens.Space8, vertical = AnalyticsTokens.Space8),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space4)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space4)
            ) {
                Icon(
                    imageVector = spec.icon,
                    contentDescription = null,
                    tint = spec.badgeTextColor,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = count.toString(),
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = AnalyticsTokens.TextPrimary,
                    maxLines = 1,
                    softWrap = false
                )
            }
            Text(
                text = label,
                style = AnalyticsTokens.BadgeStyle,
                color = spec.badgeTextColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun AnalyticsFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = label,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = AnalyticsTokens.ChipSelectedBg,
            selectedLabelColor = AnalyticsTokens.AccentBlueText,
            containerColor = AnalyticsTokens.ChipUnselectedBg,
            labelColor = AnalyticsTokens.TextSecondary
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = AnalyticsTokens.ChipUnselectedBorder,
            selectedBorderColor = AnalyticsTokens.ChipSelectedBorder
        ),
        shape = AnalyticsTokens.ChipShape,
        modifier = Modifier.heightIn(min = AnalyticsTokens.MinTouchTarget)
    )
}

@Composable
private fun SortDropdownButton(
    selectedSort: FindingsSortOption,
    onSortChange: (FindingsSortOption) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val sortLabel = when (selectedSort) {
        FindingsSortOption.SEVERITY -> stringResource(R.string.analytics_sort_severity)
        FindingsSortOption.TIME -> stringResource(R.string.analytics_sort_time)
        FindingsSortOption.SINR -> stringResource(R.string.analytics_sort_sinr)
    }
    val cd = stringResource(R.string.analytics_sort_menu_cd)

    Box {
        Surface(
            color = AnalyticsTokens.ChipUnselectedBg,
            shape = AnalyticsTokens.ChipShape,
            border = BorderStroke(1.dp, AnalyticsTokens.ChipUnselectedBorder),
            modifier = Modifier
                .heightIn(min = AnalyticsTokens.MinTouchTarget)
                .semantics { contentDescription = "$cd: $sortLabel" }
                .clickable(role = Role.DropdownList) { expanded = true }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = AnalyticsTokens.Space12, vertical = AnalyticsTokens.Space8),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space4)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Sort,
                    contentDescription = null,
                    tint = AnalyticsTokens.AccentCyan,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = sortLabel,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = AnalyticsTokens.TextPrimary,
                    maxLines = 1,
                    softWrap = false
                )
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = null,
                    tint = AnalyticsTokens.TextMuted,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = AnalyticsTokens.SurfaceElevated
        ) {
            val options = listOf(
                FindingsSortOption.SEVERITY to R.string.analytics_sort_severity,
                FindingsSortOption.TIME to R.string.analytics_sort_time,
                FindingsSortOption.SINR to R.string.analytics_sort_sinr
            )
            options.forEach { (option, resId) ->
                DropdownMenuItem(
                    text = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
                        ) {
                            Text(
                                text = stringResource(resId),
                                color = AnalyticsTokens.TextPrimary,
                                fontWeight = if (option == selectedSort) FontWeight.Bold else FontWeight.Normal
                            )
                            if (option == selectedSort) {
                                Spacer(modifier = Modifier.width(AnalyticsTokens.Space4))
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = AnalyticsTokens.AccentCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    },
                    onClick = {
                        expanded = false
                        onSortChange(option)
                    },
                    modifier = Modifier.heightIn(min = AnalyticsTokens.MinTouchTarget)
                )
            }
        }
    }
}
