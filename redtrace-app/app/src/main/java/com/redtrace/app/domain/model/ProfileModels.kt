package com.redtrace.app.domain.model

enum class ProfileStatus {
    ACTIVE_PUBLIC,
    CURATED_HIDDEN,
    SUSPENDED,
    DELETED_OR_SHADOWBANNED,
    LIVE_UNVERIFIED_RATE_LIMITED,
    UNKNOWN,
}

data class ProfileSummary(
    val username: String,
    val status: ProfileStatus,
    val createdUtcSeconds: Long? = null,
    val linkKarma: Int? = null,
    val commentKarma: Int? = null,
    val iconUrl: String? = null,
    val isVerifiedLive: Boolean = false,
    val liveProbeHttpCode: Int? = null,
    val totalRetrievedItems: Int = 0,
    val liveVisibleCount: Int = 0,
    val hiddenFromProfileCount: Int = 0,
    val archivedDeletedCount: Int = 0,
    val liveUnverifiedCount: Int = 0,
    val sourceHealth: List<SourceHealth> = emptyList(),
    val fetchedAtEpochMillis: Long = 0L,
)

data class UsernameCandidate(
    val username: String,
    val confidence: Float,
    val matchReason: String,
    val isAutoModerator: Boolean = false,
)

data class RecentSearch(
    val username: String,
    val status: ProfileStatus,
    val searchedAtEpochMillis: Long,
)

data class BookmarkedProfile(
    val username: String,
    val status: ProfileStatus,
    val bookmarkedAtEpochMillis: Long,
)

data class CommentContext(
    val comment: RedditActivityItem,
    val parentPost: RedditActivityItem? = null,
    val externalUrl: String? = null,
    val errorMessage: String? = null,
)

data class LookupPageResult(
    val profileSummary: ProfileSummary,
    val items: List<RedditActivityItem>,
    val nextCursor: PaginationCursor,
    val sourceHealth: List<SourceHealth>,
    val fromCache: Boolean = false,
)

data class ScreenshotScanResult(
    val imageUri: String? = null,
    val candidates: List<UsernameCandidate> = emptyList(),
    val tierUsed: Int = 0,
    val isRedditScreenshot: Boolean = false,
    val fallbackToPickerSuggested: Boolean = false,
    val message: String? = null,
)
