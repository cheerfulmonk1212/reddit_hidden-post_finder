package com.redtrace.app.core.network.dto

import com.redtrace.app.domain.model.ActivityKind
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.model.SourceKind
import com.redtrace.app.domain.parser.ActivityMerger
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import java.util.Locale

internal object DtoMappers {
    private val MEDIA_POST_HINTS = setOf("image", "hosted:video", "rich:video")
    private val MEDIA_DOMAINS = setOf(
        "i.redd.it",
        "v.redd.it",
        "i.imgur.com",
        "imgur.com",
        "gfycat.com",
        "redgifs.com",
    )
    private val MEDIA_EXTENSIONS = listOf(
        ".jpg",
        ".jpeg",
        ".png",
        ".gif",
        ".webp",
        ".mp4",
        ".mov",
        ".gifv",
    )

    fun parseUtcSeconds(primitive: JsonPrimitive?): Long {
        if (primitive == null) return 0L
        primitive.longOrNull?.let { return it }
        primitive.doubleOrNull?.let { if (it.isFinite()) return it.toLong() }
        val text = primitive.content.trim()
        text.toLongOrNull()?.let { return it }
        text.toDoubleOrNull()?.let { if (it.isFinite()) return it.toLong() }
        return 0L
    }

    fun parseUtcSecondsOrNull(primitive: JsonPrimitive?): Long? {
        val parsed = parseUtcSeconds(primitive)
        return parsed.takeIf { it > 0L }
    }

    fun sanitizeHttpsUrl(raw: String?): String? {
        val cleaned = raw?.trim()?.replace("&amp;", "&")?.takeIf { it.isNotEmpty() } ?: return null
        return cleaned.takeIf { it.startsWith("https://", ignoreCase = true) }
    }

    fun resolveIconUrl(about: RedditAboutDataDto?): String? {
        if (about == null) return null
        return sanitizeHttpsUrl(about.snoovatarImg) ?: sanitizeHttpsUrl(about.iconImg)
    }

    fun ArcticShiftPostDto.toDomain(fallbackAuthor: String): RedditActivityItem? {
        val rawId = name?.takeIf { it.isNotBlank() } ?: id?.takeIf { it.isNotBlank() } ?: return null
        val baseId = ActivityMerger.extractBase36Id(rawId)
        if (baseId.isEmpty()) return null
        val subredditName = subreddit.orEmpty().trim()
        val resolvedPermalink = permalink?.takeIf { it.isNotBlank() }
            ?: buildPostPermalink(subredditName, baseId)

        return RedditActivityItem(
            fullname = ActivityMerger.canonicalFullname(ActivityKind.POST, baseId),
            id = baseId,
            kind = ActivityKind.POST,
            author = author?.takeIf { it.isNotBlank() } ?: fallbackAuthor,
            subreddit = subredditName,
            title = title,
            body = selftext.orEmpty(),
            url = url?.takeIf { it.isNotBlank() },
            permalink = resolvedPermalink,
            score = score ?: 0,
            numComments = numComments,
            createdUtcSeconds = parseUtcSeconds(createdUtc),
            isNsfw = over18 == true,
            isMedia = detectIsMedia(isVideo, isGallery, postHint, domain, url),
            thumbnailUrl = sanitizeHttpsUrl(thumbnail),
            sources = setOf(SourceKind.ARCTIC_SHIFT),
        )
    }

    fun ArcticShiftCommentDto.toDomain(fallbackAuthor: String): RedditActivityItem? {
        val rawId = name?.takeIf { it.isNotBlank() } ?: id?.takeIf { it.isNotBlank() } ?: return null
        val baseId = ActivityMerger.extractBase36Id(rawId)
        if (baseId.isEmpty()) return null
        val subredditName = subreddit.orEmpty().trim()
        val resolvedPermalink = permalink?.takeIf { it.isNotBlank() }
            ?: buildCommentPermalink(subredditName, linkId, baseId)

        return RedditActivityItem(
            fullname = ActivityMerger.canonicalFullname(ActivityKind.COMMENT, baseId),
            id = baseId,
            kind = ActivityKind.COMMENT,
            author = author?.takeIf { it.isNotBlank() } ?: fallbackAuthor,
            subreddit = subredditName,
            title = null,
            body = body.orEmpty(),
            url = null,
            permalink = resolvedPermalink,
            score = score ?: 0,
            numComments = null,
            createdUtcSeconds = parseUtcSeconds(createdUtc),
            linkId = linkId?.takeIf { it.isNotBlank() },
            parentId = parentId?.takeIf { it.isNotBlank() },
            isNsfw = over18 == true,
            isMedia = false,
            thumbnailUrl = null,
            sources = setOf(SourceKind.ARCTIC_SHIFT),
        )
    }

    fun PullPushSubmissionDto.toDomain(fallbackAuthor: String): RedditActivityItem? {
        val rawId = id?.takeIf { it.isNotBlank() } ?: return null
        val baseId = ActivityMerger.extractBase36Id(rawId)
        if (baseId.isEmpty()) return null
        val subredditName = subreddit.orEmpty().trim()
        val resolvedPermalink = permalink?.takeIf { it.isNotBlank() }
            ?: buildPostPermalink(subredditName, baseId)

        return RedditActivityItem(
            fullname = ActivityMerger.canonicalFullname(ActivityKind.POST, baseId),
            id = baseId,
            kind = ActivityKind.POST,
            author = author?.takeIf { it.isNotBlank() } ?: fallbackAuthor,
            subreddit = subredditName,
            title = title,
            body = selftext.orEmpty(),
            url = url?.takeIf { it.isNotBlank() },
            permalink = resolvedPermalink,
            score = score ?: 0,
            numComments = numComments,
            createdUtcSeconds = parseUtcSeconds(createdUtc),
            isNsfw = over18 == true,
            isMedia = detectIsMedia(isVideo, isGallery, postHint, domain, url),
            thumbnailUrl = sanitizeHttpsUrl(thumbnail),
            sources = setOf(SourceKind.PULLPUSH),
        )
    }

