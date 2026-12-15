package com.redtrace.app.domain.model

enum class ActivityKind {
    POST,
    COMMENT,
}

enum class ItemVisibilityStatus {
    LIVE_VISIBLE,
    HIDDEN_FROM_PROFILE,
    ARCHIVED_DELETED_OR_REMOVED,
    LIVE_UNVERIFIED,
}

enum class SourceKind {
    ARCTIC_SHIFT,
    REDDIT_LIVE,
    REDDIT_SEARCH,
    PULLPUSH,
}

enum class SourceState {
    IDLE,
    LOADING,
    OK,
    RATE_LIMITED,
    FORBIDDEN,
    TIMEOUT,
    OFFLINE,
    ERROR,
}

data class SourceHealth(
    val source: SourceKind,
    val state: SourceState,
    val httpCode: Int? = null,
    val itemCount: Int = 0,
    val retryAfterSeconds: Long? = null,
    val message: String? = null,
)

data class RedditActivityItem(
    val fullname: String,
    val id: String,
    val kind: ActivityKind,
    val author: String,
    val subreddit: String,
    val title: String? = null,
    val body: String = "",
    val url: String? = null,
    val permalink: String,
    val score: Int = 0,
    val numComments: Int? = null,
    val createdUtcSeconds: Long,
    val linkId: String? = null,
    val parentId: String? = null,
    val isNsfw: Boolean = false,
    val isMedia: Boolean = false,
    val thumbnailUrl: String? = null,
    val visibilityStatus: ItemVisibilityStatus = ItemVisibilityStatus.LIVE_UNVERIFIED,
    val sources: Set<SourceKind> = emptySet(),
    val isBookmarked: Boolean = false,
)
