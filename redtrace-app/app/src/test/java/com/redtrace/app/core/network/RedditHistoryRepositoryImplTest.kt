package com.redtrace.app.core.network

import com.redtrace.app.core.database.CachedProfileSnapshot
import com.redtrace.app.core.database.HistoryCacheStore
import com.redtrace.app.core.network.api.ArcticShiftApi
import com.redtrace.app.core.network.api.PullPushApi
import com.redtrace.app.core.network.api.RedditPublicApi
import com.redtrace.app.core.network.dto.ArcticShiftCommentDto
import com.redtrace.app.core.network.dto.ArcticShiftCommentsResponse
import com.redtrace.app.core.network.dto.ArcticShiftPostDto
import com.redtrace.app.core.network.dto.ArcticShiftPostsResponse
import com.redtrace.app.core.network.dto.PullPushCommentsResponse
import com.redtrace.app.core.network.dto.PullPushSubmissionDto
import com.redtrace.app.core.network.dto.PullPushSubmissionsResponse
import com.redtrace.app.core.network.dto.RedditAboutDataDto
import com.redtrace.app.core.network.dto.RedditAboutResponse
import com.redtrace.app.core.network.dto.RedditListingChildDto
import com.redtrace.app.core.network.dto.RedditListingDataDto
import com.redtrace.app.core.network.dto.RedditListingResponse
import com.redtrace.app.core.network.dto.RedditThingDataDto
import com.redtrace.app.domain.model.ActivityFilter
import com.redtrace.app.domain.model.ActivityKind
import com.redtrace.app.domain.model.AppSettings
import com.redtrace.app.domain.model.BookmarkedProfile
import com.redtrace.app.domain.model.ItemVisibilityStatus
import com.redtrace.app.domain.model.LookupPageResult
import com.redtrace.app.domain.model.PaginationCursor
import com.redtrace.app.domain.model.ProfileStatus
import com.redtrace.app.domain.model.ProfileSummary
import com.redtrace.app.domain.model.RecentSearch
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.model.SourceHealth
import com.redtrace.app.domain.model.SourceKind
import com.redtrace.app.domain.model.SourceState
import com.redtrace.app.domain.repository.LocalVaultRepository
import com.redtrace.app.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicInteger

class RedditHistoryRepositoryImplTest {

    // ------------------------------------------------------------------ response helpers

    private fun <T> ok(body: T): Response<T> = Response.success(body)

    private fun <T> http(code: Int, retryAfter: String? = null): Response<T> {
        val raw = okhttp3.Response.Builder()
            .request(Request.Builder().url("https://example.test/").build())
            .protocol(Protocol.HTTP_1_1).code(code).message("scripted")
            .apply { if (retryAfter != null) header("Retry-After", retryAfter) }
            .body("".toResponseBody(null))
            .build()
        return Response.error("".toResponseBody(null), raw)
    }

    // ------------------------------------------------------------------ fakes

    private class FakeArctic : ArcticShiftApi {
        var posts: () -> Response<ArcticShiftPostsResponse> = { Response.success(ArcticShiftPostsResponse()) }
        var comments: () -> Response<ArcticShiftCommentsResponse> = { Response.success(ArcticShiftCommentsResponse()) }
        var byIds: () -> Response<ArcticShiftPostsResponse> = { Response.success(ArcticShiftPostsResponse()) }
        val calls = AtomicInteger()
        var lastIds: String? = null
        override suspend fun searchPosts(author: String, sort: String, limit: Int, before: Long?): Response<ArcticShiftPostsResponse> {
            calls.incrementAndGet(); return posts()
        }
        override suspend fun searchComments(author: String, sort: String, limit: Int, before: Long?): Response<ArcticShiftCommentsResponse> {
            calls.incrementAndGet(); return comments()
        }
        override suspend fun getPostsByIds(ids: String): Response<ArcticShiftPostsResponse> {
            calls.incrementAndGet(); lastIds = ids; return byIds()
        }
    }

