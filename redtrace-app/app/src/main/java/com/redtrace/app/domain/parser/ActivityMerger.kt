package com.redtrace.app.domain.parser

import com.redtrace.app.domain.model.ActivityFilter
import com.redtrace.app.domain.model.ActivityKind
import com.redtrace.app.domain.model.ActivityTypeFilter
import com.redtrace.app.domain.model.ItemVisibilityStatus
import com.redtrace.app.domain.model.ProfileStatus
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.model.SortOrder
import com.redtrace.app.domain.model.SourceKind
import java.util.Locale

data class LiveProbeContext(
    val aboutHttpCode: Int? = null,
    val isSuspended: Boolean = false,
    val submittedHttpCode: Int? = null,
    val commentsHttpCode: Int? = null,
    val searchHttpCode: Int? = null,
)

object ActivityMerger {
    private val DELETED_MARKERS = setOf(
        "[deleted]",
        "[removed]",
        "[removed by reddit]",
        "[removed by moderator]",
    )

    fun extractBase36Id(rawIdOrFullname: String): String {
        val trimmed = rawIdOrFullname.trim().lowercase(Locale.ROOT)
        return when {
            trimmed.startsWith("t3_") -> trimmed.removePrefix("t3_")
            trimmed.startsWith("t1_") -> trimmed.removePrefix("t1_")
            else -> trimmed
        }
    }

    fun canonicalFullname(kind: ActivityKind, rawIdOrFullname: String): String {
        val baseId = extractBase36Id(rawIdOrFullname)
        val prefix = when (kind) {
            ActivityKind.POST -> "t3_"
            ActivityKind.COMMENT -> "t1_"
        }
        return "$prefix$baseId"
    }

    fun isDeletedOrRemovedText(text: String?): Boolean {
        if (text == null) return false
        return text.trim().lowercase(Locale.ROOT) in DELETED_MARKERS
    }

    fun classifyProfileStatus(
        probe: LiveProbeContext,
        liveProfilePostsCount: Int,
        liveProfileCommentsCount: Int,
        hasAnyRetrievedPublicItems: Boolean,
    ): ProfileStatus {
        if (probe.isSuspended) return ProfileStatus.SUSPENDED
        if (probe.aboutHttpCode == 404) return ProfileStatus.DELETED_OR_SHADOWBANNED

        val isRateLimitedOrForbidden = probe.aboutHttpCode in setOf(403, 429) ||
            (probe.submittedHttpCode in setOf(403, 429) && probe.commentsHttpCode in setOf(403, 429))

        if (isRateLimitedOrForbidden) {
            return ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED
        }

        val hasVisibleLiveItems = (probe.submittedHttpCode == 200 && liveProfilePostsCount > 0) ||
            (probe.commentsHttpCode == 200 && liveProfileCommentsCount > 0)
        if (hasVisibleLiveItems) {
            return ProfileStatus.ACTIVE_PUBLIC
        }

        val bothProfileListsEmptyWith200 =
            probe.submittedHttpCode == 200 &&
                probe.commentsHttpCode == 200 &&
                liveProfilePostsCount == 0 &&
                liveProfileCommentsCount == 0

        if (bothProfileListsEmptyWith200 && (probe.aboutHttpCode == 200 || hasAnyRetrievedPublicItems)) {
            return ProfileStatus.CURATED_HIDDEN
        }

        if (probe.submittedHttpCode in setOf(403, 429) || probe.commentsHttpCode in setOf(403, 429)) {
            return ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED
        }

        return ProfileStatus.UNKNOWN
    }

