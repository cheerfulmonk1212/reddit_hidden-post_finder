package com.redtrace.app.feature.profile

import android.content.Intent
import com.redtrace.app.domain.model.ActivityFilter
import com.redtrace.app.domain.model.AppSettings
import com.redtrace.app.domain.model.CommentContext
import com.redtrace.app.domain.model.ItemVisibilityStatus
import com.redtrace.app.domain.model.PaginationCursor
import com.redtrace.app.domain.model.ProfileStatus
import com.redtrace.app.domain.model.ProfileSummary
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.model.SortOrder
import com.redtrace.app.domain.model.SourceHealth
import com.redtrace.app.domain.model.SourceKind
import com.redtrace.app.domain.model.SourceState
import com.redtrace.app.domain.model.ActivityTypeFilter
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

data class ProfileExportArtifact(
    val fileName: String,
    val mimeType: String,
    val shareIntent: Intent? = null,
)

sealed interface CommentContextSheetState {
    val comment: RedditActivityItem

    data class Loading(
        override val comment: RedditActivityItem,
    ) : CommentContextSheetState

    data class Loaded(
        override val comment: RedditActivityItem,
        val context: CommentContext,
    ) : CommentContextSheetState

    data class Error(
        override val comment: RedditActivityItem,
        val message: String,
        val externalUrl: String?,
    ) : CommentContextSheetState
}

data class ProfileUiState(
    val username: String = "",
    val isInitialLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val isLoadingMore: Boolean = false,
    val isExporting: Boolean = false,
    val fromCache: Boolean = false,
    val cacheTtlHours: Int = AppSettings.DEFAULT_CACHE_TTL_HOURS,
    val profileSummary: ProfileSummary? = null,
    val sourceHealth: List<SourceHealth> = emptyList(),
    val items: List<RedditActivityItem> = emptyList(),
    val totalLoadedItemCount: Int = 0,
    val availableSubreddits: List<String> = emptyList(),
    val filter: ActivityFilter = ActivityFilter(),
    val cursor: PaginationCursor = PaginationCursor(hasMore = false),
    val isProfileBookmarked: Boolean = false,
    val commentContextSheet: CommentContextSheetState? = null,
    val errorMessage: String? = null,
) {
    val hasActiveFilters: Boolean
        get() = filter.query.isNotBlank() ||
            !filter.subreddit.isNullOrBlank() ||
            filter.typeFilter != ActivityTypeFilter.ALL ||
            filter.dateRange.afterUtcSeconds != null ||
            filter.dateRange.beforeUtcSeconds != null ||
            filter.sortOrder != SortOrder.NEWEST ||
            filter.exactPhrase
}

sealed interface ProfileUiEvent {
    data class ShareExport(
        val fileName: String,
        val mimeType: String,
        val shareIntent: Intent?,
    ) : ProfileUiEvent

    data class OpenExternalUrl(
        val url: String,
        val viewIntent: Intent? = null,
    ) : ProfileUiEvent

    data class ShowMessage(
        val message: String,
    ) : ProfileUiEvent
}

object ProfileUiFormatters {
    private val SHORT_DATE_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

    private val DATE_TIME_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("MMM d, yyyy · HH:mm", Locale.US)