    private class FakePullPush : PullPushApi {
        var posts: () -> Response<PullPushSubmissionsResponse> = { Response.success(PullPushSubmissionsResponse()) }
        var comments: () -> Response<PullPushCommentsResponse> = { Response.success(PullPushCommentsResponse()) }
        val calls = AtomicInteger()
        override suspend fun searchSubmissions(author: String, size: Int, sort: String, before: Long?): Response<PullPushSubmissionsResponse> {
            calls.incrementAndGet(); return posts()
        }
        override suspend fun searchComments(author: String, size: Int, sort: String, before: Long?): Response<PullPushCommentsResponse> {
            calls.incrementAndGet(); return comments()
        }
    }

    private class FakeReddit : RedditPublicApi {
        var about: () -> Response<RedditAboutResponse> = {
            Response.success(RedditAboutResponse(data = RedditAboutDataDto(name = "spez", createdUtc = JsonPrimitive(1_200_000_000L))))
        }
        var submitted: () -> Response<RedditListingResponse> = { Response.success(RedditListingResponse(data = RedditListingDataDto())) }
        var comments: () -> Response<RedditListingResponse> = { Response.success(RedditListingResponse(data = RedditListingDataDto())) }
        var search: () -> Response<RedditListingResponse> = { Response.success(RedditListingResponse(data = RedditListingDataDto())) }
        var postWithComments: () -> Response<List<RedditListingResponse>> = { Response.success(emptyList()) }
        val calls = AtomicInteger()
        override suspend fun getUserAbout(username: String, rawJson: Int): Response<RedditAboutResponse> {
            calls.incrementAndGet(); return about()
        }
        override suspend fun getUserSubmitted(username: String, limit: Int, after: String?, rawJson: Int): Response<RedditListingResponse> {
            calls.incrementAndGet(); return submitted()
        }
        override suspend fun getUserComments(username: String, limit: Int, after: String?, rawJson: Int): Response<RedditListingResponse> {
            calls.incrementAndGet(); return comments()
        }
        override suspend fun searchPosts(query: String, sort: String, limit: Int, after: String?, rawJson: Int): Response<RedditListingResponse> {
            calls.incrementAndGet(); return search()
        }
        override suspend fun getPostWithComments(postId: String, limit: Int, rawJson: Int): Response<List<RedditListingResponse>> {
            calls.incrementAndGet(); return postWithComments()
        }
    }

    private class FakeCache : HistoryCacheStore {
        var profile: CachedProfileSnapshot? = null
        var items: List<RedditActivityItem> = emptyList()
        var bookmarked: Set<String> = emptySet()
        var saves = 0
        override suspend fun getCachedProfile(usernameLower: String) = profile
        override suspend fun getCachedActivities(usernameLower: String) = items
        override suspend fun saveLookupResult(
            usernameLower: String, profile: ProfileSummary, items: List<RedditActivityItem>,
            nextCursor: PaginationCursor, replaceExisting: Boolean,
        ) {
            saves++
            this.profile = CachedProfileSnapshot(profile, nextCursor)
            this.items = items
        }
        override fun observeActivities(usernameLower: String): Flow<List<RedditActivityItem>> = flowOf(items)
        override fun observeProfileSummary(usernameLower: String): Flow<ProfileSummary?> = flowOf(profile?.summary)
        override suspend fun getBookmarkedFullnames() = bookmarked
    }

    private class FakeVault : LocalVaultRepository {
        var cacheValid = false
        val recent = mutableListOf<Pair<String, ProfileStatus>>()
        override fun observeRecentSearches(): Flow<List<RecentSearch>> = emptyFlow()
        override suspend fun recordRecentSearch(username: String, status: ProfileStatus) { recent += username to status }
        override fun observeBookmarkedProfiles(): Flow<List<BookmarkedProfile>> = emptyFlow()
        override suspend fun toggleProfileBookmark(username: String, status: ProfileStatus) = Unit
        override fun observeBookmarkedItems(): Flow<List<RedditActivityItem>> = emptyFlow()
        override suspend fun toggleItemBookmark(fullname: String) = Unit
        override suspend fun isCacheValid(username: String, ttlHours: Int, nowEpochMillis: Long) = cacheValid
        override suspend fun clearExpiredCache(ttlHours: Int, nowEpochMillis: Long) = Unit
        override suspend fun wipeAllLocalData() = Unit
    }