    /**
     * Merges items across live Reddit profile, live Reddit /search.json (posts only),
     * and archive sources (Arctic Shift, PullPush), deduplicating by canonical fullname
     * (`t3_{id}` / `t1_{id}`) and assigning truthful [ItemVisibilityStatus] badges.
     *
     * Rules:
     * - Never marks comments as [ItemVisibilityStatus.HIDDEN_FROM_PROFILE] solely due to
     *   absence from `/search.json` (which only indexes submissions).
     * - Never misclassifies HTTP 403/429 or failed probes as hidden or deleted.
     * - Preserves richer non-deleted archive body/title while adopting fresher live scores.
     */
    fun mergeAndClassify(
        liveProfilePosts: List<RedditActivityItem> = emptyList(),
        liveProfileComments: List<RedditActivityItem> = emptyList(),
        liveSearchPosts: List<RedditActivityItem> = emptyList(),
        archiveItems: List<RedditActivityItem> = emptyList(),
        probe: LiveProbeContext = LiveProbeContext(),
        confirmedLiveCommentFullnames: Set<String> = emptySet(),
    ): List<RedditActivityItem> {
        val liveProfilePostMap = LinkedHashMap<String, RedditActivityItem>()
        for (item in liveProfilePosts) {
            val normalized = normalizeItem(item, defaultSource = SourceKind.REDDIT_LIVE)
            liveProfilePostMap[normalized.fullname] = normalized
        }

        val liveProfileCommentMap = LinkedHashMap<String, RedditActivityItem>()
        for (item in liveProfileComments) {
            val normalized = normalizeItem(item, defaultSource = SourceKind.REDDIT_LIVE)
            liveProfileCommentMap[normalized.fullname] = normalized
        }

        val liveSearchPostMap = LinkedHashMap<String, RedditActivityItem>()
        for (item in liveSearchPosts) {
            if (item.kind != ActivityKind.POST) continue
            val normalized = normalizeItem(item, defaultSource = SourceKind.REDDIT_SEARCH)
            liveSearchPostMap[normalized.fullname] = normalized
        }

        val normalizedConfirmedComments = confirmedLiveCommentFullnames
            .map { canonicalFullname(ActivityKind.COMMENT, it) }
            .toSet()

        val grouped = LinkedHashMap<String, MutableList<RedditActivityItem>>()
        fun addToGroup(item: RedditActivityItem) {
            grouped.getOrPut(item.fullname) { mutableListOf() }.add(item)
        }

        for (item in archiveItems) {
            addToGroup(normalizeItem(item, defaultSource = SourceKind.ARCTIC_SHIFT))
        }
        for (item in liveSearchPostMap.values) {
            addToGroup(item)
        }
        for (item in liveProfilePostMap.values) {
            addToGroup(item)
        }
        for (item in liveProfileCommentMap.values) {
            addToGroup(item)
        }

        val result = ArrayList<RedditActivityItem>(grouped.size)
        for ((fullname, variants) in grouped) {
            val liveProfileItem = liveProfilePostMap[fullname] ?: liveProfileCommentMap[fullname]
            val liveSearchItem = liveSearchPostMap[fullname]
            val merged = mergeVariants(
                variants = variants,
                liveItem = liveProfileItem ?: liveSearchItem,
            )

            val visibility = resolveVisibilityStatus(
                merged = merged,
                liveProfileItem = liveProfileItem,
                liveSearchItem = liveSearchItem,
                probe = probe,
                confirmedLiveCommentFullnames = normalizedConfirmedComments,
            )

            result.add(merged.copy(visibilityStatus = visibility))
        }

        return result.sortedWith(
            compareByDescending<RedditActivityItem> { it.createdUtcSeconds }
                .thenBy { it.fullname },
        )
    }

