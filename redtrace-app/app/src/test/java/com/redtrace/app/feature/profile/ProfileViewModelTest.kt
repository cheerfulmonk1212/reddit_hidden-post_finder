package com.redtrace.app.feature.profile

import com.redtrace.app.domain.model.ActivityFilter
import com.redtrace.app.domain.model.ActivityKind
import com.redtrace.app.domain.model.ActivityTypeFilter
import com.redtrace.app.domain.model.AppSettings
import com.redtrace.app.domain.model.BookmarkedProfile
import com.redtrace.app.domain.model.CommentContext
import com.redtrace.app.domain.model.DateRange
import com.redtrace.app.domain.model.ExportFormat
import com.redtrace.app.domain.model.ItemVisibilityStatus
import com.redtrace.app.domain.model.LookupPageResult
import com.redtrace.app.domain.model.PaginationCursor
import com.redtrace.app.domain.model.ProfileStatus
import com.redtrace.app.domain.model.ProfileSummary
import com.redtrace.app.domain.model.RecentSearch
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.model.SortOrder
import com.redtrace.app.domain.model.SourceHealth
import com.redtrace.app.domain.model.SourceKind
import com.redtrace.app.domain.model.SourceState
import com.redtrace.app.domain.parser.ActivityMerger
import com.redtrace.app.domain.repository.LocalVaultRepository
import com.redtrace.app.domain.repository.RedditHistoryRepository
import com.redtrace.app.domain.repository.SettingsRepository
import com.redtrace.app.feature.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProfileViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private fun post(
        id: String,
        sub: String = "Kotlin",
        title: String = "Post $id",
        body: String = "body $id",
        score: Int = 10,
        created: Long = 1_000L,
        isMedia: Boolean = false,
        status: ItemVisibilityStatus = ItemVisibilityStatus.LIVE_VISIBLE,
        permalink: String = "/r/$sub/comments/$id/",
    ) = RedditActivityItem(
        fullname = "t3_$id", id = id, kind = ActivityKind.POST, author = "spez", subreddit = sub,
        title = title, body = body, permalink = permalink, score = score,
        createdUtcSeconds = created, isMedia = isMedia, visibilityStatus = status,
        sources = setOf(SourceKind.ARCTIC_SHIFT),
    )

    private fun comment(
        id: String,
        sub: String = "Android",
        body: String = "comment $id",
        score: Int = 5,
        created: Long = 2_000L,
        status: ItemVisibilityStatus = ItemVisibilityStatus.LIVE_UNVERIFIED,
    ) = RedditActivityItem(
        fullname = "t1_$id", id = id, kind = ActivityKind.COMMENT, author = "spez", subreddit = sub,
        body = body, permalink = "/r/$sub/comments/p1/title/$id/", score = score,
        createdUtcSeconds = created, linkId = "t3_p1", visibilityStatus = status,
        sources = setOf(SourceKind.ARCTIC_SHIFT),
    )

    private class FakeHistoryRepo : RedditHistoryRepository {
        val activitiesFlow = MutableStateFlow<List<RedditActivityItem>>(emptyList())
        val summaryFlow = MutableStateFlow<ProfileSummary?>(null)
        var initialHandler: (String, Boolean) -> LookupPageResult = { u, _ ->
            LookupPageResult(
                profileSummary = ProfileSummary(u, ProfileStatus.ACTIVE_PUBLIC),
                items = emptyList(),
                nextCursor = PaginationCursor(hasMore = false),
                sourceHealth = emptyList(),
            )
        }
        var loadMoreHandler: (String, PaginationCursor) -> LookupPageResult = { u, _ ->
            LookupPageResult(
                profileSummary = ProfileSummary(u, ProfileStatus.ACTIVE_PUBLIC),
                items = activitiesFlow.value,
                nextCursor = PaginationCursor(hasMore = false),
                sourceHealth = emptyList(),
            )
        }
        var contextHandler: (RedditActivityItem) -> CommentContext = { c ->
            CommentContext(comment = c, parentPost = null, errorMessage = "Not found")
        }
        val initialCalls = mutableListOf<Pair<String, Boolean>>()
        val loadMoreCalls = mutableListOf<PaginationCursor>()

        override suspend fun lookupInitial(username: String, forceRefresh: Boolean): LookupPageResult {
            initialCalls += username to forceRefresh
            val result = initialHandler(username, forceRefresh)
            activitiesFlow.value = result.items
            summaryFlow.value = result.profileSummary
            return result
        }

        override suspend fun loadMore(username: String, cursor: PaginationCursor): LookupPageResult {
            loadMoreCalls += cursor
            val result = loadMoreHandler(username, cursor)
            activitiesFlow.value = result.items
            summaryFlow.value = result.profileSummary
            return result
        }

        override suspend fun fetchCommentContext(comment: RedditActivityItem): CommentContext =
            contextHandler(comment)

        override fun observeActivities(username: String, filter: ActivityFilter): Flow<List<RedditActivityItem>> =
            activitiesFlow.map { ActivityMerger.applyFilter(it, filter) }

        override fun observeProfileSummary(username: String): Flow<ProfileSummary?> = summaryFlow
    }

    private class FakeVault : LocalVaultRepository {
        val profiles = MutableStateFlow<List<BookmarkedProfile>>(emptyList())
        val items = MutableStateFlow<List<RedditActivityItem>>(emptyList())
        var failProfileToggle = false
        var failItemToggle = false
        val toggledProfiles = mutableListOf<String>()
        val toggledItems = mutableListOf<String>()

        override fun observeRecentSearches(): Flow<List<RecentSearch>> = emptyFlow()
        override suspend fun recordRecentSearch(username: String, status: ProfileStatus) = Unit
        override fun observeBookmarkedProfiles(): Flow<List<BookmarkedProfile>> = profiles
        override suspend fun toggleProfileBookmark(username: String, status: ProfileStatus) {
            if (failProfileToggle) throw IllegalStateException("db write error")
            toggledProfiles += username
            val exists = profiles.value.any { it.username.equals(username, ignoreCase = true) }
            profiles.value = if (exists) {
                profiles.value.filterNot { it.username.equals(username, ignoreCase = true) }
            } else {
                profiles.value + BookmarkedProfile(username, status, 100L)
            }
        }
        override fun observeBookmarkedItems(): Flow<List<RedditActivityItem>> = items
        override suspend fun toggleItemBookmark(fullname: String) {
            if (failItemToggle) throw IllegalStateException("db write error")
            toggledItems += fullname
            val exists = items.value.any { it.fullname == fullname }
            items.value = if (exists) {
                items.value.filterNot { it.fullname == fullname }
            } else {
                items.value + RedditActivityItem(
                    fullname = fullname, id = fullname.substringAfter('_'), kind = ActivityKind.POST,
                    author = "spez", subreddit = "test", permalink = "/r/test/comments/x/",
                    createdUtcSeconds = 1L, isBookmarked = true,
                )
            }
        }
        override suspend fun isCacheValid(username: String, ttlHours: Int, nowEpochMillis: Long) = false
        override suspend fun clearExpiredCache(ttlHours: Int, nowEpochMillis: Long) = Unit
        override suspend fun wipeAllLocalData() = Unit
    }

    private class FakeSettings : SettingsRepository {
        val flow = MutableStateFlow(AppSettings(cacheTtlHours = 12))
        override val settings: Flow<AppSettings> = flow
        override suspend fun setCacheTtlHours(hours: Int) { flow.value = flow.value.copy(cacheTtlHours = hours) }
        override suspend fun setAutoSearchAfterOcr(enabled: Boolean) = Unit
        override suspend fun setBiometricLockEnabled(enabled: Boolean) = Unit
        override suspend fun setAmoledDarkModeEnabled(enabled: Boolean) = Unit
        override suspend fun resetDefaults() = Unit
    }

    private data class ExportCall(
        val username: String,
        val items: List<RedditActivityItem>,
        val format: ExportFormat,
    )

    private fun createVm(
        repo: FakeHistoryRepo = FakeHistoryRepo(),
        vault: FakeVault = FakeVault(),
        settings: FakeSettings = FakeSettings(),
        exportCalls: MutableList<ExportCall> = mutableListOf(),
        exportFails: Boolean = false,
    ): ProfileViewModel = ProfileViewModel(
        redditHistoryRepository = repo,
        localVaultRepository = vault,
        settingsRepository = settings,
        exportDispatcher = { username, items, format, _ ->
            if (exportFails) throw IllegalStateException("export disk full")
            exportCalls += ExportCall(username, items, format)
            ProfileExportArtifact(
                fileName = "redtrace_${username}.${format.name.lowercase()}",
                mimeType = when (format) {
                    ExportFormat.JSON -> "application/json"
                    ExportFormat.CSV -> "text/csv"
                    ExportFormat.MARKDOWN -> "text/markdown"
                },
                shareIntent = null,
            )
        },
        externalIntentBuilder = { null },
        permalinkIntentBuilder = { null },
    )

    // ---------------- Initial lookup, source health & refresh ----------------

    @Test
    fun initializeLoadsProfileSourceHealthAndAppliesInitialSubredditFilter() = runTest {
        val health = listOf(
            SourceHealth(SourceKind.ARCTIC_SHIFT, SourceState.OK, 200, 2),
            SourceHealth(SourceKind.REDDIT_LIVE, SourceState.RATE_LIMITED, 429, 0),
            SourceHealth(SourceKind.PULLPUSH, SourceState.OK, 200, 1),
        )
        val repo = FakeHistoryRepo().apply {
            initialHandler = { _, _ ->
                LookupPageResult(
                    profileSummary = ProfileSummary("spez", ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED, sourceHealth = health),
                    items = listOf(post("p1", sub = "Kotlin"), post("p2", sub = "Android")),
                    nextCursor = PaginationCursor(arcticShiftPostsBeforeUtc = 500L, hasMore = true),
                    sourceHealth = health,
                )
            }
        }
        val vm = createVm(repo = repo)

        vm.initialize("u/spez", initialSubredditFilter = "r/Kotlin")

        val state = vm.uiState.value
        assertEquals("spez", state.username)
        assertFalse(state.isInitialLoading)
        assertEquals(ProfileStatus.LIVE_UNVERIFIED_RATE_LIMITED, state.profileSummary?.status)
        assertEquals(health, state.sourceHealth)
        assertEquals("Kotlin", state.filter.subreddit)
        assertTrue(state.hasActiveFilters)
        assertEquals(listOf("t3_p1"), state.items.map { it.fullname })
        assertEquals(2, state.totalLoadedItemCount)
        assertEquals(12, state.cacheTtlHours)
        assertTrue(state.cursor.hasMore)

        // Refresh forces forceRefresh = true
        vm.refresh()
        assertEquals(listOf("spez" to false, "spez" to true), repo.initialCalls)
    }

    // ---------------- Deep filters & sort orders ----------------

    @Test
    fun deepFilterTransitionsKeywordTypeDateRangeAndSortOrder() = runTest {
        val items = listOf(
            post("p1", sub = "Kotlin", title = "Coroutines Guide", body = "hello world", score = 15, created = 1_000L, isMedia = false, status = ItemVisibilityStatus.HIDDEN_FROM_PROFILE),
            post("p2", sub = "pics", title = "Cat photo", body = "", score = 90, created = 2_000L, isMedia = true, status = ItemVisibilityStatus.LIVE_VISIBLE),
            comment("c1", sub = "Kotlin", body = "hello there world", score = 4, created = 3_000L, status = ItemVisibilityStatus.LIVE_UNVERIFIED),
            comment("c2", sub = "Android", body = "[deleted]", score = 50, created = 4_000L, status = ItemVisibilityStatus.ARCHIVED_DELETED_OR_REMOVED),
        )
        val repo = FakeHistoryRepo().apply {
            initialHandler = { _, _ ->
                LookupPageResult(
                    profileSummary = ProfileSummary("spez", ProfileStatus.CURATED_HIDDEN),
                    items = items,
                    nextCursor = PaginationCursor(hasMore = false),
                    sourceHealth = emptyList(),
                )
            }
        }
        val vm = createVm(repo = repo)
        vm.initialize("spez")

        // Default NEWEST
        assertEquals(listOf("t1_c2", "t1_c1", "t3_p2", "t3_p1"), vm.uiState.value.items.map { it.fullname })
        assertFalse(vm.uiState.value.hasActiveFilters)

        // Type filters
        vm.updateTypeFilter(ActivityTypeFilter.MEDIA_POSTS)
        assertEquals(listOf("t3_p2"), vm.uiState.value.items.map { it.fullname })
        assertTrue(vm.uiState.value.hasActiveFilters)

        vm.updateTypeFilter(ActivityTypeFilter.HIDDEN_OR_DELETED)
        assertEquals(listOf("t1_c2", "t3_p1"), vm.uiState.value.items.map { it.fullname })

        // Clear filters resets everything
        vm.clearFilters()
        assertFalse(vm.uiState.value.hasActiveFilters)
        assertEquals(4, vm.uiState.value.items.size)

        // Keyword + exact phrase
        vm.updateSearchQuery("hello world")
        assertEquals(listOf("t1_c1", "t3_p1"), vm.uiState.value.items.map { it.fullname })
        vm.updateExactPhrase(true)
        assertEquals(listOf("t3_p1"), vm.uiState.value.items.map { it.fullname })

        // Date range + sort order
        vm.clearFilters()
        vm.updateDateRange(DateRange(afterUtcSeconds = 1_500L, beforeUtcSeconds = 3_500L))
        assertEquals(listOf("t1_c1", "t3_p2"), vm.uiState.value.items.map { it.fullname })

        vm.updateSortOrder(SortOrder.HIGHEST_SCORE)
        assertEquals(listOf("t3_p2", "t1_c1"), vm.uiState.value.items.map { it.fullname })

        vm.clearFilters()
        vm.updateSortOrder(SortOrder.HIGHEST_SCORE)
        assertEquals(listOf("t3_p2", "t1_c2", "t3_p1", "t1_c1"), vm.uiState.value.items.map { it.fullname })

        vm.updateSortOrder(SortOrder.OLDEST)
        assertEquals(listOf("t3_p1", "t3_p2", "t1_c1", "t1_c2"), vm.uiState.value.items.map { it.fullname })
    }

    // ---------------- Cursor pagination (loadMore) ----------------

    @Test
    fun loadMoreAdvancesCursorAndStopsWhenHasMoreFalse() = runTest {
        val page1Item = post("p2", created = 2_000L)
        val page2Item = post("p1", created = 1_000L)
        val cursor1 = PaginationCursor(arcticShiftPostsBeforeUtc = 2_000L, hasMore = true)
        val repo = FakeHistoryRepo().apply {
            initialHandler = { _, _ ->
                LookupPageResult(
                    profileSummary = ProfileSummary("spez", ProfileStatus.ACTIVE_PUBLIC),
                    items = listOf(page1Item),
                    nextCursor = cursor1,
                    sourceHealth = emptyList(),
                )
            }
            loadMoreHandler = { _, _ ->
                LookupPageResult(
                    profileSummary = ProfileSummary("spez", ProfileStatus.ACTIVE_PUBLIC),
                    items = listOf(page1Item, page2Item),
                    nextCursor = PaginationCursor(hasMore = false),
                    sourceHealth = emptyList(),
                )
            }
        }
        val vm = createVm(repo = repo)
        vm.initialize("spez")

        vm.loadMore()
        assertEquals(listOf(cursor1), repo.loadMoreCalls)
        assertEquals(listOf("t3_p2", "t3_p1"), vm.uiState.value.items.map { it.fullname })
        assertFalse(vm.uiState.value.cursor.hasMore)
        assertFalse(vm.uiState.value.isLoadingMore)

        // Calling loadMore again when hasMore == false is a no-op
        vm.loadMore()
        assertEquals(1, repo.loadMoreCalls.size)
    }

    // ---------------- Bookmarks ----------------

    @Test
    fun profileAndItemBookmarksToggleAndRollbackOnFailure() = runTest {
        val repo = FakeHistoryRepo().apply {
            initialHandler = { _, _ ->
                LookupPageResult(
                    profileSummary = ProfileSummary("spez", ProfileStatus.ACTIVE_PUBLIC),
                    items = listOf(post("p1")),
                    nextCursor = PaginationCursor(hasMore = false),
                    sourceHealth = emptyList(),
                )
            }
        }
        val vault = FakeVault()
        val vm = createVm(repo = repo, vault = vault)
        val events = mutableListOf<ProfileUiEvent>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }

        vm.initialize("spez")
        assertFalse(vm.uiState.value.isProfileBookmarked)
        assertFalse(vm.uiState.value.items.single().isBookmarked)

        vm.toggleProfileBookmark()
        assertTrue(vm.uiState.value.isProfileBookmarked)

        vm.toggleItemBookmark("t3_p1")
        assertTrue(vm.uiState.value.items.single().isBookmarked)

        vm.toggleItemBookmark("t3_p1")
        assertFalse(vm.uiState.value.items.single().isBookmarked)

        // Rollback profile bookmark on vault exception
        vault.failProfileToggle = true
        vm.toggleProfileBookmark()
        assertTrue(vm.uiState.value.isProfileBookmarked)
        assertTrue(events.any { it is ProfileUiEvent.ShowMessage })
        job.cancel()
    }

    // ---------------- Comment context & external URL safety ----------------

    @Test
    fun commentContextLoadsParentPostHandlesErrorAndDismisses() = runTest {
        val targetComment = comment("c1")
        val parent = post("p1", title = "Parent Thread")
        val repo = FakeHistoryRepo().apply {
            contextHandler = {
                CommentContext(
                    comment = it,
                    parentPost = parent,
                    externalUrl = "https://www.reddit.com/r/Android/comments/p1/title/c1/",
                    errorMessage = null,
                )
            }
        }
        val vm = createVm(repo = repo)
        vm.initialize("spez")

        vm.openCommentContext(targetComment)
        val loaded = vm.uiState.value.commentContextSheet
        assertTrue(loaded is CommentContextSheetState.Loaded)
        assertEquals("t3_p1", (loaded as CommentContextSheetState.Loaded).context.parentPost?.fullname)

        // Error case
        repo.contextHandler = {
            CommentContext(
                comment = it,
                parentPost = null,
                externalUrl = "https://www.reddit.com/r/Android/comments/p1/title/c1/",
                errorMessage = "Reddit: HTTP 429",
            )
        }
        vm.openCommentContext(targetComment)
        val error = vm.uiState.value.commentContextSheet
        assertTrue(error is CommentContextSheetState.Error)
        assertEquals("Reddit: HTTP 429", (error as CommentContextSheetState.Error).message)

        vm.dismissCommentContext()
        assertNull(vm.uiState.value.commentContextSheet)
    }

    @Test
    fun externalUrlOpeningAllowsSafeRedditLinksAndBlocksHostileUrls() = runTest {
        val vm = createVm()
        val events = mutableListOf<ProfileUiEvent>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }

        vm.openItemExternally(post("p1", permalink = "/r/Kotlin/comments/p1/"))
        assertTrue(events.last() is ProfileUiEvent.OpenExternalUrl)
        assertEquals("https://www.reddit.com/r/Kotlin/comments/p1/", (events.last() as ProfileUiEvent.OpenExternalUrl).url)

        vm.openExternalUrl("javascript:alert(1)")
        assertTrue(events.last() is ProfileUiEvent.ShowMessage)

        vm.openExternalUrl("https://reddit.com.evil.com/r/Kotlin")
        assertTrue(events.last() is ProfileUiEvent.ShowMessage)
        job.cancel()
    }

    // ---------------- Export dispatch ----------------

    @Test
    fun exportDispatchesJsonCsvMarkdownAndRespectsFilteredFlag() = runTest {
        val exportCalls = mutableListOf<ExportCall>()
        val repo = FakeHistoryRepo().apply {
            initialHandler = { _, _ ->
                LookupPageResult(
                    profileSummary = ProfileSummary("spez", ProfileStatus.ACTIVE_PUBLIC),
                    items = listOf(post("p1", sub = "Kotlin"), post("p2", sub = "Android")),
                    nextCursor = PaginationCursor(hasMore = false),
                    sourceHealth = emptyList(),
                )
            }
        }
        val vm = createVm(repo = repo, exportCalls = exportCalls)
        val events = mutableListOf<ProfileUiEvent>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { vm.events.collect { events += it } }

        vm.initialize("spez")
        vm.updateSubredditFilter("Kotlin")

        vm.exportHistory(ExportFormat.JSON, exportFilteredOnly = false)
        vm.exportHistory(ExportFormat.CSV, exportFilteredOnly = true)
        vm.exportHistory(ExportFormat.MARKDOWN, exportFilteredOnly = false)

        assertEquals(3, exportCalls.size)
        assertEquals(ExportFormat.JSON, exportCalls[0].format)
        assertEquals(2, exportCalls[0].items.size)
        assertEquals(ExportFormat.CSV, exportCalls[1].format)
        assertEquals(1, exportCalls[1].items.size)
        assertEquals(ExportFormat.MARKDOWN, exportCalls[2].format)

        val shareEvents = events.filterIsInstance<ProfileUiEvent.ShareExport>()
        assertEquals(listOf("application/json", "text/csv", "text/markdown"), shareEvents.map { it.mimeType })
        assertFalse(vm.uiState.value.isExporting)
        job.cancel()
    }

    @Test
    fun exportOnEmptyItemsOrFailureEmitsMessageWithoutStuckLoading() = runTest {
        val vmEmpty = createVm()
        val events = mutableListOf<ProfileUiEvent>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { vmEmpty.events.collect { events += it } }
        vmEmpty.initialize("spez")
        vmEmpty.exportHistory(ExportFormat.CSV)
        assertTrue(events.single() is ProfileUiEvent.ShowMessage)
        job.cancel()

        val repo = FakeHistoryRepo().apply {
            initialHandler = { _, _ ->
                LookupPageResult(
                    profileSummary = ProfileSummary("spez", ProfileStatus.ACTIVE_PUBLIC),
                    items = listOf(post("p1")),
                    nextCursor = PaginationCursor(hasMore = false),
                    sourceHealth = emptyList(),
                )
            }
        }
        val vmFail = createVm(repo = repo, exportFails = true)
        val failEvents = mutableListOf<ProfileUiEvent>()
        val failJob = launch(UnconfinedTestDispatcher(testScheduler)) { vmFail.events.collect { failEvents += it } }
        vmFail.initialize("spez")
        vmFail.exportHistory(ExportFormat.JSON)
        assertFalse(vmFail.uiState.value.isExporting)
        assertTrue(failEvents.single() is ProfileUiEvent.ShowMessage)
        failJob.cancel()
    }
}
