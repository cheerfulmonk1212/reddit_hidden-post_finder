package com.redtrace.app.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "cached_activities",
    indices = [
        Index(value = ["username_lower"]),
        Index(value = ["cached_at_epoch_millis"]),
    ],
)
data class CachedActivityEntity(
    @PrimaryKey
    @ColumnInfo(name = "fullname")
    val fullname: String,
    @ColumnInfo(name = "username_lower")
    val usernameLower: String,
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "kind")
    val kind: String,
    @ColumnInfo(name = "author")
    val author: String,
    @ColumnInfo(name = "subreddit")
    val subreddit: String,
    @ColumnInfo(name = "title")
    val title: String?,
    @ColumnInfo(name = "body")
    val body: String,
    @ColumnInfo(name = "url")
    val url: String?,
    @ColumnInfo(name = "permalink")
    val permalink: String,
    @ColumnInfo(name = "score")
    val score: Int,
    @ColumnInfo(name = "num_comments")
    val numComments: Int?,
    @ColumnInfo(name = "created_utc_seconds")
    val createdUtcSeconds: Long,
    @ColumnInfo(name = "link_id")
    val linkId: String?,
    @ColumnInfo(name = "parent_id")
    val parentId: String?,
    @ColumnInfo(name = "is_nsfw")
    val isNsfw: Boolean,
    @ColumnInfo(name = "is_media")
    val isMedia: Boolean,
    @ColumnInfo(name = "thumbnail_url")
    val thumbnailUrl: String?,
    @ColumnInfo(name = "visibility_status")
    val visibilityStatus: String,
    @ColumnInfo(name = "sources_csv")
    val sourcesCsv: String,
    @ColumnInfo(name = "cached_at_epoch_millis")
    val cachedAtEpochMillis: Long,
)

@Entity(
    tableName = "cached_profiles",
    indices = [
        Index(value = ["fetched_at_epoch_millis"]),
    ],
)
data class CachedProfileEntity(
    @PrimaryKey
    @ColumnInfo(name = "username_lower")
    val usernameLower: String,
    @ColumnInfo(name = "username")
    val username: String,
    @ColumnInfo(name = "status")
    val status: String,
    @ColumnInfo(name = "created_utc_seconds")
    val createdUtcSeconds: Long?,
    @ColumnInfo(name = "link_karma")
    val linkKarma: Int?,
    @ColumnInfo(name = "comment_karma")
    val commentKarma: Int?,
    @ColumnInfo(name = "icon_url")
    val iconUrl: String?,
    @ColumnInfo(name = "is_verified_live")
    val isVerifiedLive: Boolean,
    @ColumnInfo(name = "live_probe_http_code")
    val liveProbeHttpCode: Int?,
    @ColumnInfo(name = "total_retrieved_items")
    val totalRetrievedItems: Int,
    @ColumnInfo(name = "live_visible_count")
    val liveVisibleCount: Int,
    @ColumnInfo(name = "hidden_from_profile_count")
    val hiddenFromProfileCount: Int,
    @ColumnInfo(name = "archived_deleted_count")
    val archivedDeletedCount: Int,
    @ColumnInfo(name = "live_unverified_count")
    val liveUnverifiedCount: Int,
    @ColumnInfo(name = "source_health_json")
    val sourceHealthJson: String,
    @ColumnInfo(name = "next_cursor_json")
    val nextCursorJson: String,
    @ColumnInfo(name = "fetched_at_epoch_millis")
    val fetchedAtEpochMillis: Long,
)

@Entity(
    tableName = "recent_searches",
    indices = [
        Index(value = ["searched_at_epoch_millis"]),
    ],
)
data class RecentSearchEntity(
    @PrimaryKey
    @ColumnInfo(name = "username_lower")
    val usernameLower: String,
    @ColumnInfo(name = "username")
    val username: String,
    @ColumnInfo(name = "status")
    val status: String,
    @ColumnInfo(name = "searched_at_epoch_millis")
    val searchedAtEpochMillis: Long,
)

@Entity(
    tableName = "bookmarked_profiles",
    indices = [
        Index(value = ["bookmarked_at_epoch_millis"]),
    ],
)
data class BookmarkedProfileEntity(
    @PrimaryKey
    @ColumnInfo(name = "username_lower")
    val usernameLower: String,
    @ColumnInfo(name = "username")
    val username: String,
    @ColumnInfo(name = "status")
    val status: String,
    @ColumnInfo(name = "bookmarked_at_epoch_millis")
    val bookmarkedAtEpochMillis: Long,
)

@Entity(
    tableName = "bookmarked_items",
    indices = [
        Index(value = ["bookmarked_at_epoch_millis"]),
    ],
)
data class BookmarkedItemEntity(
    @PrimaryKey
    @ColumnInfo(name = "fullname")
    val fullname: String,
    @ColumnInfo(name = "id")
    val id: String,
    @ColumnInfo(name = "kind")
    val kind: String,
    @ColumnInfo(name = "author")
    val author: String,
    @ColumnInfo(name = "subreddit")
    val subreddit: String,
    @ColumnInfo(name = "title")
    val title: String?,
    @ColumnInfo(name = "body")
    val body: String,
    @ColumnInfo(name = "url")
    val url: String?,
    @ColumnInfo(name = "permalink")
    val permalink: String,
    @ColumnInfo(name = "score")
    val score: Int,
    @ColumnInfo(name = "num_comments")
    val numComments: Int?,
    @ColumnInfo(name = "created_utc_seconds")
    val createdUtcSeconds: Long,
    @ColumnInfo(name = "link_id")
    val linkId: String?,
    @ColumnInfo(name = "parent_id")
    val parentId: String?,
    @ColumnInfo(name = "is_nsfw")
    val isNsfw: Boolean,
    @ColumnInfo(name = "is_media")
    val isMedia: Boolean,
    @ColumnInfo(name = "thumbnail_url")
    val thumbnailUrl: String?,
    @ColumnInfo(name = "visibility_status")
    val visibilityStatus: String,
    @ColumnInfo(name = "sources_csv")
    val sourcesCsv: String,
    @ColumnInfo(name = "bookmarked_at_epoch_millis")
    val bookmarkedAtEpochMillis: Long,
)