    private class FakeSettings : SettingsRepository {
        override val settings: Flow<AppSettings> = flowOf(AppSettings())
        override suspend fun setCacheTtlHours(hours: Int) = Unit
        override suspend fun setAutoSearchAfterOcr(enabled: Boolean) = Unit
        override suspend fun setBiometricLockEnabled(enabled: Boolean) = Unit
        override suspend fun setAmoledDarkModeEnabled(enabled: Boolean) = Unit
        override suspend fun resetDefaults() = Unit
    }

    private class Env {
        val arctic = FakeArctic()
        val pull = FakePullPush()
        val reddit = FakeReddit()
        val cache = FakeCache()
        val vault = FakeVault()
        val repo = RedditHistoryRepositoryImpl(arctic, reddit, pull, cache, vault, FakeSettings())
    }

    // ------------------------------------------------------------------ DTO builders

    private fun listing(vararg children: RedditListingChildDto, after: String? = null) =
        RedditListingResponse(data = RedditListingDataDto(after = after, children = children.toList()))

    private fun redditPost(id: String, body: String = "live body", score: Int = 99, created: Long = 3000L) =
        RedditListingChildDto(
            kind = "t3",
            data = RedditThingDataDto(
                id = id, name = "t3_$id", author = "spez", subreddit = "test", title = "T $id",
                selftext = body, score = score, createdUtc = JsonPrimitive(created),
            ),
        )

    private fun arcticPost(id: String, body: String = "archive body", score: Int = 3, created: Long = 2000L) =
        ArcticShiftPostDto(
            id = id, author = "spez", subreddit = "test", title = "T $id", selftext = body,
            score = score, createdUtc = JsonPrimitive(created),
        )

    private fun arcticComment(id: String, link: String = "t3_abc123", created: Long = 1500L) =
        ArcticShiftCommentDto(
            id = id, author = "spez", subreddit = "test", body = "comment $id", score = 2,
            createdUtc = JsonPrimitive(created), linkId = link, parentId = link,
            permalink = "/r/test/comments/${link.removePrefix("t3_")}/title/$id/",
        )

    private fun pullPost(id: String, body: String = "", created: Long = 2000L) =
        PullPushSubmissionDto(
            id = id, author = "spez", subreddit = "test", title = "T $id", selftext = body,
            score = 3, createdUtc = JsonPrimitive(created),
        )

    private fun item(result: LookupPageResult, fullname: String) =
        result.items.first { it.fullname == fullname }

    private fun health(result: LookupPageResult, kind: SourceKind): SourceHealth =
        result.sourceHealth.first { it.source == kind }

    // ------------------------------------------------------------------ tests

    @Test
    fun invalidUsernameIsRejectedWithoutAnyNetworkCall() = runTest {
        val e = Env()
        for (bad in listOf("a b", "../etc", "ab", "")) {
            val ex = runCatching { e.repo.lookupInitial(bad) }.exceptionOrNull()
            assertTrue("$bad -> $ex", ex is IllegalArgumentException)
        }
        assertEquals(0, e.reddit.calls.get() + e.arctic.calls.get() + e.pull.calls.get())
    }

    @Test
    fun dedupesAcrossArchiveSourcesAndKeepsRichArchiveText() = runTest {
        val e = Env()
        e.arctic.posts = { ok(ArcticShiftPostsResponse(listOf(arcticPost("abc", body = "full archive text")))) }
        e.pull.posts = { ok(PullPushSubmissionsResponse(listOf(pullPost("abc"), pullPost("def", created = 1000L)))) }

        val r = e.repo.lookupInitial("spez")

        assertEquals(listOf("t3_abc", "t3_def"), r.items.map { it.fullname })
        val abc = item(r, "t3_abc")
        assertEquals(setOf(SourceKind.ARCTIC_SHIFT, SourceKind.PULLPUSH), abc.sources)
        assertEquals("full archive text", abc.body)
        assertFalse(r.fromCache)
        assertEquals(1_200_000_000L, r.profileSummary.createdUtcSeconds)
        assertEquals(2, r.profileSummary.totalRetrievedItems)
    }

