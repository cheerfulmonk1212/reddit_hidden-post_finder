package com.redtrace.app.domain

import com.redtrace.app.domain.model.ActivityFilter
import com.redtrace.app.domain.model.ActivityKind
import com.redtrace.app.domain.model.ActivityTypeFilter
import com.redtrace.app.domain.model.DateRange
import com.redtrace.app.domain.model.ItemVisibilityStatus.ARCHIVED_DELETED_OR_REMOVED
import com.redtrace.app.domain.model.ItemVisibilityStatus.HIDDEN_FROM_PROFILE
import com.redtrace.app.domain.model.ItemVisibilityStatus.LIVE_UNVERIFIED
import com.redtrace.app.domain.model.ItemVisibilityStatus.LIVE_VISIBLE
import com.redtrace.app.domain.model.ProfileStatus
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.model.SortOrder
import com.redtrace.app.domain.model.SourceKind
import com.redtrace.app.domain.parser.ActivityMerger
import com.redtrace.app.domain.parser.LiveProbeContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActivityMergerTest {

    private val ok = LiveProbeContext(aboutHttpCode = 200, submittedHttpCode = 200, commentsHttpCode = 200, searchHttpCode = 200)

    private fun post(
        id: String,
        body: String = "",
        title: String? = "Title $id",
        score: Int = 1,
        created: Long = 1_000L,
        sub: String = "test",
        sources: Set<SourceKind> = emptySet(),
        fullname: String = "t3_$id",
        isMedia: Boolean = false,
    ) = RedditActivityItem(
        fullname = fullname, id = id, kind = ActivityKind.POST, author = "spez", subreddit = sub,
        title = title, body = body, permalink = "/r/$sub/comments/$id/", score = score,
        createdUtcSeconds = created, sources = sources, isMedia = isMedia,
    )

    private fun comment(
        id: String,
        body: String = "comment $id",
        score: Int = 1,
        created: Long = 1_000L,
        sources: Set<SourceKind> = emptySet(),
        fullname: String = "t1_$id",
    ) = RedditActivityItem(
        fullname = fullname, id = id, kind = ActivityKind.COMMENT, author = "spez", subreddit = "test",
        body = body, permalink = "/r/test/comments/p/t/$id/", score = score,
        createdUtcSeconds = created, sources = sources,
    )

    private fun merge(
        livePosts: List<RedditActivityItem> = emptyList(),
        liveComments: List<RedditActivityItem> = emptyList(),
        search: List<RedditActivityItem> = emptyList(),
        archive: List<RedditActivityItem> = emptyList(),
        probe: LiveProbeContext = ok,
        confirmed: Set<String> = emptySet(),
    ) = ActivityMerger.mergeAndClassify(livePosts, liveComments, search, archive, probe, confirmed)

    // ---------- id helpers ----------

    @Test
    fun idHelpers() {
        assertEquals("abc", ActivityMerger.extractBase36Id("t3_abc"))
        assertEquals("abc", ActivityMerger.extractBase36Id("T1_ABC"))
        assertEquals("abc", ActivityMerger.extractBase36Id(" abc "))
        assertEquals("t3_abc", ActivityMerger.canonicalFullname(ActivityKind.POST, "abc"))
        assertEquals("t3_abc", ActivityMerger.canonicalFullname(ActivityKind.POST, "t3_ABC"))
        assertEquals("t1_abc", ActivityMerger.canonicalFullname(ActivityKind.COMMENT, "abc"))
        assertEquals("t1_abc", ActivityMerger.canonicalFullname(ActivityKind.COMMENT, "t1_abc"))
    }

    @Test
    fun deletedTextDetection() {
        assertTrue(ActivityMerger.isDeletedOrRemovedText("[deleted]"))
        assertTrue(ActivityMerger.isDeletedOrRemovedText(" [Removed] "))
        assertFalse(ActivityMerger.isDeletedOrRemovedText(null))
        assertFalse(ActivityMerger.isDeletedOrRemovedText(""))
        assertFalse(ActivityMerger.isDeletedOrRemovedText("I deleted it"))
    }

    // ---------- dedupe ----------

    @Test
    fun dedupesAcrossArcticShiftPullPushAndLiveByCanonicalFullname() {
        val arctic = post("abc", fullname = "abc", sources = setOf(SourceKind.ARCTIC_SHIFT))
        val pull = post("ABC", fullname = "t3_ABC", sources = setOf(SourceKind.PULLPUSH))
        val live = post("abc", score = 9, sources = setOf(SourceKind.REDDIT_LIVE))
        val r = merge(livePosts = listOf(live), archive = listOf(arctic, pull))
        assertEquals(1, r.size)
        assertEquals("t3_abc", r[0].fullname)
        assertEquals("abc", r[0].id)
        assertEquals(
            setOf(SourceKind.ARCTIC_SHIFT, SourceKind.PULLPUSH, SourceKind.REDDIT_LIVE),
            r[0].sources,
        )
    }

    @Test
    fun postAndCommentWithSameBase36IdAreDistinct() {
        val r = merge(archive = listOf(post("abc"), comment("abc")))
        assertEquals(setOf("t3_abc", "t1_abc"), r.map { it.fullname }.toSet())
    }

    @Test
    fun duplicateCommentsAcrossArchivesCollapse() {
        val r = merge(
            archive = listOf(
                comment("c1", fullname = "c1", sources = setOf(SourceKind.ARCTIC_SHIFT)),
                comment("c1", sources = setOf(SourceKind.PULLPUSH)),
            ),
        )
        assertEquals(1, r.size)
        assertEquals("t1_c1", r[0].fullname)
    }

    @Test
    fun defaultSourcesAssignedWhenEmpty() {
        val r = merge(livePosts = listOf(post("a")), archive = listOf(post("b")))
        assertEquals(setOf(SourceKind.REDDIT_LIVE), r.first { it.id == "a" }.sources)
        assertEquals(setOf(SourceKind.ARCTIC_SHIFT), r.first { it.id == "b" }.sources)
    }

    @Test
    fun outputSortedNewestFirstWithFullnameTieBreak() {
        val r = merge(
            archive = listOf(post("a", created = 10), post("c", created = 30), post("b", created = 30), post("d", created = 20)),
        )
        assertEquals(listOf("t3_b", "t3_c", "t3_d", "t3_a"), r.map { it.fullname })
    }

    // ---------- merge content ----------

    @Test
    fun keepsNonDeletedArchiveTextButTakesFresherLiveScore() {
        val archive = post("abc", body = "the original full text", title = "Original title", score = 3)
        val live = post("abc", body = "[removed]", title = "[removed]", score = 250)
        val r = merge(livePosts = listOf(live), archive = listOf(archive)).single()
        assertEquals("the original full text", r.body)
        assertEquals("Original title", r.title)
        assertEquals(250, r.score)
        assertEquals(ARCHIVED_DELETED_OR_REMOVED, r.visibilityStatus)
    }

    @Test
    fun liveTextWinsWhenItIsIntact() {
        val archive = post("abc", body = "old body", score = 3)
        val live = post("abc", body = "edited body", score = 40)
        val r = merge(livePosts = listOf(live), archive = listOf(archive)).single()
        assertEquals("edited body", r.body)
        assertEquals(40, r.score)
        assertEquals(LIVE_VISIBLE, r.visibilityStatus)
    }

    @Test
    fun archiveDeletedMarkerNeverOverwritesRealLiveText() {
        val archive = comment("c1", body = "[deleted]")
        val live = comment("c1", body = "real text", score = 5)
        val r = merge(liveComments = listOf(live), archive = listOf(archive)).single()
        assertEquals("real text", r.body)
    }

    @Test
    fun liveDeletedAuthorOrBodyMarksArchivedDeleted() {
        val live = comment("c1", body = "[deleted]")
        val r = merge(liveComments = listOf(live), archive = listOf(comment("c1", body = "kept"))).single()
        assertEquals(ARCHIVED_DELETED_OR_REMOVED, r.visibilityStatus)
        assertEquals("kept", r.body)
    }

    // ---------- status chips ----------

    @Test
    fun liveProfileItemsAreLiveVisible() {
        val r = merge(livePosts = listOf(post("p1")), liveComments = listOf(comment("c1")))
        assertTrue(r.all { it.visibilityStatus == LIVE_VISIBLE })
    }

    @Test
    fun archivePostInSearchButNotProfileIsHidden() {
        val r = merge(search = listOf(post("p1")), archive = listOf(post("p1"))).single()
        assertEquals(HIDDEN_FROM_PROFILE, r.visibilityStatus)
    }

    @Test
    fun archivePostNotFoundLiveStaysUnverifiedNotHidden() {
        val r = merge(archive = listOf(post("p1"))).single()
        assertEquals(LIVE_UNVERIFIED, r.visibilityStatus)
    }

    @Test
    fun rateLimitedOrForbiddenNeverProducesHiddenOrDeleted() {
        for (code in listOf(403, 429)) {
            val probe = LiveProbeContext(aboutHttpCode = code, submittedHttpCode = code, commentsHttpCode = code, searchHttpCode = code)
            val r = merge(
                search = listOf(post("p1")),
                archive = listOf(post("p1"), post("p2"), comment("c1")),
                probe = probe,
                confirmed = setOf("t1_c1"),
            )
            assertEquals(3, r.size)
            assertTrue("code $code", r.all { it.visibilityStatus == LIVE_UNVERIFIED })
        }
    }

    @Test
    fun missingProbeCodesDefaultToUnverified() {
        val r = merge(archive = listOf(post("p1"), comment("c1")), probe = LiveProbeContext())
        assertTrue(r.all { it.visibilityStatus == LIVE_UNVERIFIED })
    }

    // ---------- regression: comments absent from /search.json ----------

    @Test
    fun archiveCommentsNeverHiddenSolelyBecauseAbsentFromSearch() {
        val comments = (1..5).map { comment("c$it") }
        // search returns other posts successfully (200) but, by design, never any comments
        val r = merge(
            search = listOf(post("other1"), post("other2")),
            archive = comments,
            probe = ok,
        )
        val byKind = r.filter { it.kind == ActivityKind.COMMENT }
        assertEquals(5, byKind.size)
        assertTrue(byKind.none { it.visibilityStatus == HIDDEN_FROM_PROFILE })
        assertTrue(byKind.all { it.visibilityStatus == LIVE_UNVERIFIED })
    }

    @Test
    fun commentHiddenOnlyWithExplicitLiveConfirmationAnd200() {
        val c = comment("c1")
        assertEquals(
            HIDDEN_FROM_PROFILE,
            merge(archive = listOf(c), confirmed = setOf("t1_c1")).single().visibilityStatus,
        )
        assertEquals(
            HIDDEN_FROM_PROFILE,
            merge(archive = listOf(c), confirmed = setOf("C1")).single().visibilityStatus,
        )
        assertEquals(
            LIVE_UNVERIFIED,
            merge(archive = listOf(c), confirmed = setOf("t1_zzz")).single().visibilityStatus,
        )
        assertEquals(
            LIVE_UNVERIFIED,
            merge(archive = listOf(c), confirmed = setOf("t1_c1"), probe = ok.copy(commentsHttpCode = 429)).single().visibilityStatus,
        )
    }

    @Test
    fun commentsPassedAsSearchResultsAreIgnored() {
        val r = merge(search = listOf(comment("c1")))
        assertTrue(r.isEmpty())
    }

    // ---------- profile status ----------

    private fun status(probe: LiveProbeContext, posts: Int = 0, comments: Int = 0, hasAny: Boolean = false) =
        ActivityMerger.classifyProfileStatus(probe, posts, comments, hasAny)

    @Test
    fun profileStatusClassification() {
        assertEquals(ProfileStatus.SUSPENDED, status(ok.copy(isSuspended = true)))
        assertEquals(ProfileStatus.DELETED_OR_SHADOWBANNED, status(ok.copy(aboutHttpCode = 404)))
        assertEquals(ProfileStatus.ACTIVE_PUBLIC, status(ok, posts = 3))
        assertEquals(ProfileStatus.ACTIVE_PUBLIC, status(ok, comments = 1))
        assertEquals(ProfileStatus.CURATED_HIDDEN, status(ok))
        assertEquals(ProfileStatus.CURATED_HIDDEN, status(ok.copy(aboutHttpCode = null), hasAny = true))
        assertEquals(ProfileStatus.UNKNOWN, status(ok.copy(aboutHttpCode = null), hasAny = false))
    }

    @Test
    fun rateLimitedProfileNeverClassifiedAsHiddenOrDeleted() {
        assertEquals(ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED, status(ok.copy(aboutHttpCode = 429), hasAny = true))
        assertEquals(ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED, status(ok.copy(aboutHttpCode = 403), hasAny = true))
        assertEquals(
            ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED,
            status(ok.copy(submittedHttpCode = 429, commentsHttpCode = 429), hasAny = true),
        )
        assertEquals(
            ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED,
            status(ok.copy(commentsHttpCode = 429), hasAny = true),
        )
        assertEquals(ProfileStatus.ACTIVE_PUBLIC, status(ok.copy(commentsHttpCode = 429), posts = 2))
    }

    // ---------- filter ----------

    private val corpus = listOf(
        post("p1", body = "Hello World from Kotlin", sub = "Kotlin", score = 10, created = 100, isMedia = false),
        post("p2", body = "", title = "cat picture", sub = "pics", score = 50, created = 200, isMedia = true),
        comment("c1", body = "hello there world", score = 5, created = 300),
        comment("c2", body = "[deleted]", score = 99, created = 400),
    ).mapIndexed { i, it ->
        if (i == 3) it.copy(visibilityStatus = ARCHIVED_DELETED_OR_REMOVED)
        else if (i == 0) it.copy(visibilityStatus = HIDDEN_FROM_PROFILE) else it
    }

    private fun f(filter: ActivityFilter) = ActivityMerger.applyFilter(corpus, filter).map { it.id }

    @Test
    fun filterByType() {
        assertEquals(listOf("c2", "c1", "p2", "p1"), f(ActivityFilter()))
        assertEquals(listOf("p2", "p1"), f(ActivityFilter(typeFilter = ActivityTypeFilter.POSTS)))
        assertEquals(listOf("c2", "c1"), f(ActivityFilter(typeFilter = ActivityTypeFilter.COMMENTS)))
        assertEquals(listOf("p2"), f(ActivityFilter(typeFilter = ActivityTypeFilter.MEDIA_POSTS)))
        assertEquals(listOf("c2", "p1"), f(ActivityFilter(typeFilter = ActivityTypeFilter.HIDDEN_OR_DELETED)))
    }

    @Test
    fun filterByQueryTokensAndExactPhrase() {
        assertEquals(listOf("c1", "p1"), f(ActivityFilter(query = "HELLO world")))
        assertEquals(listOf("p1"), f(ActivityFilter(query = "hello world", exactPhrase = true)))
        assertEquals(listOf("p2"), f(ActivityFilter(query = "cat")))
        assertEquals(emptyList<String>(), f(ActivityFilter(query = "nonexistent")))
        assertEquals(4, f(ActivityFilter(query = "   ")).size)
    }

    @Test
    fun filterBySubredditCaseInsensitiveWithPrefix() {
        assertEquals(listOf("p1"), f(ActivityFilter(subreddit = "kotlin")))
        assertEquals(listOf("p1"), f(ActivityFilter(subreddit = "r/Kotlin")))
        assertEquals(4, f(ActivityFilter(subreddit = "")).size)
    }

    @Test
    fun filterByDateRangeInclusive() {
        assertEquals(listOf("c1", "p2"), f(ActivityFilter(dateRange = DateRange(afterUtcSeconds = 200, beforeUtcSeconds = 300))))
        assertEquals(listOf("c2", "c1"), f(ActivityFilter(dateRange = DateRange(afterUtcSeconds = 201))))
        assertEquals(listOf("p2", "p1"), f(ActivityFilter(dateRange = DateRange(beforeUtcSeconds = 200))))
    }

    @Test
    fun sortOrders() {
        assertEquals(listOf("p1", "p2", "c1", "c2"), f(ActivityFilter(sortOrder = SortOrder.OLDEST)))
        assertEquals(listOf("c2", "p2", "p1", "c1"), f(ActivityFilter(sortOrder = SortOrder.HIGHEST_SCORE)))
    }
}
