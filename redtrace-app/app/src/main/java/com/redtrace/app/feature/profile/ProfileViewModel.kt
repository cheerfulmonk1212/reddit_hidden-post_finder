package com.redtrace.app.feature.profile

import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.redtrace.app.core.security.HistoryExporter
import com.redtrace.app.core.security.IncomingIntentSanitizer
import com.redtrace.app.domain.model.ActivityFilter
import com.redtrace.app.domain.model.ActivityTypeFilter
import com.redtrace.app.domain.model.DateRange
import com.redtrace.app.domain.model.ExportFormat
import com.redtrace.app.domain.model.LookupPageResult
import com.redtrace.app.domain.model.PaginationCursor
import com.redtrace.app.domain.model.ProfileStatus
import com.redtrace.app.domain.model.ProfileSummary
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.model.SortOrder
import com.redtrace.app.domain.parser.ActivityMerger
import com.redtrace.app.domain.parser.UriSecurityPolicy
import com.redtrace.app.domain.parser.UsernameNormalizer
import com.redtrace.app.domain.repository.LocalVaultRepository
import com.redtrace.app.domain.repository.RedditHistoryRepository
import com.redtrace.app.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class ProfileViewModel internal constructor(
    private val redditHistoryRepository: RedditHistoryRepository,
    private val localVaultRepository: LocalVaultRepository,
    private val settingsRepository: SettingsRepository,
    private val exportDispatcher: suspend (
        username: String,
        items: List<RedditActivityItem>,
        format: ExportFormat,
        profileSummary: ProfileSummary?
    ) -> ProfileExportArtifact,
    private val externalIntentBuilder: (String?) -> Intent?,
    private val permalinkIntentBuilder: (String?) -> Intent?,
) : ViewModel() {

    @Inject
    constructor(
        redditHistoryRepository: RedditHistoryRepository,
        localVaultRepository: LocalVaultRepository,
        settingsRepository: SettingsRepository,
        historyExporter: HistoryExporter,
        incomingIntentSanitizer: IncomingIntentSanitizer,
    ) : this(
        redditHistoryRepository = redditHistoryRepository,
        localVaultRepository = localVaultRepository,
        settingsRepository = settingsRepository,
        exportDispatcher = { username, items, format, summary ->
            val exported = historyExporter.exportToCacheFile(
                username = username,
                items = items,
                format = format,
                profileSummary = summary,
            )
            ProfileExportArtifact(
                fileName = exported.fileName,
                mimeType = exported.mimeType,
                shareIntent = historyExporter.buildShareIntent(exported),
            )
        },
        externalIntentBuilder = { rawUrl ->
            incomingIntentSanitizer.buildSafeExternalViewIntent(rawUrl)
        },
        permalinkIntentBuilder = { permalink ->
            incomingIntentSanitizer.buildSafePermalinkViewIntent(permalink)
        },
    )

    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<ProfileUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<ProfileUiEvent> = _events.asSharedFlow()

    private val filterFlow = MutableStateFlow(ActivityFilter())
    private val fallbackItemsFlow = MutableStateFlow<List<RedditActivityItem>>(emptyList())
    private val repoItemsActiveFlow = MutableStateFlow(false)
    private val bookmarkedFullnamesFlow = MutableStateFlow<Set<String>?>(null)

    private var initializedUsernameLower: String? = null
    private var observerJob: Job? = null
    private var lookupJob: Job? = null
    private var loadMoreJob: Job? = null
    private var commentContextJob: Job? = null
    private var exportJob: Job? = null

    init {
        viewModelScope.launch {
            settingsRepository.settings
                .catch { /* keep default settings on read error */ }
                .collect { settings ->
                    _uiState.update { it.copy(cacheTtlHours = settings.cacheTtlHours) }
                }
        }
    }

    fun initialize(
        username: String,
        initialSubredditFilter: String? = null,
    ) {
        val normalized = UsernameNormalizer.normalize(username) ?: username.trim()
        if (normalized.isEmpty()) {
            _uiState.update {
                it.copy(errorMessage = "Invalid Reddit username.")
            }
            return
        }

        val cleanedSubreddit = sanitizeSubredditInput(initialSubredditFilter)
        val normalizedLower = normalized.lowercase(Locale.ROOT)

        if (initializedUsernameLower == normalizedLower) {
            if (cleanedSubreddit != null && filterFlow.value.subreddit != cleanedSubreddit) {
                updateSubredditFilter(cleanedSubreddit)
            }
            return
        }

        initializedUsernameLower = normalizedLower
        observerJob?.cancel()
        lookupJob?.cancel()
        loadMoreJob?.cancel()
        commentContextJob?.cancel()

        val initialFilter = ActivityFilter(subreddit = cleanedSubreddit)
        filterFlow.value = initialFilter
        fallbackItemsFlow.value = emptyList()
        repoItemsActiveFlow.value = false

        _uiState.value = ProfileUiState(
            username = normalized,
            isInitialLoading = true,
            cacheTtlHours = _uiState.value.cacheTtlHours,
            filter = initialFilter,
            cursor = PaginationCursor(hasMore = false),
        )

        startObservers(normalized, normalizedLower)
        performInitialLookup(username = normalized, forceRefresh = false)
    }

    fun refresh() {
        val targetUsername = _uiState.value.username
        if (targetUsername.isBlank() || _uiState.value.isRefreshing) return
        performInitialLookup(username = targetUsername, forceRefresh = true)
    }

    fun loadMore() {
        val state = _uiState.value
        if (state.username.isBlank() ||
            state.isInitialLoading ||
            state.isRefreshing ||
            state.isLoadingMore ||
            !state.cursor.hasMore
        ) {
            return
        }

        loadMoreJob?.cancel()
        loadMoreJob = viewModelScope.launch {
            _uiState.update { it.copy(isLoadingMore = true, errorMessage = null) }
            try {
                val result = redditHistoryRepository.loadMore(
                    username = state.username,
                    cursor = state.cursor,
                )
                ensureActive()
                applyLookupResult(result, isInitial = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val message = error.message?.takeIf { it.isNotBlank() }
                    ?: "Failed to load more activity."
                _uiState.update { it.copy(isLoadingMore = false, errorMessage = message) }
                _events.tryEmit(ProfileUiEvent.ShowMessage(message))
            }
        }
    }

    fun updateSearchQuery(query: String) {
        updateFilter { it.copy(query = query) }
    }

    fun updateExactPhrase(exactPhrase: Boolean) {
        updateFilter { it.copy(exactPhrase = exactPhrase) }
    }

    fun updateSubredditFilter(subreddit: String?) {
        val cleaned = sanitizeSubredditInput(subreddit)
        updateFilter { it.copy(subreddit = cleaned) }
    }

    fun updateTypeFilter(typeFilter: ActivityTypeFilter) {
        updateFilter { it.copy(typeFilter = typeFilter) }
    }

    fun updateDateRange(dateRange: DateRange) {
        updateFilter { it.copy(dateRange = dateRange) }
    }

    fun updateSortOrder(sortOrder: SortOrder) {
        updateFilter { it.copy(sortOrder = sortOrder) }
    }

    fun applyFilter(filter: ActivityFilter) {
        val sanitized = filter.copy(subreddit = sanitizeSubredditInput(filter.subreddit))
        filterFlow.value = sanitized
        _uiState.update { it.copy(filter = sanitized) }
    }

    fun clearFilters() {
        applyFilter(ActivityFilter())
    }

    fun toggleProfileBookmark() {
        val state = _uiState.value
        if (state.username.isBlank()) return
        val status = state.profileSummary?.status ?: ProfileStatus.UNKNOWN
        val targetUsername = state.profileSummary?.username ?: state.username
        val expectedNext = !state.isProfileBookmarked
        _uiState.update { it.copy(isProfileBookmarked = expectedNext) }

        viewModelScope.launch {
            try {
                localVaultRepository.toggleProfileBookmark(
                    username = targetUsername,
                    status = status,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _uiState.update { it.copy(isProfileBookmarked = !expectedNext) }
                _events.tryEmit(
                    ProfileUiEvent.ShowMessage(
                        error.message ?: "Could not update profile bookmark.",
                    ),
                )
            }
        }
    }

    fun toggleItemBookmark(fullname: String) {
        if (fullname.isBlank()) return
        val previousFallback = fallbackItemsFlow.value
        fallbackItemsFlow.update { items ->
            items.map { item ->
                if (item.fullname == fullname) item.copy(isBookmarked = !item.isBookmarked) else item
            }
        }

        viewModelScope.launch {
            try {
                localVaultRepository.toggleItemBookmark(fullname)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                fallbackItemsFlow.value = previousFallback
                _events.tryEmit(
                    ProfileUiEvent.ShowMessage(
                        error.message ?: "Could not update item bookmark.",
                    ),
                )
            }
        }
    }

    fun openCommentContext(comment: RedditActivityItem) {
        commentContextJob?.cancel()
        _uiState.update {
            it.copy(commentContextSheet = CommentContextSheetState.Loading(comment))
        }
        commentContextJob = viewModelScope.launch {
            try {
                val context = redditHistoryRepository.fetchCommentContext(comment)
                ensureActive()
                val sheetState = if (context.parentPost == null && !context.errorMessage.isNullOrBlank()) {
                    CommentContextSheetState.Error(
                        comment = comment,
                        message = context.errorMessage,
                        externalUrl = context.externalUrl
                            ?: UriSecurityPolicy.buildSafePermalinkUrl(comment.permalink),
                    )
                } else {
                    CommentContextSheetState.Loaded(
                        comment = comment,
                        context = context,
                    )
                }
                _uiState.update { it.copy(commentContextSheet = sheetState) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _uiState.update {
                    it.copy(
                        commentContextSheet = CommentContextSheetState.Error(
                            comment = comment,
                            message = error.message?.takeIf { msg -> msg.isNotBlank() }
                                ?: "Failed to load parent post context.",
                            externalUrl = UriSecurityPolicy.buildSafePermalinkUrl(comment.permalink),
                        ),
                    )
                }
            }
        }
    }

    fun dismissCommentContext() {
        commentContextJob?.cancel()
        _uiState.update { it.copy(commentContextSheet = null) }
    }

    fun openItemExternally(item: RedditActivityItem) {
        val safeUrl = UriSecurityPolicy.buildSafePermalinkUrl(item.permalink)
            ?: IncomingIntentSanitizer.sanitizeExternalUrl(item.url)
        if (safeUrl == null) {
            _events.tryEmit(ProfileUiEvent.ShowMessage("Blocked unsafe or invalid Reddit link."))
            return
        }
        val intent = permalinkIntentBuilder(item.permalink) ?: externalIntentBuilder(safeUrl)
        _events.tryEmit(ProfileUiEvent.OpenExternalUrl(url = safeUrl, viewIntent = intent))
    }

    fun openExternalUrl(rawUrl: String?) {
        val trimmed = rawUrl?.trim()
        val safeUrl = when {
            trimmed.isNullOrEmpty() -> null
            trimmed.startsWith("/") && !trimmed.startsWith("//") ->
                UriSecurityPolicy.buildSafePermalinkUrl(trimmed)
            else -> IncomingIntentSanitizer.sanitizeExternalUrl(trimmed)
        }
        if (safeUrl == null) {
            _events.tryEmit(ProfileUiEvent.ShowMessage("Blocked unsafe or invalid Reddit link."))
            return
        }
        val intent = externalIntentBuilder(safeUrl)
        _events.tryEmit(ProfileUiEvent.OpenExternalUrl(url = safeUrl, viewIntent = intent))
    }

    fun exportHistory(
        format: ExportFormat,
        exportFilteredOnly: Boolean = false,
    ) {
        val state = _uiState.value
        if (state.username.isBlank() || state.isExporting) return

        val itemsToExport = if (exportFilteredOnly) {
            state.items
        } else {
            fallbackItemsFlow.value.ifEmpty { state.items }
        }
        if (itemsToExport.isEmpty()) {
            _events.tryEmit(ProfileUiEvent.ShowMessage("No activity items available to export."))
            return
        }

        exportJob?.cancel()
        exportJob = viewModelScope.launch {
            _uiState.update { it.copy(isExporting = true) }
            try {
                val artifact = exportDispatcher(
                    state.profileSummary?.username ?: state.username,
                    itemsToExport,
                    format,
                    state.profileSummary,
                )
                ensureActive()
                _events.tryEmit(
                    ProfileUiEvent.ShareExport(
                        fileName = artifact.fileName,
                        mimeType = artifact.mimeType,
                        shareIntent = artifact.shareIntent,
                    ),
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _events.tryEmit(
                    ProfileUiEvent.ShowMessage(
                        error.message?.takeIf { it.isNotBlank() }
                            ?: "Failed to export history.",
                    ),
                )
            } finally {
                _uiState.update { it.copy(isExporting = false) }
            }
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    private fun startObservers(
        username: String,
        usernameLower: String,
    ) {
        observerJob = viewModelScope.launch {
            launch {
                redditHistoryRepository.observeProfileSummary(username)
                    .catch { /* keep existing summary */ }
                    .collect { summary ->
                        if (summary != null) {
                            _uiState.update { current ->
                                current.copy(
                                    username = summary.username.ifBlank { current.username },
                                    profileSummary = summary,
                                    sourceHealth = summary.sourceHealth.ifEmpty { current.sourceHealth },
                                )
                            }
                        }
                    }
            }

            launch {
                localVaultRepository.observeBookmarkedProfiles()
                    .catch { /* keep existing bookmark state */ }
                    .collect { profiles ->
                        val isBookmarked = profiles.any {
                            it.username.equals(usernameLower, ignoreCase = true)
                        }
                        _uiState.update { it.copy(isProfileBookmarked = isBookmarked) }
                    }
            }

            launch {
                localVaultRepository.observeBookmarkedItems()
                    .catch { /* keep existing bookmarked item set */ }
                    .collect { bookmarkedItems ->
                        val nextSet = bookmarkedItems.mapTo(HashSet()) { it.fullname }
                        if (nextSet.isNotEmpty() || bookmarkedFullnamesFlow.value != null) {
                            bookmarkedFullnamesFlow.value = nextSet
                        }
                    }
            }

            launch {
                redditHistoryRepository.observeActivities(username, ActivityFilter())
                    .catch { /* rely on fallback items */ }
                    .collect { allRepoItems ->
                        if (allRepoItems.isNotEmpty()) {
                            repoItemsActiveFlow.value = true
                            fallbackItemsFlow.value = allRepoItems
                            updateSubredditMetadata(allRepoItems)
                        }
                    }
            }

            launch {
                val repoFilteredFlow = filterFlow.flatMapLatest { filter ->
                    redditHistoryRepository.observeActivities(username, filter)
                        .catch { emit(emptyList()) }
                }

                combine(
                    repoFilteredFlow,
                    fallbackItemsFlow,
                    filterFlow,
                    repoItemsActiveFlow,
                    bookmarkedFullnamesFlow,
                ) { repoFiltered, fallbackAll, activeFilter, repoActive, bookmarkedSet ->
                    val baseItems = if (repoActive) {
                        repoFiltered
                    } else {
                        ActivityMerger.applyFilter(fallbackAll, activeFilter)
                    }
                    if (bookmarkedSet == null) {
                        baseItems
                    } else {
                        baseItems.map { item ->
                            val marked = item.fullname in bookmarkedSet
                            if (item.isBookmarked == marked) item else item.copy(isBookmarked = marked)
                        }
                    }
                }.collect { resolvedItems ->
                    _uiState.update { current ->
                        current.copy(
                            items = resolvedItems,
                            totalLoadedItemCount = maxOf(
                                fallbackItemsFlow.value.size,
                                resolvedItems.size,
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun performInitialLookup(
        username: String,
        forceRefresh: Boolean,
    ) {
        lookupJob?.cancel()
        lookupJob = viewModelScope.launch {
            _uiState.update { current ->
                current.copy(
                    isInitialLoading = !forceRefresh && current.profileSummary == null,
                    isRefreshing = forceRefresh,
                    errorMessage = null,
                )
            }
            try {
                val result = redditHistoryRepository.lookupInitial(
                    username = username,
                    forceRefresh = forceRefresh,
                )
                ensureActive()
                applyLookupResult(result, isInitial = true)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val message = error.message?.takeIf { it.isNotBlank() }
                    ?: "Failed to retrieve public history."
                _uiState.update {
                    it.copy(
                        isInitialLoading = false,
                        isRefreshing = false,
                        errorMessage = message,
                    )
                }
            }
        }
    }

    private fun applyLookupResult(
        result: LookupPageResult,
        isInitial: Boolean,
    ) {
        fallbackItemsFlow.value = result.items
        updateSubredditMetadata(result.items)

        val resolvedFiltered = ActivityMerger.applyFilter(result.items, filterFlow.value)
        _uiState.update { current ->
            current.copy(
                username = result.profileSummary.username.ifBlank { current.username },
                isInitialLoading = if (isInitial) false else current.isInitialLoading,
                isRefreshing = if (isInitial) false else current.isRefreshing,
                isLoadingMore = if (!isInitial) false else current.isLoadingMore,
                fromCache = result.fromCache,
                profileSummary = result.profileSummary,
                sourceHealth = result.sourceHealth.ifEmpty { result.profileSummary.sourceHealth },
                items = if (repoItemsActiveFlow.value) current.items else resolvedFiltered,
                totalLoadedItemCount = result.items.size,
                cursor = result.nextCursor,
                errorMessage = null,
            )
        }
    }

    private fun updateSubredditMetadata(items: List<RedditActivityItem>) {
        val rankedSubreddits = items
            .asSequence()
            .mapNotNull { item -> sanitizeSubredditInput(item.subreddit) }
            .groupingBy { it.lowercase(Locale.ROOT) }
            .fold(Pair("", 0)) { acc, name ->
                val display = acc.first.ifEmpty { name }
                display to (acc.second + 1)
            }
            .values
            .sortedWith(compareByDescending<Pair<String, Int>> { it.second }.thenBy { it.first.lowercase(Locale.ROOT) })
            .map { it.first }
            .take(MAX_QUICK_SUBREDDITS)

        _uiState.update { current ->
            current.copy(
                availableSubreddits = rankedSubreddits,
                totalLoadedItemCount = items.size,
            )
        }
    }

    private inline fun updateFilter(transform: (ActivityFilter) -> ActivityFilter) {
        val updated = transform(filterFlow.value)
        filterFlow.value = updated
        _uiState.update { it.copy(filter = updated) }
    }

    private fun sanitizeSubredditInput(raw: String?): String? =
        raw?.trim()
            ?.removePrefix("/r/")
            ?.removePrefix("r/")
            ?.removePrefix("/R/")
            ?.removePrefix("R/")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

    companion object {
        private const val MAX_QUICK_SUBREDDITS = 12
    }
}