    private val UTC_DATE_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)
            .withZone(ZoneOffset.UTC)

    fun profileStatusLabel(status: ProfileStatus): String = when (status) {
        ProfileStatus.ACTIVE_PUBLIC -> "Active (Public)"
        ProfileStatus.CURATED_HIDDEN -> "Curated / Hidden Profile"
        ProfileStatus.SUSPENDED -> "Suspended"
        ProfileStatus.DELETED_OR_SHADOWBANNED -> "Deleted / Shadowbanned"
        ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED -> "Live Unverified (Rate-Limited)"
        ProfileStatus.UNKNOWN -> "Status Pending"
    }

    fun profileStatusDescription(status: ProfileStatus): String = when (status) {
        ProfileStatus.ACTIVE_PUBLIC ->
            "Public profile overview is visible on Reddit and corroborated against archives."
        ProfileStatus.CURATED_HIDDEN ->
            "Profile overview lists returned empty (HTTP 200), while public posts/comments exist in archives or search."
        ProfileStatus.SUSPENDED ->
            "Reddit reports this account is suspended. Archived public activity remains viewable below."
        ProfileStatus.DELETED_OR_SHADOWBANNED ->
            "Reddit returned HTTP 404 for this profile. Archived public history is displayed if available."
        ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED ->
            "Reddit live endpoints rate-limited or blocked the probe (HTTP 403/429). Archive items are marked Live Unverified rather than hidden."
        ProfileStatus.UNKNOWN ->
            "Live profile status could not be determined from current responses."
    }

    fun visibilityStatusLabel(status: ItemVisibilityStatus): String = when (status) {
        ItemVisibilityStatus.LIVE_VISIBLE -> "Live & Visible"
        ItemVisibilityStatus.HIDDEN_FROM_PROFILE -> "Hidden from Profile"
        ItemVisibilityStatus.ARCHIVED_DELETED_OR_REMOVED -> "Archived (Deleted/Removed)"
        ItemVisibilityStatus.LIVE_UNVERIFIED -> "Live Unverified"
    }

    fun sourceDisplayName(source: SourceKind): String = when (source) {
        SourceKind.ARCTIC_SHIFT -> "Arctic Shift"
        SourceKind.REDDIT_LIVE -> "Reddit Live"
        SourceKind.REDDIT_SEARCH -> "Reddit Search"
        SourceKind.PULLPUSH -> "PullPush"
    }

    fun sourceShortStatus(health: SourceHealth): String = when (health.state) {
        SourceState.OK -> if (health.itemCount > 0) "OK (${health.itemCount})" else "OK"
        SourceState.LOADING -> "Loading"
        SourceState.IDLE -> "Idle"
        SourceState.RATE_LIMITED -> health.httpCode?.let { "$it" } ?: "429"
        SourceState.FORBIDDEN -> health.httpCode?.let { "$it" } ?: "403"
        SourceState.TIMEOUT -> "Timeout"
        SourceState.OFFLINE -> "Offline"
        SourceState.ERROR -> health.httpCode?.let { "HTTP $it" } ?: "Error"
    }

    fun typeFilterLabel(typeFilter: ActivityTypeFilter): String = when (typeFilter) {
        ActivityTypeFilter.ALL -> "All"
        ActivityTypeFilter.POSTS -> "Posts"
        ActivityTypeFilter.COMMENTS -> "Comments"
        ActivityTypeFilter.MEDIA_POSTS -> "Media"
        ActivityTypeFilter.HIDDEN_OR_DELETED -> "Hidden/Deleted"
    }

    fun sortOrderLabel(sortOrder: SortOrder): String = when (sortOrder) {
        SortOrder.NEWEST -> "Newest"
        SortOrder.OLDEST -> "Oldest"
        SortOrder.HIGHEST_SCORE -> "Highest Score"
    }

    fun formatRelativeOrDate(
        epochSeconds: Long,
        nowEpochSeconds: Long = Instant.now().epochSecond,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (epochSeconds <= 0L) return "Unknown date"
        val delta = nowEpochSeconds - epochSeconds
        return when {
            delta in 0..59 -> "just now"
            delta in 60..3_599 -> "${delta / 60}m ago"
            delta in 3_600..86_399 -> "${delta / 3_600}h ago"
            delta in 86_400..604_799 -> "${delta / 86_400}d ago"
            else -> SHORT_DATE_FORMATTER.format(Instant.ofEpochSecond(epochSeconds).atZone(zoneId))
        }
    }

    fun formatFullDateTime(
        epochSeconds: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): String {
        if (epochSeconds <= 0L) return "Unknown date"
        return DATE_TIME_FORMATTER.format(Instant.ofEpochSecond(epochSeconds).atZone(zoneId))
    }

    fun formatUtcDate(epochSeconds: Long): String =
        UTC_DATE_FORMATTER.format(Instant.ofEpochSecond(epochSeconds))

    fun formatCompactCount(value: Int): String {
        val abs = kotlin.math.abs(value)
        return when {
            abs >= 1_000_000 -> String.format(Locale.US, "%.1fM", value / 1_000_000.0)
            abs >= 10_000 -> String.format(Locale.US, "%.0fk", value / 1_000.0)
            abs >= 1_000 -> String.format(Locale.US, "%.1fk", value / 1_000.0)
            else -> value.toString()
        }
    }
}