    fun applyFilter(
        items: List<RedditActivityItem>,
        filter: ActivityFilter,
    ): List<RedditActivityItem> {
        val queryTrimmed = filter.query.trim()
        val queryLower = queryTrimmed.lowercase(Locale.ROOT)
        val queryTokens = if (!filter.exactPhrase && queryLower.isNotEmpty()) {
            queryLower.split(Regex("\\s+")).filter { it.isNotEmpty() }
        } else {
            emptyList()
        }
        val targetSubreddit = filter.subreddit?.trim()?.removePrefix("r/")?.removePrefix("R/")
            ?.takeIf { it.isNotEmpty() }

        val filtered = items.filter { item ->
            val typeMatch = when (filter.typeFilter) {
                ActivityTypeFilter.ALL -> true
                ActivityTypeFilter.POSTS -> item.kind == ActivityKind.POST
                ActivityTypeFilter.COMMENTS -> item.kind == ActivityKind.COMMENT
                ActivityTypeFilter.MEDIA_POSTS -> item.kind == ActivityKind.POST && item.isMedia
                ActivityTypeFilter.HIDDEN_OR_DELETED -> item.visibilityStatus in setOf(
                    ItemVisibilityStatus.HIDDEN_FROM_PROFILE,
                    ItemVisibilityStatus.ARCHIVED_DELETED_OR_REMOVED,
                )
            }
            if (!typeMatch) return@filter false

            if (targetSubreddit != null && !item.subreddit.equals(targetSubreddit, ignoreCase = true)) {
                return@filter false
            }

            val after = filter.dateRange.afterUtcSeconds
            if (after != null && item.createdUtcSeconds < after) return@filter false

            val before = filter.dateRange.beforeUtcSeconds
            if (before != null && item.createdUtcSeconds > before) return@filter false

            if (queryLower.isNotEmpty()) {
                val searchable = buildString {
                    if (!item.title.isNullOrBlank()) {
                        append(item.title)
                        append(' ')
                    }
                    append(item.body)
                    append(' ')
                    append(item.subreddit)
                }.lowercase(Locale.ROOT)

                val queryMatch = if (filter.exactPhrase) {
                    searchable.contains(queryLower)
                } else {
                    queryTokens.all { token -> searchable.contains(token) }
                }
                if (!queryMatch) return@filter false
            }

            true
        }

        return when (filter.sortOrder) {
            SortOrder.NEWEST -> filtered.sortedWith(
                compareByDescending<RedditActivityItem> { it.createdUtcSeconds }
                    .thenBy { it.fullname },
            )
            SortOrder.OLDEST -> filtered.sortedWith(
                compareBy<RedditActivityItem> { it.createdUtcSeconds }
                    .thenBy { it.fullname },
            )
            SortOrder.HIGHEST_SCORE -> filtered.sortedWith(
                compareByDescending<RedditActivityItem> { it.score }
                    .thenByDescending { it.createdUtcSeconds }
                    .thenBy { it.fullname },
            )
        }
    }

    private fun normalizeItem(
        item: RedditActivityItem,
        defaultSource: SourceKind,
    ): RedditActivityItem {
        val raw = item.fullname.ifBlank { item.id }
        val baseId = extractBase36Id(raw)
        val fullname = canonicalFullname(item.kind, baseId)
        val sources = item.sources.ifEmpty { setOf(defaultSource) }
        return item.copy(
            fullname = fullname,
            id = baseId,
            sources = sources,
        )
    }

