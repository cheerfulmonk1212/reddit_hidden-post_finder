package com.redtrace.app.feature.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.automirrored.filled.HelpOutline
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.redtrace.app.domain.model.ActivityFilter
import com.redtrace.app.domain.model.ActivityKind
import com.redtrace.app.domain.model.ActivityTypeFilter
import com.redtrace.app.domain.model.ItemVisibilityStatus
import com.redtrace.app.domain.model.ProfileStatus
import com.redtrace.app.domain.model.ProfileSummary
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.model.SourceHealth
import com.redtrace.app.domain.model.SourceKind
import com.redtrace.app.domain.model.SourceState

internal val StatusGreen = Color(0xFF2E7D32)
internal val StatusAmber = Color(0xFFD97706)
internal val StatusRed = Color(0xFFC62828)
internal val StatusBlue = Color(0xFF1565C0)
internal val StatusNeutral = Color(0xFF607D8B)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileVisibilityBanner(
    profileSummary: ProfileSummary?,
    sourceHealth: List<SourceHealth>,
    fromCache: Boolean,
    cacheTtlHours: Int,
    modifier: Modifier = Modifier,
) {
    val status = profileSummary?.status ?: ProfileStatus.UNKNOWN
    val badgeColor = profileStatusColor(status)

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusPill(
                    label = ProfileUiFormatters.profileStatusLabel(status),
                    accentColor = badgeColor,
                    icon = profileStatusIcon(status),
                )

                if (fromCache) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = "Cached · ${cacheTtlHours}h TTL",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            Text(
                text = ProfileUiFormatters.profileStatusDescription(status),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (profileSummary != null) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MiniMetric(
                        label = "Retrieved",
                        value = ProfileUiFormatters.formatCompactCount(profileSummary.totalRetrievedItems),
                    )
                    MiniMetric(
                        label = "Live",
                        value = ProfileUiFormatters.formatCompactCount(profileSummary.liveVisibleCount),
                    )
                    MiniMetric(
                        label = "Hidden",
                        value = ProfileUiFormatters.formatCompactCount(profileSummary.hiddenFromProfileCount),
                    )
                    MiniMetric(
                        label = "Deleted",
                        value = ProfileUiFormatters.formatCompactCount(profileSummary.archivedDeletedCount),
                    )
                    if (profileSummary.liveUnverifiedCount > 0) {
                        MiniMetric(
                            label = "Unverified",
                            value = ProfileUiFormatters.formatCompactCount(profileSummary.liveUnverifiedCount),
                        )
                    }
                    if (profileSummary.linkKarma != null || profileSummary.commentKarma != null) {
                        val totalKarma = (profileSummary.linkKarma ?: 0) + (profileSummary.commentKarma ?: 0)
                        MiniMetric(
                            label = "Karma",
                            value = ProfileUiFormatters.formatCompactCount(totalKarma),
                        )
                    }
                }
            }

            val displayedSources = buildDisplayedSourceHealth(sourceHealth)
            if (displayedSources.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    displayedSources.forEach { health ->
                        SourceHealthPill(health = health)
                    }
                }
            }
        }
    }
}