    @Test
    fun liveProfileItemWinsScoreAndIsLiveVisible() = runTest {
        val e = Env()
        e.arctic.posts = { ok(ArcticShiftPostsResponse(listOf(arcticPost("p1", body = "old", score = 3)))) }
        e.reddit.submitted = { ok(listing(redditPost("p1", body = "live", score = 99))) }

        val r = e.repo.lookupInitial("spez")

        val p1 = item(r, "t3_p1")
        assertEquals(ItemVisibilityStatus.LIVE_VISIBLE, p1.visibilityStatus)
        assertEquals(99, p1.score)
        assertEquals("live", p1.body)
        assertTrue(SourceKind.ARCTIC_SHIFT in p1.sources && SourceKind.REDDIT_LIVE in p1.sources)
        assertEquals(ProfileStatus.ACTIVE_PUBLIC, r.profileSummary.status)
        assertEquals(1, r.profileSummary.liveVisibleCount)
    }

    @Test
    fun postInSearchButNotInProfileIsHiddenAndCommentsAreNeverHiddenBySearchAbsence() = runTest {
        val e = Env()
        e.arctic.posts = { ok(ArcticShiftPostsResponse(listOf(arcticPost("p1"), arcticPost("p2")))) }
        e.arctic.comments = { ok(ArcticShiftCommentsResponse(listOf(arcticComment("c1"), arcticComment("c2")))) }
        e.reddit.submitted = { ok(listing(redditPost("p1"))) }
        e.reddit.search = { ok(listing(redditPost("p1"), redditPost("p2"))) }

        val r = e.repo.lookupInitial("spez")

        assertEquals(ItemVisibilityStatus.LIVE_VISIBLE, item(r, "t3_p1").visibilityStatus)
        assertEquals(ItemVisibilityStatus.HIDDEN_FROM_PROFILE, item(r, "t3_p2").visibilityStatus)
        for (c in r.items.filter { it.kind == ActivityKind.COMMENT }) {
            assertEquals(ItemVisibilityStatus.LIVE_UNVERIFIED, c.visibilityStatus)
        }
        assertEquals(1, r.profileSummary.hiddenFromProfileCount)
    }

    @Test
    fun curatedProfileDetectedWhenBothListsEmptyWith200AndArchiveHasItems() = runTest {
        val e = Env()
        e.arctic.posts = { ok(ArcticShiftPostsResponse(listOf(arcticPost("p1")))) }

        val r = e.repo.lookupInitial("spez")

        assertEquals(ProfileStatus.CURATED_HIDDEN, r.profileSummary.status)
        assertEquals(1, r.items.size)
    }

    @Test
    fun redditRateLimitDegradesGracefullyWithoutFailingArchiveSources() = runTest {
        val e = Env()
        e.arctic.posts = { ok(ArcticShiftPostsResponse(listOf(arcticPost("p1")))) }
        e.arctic.comments = { ok(ArcticShiftCommentsResponse(listOf(arcticComment("c1")))) }
        e.pull.posts = { ok(PullPushSubmissionsResponse(listOf(pullPost("p9", created = 900L)))) }
        e.reddit.about = { http(429, retryAfter = "30") }
        e.reddit.submitted = { http(429) }
        e.reddit.comments = { http(429) }
        e.reddit.search = { http(429) }

        val r = e.repo.lookupInitial("spez")

        assertEquals(3, r.items.size)
        assertTrue(r.items.all { it.visibilityStatus == ItemVisibilityStatus.LIVE_UNVERIFIED })
        assertEquals(ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED, r.profileSummary.status)
        val live = health(r, SourceKind.REDDIT_LIVE)
        assertEquals(SourceState.RATE_LIMITED, live.state)
        assertEquals(429, live.httpCode)
        assertEquals(30L, live.retryAfterSeconds)
        assertEquals(SourceState.RATE_LIMITED, health(r, SourceKind.REDDIT_SEARCH).state)
        assertEquals(SourceState.OK, health(r, SourceKind.ARCTIC_SHIFT).state)
        assertEquals(SourceState.OK, health(r, SourceKind.PULLPUSH).state)
        assertEquals(0, r.profileSummary.hiddenFromProfileCount)
        assertEquals(0, r.profileSummary.archivedDeletedCount)
    }