    fun PullPushCommentDto.toDomain(fallbackAuthor: String): RedditActivityItem? {
        val rawId = id?.takeIf { it.isNotBlank() } ?: return null
        val baseId = ActivityMerger.extractBase36Id(rawId)
        if (baseId.isEmpty()) return null
        val subredditName = subreddit.orEmpty().trim()
        val resolvedPermalink = permalink?.takeIf { it.isNotBlank() }
            ?: buildCommentPermalink(subredditName, linkId, baseId)

        return RedditActivityItem(
            fullname = ActivityMerger.canonicalFullname(ActivityKind.COMMENT, baseId),
            id = baseId,
            kind = ActivityKind.COMMENT,
            author = author?.takeIf { it.isNotBlank() } ?: fallbackAuthor,
            subreddit = subredditName,
            title = null,
            body = body.orEmpty(),
            url = null,
            permalink = resolvedPermalink,
            score = score ?: 0,
            numComments = null,
            createdUtcSeconds = parseUtcSeconds(createdUtc),
            linkId = linkId?.takeIf { it.isNotBlank() },
            parentId = parentId?.takeIf { it.isNotBlank() },
            isNsfw = over18 == true,
            isMedia = false,
            thumbnailUrl = null,
            sources = setOf(SourceKind.PULLPUSH),
        )
    }

    fun RedditListingChildDto.toDomain(
        expectedKind: ActivityKind?,
        source: SourceKind,
        fallbackAuthor: String,
    ): RedditActivityItem? {
        val thing = data ?: return null
        val resolvedKind = when (kind?.lowercase(Locale.ROOT)) {
            "t3" -> ActivityKind.POST
            "t1" -> ActivityKind.COMMENT
            else -> expectedKind ?: return null
        }
        if (expectedKind != null && resolvedKind != expectedKind) return null

        val rawId = thing.name?.takeIf { it.isNotBlank() } ?: thing.id?.takeIf { it.isNotBlank() } ?: return null
        val baseId = ActivityMerger.extractBase36Id(rawId)
        if (baseId.isEmpty()) return null

        val subredditName = thing.subreddit.orEmpty().trim()
        val resolvedPermalink = thing.permalink?.takeIf { it.isNotBlank() } ?: when (resolvedKind) {
            ActivityKind.POST -> buildPostPermalink(subredditName, baseId)
            ActivityKind.COMMENT -> buildCommentPermalink(subredditName, thing.linkId, baseId)
        }

        return RedditActivityItem(
            fullname = ActivityMerger.canonicalFullname(resolvedKind, baseId),
            id = baseId,
            kind = resolvedKind,
            author = thing.author?.takeIf { it.isNotBlank() } ?: fallbackAuthor,
            subreddit = subredditName,
            title = if (resolvedKind == ActivityKind.POST) thing.title else null,
            body = when (resolvedKind) {
                ActivityKind.POST -> thing.selftext.orEmpty()
                ActivityKind.COMMENT -> thing.body.orEmpty()
            },
            url = if (resolvedKind == ActivityKind.POST) thing.url?.takeIf { it.isNotBlank() } else null,
            permalink = resolvedPermalink,
            score = thing.score ?: 0,
            numComments = if (resolvedKind == ActivityKind.POST) thing.numComments else null,
            createdUtcSeconds = parseUtcSeconds(thing.createdUtc),
            linkId = thing.linkId?.takeIf { it.isNotBlank() },
            parentId = thing.parentId?.takeIf { it.isNotBlank() },
            isNsfw = thing.over18 == true,
            isMedia = resolvedKind == ActivityKind.POST && detectIsMedia(
                isVideo = thing.isVideo,
                isGallery = thing.isGallery,
                postHint = thing.postHint,
                domain = thing.domain,
                url = thing.url,
            ),
            thumbnailUrl = if (resolvedKind == ActivityKind.POST) sanitizeHttpsUrl(thing.thumbnail) else null,
            sources = setOf(source),
        )
    }

    private fun detectIsMedia(
        isVideo: Boolean?,
        isGallery: Boolean?,
        postHint: String?,
        domain: String?,
        url: String?,
    ): Boolean {
        if (isVideo == true || isGallery == true) return true
        if (postHint?.lowercase(Locale.ROOT) in MEDIA_POST_HINTS) return true
        if (domain?.lowercase(Locale.ROOT) in MEDIA_DOMAINS) return true
        val cleanedUrl = url?.substringBefore('?')?.substringBefore('#')?.lowercase(Locale.ROOT)
        if (cleanedUrl != null && MEDIA_EXTENSIONS.any { cleanedUrl.endsWith(it) }) return true
        return false
    }

    private fun buildPostPermalink(subreddit: String, baseId: String): String =
        if (subreddit.isNotEmpty()) "/r/$subreddit/comments/$baseId/" else "/comments/$baseId/"

    private fun buildCommentPermalink(subreddit: String, linkId: String?, baseId: String): String {
        val postId = linkId?.takeIf { it.isNotBlank() }?.let { ActivityMerger.extractBase36Id(it) }
        return when {
            subreddit.isNotEmpty() && !postId.isNullOrEmpty() -> "/r/$subreddit/comments/$postId/_/$baseId/"
            !postId.isNullOrEmpty() -> "/comments/$postId/_/$baseId/"
            else -> ""
        }
    }
}
