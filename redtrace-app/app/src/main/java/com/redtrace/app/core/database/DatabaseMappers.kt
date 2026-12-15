package com.redtrace.app.core.database

import com.redtrace.app.core.database.entity.BookmarkedItemEntity
import com.redtrace.app.core.database.entity.BookmarkedProfileEntity
import com.redtrace.app.core.database.entity.CachedActivityEntity
import com.redtrace.app.core.database.entity.CachedProfileEntity
import com.redtrace.app.core.database.entity.RecentSearchEntity
import com.redtrace.app.domain.model.ActivityKind
import com.redtrace.app.domain.model.BookmarkedProfile
import com.redtrace.app.domain.model.ItemVisibilityStatus
import com.redtrace.app.domain.model.PaginationCursor
import com.redtrace.app.domain.model.ProfileStatus
import com.redtrace.app.domain.model.ProfileSummary
import com.redtrace.app.domain.model.RecentSearch
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.model.SourceHealth
import com.redtrace.app.domain.model.SourceKind
import com.redtrace.app.domain.model.SourceState
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal data class SerializedSourceHealth(
    val source: String,
    val state: String,
    val httpCode: Int? = null,
    val itemCount: Int = 0,
    val retryAfterSeconds: Long? = null,
    val message: String? = null,
)

@Serializable
internal data class SerializedPaginationCursor(
    val arcticShiftPostsBeforeUtc: Long? = null,
    val arcticShiftCommentsBeforeUtc: Long? = null,
    val redditSearchAfterFullname: String? = null,
    val pullPushPostsBeforeUtc: Long? = null,
    val pullPushCommentsBeforeUtc: Long? = null,
    val hasMore: Boolean = false,
)

internal object DatabaseMappers {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    fun RedditActivityItem.toCachedEntity(
        usernameLower: String,
        cachedAtEpochMillis: Long,
    ): CachedActivityEntity = CachedActivityEntity(
        fullname = fullname,
        usernameLower = usernameLower,
        id = id,
        kind = kind.name,
        author = author,
        subreddit = subreddit,
        title = title,
        body = body,
        url = url,
        permalink = permalink,
        score = score,
        numComments = numComments,
        createdUtcSeconds = createdUtcSeconds,
        linkId = linkId,
        parentId = parentId,
        isNsfw = isNsfw,
        isMedia = isMedia,
        thumbnailUrl = thumbnailUrl,
        visibilityStatus = visibilityStatus.name,
        sourcesCsv = sources.joinToString(",") { it.name },
        cachedAtEpochMillis = cachedAtEpochMillis,
    )

    fun CachedActivityEntity.toDomain(isBookmarked: Boolean): RedditActivityItem = RedditActivityItem(
        fullname = fullname,
        id = id,
        kind = parseEnumOrDefault(kind, ActivityKind.POST),
        author = author,
        subreddit = subreddit,
        title = title,
        body = body,
        url = url,
        permalink = permalink,
        score = score,
        numComments = numComments,
        createdUtcSeconds = createdUtcSeconds,
        linkId = linkId,
        parentId = parentId,
        isNsfw = isNsfw,
        isMedia = isMedia,
        thumbnailUrl = thumbnailUrl,
        visibilityStatus = parseEnumOrDefault(visibilityStatus, ItemVisibilityStatus.LIVE_UNVERIFIED),
        sources = parseSourcesCsv(sourcesCsv),
        isBookmarked = isBookmarked,
    )

    fun CachedActivityEntity.toBookmarkedItemEntity(bookmarkedAtEpochMillis: Long): BookmarkedItemEntity =
        BookmarkedItemEntity(
            fullname = fullname,
            id = id,
            kind = kind,
            author = author,
            subreddit = subreddit,
            title = title,
            body = body,
            url = url,
            permalink = permalink,
            score = score,
            numComments = numComments,
            createdUtcSeconds = createdUtcSeconds,
            linkId = linkId,
            parentId = parentId,
            isNsfw = isNsfw,
            isMedia = isMedia,
            thumbnailUrl = thumbnailUrl,
            visibilityStatus = visibilityStatus,
            sourcesCsv = sourcesCsv,
            bookmarkedAtEpochMillis = bookmarkedAtEpochMillis,
        )

    fun BookmarkedItemEntity.toDomain(): RedditActivityItem = RedditActivityItem(
        fullname = fullname,
        id = id,
        kind = parseEnumOrDefault(kind, ActivityKind.POST),
        author = author,
        subreddit = subreddit,
        title = title,
        body = body,
        url = url,
        permalink = permalink,
        score = score,
        numComments = numComments,
        createdUtcSeconds = createdUtcSeconds,
        linkId = linkId,
        parentId = parentId,
        isNsfw = isNsfw,
        isMedia = isMedia,
        thumbnailUrl = thumbnailUrl,
        visibilityStatus = parseEnumOrDefault(visibilityStatus, ItemVisibilityStatus.LIVE_UNVERIFIED),
        sources = parseSourcesCsv(sourcesCsv),
        isBookmarked = true,
    )