    @Test
    fun redditForbiddenIsNotMisclassifiedAsHiddenOrDeleted() = runTest {
        val e = Env()
        e.arctic.posts = { ok(ArcticShiftPostsResponse(listOf(arcticPost("p1")))) }
        e.reddit.about = { http(403) }
        e.reddit.submitted = { http(403) }
        e.reddit.comments = { http(403) }
        e.reddit.search = { http(403) }

        val r = e.repo.lookupInitial("spez")

        assertEquals(ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED, r.profileSummary.status)
        assertEquals(SourceState.FORBIDDEN, health(r, SourceKind.REDDIT_LIVE).state)
        assertEquals(ItemVisibilityStatus.LIVE_UNVERIFIED, r.items.single().visibilityStatus)
    }

    @Test
    fun aboutOkButListsRateLimitedIsNotVerifiedLiveAndLoadMoreStaysUnverified() = runTest {
        val e = Env()
        e.arctic.posts = { ok(ArcticShiftPostsResponse(listOf(arcticPost("p1", created = 2000L)))) }
        e.reddit.submitted = { http(429) }
        e.reddit.comments = { http(429) }
        e.reddit.search = { ok(listing(redditPost("p1", created = 2000L), after = "t3_p1")) }

        val page1 = e.repo.lookupInitial("spez")

        assertFalse("rate-limited lists must not count as verified-live", page1.profileSummary.isVerifiedLive)
        assertTrue(page1.profileSummary.liveProbeHttpCode in setOf(403, 429))
        assertEquals(ItemVisibilityStatus.LIVE_UNVERIFIED, page1.items.single().visibilityStatus)
        assertEquals("t3_p1", page1.nextCursor.redditSearchAfterFullname)

        // Page 2: search returns another post while profile lists were rate-limited on page 1.
        // Must NEVER be misclassified as HIDDEN_FROM_PROFILE.
        e.reddit.search = { ok(listing(redditPost("p2", created = 1500L), after = null)) }
        val page2 = e.repo.loadMore("spez", page1.nextCursor)
        val p2 = item(page2, "t3_p2")
        assertEquals(ItemVisibilityStatus.LIVE_UNVERIFIED, p2.visibilityStatus)
        assertFalse(page2.nextCursor.hasMore)
    }

    @Test
    fun loadMoreShortCircuitsWhenHasMoreIsFalse() = runTest {
        val e = Env()
        e.arctic.posts = { ok(ArcticShiftPostsResponse(listOf(arcticPost("p1")))) }
        val page1 = e.repo.lookupInitial("spez")
        assertFalse(page1.nextCursor.hasMore)
        val callsBefore = e.reddit.calls.get() + e.arctic.calls.get() + e.pull.calls.get()

        val page2 = e.repo.loadMore("spez", page1.nextCursor)
        assertTrue(page2.fromCache)
        assertEquals(callsBefore, e.reddit.calls.get() + e.arctic.calls.get() + e.pull.calls.get())
    }

    @Test
    fun aboutNotFoundMeansDeletedOrShadowbanned() = runTest {
        val e = Env()
        e.reddit.about = { http(404) }
        e.reddit.submitted = { http(404) }
        e.reddit.comments = { http(404) }

        val r = e.repo.lookupInitial("spez")

        assertEquals(ProfileStatus.DELETED_OR_SHADOWBANNED, r.profileSummary.status)
    }

    @Test
    fun timeoutOfflineAndServerErrorsOfOneSourceNeverFailOthers() = runTest {
        val e = Env()
        e.arctic.posts = { throw SocketTimeoutException("slow") }
        e.arctic.comments = { throw SocketTimeoutException("slow") }
        e.pull.posts = { http(500) }
        e.pull.comments = { throw UnknownHostException("no dns") }
        e.reddit.submitted = { ok(listing(redditPost("p1"))) }

        val r = e.repo.lookupInitial("spez")

        assertEquals(listOf("t3_p1"), r.items.map { it.fullname })
        assertEquals(SourceState.TIMEOUT, health(r, SourceKind.ARCTIC_SHIFT).state)
        val pull = health(r, SourceKind.PULLPUSH)
        assertTrue(pull.state == SourceState.ERROR || pull.state == SourceState.OFFLINE)
        assertEquals(SourceState.OK, health(r, SourceKind.REDDIT_LIVE).state)
    }

