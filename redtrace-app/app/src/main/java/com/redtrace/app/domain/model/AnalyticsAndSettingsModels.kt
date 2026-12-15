package com.redtrace.app.domain.model

enum class SortOrder {
    NEWEST,
    OLDEST,
    HIGHEST_SCORE,
}

enum class ActivityTypeFilter {
    ALL,
    POSTS,
    COMMENTS,
    MEDIA_POSTS,
    HIDDEN_OR_DELETED,
}

data class DateRange(
    val afterUtcSeconds: Long? = null,
    val beforeUtcSeconds: Long? = null,
)

data class ActivityFilter(
    val query: String = "",
    val exactPhrase: Boolean = false,
    val subreddit: String? = null,
    val typeFilter: ActivityTypeFilter = ActivityTypeFilter.ALL,
    val dateRange: DateRange = DateRange(),
    val sortOrder: SortOrder = SortOrder.NEWEST,
)

data class PaginationCursor(
    val arcticShiftPostsBeforeUtc: Long? = null,
    val arcticShiftCommentsBeforeUtc: Long? = null,
    val redditSearchAfterFullname: String? = null,
    val pullPushPostsBeforeUtc: Long? = null,
    val pullPushCommentsBeforeUtc: Long? = null,
    val hasMore: Boolean = true,
)

data class SubredditStat(
    val subreddit: String,
    val postCount: Int,
    val commentCount: Int,
    val totalScore: Int,
) {
    val totalCount: Int
        get() = postCount + commentCount
}

data class PostingCadenceMatrix(
    val countsByDayAndHour: List<List<Int>>,
    val maxCellCount: Int,
    val totalItems: Int,
    val timezoneOffsetMinutes: Int = 0,
)

data class AnalyticsSummary(
    val username: String,
    val profileStatus: ProfileStatus,
    val accountCreatedUtcSeconds: Long?,
    val totalItems: Int,
    val totalPosts: Int,
    val totalComments: Int,
    val liveVisibleCount: Int,
    val hiddenFromProfileCount: Int,
    val archivedDeletedCount: Int,
    val liveUnverifiedCount: Int,
    val hiddenOrDeletedPercentage: Double,
    val isLiveVerificationRateLimited: Boolean,
    val topSubreddits: List<SubredditStat>,
    val cadenceUtc: PostingCadenceMatrix,
    val cadenceLocal: PostingCadenceMatrix,
)

enum class ExportFormat {
    JSON,
    CSV,
    MARKDOWN,
}

data class AppSettings(
    val cacheTtlHours: Int = DEFAULT_CACHE_TTL_HOURS,
    val autoSearchAfterOcr: Boolean = false,
    val biometricLockEnabled: Boolean = false,
    val amoledDarkModeEnabled: Boolean = false,
) {
    companion object {
        const val DEFAULT_CACHE_TTL_HOURS = 24
    }
}
