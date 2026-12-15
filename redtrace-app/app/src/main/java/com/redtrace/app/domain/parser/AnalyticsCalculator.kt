package com.redtrace.app.domain.parser

import com.redtrace.app.domain.model.ActivityKind
import com.redtrace.app.domain.model.AnalyticsSummary
import com.redtrace.app.domain.model.ItemVisibilityStatus
import com.redtrace.app.domain.model.PostingCadenceMatrix
import com.redtrace.app.domain.model.ProfileStatus
import com.redtrace.app.domain.model.ProfileSummary
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.model.SourceKind
import com.redtrace.app.domain.model.SourceState
import com.redtrace.app.domain.model.SubredditStat
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

object AnalyticsCalculator {
    private const val DAYS_PER_WEEK = 7
    private const val HOURS_PER_DAY = 24
    private const val MIN_OFFSET_MINUTES = -18 * 60
    private const val MAX_OFFSET_MINUTES = 18 * 60

    fun compute(
        username: String,
        items: List<RedditActivityItem>,
        profileSummary: ProfileSummary? = null,
        localTimezoneOffsetMinutes: Int = 0,
    ): AnalyticsSummary {
        var totalPosts = 0
        var totalComments = 0
        var liveVisible = 0
        var hiddenFromProfile = 0
        var archivedDeleted = 0
        var liveUnverified = 0

        for (item in items) {
            when (item.kind) {
                ActivityKind.POST -> totalPosts++
                ActivityKind.COMMENT -> totalComments++
            }
            when (item.visibilityStatus) {
                ItemVisibilityStatus.LIVE_VISIBLE -> liveVisible++
                ItemVisibilityStatus.HIDDEN_FROM_PROFILE -> hiddenFromProfile++
                ItemVisibilityStatus.ARCHIVED_DELETED_OR_REMOVED -> archivedDeleted++
                ItemVisibilityStatus.LIVE_UNVERIFIED -> liveUnverified++
            }
        }

        val totalItems = items.size
        val hiddenOrDeletedCount = hiddenFromProfile + archivedDeleted
        val hiddenOrDeletedPct = if (totalItems == 0) {
            0.0
        } else {
            (hiddenOrDeletedCount.toDouble() * 100.0) / totalItems.toDouble()
        }

        val isRateLimited = profileSummary?.status == ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED ||
            profileSummary?.liveProbeHttpCode in setOf(403, 429) ||
            (profileSummary?.sourceHealth?.any {
                it.source == SourceKind.REDDIT_LIVE &&
                    it.state in setOf(SourceState.RATE_LIMITED, SourceState.FORBIDDEN)
            } == true)

        return AnalyticsSummary(
            username = username,
            profileStatus = profileSummary?.status ?: ProfileStatus.UNKNOWN,
            accountCreatedUtcSeconds = profileSummary?.createdUtcSeconds,
            totalItems = totalItems,
            totalPosts = totalPosts,
            totalComments = totalComments,
            liveVisibleCount = liveVisible,
            hiddenFromProfileCount = hiddenFromProfile,
            archivedDeletedCount = archivedDeleted,
            liveUnverifiedCount = liveUnverified,
            hiddenOrDeletedPercentage = hiddenOrDeletedPct,
            isLiveVerificationRateLimited = isRateLimited,
            topSubreddits = computeSubredditStats(items),
            cadenceUtc = computeCadenceMatrix(items, timezoneOffsetMinutes = 0),
            cadenceLocal = computeCadenceMatrix(items, timezoneOffsetMinutes = localTimezoneOffsetMinutes),
        )
    }

    fun computeSubredditStats(items: List<RedditActivityItem>): List<SubredditStat> {
        if (items.isEmpty()) return emptyList()

        class MutableStat(
            val displayName: String,
            var postCount: Int = 0,
            var commentCount: Int = 0,
            var totalScore: Int = 0,
        )

        val statsByLower = LinkedHashMap<String, MutableStat>()
        for (item in items) {
            val cleanName = item.subreddit.trim().removePrefix("r/").removePrefix("R/")
            if (cleanName.isEmpty()) continue
            val key = cleanName.lowercase(Locale.ROOT)
            val stat = statsByLower.getOrPut(key) { MutableStat(displayName = cleanName) }
            when (item.kind) {
                ActivityKind.POST -> stat.postCount++
                ActivityKind.COMMENT -> stat.commentCount++
            }
            stat.totalScore += item.score
        }

        return statsByLower.values
            .map {
                SubredditStat(
                    subreddit = it.displayName,
                    postCount = it.postCount,
                    commentCount = it.commentCount,
                    totalScore = it.totalScore,
                )
            }
            .sortedWith(
                compareByDescending<SubredditStat> { it.totalCount }
                    .thenByDescending { it.totalScore }
                    .thenBy { it.subreddit.lowercase(Locale.ROOT) },
            )
    }

    fun computeCadenceMatrix(
        items: List<RedditActivityItem>,
        timezoneOffsetMinutes: Int = 0,
    ): PostingCadenceMatrix {
        val clampedOffset = timezoneOffsetMinutes.coerceIn(MIN_OFFSET_MINUTES, MAX_OFFSET_MINUTES)
        val zoneOffset = ZoneOffset.ofTotalSeconds(clampedOffset * 60)
        val grid = Array(DAYS_PER_WEEK) { IntArray(HOURS_PER_DAY) }

        var maxCount = 0
        var validItems = 0
        for (item in items) {
            if (item.createdUtcSeconds <= 0L) continue
            val dateTime = Instant.ofEpochSecond(item.createdUtcSeconds).atOffset(zoneOffset)
            val dayIndex = dateTime.dayOfWeek.value - 1 // 0 = Monday .. 6 = Sunday
            val hourIndex = dateTime.hour               // 0 .. 23
            val updated = ++grid[dayIndex][hourIndex]
            if (updated > maxCount) {
                maxCount = updated
            }
            validItems++
        }

        return PostingCadenceMatrix(
            countsByDayAndHour = grid.map { row -> row.toList() },
            maxCellCount = maxCount,
            totalItems = validItems,
            timezoneOffsetMinutes = clampedOffset,
        )
    }
}