    @Test
    fun allSourcesDownStillReturnsResultInsteadOfThrowing() = runTest {
        val e = Env()
        e.arctic.posts = { throw UnknownHostException() }
        e.arctic.comments = { throw UnknownHostException() }
        e.pull.posts = { throw UnknownHostException() }
        e.pull.comments = { throw UnknownHostException() }
        e.reddit.about = { throw UnknownHostException() }
        e.reddit.submitted = { throw UnknownHostException() }
        e.reddit.comments = { throw UnknownHostException() }
        e.reddit.search = { throw UnknownHostException() }

        val r = e.repo.lookupInitial("spez")

        assertTrue(r.items.isEmpty())
        assertTrue(r.sourceHealth.all { it.state == SourceState.OFFLINE })
    }

    @Test
    fun fullPageSetsCursorAndShortPageEndsPagination() = runTest {
        val full = (0 until 50).map { arcticPost("p$it", created = 5000L + it) }
        val e = Env()
        e.arctic.posts = { ok(ArcticShiftPostsResponse(full)) }
        val r = e.repo.lookupInitial("spez")
        assertEquals(5000L, r.nextCursor.arcticShiftPostsBeforeUtc)
        assertNull(r.nextCursor.arcticShiftCommentsBeforeUtc)
        assertTrue(r.nextCursor.hasMore)

        val e2 = Env()
        e2.arctic.posts = { ok(ArcticShiftPostsResponse(full.take(49))) }
        val r2 = e2.repo.lookupInitial("spez")
        assertNull(r2.nextCursor.arcticShiftPostsBeforeUtc)
        assertFalse(r2.nextCursor.hasMore)
    }

    @Test
    fun freshFetchIsCachedAndRecordsRecentSearch() = runTest {
        val e = Env()
        e.arctic.posts = { ok(ArcticShiftPostsResponse(listOf(arcticPost("p1")))) }
        e.repo.lookupInitial("u/spez")
        assertEquals(1, e.cache.saves)
        assertEquals(1, e.cache.items.size)
        assertEquals(listOf("spez"), e.vault.recent.map { it.first })
    }

    @Test
    fun bookmarkedItemsAreFlagged() = runTest {
        val e = Env()
        e.cache.bookmarked = setOf("t3_p1")
        e.arctic.posts = { ok(ArcticShiftPostsResponse(listOf(arcticPost("p1"), arcticPost("p2")))) }
        val r = e.repo.lookupInitial("spez")
        assertTrue(item(r, "t3_p1").isBookmarked)
        assertFalse(item(r, "t3_p2").isBookmarked)
    }

    @Test
    fun validCacheServedWithoutNetworkUnlessForceRefresh() = runTest {
        val e = Env()
        e.arctic.posts = { ok(ArcticShiftPostsResponse(listOf(arcticPost("p1")))) }
        e.repo.lookupInitial("spez") // populate cache
        val callsAfterFirst = e.reddit.calls.get() + e.arctic.calls.get() + e.pull.calls.get()

        e.vault.cacheValid = true
        val cached = e.repo.lookupInitial("spez")
        assertTrue(cached.fromCache)
        assertEquals(listOf("t3_p1"), cached.items.map { it.fullname })
        assertEquals(callsAfterFirst, e.reddit.calls.get() + e.arctic.calls.get() + e.pull.calls.get())

        val forced = e.repo.lookupInitial("spez", forceRefresh = true)
        assertFalse(forced.fromCache)
        assertTrue(e.reddit.calls.get() + e.arctic.calls.get() + e.pull.calls.get() > callsAfterFirst)
    }

    @Test
    fun expiredCacheTriggersNetwork() = runTest {
        val e = Env()
        e.vault.cacheValid = false
        e.cache.profile = CachedProfileSnapshot(ProfileSummary("spez", ProfileStatus.UNKNOWN), PaginationCursor())
        val r = e.repo.lookupInitial("spez")
        assertFalse(r.fromCache)
        assertTrue(e.reddit.calls.get() > 0)
    }

