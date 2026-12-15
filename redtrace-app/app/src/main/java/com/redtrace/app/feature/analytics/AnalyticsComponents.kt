package com.redtrace.app.feature.analytics

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.redtrace.app.domain.model.AnalyticsSummary
import com.redtrace.app.domain.model.PostingCadenceMatrix
import com.redtrace.app.domain.model.ProfileStatus
import com.redtrace.app.domain.model.SubredditStat
import java.util.Locale

private val AnalyticsGreen = Color(0xFF2E7D32)
private val AnalyticsAmber = Color(0xFFD97706)
private val AnalyticsRed = Color(0xFFC62828)
private val AnalyticsBlue = Color(0xFF1565C0)
private val AnalyticsNeutral = Color(0xFF607D8B)

private const val HEATMAP_DAYS = 7
private const val HEATMAP_HOURS = 24
private const val INITIAL_SUBREDDIT_LIMIT = 15

@Composable
internal fun ProfileVisibilitySummaryCard(
    summary: AnalyticsSummary,
    modifier: Modifier = Modifier,
) {
    val statusColor = analyticsStatusColor(summary.profileStatus)

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Profile Visibility Summary",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = statusColor.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, statusColor.copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = analyticsStatusIcon(summary.profileStatus),
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = statusColor,
                        )
                        Text(
                            text = analyticsStatusLabel(summary.profileStatus),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = statusColor,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SummaryInfoTile(
                    icon = Icons.Filled.Schedule,
                    label = "Account Age",
                    value = AnalyticsFormatters.formatAccountAge(summary.accountCreatedUtcSeconds),
                    modifier = Modifier.weight(1f),
                )
                SummaryInfoTile(
                    icon = Icons.Filled.Cake,
                    label = "Cake Day (UTC)",
                    value = AnalyticsFormatters.formatCakeDay(summary.accountCreatedUtcSeconds),
                    modifier = Modifier.weight(1f),
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MetricStatBox(
                    label = "Total Retrieved",
                    value = summary.totalItems.toString(),
                    supporting = "${summary.totalPosts} posts · ${summary.totalComments} comments",
                    accentColor = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                MetricStatBox(
                    label = "Live & Visible",
                    value = summary.liveVisibleCount.toString(),
                    supporting = "On public profile",
                    accentColor = AnalyticsGreen,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MetricStatBox(
                    label = "Hidden / Deleted",
                    value = AnalyticsFormatters.formatPercentage(summary.hiddenOrDeletedPercentage),
                    supporting = "${summary.hiddenFromProfileCount} hidden · ${summary.archivedDeletedCount} deleted",
                    accentColor = if (summary.hiddenOrDeletedPercentage > 0.0) AnalyticsAmber else AnalyticsNeutral,
                    modifier = Modifier.weight(1f),
                )
                MetricStatBox(
                    label = "Live Unverified",
                    value = summary.liveUnverifiedCount.toString(),
                    supporting = "Archive-only items",
                    accentColor = AnalyticsBlue,
                    modifier = Modifier.weight(1f),
                )
            }

            if (summary.isLiveVerificationRateLimited) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = AnalyticsAmber.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, AnalyticsAmber.copy(alpha = 0.45f)),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Warning,
                            contentDescription = "Live verification rate-limited",
                            tint = AnalyticsAmber,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Live Verification Rate-Limited",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = "Reddit returned HTTP 403/429 during the live probe. Items from Arctic Shift and PullPush are labeled Live Unverified rather than misclassified as hidden or deleted.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PostingCadenceHeatmapCard(
    matrix: PostingCadenceMatrix,
    timezoneMode: TimezoneMode,
    localTimezoneOffsetMinutes: Int,
    onTimezoneModeChange: (TimezoneMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedCell by remember(matrix, timezoneMode) { mutableStateOf<Pair<Int, Int>?>(null) }
    val primaryColor = MaterialTheme.colorScheme.primary
    val emptyColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val selectionStrokeColor = MaterialTheme.colorScheme.onSurface
    val intensityPalette = remember(primaryColor, emptyColor) {
        listOf(
            emptyColor,
            primaryColor.copy(alpha = 0.24f),
            primaryColor.copy(alpha = 0.48f),
            primaryColor.copy(alpha = 0.74f),
            primaryColor,
        )
    }

    val peakSlot = remember(matrix) { AnalyticsFormatters.findPeakSlot(matrix) }
    val localLabel = "Local (${AnalyticsFormatters.formatTimezoneOffset(localTimezoneOffsetMinutes)})"

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Posting Cadence Heatmap",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "24-hour × 7-day public activity distribution",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = timezoneMode == TimezoneMode.LOCAL,
                    onClick = { onTimezoneModeChange(TimezoneMode.LOCAL) },
                    label = { Text(localLabel) },
                )
                FilterChip(
                    selected = timezoneMode == TimezoneMode.UTC,
                    onClick = { onTimezoneModeChange(TimezoneMode.UTC) },
                    label = { Text("UTC") },
                )
            }

            if (peakSlot != null) {
                Text(
                    text = AnalyticsFormatters.formatPeakSlot(peakSlot),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                )
            }

            selectedCell?.let { (dayIdx, hourIdx) ->
                val count = matrix.countsByDayAndHour.getOrNull(dayIdx)?.getOrNull(hourIdx) ?: 0
                val dayName = AnalyticsFormatters.DAY_LABELS.getOrElse(dayIdx) { "Day" }
                val hourRange = String.format(Locale.US, "%02d:00–%02d:59", hourIdx, hourIdx)
                val unit = if (count == 1) "item" else "items"
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = "Selected: $dayName $hourRange · $count $unit",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }

            val dayColumnWidth = 34.dp
            val gridHeight = 154.dp

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .width(dayColumnWidth)
                        .height(gridHeight),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    AnalyticsFormatters.DAY_LABELS.forEach { dayLabel ->
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text(
                                text = dayLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(gridHeight)
                        .semantics {
                            contentDescription =
                                "Posting cadence heatmap with ${matrix.totalItems} items across 7 days and 24 hours"
                        }
                        .pointerInput(matrix) {
                            detectTapGestures { offset ->
                                val cellWidth = size.width.toFloat() / HEATMAP_HOURS
                                val cellHeight = size.height.toFloat() / HEATMAP_DAYS
                                if (cellWidth > 0f && cellHeight > 0f) {
                                    val hour = (offset.x / cellWidth).toInt().coerceIn(0, HEATMAP_HOURS - 1)
                                    val day = (offset.y / cellHeight).toInt().coerceIn(0, HEATMAP_DAYS - 1)
                                    selectedCell = day to hour
                                }
                            }
                        },
                ) {
                    val gapPx = 2.dp.toPx()
                    val cellWidth = (size.width - gapPx * (HEATMAP_HOURS - 1)) / HEATMAP_HOURS
                    val cellHeight = (size.height - gapPx * (HEATMAP_DAYS - 1)) / HEATMAP_DAYS
                    val radiusPx = 3.dp.toPx()
                    val maxCount = matrix.maxCellCount

                    if (cellWidth <= 0f || cellHeight <= 0f) return@Canvas

                    for (day in 0 until HEATMAP_DAYS) {
                        val row = matrix.countsByDayAndHour.getOrNull(day)
                        for (hour in 0 until HEATMAP_HOURS) {
                            val count = row?.getOrNull(hour) ?: 0
                            val bucket = intensityBucket(count = count, maxCount = maxCount)
                            val left = hour * (cellWidth + gapPx)
                            val top = day * (cellHeight + gapPx)

                            drawRoundRect(
                                color = intensityPalette[bucket],
                                topLeft = Offset(left, top),
                                size = Size(cellWidth, cellHeight),
                                cornerRadius = CornerRadius(radiusPx, radiusPx),
                            )

                            if (selectedCell == (day to hour)) {
                                drawRoundRect(
                                    color = selectionStrokeColor,
                                    topLeft = Offset(left, top),
                                    size = Size(cellWidth, cellHeight),
                                    cornerRadius = CornerRadius(radiusPx, radiusPx),
                                    style = Stroke(width = 1.5.dp.toPx()),
                                )
                            }
                        }
                    }
                }
            }

            // Hour axis ticks aligned with the canvas
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = dayColumnWidth),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                listOf("00h", "06h", "12h", "18h", "23h").forEach { tick ->
                    Text(
                        text = tick,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Intensity legend
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Less",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    intensityPalette.forEach { swatchColor ->
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(swatchColor),
                        )
                    }
                    Text(
                        text = "More",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Text(
                    text = "Max/hr: ${matrix.maxCellCount} · Total: ${matrix.totalItems}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun SubredditFootprintCard(
    subreddits: List<SubredditStat>,
    onSelectSubreddit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showAll by remember(subreddits) { mutableStateOf(false) }
    val visibleSubreddits = if (showAll || subreddits.size <= INITIAL_SUBREDDIT_LIMIT) {
        subreddits
    } else {
        subreddits.take(INITIAL_SUBREDDIT_LIMIT)
    }
    val topCount = subreddits.firstOrNull()?.totalCount?.coerceAtLeast(1) ?: 1

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Subreddit Footprint",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = "Tap any community to filter the activity feed",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        text = "${subreddits.size} subs",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            if (subreddits.isEmpty()) {
                Text(
                    text = "No subreddit activity available yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    visibleSubreddits.forEachIndexed { index, stat ->
                        SubredditFootprintRow(
                            rank = index + 1,
                            stat = stat,
                            maxTotalCount = topCount,
                            onClick = { onSelectSubreddit(stat.subreddit) },
                        )
                    }
                }

                if (subreddits.size > INITIAL_SUBREDDIT_LIMIT) {
                    TextButton(
                        onClick = { showAll = !showAll },
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        Text(
                            text = if (showAll) {
                                "Show Top $INITIAL_SUBREDDIT_LIMIT"
                            } else {
                                "Show All ${subreddits.size} Subreddits"
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SubredditFootprintRow(
    rank: Int,
    stat: SubredditStat,
    maxTotalCount: Int,
    onClick: () -> Unit,
) {
    val progressFraction = (stat.totalCount.toFloat() / maxTotalCount.coerceAtLeast(1).toFloat())
        .coerceIn(0f, 1f)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        text = "#$rank",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "r/${stat.subreddit}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${stat.postCount} posts · ${stat.commentCount} comments · Score ${stat.totalScore}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "${stat.totalCount}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Filter by r/${stat.subreddit}",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            LinearProgressIndicator(
                progress = { progressFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp)),
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            )
        }
    }
}

@Composable
private fun SummaryInfoTile(
    icon: ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MetricStatBox(
    label: String,
    value: String,
    supporting: String,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = accentColor,
            )
            Text(
                text = supporting,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

internal fun intensityBucket(
    count: Int,
    maxCount: Int,
): Int {
    if (count <= 0 || maxCount <= 0) return 0
    val ratio = count.toFloat() / maxCount.toFloat()
    return when {
        ratio <= 0.25f -> 1
        ratio <= 0.50f -> 2
        ratio <= 0.75f -> 3
        else -> 4
    }
}

private fun analyticsStatusLabel(status: ProfileStatus): String = when (status) {
    ProfileStatus.ACTIVE_PUBLIC -> "Active (Public)"
    ProfileStatus.CURATED_HIDDEN -> "Curated / Hidden"
    ProfileStatus.SUSPENDED -> "Suspended"
    ProfileStatus.DELETED_OR_SHADOWBANNED -> "Deleted / Shadowbanned"
    ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED -> "Rate-Limited"
    ProfileStatus.UNKNOWN -> "Unknown"
}

private fun analyticsStatusColor(status: ProfileStatus): Color = when (status) {
    ProfileStatus.ACTIVE_PUBLIC -> AnalyticsGreen
    ProfileStatus.CURATED_HIDDEN -> AnalyticsAmber
    ProfileStatus.SUSPENDED -> AnalyticsRed
    ProfileStatus.DELETED_OR_SHADOWBANNED -> AnalyticsRed
    ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED -> AnalyticsBlue
    ProfileStatus.UNKNOWN -> AnalyticsNeutral
}

private fun analyticsStatusIcon(status: ProfileStatus): ImageVector = when (status) {
    ProfileStatus.ACTIVE_PUBLIC -> Icons.Filled.Visibility
    ProfileStatus.CURATED_HIDDEN -> Icons.Filled.VisibilityOff
    ProfileStatus.SUSPENDED -> Icons.Filled.ErrorOutline
    ProfileStatus.DELETED_OR_SHADOWBANNED -> Icons.Filled.DeleteSweep
    ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED -> Icons.Filled.Warning
    ProfileStatus.UNKNOWN -> Icons.AutoMirrored.Filled.HelpOutline
}
