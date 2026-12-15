package com.redtrace.app.feature.analytics

import com.redtrace.app.domain.model.ActivityFilter
import com.redtrace.app.domain.model.ActivityKind
import com.redtrace.app.domain.model.CommentContext
import com.redtrace.app.domain.model.ItemVisibilityStatus
import com.redtrace.app.domain.model.LookupPageResult
import com.redtrace.app.domain.model.PaginationCursor
import com.redtrace.app.domain.model.ProfileStatus
import com.redtrace.app.domain.model.ProfileSummary
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.model.SourceHealth
import com.redtrace.app.domain.model.SourceKind
import com.redtrace.app.domain.model.SourceState
import com.redtrace.app.domain.repository.RedditHistoryRepository
import com.redtrace.app.feature.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AnalyticsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    // 1970-01-05T00:00:00Z was a Monday.
    private val mondayUtc = 345_600L
    private val hour = 3_600L

    private fun item(
        id: String,
        sub: String,
        kind: ActivityKind = ActivityKind.POST,
        score: Int = 10,
        createdUtc: Long = mondayUtc + 23 * hour, // Mon 23:00 UTC
        status: ItemVisibilityStatus = ItemVisibilityStatus.LIVE_VISIBLE,
    ) = RedditActivityItem(
        fullname = (if (kind == ActivityKind.POST) "t3_" else "t1_") + id,
        id = id,
        kind = kind,
        author = "spez",
        subreddit = sub,
        permalink = "/r/$sub/comments/$id/",
        score = score,
        createdUtcSeconds = createdUtc,
        visibilityStatus = status,
    )

    private class FakeHistoryRepo : RedditHistoryRepository {
        val activities = MutableStateFlow<List<RedditActivityItem>>(emptyList())
        val profile = MutableStateFlow<ProfileSummary?>(null)
        var lookupHandler: (String, Boolean) -> LookupPageResult = { u, _ ->
            LookupPageResult(
                profileSummary = ProfileSummary(u, ProfileStatus.ACTIVE_PUBLIC),
                items = emptyList(),
                nextCursor = PaginationCursor(hasMore = false),
                sourceHealth = emptyList(),
            )
        }
        val lookupCalls = mutableListOf<Pair<String, Boolean>>()

        override suspend fun lookupInitial(username: String, forceRefresh: Boolean): LookupPageResult {
            lookupCalls += username to forceRefresh
            val result = lookupHandler(username, forceRefresh)
            activities.value = result.items
            profile.value = result.profileSummary
            return result
        }

        override suspend fun loadMore(username: String, cursor: PaginationCursor): LookupPageResult =
            error("unused")

        override suspend fun fetchCommentContext(comment: RedditActivityItem): CommentContext =
            error("unused")

        override fun observeActivities(username: String, filter: ActivityFilter): Flow<List<RedditActivityItem>> =
            activities

        override fun observeProfileSummary(username: String): Flow<ProfileSummary?> =
            profile
    }

    @Test
    fun computesSubredditRankingVisibilityStatsAndTimezoneToggleFromCachedData() = runTest {
        val repo = FakeHistoryRepo().apply {
            activities.value = listOf(
                item("p1", "Kotlin", score = 40, createdUtc = mondayUtc + 23 * hour, status = ItemVisibilityStatus.LIVE_VISIBLE),
                item("c1", "Kotlin", kind = ActivityKind.COMMENT, score = 15, createdUtc = mondayUtc + 23 * hour, status = ItemVisibilityStatus.HIDDEN_FROM_PROFILE),
                item("c2", "Android", kind = ActivityKind.COMMENT, score = 5, createdUtc = mondayUtc + 23 * hour, status = ItemVisibilityStatus.ARCHIVED_DELETED_OR_REMOVED),
                item("p2", "Android", score = 100, createdUtc = mondayUtc + 23 * hour, status = ItemVisibilityStatus.LIVE_UNVERIFIED),
            )
            profile.value = ProfileSummary(
                username = "spez",
                status = ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED,
                createdUtcSeconds = 1_200_000_000L,
                liveProbeHttpCode = 429,
                sourceHealth = listOf(SourceHealth(SourceKind.REDDIT_LIVE, SourceState.RATE_LIMITED, 429)),
            )
        }

        // Local offset = +120 min (UTC+02:00) -> Mon 23:00 UTC shifts to Tue 01:00 Local
        val vm = AnalyticsViewModel(repo) { 120 }
        vm.initialize("spez")

        // Cached data served immediately without hitting network lookupInitial
        assertTrue(repo.lookupCalls.isEmpty())

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertEquals(TimezoneMode.LOCAL, state.timezoneMode)
        assertFalse(state.useUtc)
        assertEquals(120, state.localTimezoneOffsetMinutes)

        val summary = state.summary!!
        assertEquals(4, summary.totalItems)
        assertEquals(2, summary.totalPosts)
        assertEquals(2, summary.totalComments)
        assertEquals(1, summary.liveVisibleCount)
        assertEquals(1, summary.hiddenFromProfileCount)
        assertEquals(1, summary.archivedDeletedCount)
        assertEquals(1, summary.liveUnverifiedCount)
        assertEquals(50.0, summary.hiddenOrDeletedPercentage, 1e-9)
        assertTrue(summary.isLiveVerificationRateLimited)
        assertEquals(1_200_000_000L, summary.accountCreatedUtcSeconds)

        // Subreddit ranking: Android & Kotlin both have 2 items, Android has higher totalScore (105 vs 55)
        assertEquals(listOf("Android", "Kotlin"), summary.topSubreddits.map { it.subreddit })
        assertEquals(105, summary.topSubreddits[0].totalScore)
        assertEquals(55, summary.topSubreddits[1].totalScore)

        // Local cadence matrix places all 4 items on Tue (index 1) hour 01
        assertEquals(4, state.activeCadenceMatrix!!.countsByDayAndHour[1][1])
        assertEquals(0, state.activeCadenceMatrix!!.countsByDayAndHour[0][23])

        // Toggle to UTC -> Mon (index 0) hour 23
        vm.toggleTimezoneMode()
        assertTrue(vm.uiState.value.useUtc)
        assertEquals(4, vm.uiState.value.activeCadenceMatrix!!.countsByDayAndHour[0][23])
        assertEquals(0, vm.uiState.value.activeCadenceMatrix!!.countsByDayAndHour[1][1])

        // Explicit set back to LOCAL
        vm.setTimezoneMode(TimezoneMode.LOCAL)
        assertEquals(TimezoneMode.LOCAL, vm.uiState.value.timezoneMode)
    }

    @Test
    fun fetchesFromRepositoryWhenCacheIsEmptyAndSupportsRefreshAndErrorHandling() = runTest {
        val repo = FakeHistoryRepo().apply {
            lookupHandler = { u, _ ->
                LookupPageResult(
                    profileSummary = ProfileSummary(u, ProfileStatus.ACTIVE_PUBLIC),
                    items = listOf(item("p1", "Kotlin")),
                    nextCursor = PaginationCursor(hasMore = false),
                    sourceHealth = emptyList(),
                )
            }
        }
        val vm = AnalyticsViewModel(repo) { 0 }

        vm.initialize("u/spez")
        assertEquals(listOf("spez" to false), repo.lookupCalls)
        assertEquals(1, vm.uiState.value.summary?.totalItems)
        assertFalse(vm.uiState.value.summary!!.isLiveVerificationRateLimited)

        // Refresh forces forceRefresh = true
        vm.refresh()
        assertEquals(listOf("spez" to false, "spez" to true), repo.lookupCalls)

        // Refresh failure surfaces error without crashing
        repo.lookupHandler = { _, _ -> throw IllegalStateException("offline") }
        vm.refresh()
        assertEquals("offline", vm.uiState.value.errorMessage)
        assertFalse(vm.uiState.value.isRefreshing)

        vm.clearError()
        assertNull(vm.uiState.value.errorMessage)
    }

    @Test
    fun blankUsernameSetsErrorWithoutCallingRepository() = runTest {
        val repo = FakeHistoryRepo()
        val vm = AnalyticsViewModel(repo) { 0 }
        vm.initialize("   ")
        assertNotNull(vm.uiState.value.errorMessage)
        assertTrue(repo.lookupCalls.isEmpty())
    }

    @Test
    fun analyticsFormattersHandleEdgeCases() {
        assertEquals("Unavailable", AnalyticsFormatters.formatCakeDay(null))
        assertEquals("Unavailable", AnalyticsFormatters.formatCakeDay(0L))
        assertEquals("Jan 1, 1970", AnalyticsFormatters.formatCakeDay(1L))

        assertEquals("Unavailable", AnalyticsFormatters.formatAccountAge(null))
        assertEquals("2y 1m", AnalyticsFormatters.formatAccountAge(0L + 1, nowEpochSeconds = (365L * 2 + 35L) * 86_400L + 1))
        assertEquals("< 1 day", AnalyticsFormatters.formatAccountAge(2_000L, nowEpochSeconds = 1_000L))

        assertEquals("UTC", AnalyticsFormatters.formatTimezoneOffset(0))
        assertEquals("UTC+05:30", AnalyticsFormatters.formatTimezoneOffset(330))
        assertEquals("UTC-04:00", AnalyticsFormatters.formatTimezoneOffset(-240))

        assertEquals("50.0%", AnalyticsFormatters.formatPercentage(50.0))
        assertEquals("100.0%", AnalyticsFormatters.formatPercentage(150.0))
        assertEquals("0.0%", AnalyticsFormatters.formatPercentage(-5.0))

        assertEquals("Peak: Tue 01:00–01:59 (4 items)", AnalyticsFormatters.formatPeakSlot(HeatmapPeak(1, 1, 4)))
        assertEquals("Peak: Mon 00:00–00:59 (1 item)", AnalyticsFormatters.formatPeakSlot(HeatmapPeak(0, 0, 1)))
    }
}
