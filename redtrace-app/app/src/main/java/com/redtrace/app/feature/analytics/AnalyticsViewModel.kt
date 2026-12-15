package com.redtrace.app.feature.analytics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.redtrace.app.domain.model.ActivityFilter
import com.redtrace.app.domain.parser.AnalyticsCalculator
import com.redtrace.app.domain.parser.UsernameNormalizer
import com.redtrace.app.domain.repository.RedditHistoryRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.TimeZone
import javax.inject.Inject

@HiltViewModel
class AnalyticsViewModel internal constructor(
    private val redditHistoryRepository: RedditHistoryRepository,
    private val localTimezoneOffsetMinutesProvider: () -> Int,
) : ViewModel() {

    @Inject
    constructor(
        redditHistoryRepository: RedditHistoryRepository,
    ) : this(
        redditHistoryRepository = redditHistoryRepository,
        localTimezoneOffsetMinutesProvider = {
            TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 60_000
        },
    )

    private val _uiState = MutableStateFlow(AnalyticsUiState())
    val uiState: StateFlow<AnalyticsUiState> = _uiState.asStateFlow()

    private var initializedUsernameLower: String? = null
    private var observerJob: Job? = null
    private var fetchJob: Job? = null

    fun initialize(username: String) {
        val normalized = UsernameNormalizer.normalize(username) ?: username.trim()
        if (normalized.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "Invalid Reddit username.") }
            return
        }

        val normalizedLower = normalized.lowercase(Locale.ROOT)
        if (initializedUsernameLower == normalizedLower) {
            return
        }

        initializedUsernameLower = normalizedLower
        observerJob?.cancel()
        fetchJob?.cancel()

        val localOffsetMinutes = localTimezoneOffsetMinutesProvider()
        _uiState.value = AnalyticsUiState(
            username = normalized,
            isLoading = true,
            timezoneMode = TimezoneMode.LOCAL,
            localTimezoneOffsetMinutes = localOffsetMinutes,
        )

        observerJob = viewModelScope.launch {
            combine(
                redditHistoryRepository.observeActivities(normalized, ActivityFilter())
                    .catch { emit(emptyList()) },
                redditHistoryRepository.observeProfileSummary(normalized)
                    .catch { emit(null) },
            ) { items, profileSummary ->
                items to profileSummary
            }.collect { (items, profileSummary) ->
                if (items.isNotEmpty() || profileSummary != null) {
                    val resolvedUsername = profileSummary?.username?.ifBlank { normalized } ?: normalized
                    val computed = AnalyticsCalculator.compute(
                        username = resolvedUsername,
                        items = items,
                        profileSummary = profileSummary,
                        localTimezoneOffsetMinutes = localOffsetMinutes,
                    )
                    _uiState.update { current ->
                        current.copy(
                            username = resolvedUsername,
                            isLoading = false,
                            summary = computed,
                            errorMessage = null,
                        )
                    }
                }
            }
        }

        fetchJob = viewModelScope.launch {
            val cachedItems = runCatching {
                redditHistoryRepository.observeActivities(normalized, ActivityFilter()).firstOrNull()
            }.getOrNull().orEmpty()
            val cachedProfile = runCatching {
                redditHistoryRepository.observeProfileSummary(normalized).firstOrNull()
            }.getOrNull()

            if (cachedItems.isNotEmpty() || cachedProfile != null) {
                val resolvedUsername = cachedProfile?.username?.ifBlank { normalized } ?: normalized
                val computed = AnalyticsCalculator.compute(
                    username = resolvedUsername,
                    items = cachedItems,
                    profileSummary = cachedProfile,
                    localTimezoneOffsetMinutes = localOffsetMinutes,
                )
                _uiState.update { current ->
                    current.copy(
                        username = resolvedUsername,
                        isLoading = false,
                        summary = computed,
                        errorMessage = null,
                    )
                }
                return@launch
            }

            performLookup(
                username = normalized,
                forceRefresh = false,
                localOffsetMinutes = localOffsetMinutes,
            )
        }
    }

    fun setTimezoneMode(mode: TimezoneMode) {
        _uiState.update { it.copy(timezoneMode = mode) }
    }

    fun toggleTimezoneMode() {
        _uiState.update { current ->
            val next = when (current.timezoneMode) {
                TimezoneMode.LOCAL -> TimezoneMode.UTC
                TimezoneMode.UTC -> TimezoneMode.LOCAL
            }
            current.copy(timezoneMode = next)
        }
    }

    fun refresh() {
        val targetUsername = _uiState.value.username
        if (targetUsername.isBlank() || _uiState.value.isRefreshing) return
        val localOffsetMinutes = localTimezoneOffsetMinutesProvider()
        _uiState.update { it.copy(localTimezoneOffsetMinutes = localOffsetMinutes) }

        fetchJob?.cancel()
        fetchJob = viewModelScope.launch {
            performLookup(
                username = targetUsername,
                forceRefresh = true,
                localOffsetMinutes = localOffsetMinutes,
            )
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    private suspend fun performLookup(
        username: String,
        forceRefresh: Boolean,
        localOffsetMinutes: Int,
    ) {
        _uiState.update { current ->
            current.copy(
                isLoading = !forceRefresh && current.summary == null,
                isRefreshing = forceRefresh,
                errorMessage = null,
            )
        }
        try {
            val result = redditHistoryRepository.lookupInitial(
                username = username,
                forceRefresh = forceRefresh,
            )
            currentCoroutineContext().ensureActive()
            val resolvedUsername = result.profileSummary.username.ifBlank { username }
            val computed = AnalyticsCalculator.compute(
                username = resolvedUsername,
                items = result.items,
                profileSummary = result.profileSummary,
                localTimezoneOffsetMinutes = localOffsetMinutes,
            )
            _uiState.update { current ->
                current.copy(
                    username = resolvedUsername,
                    isLoading = false,
                    isRefreshing = false,
                    summary = computed,
                    errorMessage = null,
                )
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val message = error.message?.takeIf { it.isNotBlank() }
                ?: "Unable to load analytics data."
            _uiState.update {
                it.copy(
                    isLoading = false,
                    isRefreshing = false,
                    errorMessage = message,
                )
            }
        }
    }
}