    fun ProfileSummary.toCachedEntity(
        usernameLower: String,
        nextCursor: PaginationCursor,
    ): CachedProfileEntity = CachedProfileEntity(
        usernameLower = usernameLower,
        username = username,
        status = status.name,
        createdUtcSeconds = createdUtcSeconds,
        linkKarma = linkKarma,
        commentKarma = commentKarma,
        iconUrl = iconUrl,
        isVerifiedLive = isVerifiedLive,
        liveProbeHttpCode = liveProbeHttpCode,
        totalRetrievedItems = totalRetrievedItems,
        liveVisibleCount = liveVisibleCount,
        hiddenFromProfileCount = hiddenFromProfileCount,
        archivedDeletedCount = archivedDeletedCount,
        liveUnverifiedCount = liveUnverifiedCount,
        sourceHealthJson = encodeSourceHealth(sourceHealth),
        nextCursorJson = encodeCursor(nextCursor),
        fetchedAtEpochMillis = fetchedAtEpochMillis,
    )

    fun CachedProfileEntity.toDomain(): ProfileSummary = ProfileSummary(
        username = username,
        status = parseEnumOrDefault(status, ProfileStatus.UNKNOWN),
        createdUtcSeconds = createdUtcSeconds,
        linkKarma = linkKarma,
        commentKarma = commentKarma,
        iconUrl = iconUrl,
        isVerifiedLive = isVerifiedLive,
        liveProbeHttpCode = liveProbeHttpCode,
        totalRetrievedItems = totalRetrievedItems,
        liveVisibleCount = liveVisibleCount,
        hiddenFromProfileCount = hiddenFromProfileCount,
        archivedDeletedCount = archivedDeletedCount,
        liveUnverifiedCount = liveUnverifiedCount,
        sourceHealth = decodeSourceHealth(sourceHealthJson),
        fetchedAtEpochMillis = fetchedAtEpochMillis,
    )

    fun CachedProfileEntity.toCursor(): PaginationCursor = decodeCursor(nextCursorJson)

    fun RecentSearchEntity.toDomain(): RecentSearch = RecentSearch(
        username = username,
        status = parseEnumOrDefault(status, ProfileStatus.UNKNOWN),
        searchedAtEpochMillis = searchedAtEpochMillis,
    )

    fun BookmarkedProfileEntity.toDomain(): BookmarkedProfile = BookmarkedProfile(
        username = username,
        status = parseEnumOrDefault(status, ProfileStatus.UNKNOWN),
        bookmarkedAtEpochMillis = bookmarkedAtEpochMillis,
    )

    private fun parseSourcesCsv(csv: String): Set<SourceKind> {
        if (csv.isBlank()) return emptySet()
        return csv.split(',')
            .mapNotNull { token ->
                val trimmed = token.trim()
                if (trimmed.isEmpty()) null else runCatching { SourceKind.valueOf(trimmed) }.getOrNull()
            }
            .toSet()
    }

    private fun encodeSourceHealth(health: List<SourceHealth>): String {
        val serialized = health.map { item ->
            SerializedSourceHealth(
                source = item.source.name,
                state = item.state.name,
                httpCode = item.httpCode,
                itemCount = item.itemCount,
                retryAfterSeconds = item.retryAfterSeconds,
                message = item.message,
            )
        }
        return json.encodeToString(serialized)
    }

    private fun decodeSourceHealth(raw: String): List<SourceHealth> {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            json.decodeFromString<List<SerializedSourceHealth>>(raw).mapNotNull { entry ->
                val source = runCatching { SourceKind.valueOf(entry.source) }.getOrNull() ?: return@mapNotNull null
                val state = parseEnumOrDefault(entry.state, SourceState.IDLE)
                SourceHealth(
                    source = source,
                    state = state,
                    httpCode = entry.httpCode,
                    itemCount = entry.itemCount,
                    retryAfterSeconds = entry.retryAfterSeconds,
                    message = entry.message,
                )
            }
        }.getOrDefault(emptyList())
    }

    private fun encodeCursor(cursor: PaginationCursor): String = json.encodeToString(
        SerializedPaginationCursor(
            arcticShiftPostsBeforeUtc = cursor.arcticShiftPostsBeforeUtc,
            arcticShiftCommentsBeforeUtc = cursor.arcticShiftCommentsBeforeUtc,
            redditSearchAfterFullname = cursor.redditSearchAfterFullname,
            pullPushPostsBeforeUtc = cursor.pullPushPostsBeforeUtc,
            pullPushCommentsBeforeUtc = cursor.pullPushCommentsBeforeUtc,
            hasMore = cursor.hasMore,
        ),
    )

    private fun decodeCursor(raw: String): PaginationCursor {
        if (raw.isBlank()) return PaginationCursor(hasMore = false)
        return runCatching {
            val decoded = json.decodeFromString<SerializedPaginationCursor>(raw)
            PaginationCursor(
                arcticShiftPostsBeforeUtc = decoded.arcticShiftPostsBeforeUtc,
                arcticShiftCommentsBeforeUtc = decoded.arcticShiftCommentsBeforeUtc,
                redditSearchAfterFullname = decoded.redditSearchAfterFullname,
                pullPushPostsBeforeUtc = decoded.pullPushPostsBeforeUtc,
                pullPushCommentsBeforeUtc = decoded.pullPushCommentsBeforeUtc,
                hasMore = decoded.hasMore,
            )
        }.getOrDefault(PaginationCursor(hasMore = false))
    }

    private inline fun <reified T : Enum<T>> parseEnumOrDefault(raw: String, fallback: T): T =
        runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
}
