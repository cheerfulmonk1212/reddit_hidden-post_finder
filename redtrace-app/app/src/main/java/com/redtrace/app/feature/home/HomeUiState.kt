package com.redtrace.app.feature.home

import com.redtrace.app.domain.model.BookmarkedProfile
import com.redtrace.app.domain.model.RecentSearch
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.model.UsernameCandidate

enum class ScreenshotPermissionState {
    FULL_ACCESS,
    PARTIAL_ACCESS,
    DENIED,
}

data class ScreenshotConfirmationState(
    val imageUri: String?,
    val candidates: List<UsernameCandidate>,
    val selectedUsername: String,
    val editableUsername: String,
    val validationError: String? = null,
    val tierUsed: Int = 0,
    val isRedditScreenshot: Boolean = false,
    val fallbackToPickerSuggested: Boolean = false,
    val statusMessage: String? = null,
)

data class HomeUiState(
    val usernameInput: String = "",
    val inputError: String? = null,
    val isScanningScreenshot: Boolean = false,
    val permissionHint: String? = null,
    val screenshotConfirmation: ScreenshotConfirmationState? = null,
    val recentSearches: List<RecentSearch> = emptyList(),
    val bookmarkedProfiles: List<BookmarkedProfile> = emptyList(),
    val bookmarkedItems: List<RedditActivityItem> = emptyList(),
    val autoSearchAfterOcr: Boolean = false,
    val snackbarMessage: String? = null,
)

sealed interface HomeEffect {
    data class NavigateToProfile(val username: String) : HomeEffect
    data object LaunchPhotoPicker : HomeEffect
}
