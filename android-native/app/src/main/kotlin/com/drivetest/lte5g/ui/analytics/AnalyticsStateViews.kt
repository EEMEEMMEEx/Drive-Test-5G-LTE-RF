package com.drivetest.lte5g.ui.analytics

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FilterListOff
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.drivetest.lte5g.R

@Composable
fun AnalyticsLoadingSkeleton(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "analyticsSkeleton")
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeletonPulse"
    )
    val shimmerColor = lerp(AnalyticsTokens.SkeletonBase, AnalyticsTokens.SkeletonHighlight, pulse)
    val loadingLabel = stringResource(R.string.analytics_loading_label)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .semantics { contentDescription = loadingLabel },
        contentPadding = PaddingValues(AnalyticsTokens.Space16),
        verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space12),
        userScrollEnabled = false
    ) {
        item(key = "sk_health") {
            SkeletonCard(shimmerColor = shimmerColor) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)) {
                        SkeletonBar(width = 110.dp, height = 14.dp, color = shimmerColor)
                        SkeletonBar(width = 140.dp, height = 28.dp, color = shimmerColor)
                    }
                    Column(
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
                    ) {
                        SkeletonBar(width = 88.dp, height = 14.dp, color = shimmerColor)
                        SkeletonBar(width = 64.dp, height = 12.dp, color = shimmerColor)
                    }
                }
                Spacer(modifier = Modifier.height(AnalyticsTokens.Space16))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
                ) {
                    repeat(3) {
                        SkeletonBar(
                            modifier = Modifier.weight(1f),
                            height = 36.dp,
                            color = shimmerColor
                        )
                    }
                }
            }
        }

        item(key = "sk_summary") {
            SkeletonCard(shimmerColor = shimmerColor) {
                SkeletonBar(width = 160.dp, height = 16.dp, color = shimmerColor)
                Spacer(modifier = Modifier.height(AnalyticsTokens.Space12))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
                ) {
                    repeat(3) {
                        SkeletonBar(
                            modifier = Modifier.weight(1f),
                            height = 52.dp,
                            color = shimmerColor
                        )
                    }
                }
            }
        }

        items(count = 2, key = { "sk_finding_$it" }) {
            SkeletonCard(shimmerColor = shimmerColor) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space12)
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(shimmerColor)
                    )
                    SkeletonBar(modifier = Modifier.weight(1f), height = 18.dp, color = shimmerColor)
                    SkeletonBar(width = 64.dp, height = 22.dp, color = shimmerColor)
                }
                Spacer(modifier = Modifier.height(AnalyticsTokens.Space12))
                SkeletonBar(modifier = Modifier.fillMaxWidth(), height = 14.dp, color = shimmerColor)
                Spacer(modifier = Modifier.height(AnalyticsTokens.Space8))
                SkeletonBar(modifier = Modifier.fillMaxWidth(0.75f), height = 14.dp, color = shimmerColor)
                Spacer(modifier = Modifier.height(AnalyticsTokens.Space12))
                SkeletonBar(modifier = Modifier.fillMaxWidth(), height = 44.dp, color = shimmerColor)
            }
        }
    }
}

@Composable
private fun SkeletonCard(
    shimmerColor: Color,
    content: @Composable () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = AnalyticsTokens.CardBg),
        border = BorderStroke(1.dp, AnalyticsTokens.CardBorder),
        shape = AnalyticsTokens.CardShape,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(AnalyticsTokens.Space16)) {
            content()
        }
    }
}

@Composable
private fun SkeletonBar(
    height: Dp,
    color: Color,
    modifier: Modifier = Modifier,
    width: Dp? = null
) {
    val sizedModifier = if (width != null) modifier.width(width) else modifier
    Box(
        modifier = sizedModifier
            .height(height)
            .clip(RoundedCornerShape(6.dp))
            .background(color)
    )
}

@Composable
fun AnalyticsNoSessionEmptyState(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(AnalyticsTokens.Space24),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
        ) {
            Icon(
                imageVector = Icons.Default.QueryStats,
                contentDescription = null,
                modifier = Modifier.size(56.dp),
                tint = AnalyticsTokens.TextMuted
            )
            Spacer(modifier = Modifier.height(AnalyticsTokens.Space4))
            Text(
                text = stringResource(R.string.analytics_empty_no_session_title),
                style = AnalyticsTokens.SectionTitleStyle,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(R.string.analytics_empty_no_session_desc),
                style = AnalyticsTokens.BodyStyle,
                color = AnalyticsTokens.TextMuted,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun AnalyticsErrorState(
    errorMessage: String?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(AnalyticsTokens.Space24),
        contentAlignment = Alignment.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = AnalyticsTokens.CardBg),
            border = BorderStroke(1.dp, Color(0x88EF4444)),
            shape = AnalyticsTokens.CardShape,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(AnalyticsTokens.Space24),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space12)
            ) {
                Icon(
                    imageVector = Icons.Default.ErrorOutline,
                    contentDescription = null,
                    tint = Color(0xFFFCA5A5),
                    modifier = Modifier.size(44.dp)
                )
                Text(
                    text = stringResource(R.string.analytics_error_title),
                    style = AnalyticsTokens.SectionTitleStyle,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = stringResource(
                        R.string.analytics_error_desc,
                        errorMessage?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.analytics_error_unknown)
                    ),
                    style = AnalyticsTokens.BodyStyle,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = onRetry,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AnalyticsTokens.ActionPrimaryBg,
                        contentColor = AnalyticsTokens.TextPrimary
                    ),
                    shape = AnalyticsTokens.InsetShape,
                    modifier = Modifier.heightIn(min = AnalyticsTokens.MinTouchTarget)
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(AnalyticsTokens.Space8))
                    Text(
                        text = stringResource(R.string.analytics_action_retry),
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
fun AnalyticsInlineEmptyFindingsCard(
    hasActiveFilter: Boolean,
    onResetFilters: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = AnalyticsTokens.CardBg),
        border = BorderStroke(1.dp, AnalyticsTokens.CardBorder),
        shape = AnalyticsTokens.CardShape,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AnalyticsTokens.Space24),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(AnalyticsTokens.Space8)
        ) {
            Icon(
                imageVector = if (hasActiveFilter) Icons.Default.FilterListOff else Icons.Default.CheckCircle,
                contentDescription = null,
                tint = if (hasActiveFilter) AnalyticsTokens.TextMuted else AnalyticsTokens.AccentGreen,
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = stringResource(
                    if (hasActiveFilter) R.string.analytics_empty_filter_title
                    else R.string.analytics_empty_healthy_title
                ),
                style = AnalyticsTokens.CardTitleStyle,
                textAlign = TextAlign.Center
            )
            Text(
                text = stringResource(
                    if (hasActiveFilter) R.string.analytics_empty_filter_desc
                    else R.string.analytics_empty_healthy_desc
                ),
                style = AnalyticsTokens.BodyStyle,
                color = AnalyticsTokens.TextMuted,
                textAlign = TextAlign.Center
            )
            if (hasActiveFilter) {
                Spacer(modifier = Modifier.height(AnalyticsTokens.Space4))
                OutlinedButton(
                    onClick = onResetFilters,
                    border = BorderStroke(1.dp, AnalyticsTokens.AccentCyan),
                    shape = AnalyticsTokens.InsetShape,
                    modifier = Modifier.heightIn(min = AnalyticsTokens.MinTouchTarget)
                ) {
                    Text(
                        text = stringResource(R.string.analytics_action_reset_filters),
                        color = AnalyticsTokens.AccentCyan,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