@Composable
internal fun SourceHealthPill(
    health: SourceHealth,
    modifier: Modifier = Modifier,
) {
    val dotColor = sourceStateColor(health.state)
    val label = "${ProfileUiFormatters.sourceDisplayName(health.source)}: ${ProfileUiFormatters.sourceShortStatus(health)}"

    Surface(
        modifier = modifier.semantics {
            contentDescription = label
        },
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, dotColor.copy(alpha = 0.45f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun SearchAndFilterBar(
    filter: ActivityFilter,
    hasActiveFilters: Boolean,
    visibleCount: Int,
    totalCount: Int,
    onQueryChange: (String) -> Unit,
    onTypeFilterSelect: (ActivityTypeFilter) -> Unit,
    onClearSubreddit: () -> Unit,
    onClearDateRange: () -> Unit,
    onOpenFilterSheet: () -> Unit,
    onClearAllFilters: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = filter.query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = {
                    Text(
                        text = if (filter.exactPhrase) {
                            "Exact phrase in history..."
                        } else {
                            "Search posts, comments, subreddits..."
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = "Search history",
                    )
                },
                trailingIcon = {
                    if (filter.query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Clear search",
                            )
                        }
                    }
                },
                shape = RoundedCornerShape(14.dp),
            )

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (hasActiveFilters) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                modifier = Modifier.clickable(onClick = onOpenFilterSheet),
            ) {
                Box(
                    modifier = Modifier.padding(14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BadgedBox(
                        badge = {
                            if (hasActiveFilters) {
                                Badge()
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Filled.FilterList,
                            contentDescription = "Open date range and sort filters",
                            tint = if (hasActiveFilters) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ActivityTypeFilter.entries.forEach { typeOption ->
                FilterChip(
                    selected = filter.typeFilter == typeOption,
                    onClick = { onTypeFilterSelect(typeOption) },
                    label = {
                        Text(text = ProfileUiFormatters.typeFilterLabel(typeOption))
                    },
                )
            }

            if (!filter.subreddit.isNullOrBlank()) {
                FilterChip(
                    selected = true,
                    onClick = onClearSubreddit,
                    label = { Text("r/${filter.subreddit}") },
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Remove subreddit filter",
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
            }

            if (filter.dateRange.afterUtcSeconds != null || filter.dateRange.beforeUtcSeconds != null) {
                val dateLabel = buildString {
                    filter.dateRange.afterUtcSeconds?.let { append("From ${ProfileUiFormatters.formatUtcDate(it)}") }
                    if (filter.dateRange.afterUtcSeconds != null && filter.dateRange.beforeUtcSeconds != null) {
                        append(" · ")
                    }
                    filter.dateRange.beforeUtcSeconds?.let { append("To ${ProfileUiFormatters.formatUtcDate(it)}") }
                }
                FilterChip(
                    selected = true,
                    onClick = onClearDateRange,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.CalendarToday,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    label = { Text(dateLabel) },
                    trailingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Clear date range",
                            modifier = Modifier.size(16.dp),
                        )
                    },
                )
            }

            AssistChip(
                onClick = onOpenFilterSheet,
                label = { Text("Sort: ${ProfileUiFormatters.sortOrderLabel(filter.sortOrder)}") },
            )

            if (hasActiveFilters) {
                TextButton(
                    onClick = onClearAllFilters,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) {
                    Text("Reset")
                }
            }
        }

        if (totalCount > 0) {
            Text(
                text = if (visibleCount == totalCount) {
                    "Showing $totalCount retrieved items"
                } else {
                    "Showing $visibleCount of $totalCount retrieved items"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun ActivityItemCard(
    item: RedditActivityItem,
    onSubredditClick: (String) -> Unit,
    onBookmarkToggle: () -> Unit,
    onOpenExternally: () -> Unit,
    onOpenCommentContext: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val isComment = item.kind == ActivityKind.COMMENT
    val cardModifier = if (isComment && onOpenCommentContext != null) {
        modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenCommentContext)
    } else {
        modifier.fillMaxWidth()
    }

    OutlinedCard(
        modifier = cardModifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    KindPill(kind = item.kind)

                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.clickable { onSubredditClick(item.subreddit) },
                    ) {
                        Text(
                            text = "r/${item.subreddit}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }

                    if (item.isNsfw) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = StatusRed.copy(alpha = 0.14f),
                        ) {
                            Text(
                                text = "NSFW",
                                style = MaterialTheme.typography.labelSmall,
                                color = StatusRed,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }

                Text(
                    text = ProfileUiFormatters.formatRelativeOrDate(item.createdUtcSeconds),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                VisibilityStatusChip(status = item.visibilityStatus)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ThumbUp,
                            contentDescription = "Score",
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = ProfileUiFormatters.formatCompactCount(item.score),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (item.kind == ActivityKind.POST && item.numComments != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Forum,
                                contentDescription = "Comments",
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = ProfileUiFormatters.formatCompactCount(item.numComments),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            if (!item.title.isNullOrBlank()) {
                Text(
                    text = item.title.trim(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            val safeThumb = item.thumbnailUrl
                ?.trim()
                ?.takeIf { it.startsWith("https://", ignoreCase = true) }
            if (item.isMedia && safeThumb != null) {
                AsyncImage(
                    model = safeThumb,
                    contentDescription = "Media post thumbnail",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                )
            } else if (item.isMedia) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Image,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Media submission",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            if (item.body.isNotBlank()) {
                Text(
                    text = item.body.trim(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 5,
                    overflow = TextOverflow.Ellipsis,
                )
            } else if (item.kind == ActivityKind.POST && !item.url.isNullOrBlank()) {
                Text(
                    text = item.url,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val sourcesLabel = item.sources
                    .sortedBy { it.ordinal }
                    .joinToString(" · ") { ProfileUiFormatters.sourceDisplayName(it) }
                Text(
                    text = sourcesLabel.ifEmpty { "Public Archive" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (isComment && onOpenCommentContext != null) {
                        TextButton(
                            onClick = onOpenCommentContext,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Text(
                                text = "Context",
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }
                    }

                    IconButton(onClick = onBookmarkToggle) {
                        Icon(
                            imageVector = if (item.isBookmarked) {
                                Icons.Filled.Bookmark
                            } else {
                                Icons.Filled.BookmarkBorder
                            },
                            contentDescription = if (item.isBookmarked) {
                                "Remove item bookmark"
                            } else {
                                "Bookmark item"
                            },
                            tint = if (item.isBookmarked) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }

                    IconButton(onClick = onOpenExternally) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = "Open externally on Reddit",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun VisibilityStatusChip(
    status: ItemVisibilityStatus,
    modifier: Modifier = Modifier,
) {
    val color = visibilityStatusColor(status)
    StatusPill(
        label = ProfileUiFormatters.visibilityStatusLabel(status),
        accentColor = color,
        icon = visibilityStatusIcon(status),
        modifier = modifier,
    )
}

@Composable
internal fun LoadMoreFooter(
    hasMore: Boolean,
    isLoadingMore: Boolean,
    itemCount: Int,
    onLoadMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            isLoadingMore -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.dp,
                    )
                    Text(
                        text = "Loading older history...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            hasMore -> {
                FilledTonalButton(
                    onClick = onLoadMore,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(text = "Load More")
                }
            }

            itemCount > 0 -> {
                Text(
                    text = "End of retrieved history ($itemCount items)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun KindPill(kind: ActivityKind) {
    val isPost = kind == ActivityKind.POST
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = if (isPost) {
                    Icons.AutoMirrored.Filled.Article
                } else {
                    Icons.AutoMirrored.Filled.Comment
                },
                contentDescription = null,
                modifier = Modifier.size(13.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Text(
                text = if (isPost) "Post" else "Comment",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
internal fun StatusPill(
    label: String,
    accentColor: Color,
    icon: ImageVector,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = accentColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = accentColor,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = accentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MiniMetric(
    label: String,
    value: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun buildDisplayedSourceHealth(sourceHealth: List<SourceHealth>): List<SourceHealth> {
    if (sourceHealth.isEmpty()) return emptyList()
    val order = listOf(
        SourceKind.ARCTIC_SHIFT,
        SourceKind.REDDIT_LIVE,
        SourceKind.PULLPUSH,
        SourceKind.REDDIT_SEARCH,
    )
    val byKind = sourceHealth.associateBy { it.source }
    return order.mapNotNull { byKind[it] }
}

internal fun profileStatusColor(status: ProfileStatus): Color = when (status) {
    ProfileStatus.ACTIVE_PUBLIC -> StatusGreen
    ProfileStatus.CURATED_HIDDEN -> StatusAmber
    ProfileStatus.SUSPENDED -> StatusRed
    ProfileStatus.DELETED_OR_SHADOWBANNED -> StatusRed
    ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED -> StatusBlue
    ProfileStatus.UNKNOWN -> StatusNeutral
}

internal fun profileStatusIcon(status: ProfileStatus): ImageVector = when (status) {
    ProfileStatus.ACTIVE_PUBLIC -> Icons.Filled.Visibility
    ProfileStatus.CURATED_HIDDEN -> Icons.Filled.VisibilityOff
    ProfileStatus.SUSPENDED -> Icons.Filled.ErrorOutline
    ProfileStatus.DELETED_OR_SHADOWBANNED -> Icons.Filled.DeleteSweep
    ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED -> Icons.Filled.Warning
    ProfileStatus.UNKNOWN -> Icons.AutoMirrored.Filled.HelpOutline
}

private fun visibilityStatusColor(status: ItemVisibilityStatus): Color = when (status) {
    ItemVisibilityStatus.LIVE_VISIBLE -> StatusGreen
    ItemVisibilityStatus.HIDDEN_FROM_PROFILE -> StatusAmber
    ItemVisibilityStatus.ARCHIVED_DELETED_OR_REMOVED -> StatusRed
    ItemVisibilityStatus.LIVE_UNVERIFIED -> StatusBlue
}

private fun visibilityStatusIcon(status: ItemVisibilityStatus): ImageVector = when (status) {
    ItemVisibilityStatus.LIVE_VISIBLE -> Icons.Filled.Visibility
    ItemVisibilityStatus.HIDDEN_FROM_PROFILE -> Icons.Filled.VisibilityOff
    ItemVisibilityStatus.ARCHIVED_DELETED_OR_REMOVED -> Icons.Filled.DeleteSweep
    ItemVisibilityStatus.LIVE_UNVERIFIED -> Icons.AutoMirrored.Filled.HelpOutline
}

private fun sourceStateColor(state: SourceState): Color = when (state) {
    SourceState.OK -> StatusGreen
    SourceState.LOADING -> StatusBlue
    SourceState.RATE_LIMITED, SourceState.FORBIDDEN, SourceState.TIMEOUT -> StatusAmber
    SourceState.OFFLINE, SourceState.ERROR -> StatusRed
    SourceState.IDLE -> StatusNeutral
}