    @Test
    fun observeActivitiesAppliesFilterAndInvalidUsernameGivesEmpty() = runTest {
        val e = Env()
        e.arctic.posts = { ok(ArcticShiftPostsResponse(listOf(arcticPost("p1", body = "kotlin rocks"), arcticPost("p2", body = "nothing")))) }
        e.repo.lookupInitial("spez")
        val flow = e.repo.observeActivities("spez", ActivityFilter(query = "kotlin"))
        assertEquals(listOf("t3_p1"), flow.first().map { it.fullname })
        assertEquals(emptyList<RedditActivityItem>(), e.repo.observeActivities("a b", ActivityFilter()).first())
        assertNull(e.repo.observeProfileSummary("a b").first())
    }

    // ------------------------------------------------------------------ comment context

    private fun commentItem(
        linkId: String? = "t3_abc123",
        permalink: String = "/r/test/comments/abc123/title/c1/",
    ) = RedditActivityItem(
        fullname = "t1_c1", id = "c1", kind = ActivityKind.COMMENT, author = "spez", subreddit = "test",
        body = "hi", permalink = permalink, createdUtcSeconds = 10L, linkId = linkId,
    )

    @Test
    fun commentContextUsesArcticShiftFirst() = runTest {
        val e = Env()
        e.arctic.byIds = { ok(ArcticShiftPostsResponse(listOf(arcticPost("abc123")))) }
        val ctx = e.repo.fetchCommentContext(commentItem())
        assertEquals("t3_abc123", ctx.parentPost?.fullname)
        assertNull(ctx.errorMessage)
        assertEquals("abc123", e.arctic.lastIds)
        assertEquals("https://www.reddit.com/r/test/comments/abc123/title/c1/", ctx.externalUrl)
        assertEquals(0, e.reddit.calls.get())
    }

    @Test
    fun commentContextFallsBackToRedditWhenArcticFails() = runTest {
        val e = Env()
        e.arctic.byIds = { http(429) }
        e.reddit.postWithComments = { ok(listOf(listing(redditPost("abc123")))) }
        val ctx = e.repo.fetchCommentContext(commentItem())
        assertEquals("t3_abc123", ctx.parentPost?.fullname)
        assertEquals(listOf(SourceKind.REDDIT_LIVE), ctx.parentPost!!.sources.toList())
        assertNull(ctx.errorMessage)
    }

    @Test
    fun commentContextFallsBackToRedditWhenArcticEmpty() = runTest {
        val e = Env()
        e.reddit.postWithComments = { ok(listOf(listing(redditPost("abc123")))) }
        assertNotNull(e.repo.fetchCommentContext(commentItem()).parentPost)
    }

    @Test
    fun commentContextReportsErrorWhenBothSourcesFail() = runTest {
        val e = Env()
        e.arctic.byIds = { throw SocketTimeoutException() }
        e.reddit.postWithComments = { http(429) }
        val ctx = e.repo.fetchCommentContext(commentItem())
        assertNull(ctx.parentPost)
        assertNotNull(ctx.errorMessage)
        assertTrue(ctx.errorMessage!!.contains("429"))
        assertNotNull(ctx.externalUrl)
    }

    @Test
    fun commentContextDerivesPostIdFromPermalinkWhenLinkIdMissing() = runTest {
        val e = Env()
        e.arctic.byIds = { ok(ArcticShiftPostsResponse(listOf(arcticPost("abc123")))) }
        val ctx = e.repo.fetchCommentContext(commentItem(linkId = null))
        assertEquals("abc123", e.arctic.lastIds)
        assertNotNull(ctx.parentPost)
    }

    @Test
    fun commentContextWithoutDeterminablePostIdMakesNoCalls() = runTest {
        val e = Env()
        val ctx = e.repo.fetchCommentContext(commentItem(linkId = null, permalink = "/nonsense"))
        assertNull(ctx.parentPost)
        assertNotNull(ctx.errorMessage)
        assertEquals(0, e.arctic.calls.get() + e.reddit.calls.get())
    }
}
