package com.redtrace.app.domain

import com.redtrace.app.domain.model.ActivityKind
import com.redtrace.app.domain.model.ItemVisibilityStatus
import com.redtrace.app.domain.model.ProfileStatus
import com.redtrace.app.domain.model.ProfileSummary
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.model.SourceHealth
import com.redtrace.app.domain.model.SourceKind
import com.redtrace.app.domain.model.SourceState
import com.redtrace.app.domain.parser.AnalyticsCalculator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnalyticsCalculatorTest {

    // 1970-01-05T00:00:00Z was a Monday.
    private val monday = 345_600L
    private val hour = 3_600L

    private fun item(
        id: String,
        sub: String = "test",
        kind: ActivityKind = ActivityKind.POST,
        score: Int = 1,
        created: Long = monday,
        status: ItemVisibilityStatus = ItemVisibilityStatus.LIVE_VISIBLE,
    ) = RedditActivityItem(
        fullname = (if (kind == ActivityKind.POST) "t3_" else "t1_") + id,
        id = id,
        kind = kind,
        author = "spez",
        subreddit = sub,
        permalink = "/r/$sub/comments/$id/",
        score = score,
        createdUtcSeconds = created,
        visibilityStatus = status,
    )

    @Test
    fun subredditRankingByCountThenScoreThenName() {
        val items = listOf(
            item("a1", "Alpha"), item("a2", "alpha", ActivityKind.COMMENT, score = 5),
            item("a3", "ALPHA", score = 2),
            item("b1", "beta", score = 100), item("b2", "beta", score = 100),
            item("c1", "gamma", score = 1), item("c2", "gamma", score = 1),
            item("d1", "r/delta", score = 7),
        )
        val stats = AnalyticsCalculator.computeSubredditStats(items)
        assertEquals(listOf("Alpha", "beta", "gamma", "delta"), stats.map { it.subreddit })
        val alpha = stats[0]
        assertEquals(2, alpha.postCount)
        assertEquals(1, alpha.commentCount)
        assertEquals(3, alpha.totalCount)
        assertEquals(8, alpha.totalScore)
        assertEquals(200, stats[1].totalScore)
    }

    @Test
    fun subredditStatsEmptyAndBlankNames() {
        assertTrue(AnalyticsCalculator.computeSubredditStats(emptyList()).isEmpty())
        assertTrue(AnalyticsCalculator.computeSubredditStats(listOf(item("x", sub = " "))).isEmpty())
    }

    @Test
    fun cadenceUtcPlacesItemsByDayAndHour() {
        val items = listOf(
            item("a", created = monday), // Mon 00
            item("b", created = monday + 23 * hour), // Mon 23
            item("c", created = monday + 24 * hour + 5 * hour), // Tue 05
            item("d", created = monday + 6 * 24 * hour + 12 * hour), // Sun 12
            item("e", created = monday + 6 * 24 * hour + 12 * hour + 59 * 60), // Sun 12
        )
        val m = AnalyticsCalculator.computeCadenceMatrix(items)
        assertEquals(7, m.countsByDayAndHour.size)
        assertTrue(m.countsByDayAndHour.all { it.size == 24 })
        assertEquals(1, m.countsByDayAndHour[0][0])
        assertEquals(1, m.countsByDayAndHour[0][23])
        assertEquals(1, m.countsByDayAndHour[1][5])
        assertEquals(2, m.countsByDayAndHour[6][12])
        assertEquals(5, m.totalItems)
        assertEquals(5, m.countsByDayAndHour.sumOf { it.sum() })
        assertEquals(2, m.maxCellCount)
        assertEquals(0, m.timezoneOffsetMinutes)
    }

    @Test
    fun cadenceTimezoneOffsetShiftsDayAndHour() {
        val items = listOf(
            item("a", created = monday + 23 * hour), // Mon 23:00Z
            item("b", created = monday + 30 * 60), // Mon 00:30Z
        )
        val plus2 = AnalyticsCalculator.computeCadenceMatrix(items, timezoneOffsetMinutes = 120)
        assertEquals(1, plus2.countsByDayAndHour[1][1]) // Tue 01:00
        assertEquals(1, plus2.countsByDayAndHour[0][2]) // Mon 02:30
        assertEquals(120, plus2.timezoneOffsetMinutes)

        val minus1 = AnalyticsCalculator.computeCadenceMatrix(items, timezoneOffsetMinutes = -60)
        assertEquals(1, minus1.countsByDayAndHour[0][22]) // Mon 22:00
        assertEquals(1, minus1.countsByDayAndHour[6][23]) // Sun 23:30
    }

    @Test
    fun cadenceFractionalOffsetAndClamping() {
        val items = listOf(item("a", created = monday + 23 * hour + 40 * 60)) // Mon 23:40Z
        val india = AnalyticsCalculator.computeCadenceMatrix(items, timezoneOffsetMinutes = 330)
        assertEquals(1, india.countsByDayAndHour[1][5]) // Tue 05:10
        val clamped = AnalyticsCalculator.computeCadenceMatrix(items, timezoneOffsetMinutes = 100_000)
        assertEquals(18 * 60, clamped.timezoneOffsetMinutes)
    }

    @Test
    fun cadenceIgnoresNonPositiveTimestamps() {
        val m = AnalyticsCalculator.computeCadenceMatrix(listOf(item("a", created = 0L), item("b", created = -5L)))
        assertEquals(0, m.totalItems)
        assertEquals(0, m.maxCellCount)
    }

    @Test
    fun computeProducesUtcAndLocalCadence() {
        val s = AnalyticsCalculator.compute(
            username = "spez",
            items = listOf(item("a", created = monday + 23 * hour)),
            localTimezoneOffsetMinutes = 120,
        )
        assertEquals(1, s.cadenceUtc.countsByDayAndHour[0][23])
        assertEquals(1, s.cadenceLocal.countsByDayAndHour[1][1])
        assertEquals("spez", s.username)
    }

    @Test
    fun visibilitySummaryCountsAndPercentage() {
        val items = listOf(
            item("a", status = ItemVisibilityStatus.LIVE_VISIBLE),
            item("b", kind = ActivityKind.COMMENT, status = ItemVisibilityStatus.HIDDEN_FROM_PROFILE),
            item("c", kind = ActivityKind.COMMENT, status = ItemVisibilityStatus.ARCHIVED_DELETED_OR_REMOVED),
            item("d", status = ItemVisibilityStatus.LIVE_UNVERIFIED),
        )
        val s = AnalyticsCalculator.compute("spez", items)
        assertEquals(4, s.totalItems)
        assertEquals(2, s.totalPosts)
        assertEquals(2, s.totalComments)
        assertEquals(1, s.liveVisibleCount)
        assertEquals(1, s.hiddenFromProfileCount)
        assertEquals(1, s.archivedDeletedCount)
        assertEquals(1, s.liveUnverifiedCount)
        assertEquals(50.0, s.hiddenOrDeletedPercentage, 1e-9)
        assertEquals(ProfileStatus.UNKNOWN, s.profileStatus)
        assertFalse(s.isLiveVerificationRateLimited)
    }

    @Test
    fun unverifiedItemsAreNotCountedAsHiddenOrDeleted() {
        val items = List(5) { item("u$it", status = ItemVisibilityStatus.LIVE_UNVERIFIED) }
        assertEquals(0.0, AnalyticsCalculator.compute("spez", items).hiddenOrDeletedPercentage, 1e-9)
    }

    @Test
    fun emptyItemsGiveZeroPercentNotNaN() {
        val s = AnalyticsCalculator.compute("spez", emptyList())
        assertEquals(0.0, s.hiddenOrDeletedPercentage, 0.0)
        assertEquals(0, s.totalItems)
        assertTrue(s.topSubreddits.isEmpty())
    }

    @Test
    fun rateLimitedFlag() {
        fun flag(p: ProfileSummary?) = AnalyticsCalculator.compute("spez", emptyList(), p).isLiveVerificationRateLimited

        assertFalse(flag(null))
        assertFalse(flag(ProfileSummary("spez", ProfileStatus.ACTIVE_PUBLIC)))
        assertTrue(flag(ProfileSummary("spez", ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED)))
        assertTrue(flag(ProfileSummary("spez", ProfileStatus.UNKNOWN, liveProbeHttpCode = 429)))
        assertTrue(flag(ProfileSummary("spez", ProfileStatus.UNKNOWN, liveProbeHttpCode = 403)))
        assertFalse(flag(ProfileSummary("spez", ProfileStatus.ACTIVE_PUBLIC, liveProbeHttpCode = 200)))
        assertTrue(
            flag(
                ProfileSummary(
                    "spez", ProfileStatus.UNKNOWN,
                    sourceHealth = listOf(SourceHealth(SourceKind.REDDIT_LIVE, SourceState.RATE_LIMITED, 429)),
                ),
            ),
        )
        assertFalse(
            flag(
                ProfileSummary(
                    "spez", ProfileStatus.ACTIVE_PUBLIC,
                    sourceHealth = listOf(SourceHealth(SourceKind.PULLPUSH, SourceState.RATE_LIMITED, 429)),
                ),
            ),
        )
    }

    @Test
    fun profileSummaryFieldsPropagate() {
        val p = ProfileSummary("spez", ProfileStatus.CURATED_HIDDEN, createdUtcSeconds = 1_200_000_000L)
        val s = AnalyticsCalculator.compute("spez", emptyList(), p)
        assertEquals(ProfileStatus.CURATED_HIDDEN, s.profileStatus)
        assertEquals(1_200_000_000L, s.accountCreatedUtcSeconds)
    }
}