    private fun mergeVariants(
        variants: List<RedditActivityItem>,
        liveItem: RedditActivityItem?,
    ): RedditActivityItem {
        val primary = liveItem ?: variants.first()
        val allSources = variants.flatMapTo(LinkedHashSet()) { it.sources }

        val bestTitle = chooseBestText(
            liveText = liveItem?.title,
            archiveTexts = variants
                .filter { it !== liveItem }
                .map { it.title },
        )

        val bestBody = chooseBestText(
            liveText = liveItem?.body,
            archiveTexts = variants
                .filter { it !== liveItem }
                .map { it.body },
        ).orEmpty()

        val bestScore = liveItem?.score ?: variants.maxOf { it.score }
        val bestNumComments = liveItem?.numComments ?: variants.firstNotNullOfOrNull { it.numComments }
        val bestUrl = liveItem?.url?.takeIf { it.isNotBlank() }
            ?: variants.firstNotNullOfOrNull { it.url?.takeIf(String::isNotBlank) }
        val bestPermalink = liveItem?.permalink?.takeIf { it.isNotBlank() }
            ?: variants.firstOrNull { it.permalink.isNotBlank() }?.permalink.orEmpty()
        val bestThumb = liveItem?.thumbnailUrl?.takeIf { it.isNotBlank() }
            ?: variants.firstNotNullOfOrNull { it.thumbnailUrl?.takeIf(String::isNotBlank) }
        val bestLinkId = variants.firstNotNullOfOrNull { it.linkId?.takeIf(String::isNotBlank) }
        val bestParentId = variants.firstNotNullOfOrNull { it.parentId?.takeIf(String::isNotBlank) }
        val bestCreated = liveItem?.createdUtcSeconds?.takeIf { it > 0L }
            ?: variants.firstOrNull { it.createdUtcSeconds > 0L }?.createdUtcSeconds
            ?: primary.createdUtcSeconds

        return primary.copy(
            title = bestTitle,
            body = bestBody,
            score = bestScore,
            numComments = bestNumComments,
            url = bestUrl,
            permalink = bestPermalink,
            thumbnailUrl = bestThumb,
            linkId = bestLinkId,
            parentId = bestParentId,
            createdUtcSeconds = bestCreated,
            isNsfw = variants.any { it.isNsfw },
            isMedia = variants.any { it.isMedia },
            isBookmarked = variants.any { it.isBookmarked },
            sources = allSources,
        )
    }

    private fun chooseBestText(
        liveText: String?,
        archiveTexts: List<String?>,
    ): String? {
        val intactArchive = archiveTexts
            .filterNotNull()
            .filter { it.isNotBlank() && !isDeletedOrRemovedText(it) }
            .maxByOrNull { it.length }

        if (liveText != null && liveText.isNotBlank() && !isDeletedOrRemovedText(liveText)) {
            return liveText
        }
        if (intactArchive != null) {
            return intactArchive
        }
        return liveText ?: archiveTexts.firstOrNull { !it.isNullOrBlank() }
    }

    private fun resolveVisibilityStatus(
        merged: RedditActivityItem,
        liveProfileItem: RedditActivityItem?,
        liveSearchItem: RedditActivityItem?,
        probe: LiveProbeContext,
        confirmedLiveCommentFullnames: Set<String>,
    ): ItemVisibilityStatus {
        val liveCheckTarget = liveProfileItem ?: liveSearchItem
        if (liveCheckTarget != null) {
            val liveBodyDeleted = isDeletedOrRemovedText(liveCheckTarget.body)
            val liveTitleDeleted = isDeletedOrRemovedText(liveCheckTarget.title)
            val liveAuthorDeleted = isDeletedOrRemovedText(liveCheckTarget.author)
            if (liveBodyDeleted || liveTitleDeleted || liveAuthorDeleted) {
                return ItemVisibilityStatus.ARCHIVED_DELETED_OR_REMOVED
            }
        }

        if (liveProfileItem != null) {
            return ItemVisibilityStatus.LIVE_VISIBLE
        }

        return when (merged.kind) {
            ActivityKind.POST -> {
                if (probe.submittedHttpCode != 200) {
                    ItemVisibilityStatus.LIVE_UNVERIFIED
                } else if (liveSearchItem != null) {
                    ItemVisibilityStatus.HIDDEN_FROM_PROFILE
                } else {
                    ItemVisibilityStatus.LIVE_UNVERIFIED
                }
            }
            ActivityKind.COMMENT -> {
                if (probe.commentsHttpCode != 200) {
                    ItemVisibilityStatus.LIVE_UNVERIFIED
                } else if (merged.fullname in confirmedLiveCommentFullnames) {
                    ItemVisibilityStatus.HIDDEN_FROM_PROFILE
                } else {
                    // Never mark comments hidden solely because they are absent from /search.json.
                    ItemVisibilityStatus.LIVE_UNVERIFIED
                }
            }
        }
    }
}
