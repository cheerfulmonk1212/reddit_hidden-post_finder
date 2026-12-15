package com.redtrace.app.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.redtrace.app.core.security.IncomingIntentSanitizer
import com.redtrace.app.core.security.IncomingShareResult
import com.redtrace.app.domain.model.BookmarkedProfile
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.model.ScreenshotScanResult
import com.redtrace.app.domain.parser.UsernameNormalizer
import com.redtrace.app.domain.repository.LocalVaultRepository
import com.redtrace.app.domain.repository.ScreenshotScannerRepository
import com.redtrace.app.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val localVaultRepository: LocalVaultRepository,
    private val settingsRepository: SettingsRepository,
    private val screenshotScannerRepository: ScreenshotScannerRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val _effects = Channel<HomeEffect>(Channel.BUFFERED)
    val effects: Flow<HomeEffect> = _effects.receiveAsFlow()

    private var scanJob: Job? = null

    init {
        viewModelScope.launch {
            localVaultRepository.observeRecentSearches().collect { recent ->
                _uiState.update { it.copy(recentSearches = recent) }
            }
        }
        viewModelScope.launch {
            localVaultRepository.observeBookmarkedProfiles().collect { profiles ->
                _uiState.update { it.copy(bookmarkedProfiles = profiles) }
            }
        }
        viewModelScope.launch {
            localVaultRepository.observeBookmarkedItems().collect { items ->
                _uiState.update { it.copy(bookmarkedItems = items) }
            }
        }
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _uiState.update { it.copy(autoSearchAfterOcr = settings.autoSearchAfterOcr) }
            }
        }
    }

    fun onUsernameInputChanged(value: String) {
        _uiState.update {
            it.copy(
                usernameInput = value,
                inputError = null,
            )
        }
    }

    fun onClearInput() {
        _uiState.update {
            it.copy(
                usernameInput = "",
                inputError = null,
            )
        }
    }

    fun onSubmitLookup() {
        val normalized = UsernameNormalizer.normalize(_uiState.value.usernameInput)
        if (normalized == null) {
            _uiState.update {
                it.copy(
                    inputError = "Enter a valid Reddit username (3–20 chars) or Reddit profile URL.",
                )
            }
            return
        }
        _uiState.update {
            it.copy(
                usernameInput = normalized,
                inputError = null,
            )
        }
        _effects.trySend(HomeEffect.NavigateToProfile(normalized))
    }

    fun onOpenProfile(username: String) {
        val normalized = UsernameNormalizer.normalize(username) ?: username.trim()
        if (normalized.isNotEmpty()) {
            _effects.trySend(HomeEffect.NavigateToProfile(normalized))
        }
    }

    fun onRemoveBookmarkedProfile(profile: BookmarkedProfile) {
        viewModelScope.launch {
            localVaultRepository.toggleProfileBookmark(profile.username, profile.status)
        }
    }

    fun onRemoveBookmarkedItem(item: RedditActivityItem) {
        viewModelScope.launch {
            localVaultRepository.toggleItemBookmark(item.fullname)
        }
    }

    fun onScreenshotPermissionResult(permissionState: ScreenshotPermissionState) {
        when (permissionState) {
            ScreenshotPermissionState.FULL_ACCESS -> {
                _uiState.update { it.copy(permissionHint = null) }
                scanMostRecentScreenshot(isPartialAccess = false)
            }

            ScreenshotPermissionState.PARTIAL_ACCESS -> {
                _uiState.update {
                    it.copy(
                        permissionHint = PARTIAL_ACCESS_HINT,
                    )
                }
                scanMostRecentScreenshot(isPartialAccess = true)
            }

            ScreenshotPermissionState.DENIED -> {
                _uiState.update {
                    it.copy(
                        isScanningScreenshot = false,
                        permissionHint = DENIED_ACCESS_HINT,
                    )
                }
                _effects.trySend(HomeEffect.LaunchPhotoPicker)
            }
        }
    }

    fun onScanMostRecentScreenshot() {
        scanMostRecentScreenshot(isPartialAccess = false)
    }

    fun onImagePicked(rawUri: String?) {
        if (rawUri.isNullOrBlank()) {
            _uiState.update { it.copy(isScanningScreenshot = false) }
            return
        }
        onIncomingSharedImageUri(rawUri)
    }

    fun onPhotoPickerDismissed() {
        _uiState.update { it.copy(isScanningScreenshot = false) }
    }

    fun onIncomingShareResult(result: IncomingShareResult) {
        when (result) {
            is IncomingShareResult.Username -> {
                val normalized = UsernameNormalizer.normalize(result.username)
                if (normalized != null) {
                    _uiState.update {
                        it.copy(
                            usernameInput = normalized,
                            inputError = null,
                        )
                    }
                    _effects.trySend(HomeEffect.NavigateToProfile(normalized))
                } else {
                    _uiState.update {
                        it.copy(
                            snackbarMessage = "Shared text did not contain a valid Reddit username.",
                        )
                    }
                }
            }

            is IncomingShareResult.ImageUri -> {
                onIncomingSharedImageUri(result.contentUri)
            }

            is IncomingShareResult.Rejected -> {
                _uiState.update { it.copy(snackbarMessage = result.reason) }
            }

            IncomingShareResult.Ignored -> Unit
        }
    }

    fun onIncomingSharedText(sharedText: String?) {
        val extracted = IncomingIntentSanitizer.extractUsernameFromSharedText(sharedText)
        if (extracted != null) {
            onIncomingShareResult(IncomingShareResult.Username(extracted))
        } else {
            onIncomingShareResult(
                IncomingShareResult.Rejected(
                    "Shared text did not contain a valid Reddit username or profile URL.",
                ),
            )
        }
    }

    fun onIncomingSharedImageUri(rawUri: String?) {
        val safeUri = IncomingIntentSanitizer.sanitizeIncomingImageUri(rawUri)
        if (safeUri == null) {
            _uiState.update {
                it.copy(
                    isScanningScreenshot = false,
                    snackbarMessage = "Rejected unsafe image URI. Only external content:// images are allowed.",
                )
            }
            return
        }
        scanImageContentUri(safeUri)
    }

    fun onSelectOcrCandidate(username: String) {
        _uiState.update { state ->
            val current = state.screenshotConfirmation ?: return@update state
            state.copy(
                screenshotConfirmation = current.copy(
                    selectedUsername = username,
                    editableUsername = username,
                    validationError = null,
                ),
            )
        }
    }

    fun onEditableOcrUsernameChanged(value: String) {
        _uiState.update { state ->
            val current = state.screenshotConfirmation ?: return@update state
            val matchedChip = current.candidates.firstOrNull {
                it.username.equals(value.trim(), ignoreCase = true)
            }?.username ?: current.selectedUsername
            state.copy(
                screenshotConfirmation = current.copy(
                    selectedUsername = matchedChip,
                    editableUsername = value,
                    validationError = null,
                ),
            )
        }
    }

    fun onConfirmScreenshotLookup() {
        val current = _uiState.value.screenshotConfirmation ?: return
        val normalized = UsernameNormalizer.normalize(current.editableUsername)
        if (normalized == null) {
            _uiState.update { state ->
                val sheet = state.screenshotConfirmation ?: return@update state
                state.copy(
                    screenshotConfirmation = sheet.copy(
                        validationError = "Enter a valid Reddit username (3–20 letters, numbers, _ or -).",
                    ),
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                usernameInput = normalized,
                inputError = null,
                screenshotConfirmation = null,
            )
        }
        _effects.trySend(HomeEffect.NavigateToProfile(normalized))
    }

    fun onChooseAnotherImage() {
        _effects.trySend(HomeEffect.LaunchPhotoPicker)
    }

    fun onDismissScreenshotConfirmation() {
        _uiState.update { it.copy(screenshotConfirmation = null) }
    }

    fun onDismissPermissionHint() {
        _uiState.update { it.copy(permissionHint = null) }
    }

    fun onSnackbarDismissed() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    override fun onCleared() {
        scanJob?.cancel()
        screenshotScannerRepository.close()
        super.onCleared()
    }

    private fun scanMostRecentScreenshot(isPartialAccess: Boolean) {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _uiState.update { it.copy(isScanningScreenshot = true) }
            try {
                ensureActive()
                val result = screenshotScannerRepository.scanMostRecentRedditScreenshot()
                ensureActive()
                handleScanResult(result = result, isPartialAccess = isPartialAccess)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isScanningScreenshot = false,
                        snackbarMessage = "Unable to scan recent screenshots. Choose an image manually.",
                    )
                }
                _effects.trySend(HomeEffect.LaunchPhotoPicker)
            }
        }
    }

    private fun scanImageContentUri(safeContentUri: String) {
        scanJob?.cancel()
        scanJob = viewModelScope.launch {
            _uiState.update { it.copy(isScanningScreenshot = true) }
            try {
                ensureActive()
                val result = screenshotScannerRepository.scanImageUri(safeContentUri)
                ensureActive()
                handleScanResult(result = result, isPartialAccess = false)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isScanningScreenshot = false,
                        snackbarMessage = "Unable to run on-device OCR on the selected image.",
                    )
                }
            }
        }
    }

    private fun handleScanResult(
        result: ScreenshotScanResult,
        isPartialAccess: Boolean,
    ) {
        val nothingUsableInPartialSubset =
            isPartialAccess &&
                (result.imageUri == null || (!result.isRedditScreenshot && result.candidates.isEmpty()))
        if (nothingUsableInPartialSubset) {
            _uiState.update {
                it.copy(
                    isScanningScreenshot = false,
                    permissionHint = PARTIAL_ACCESS_HINT,
                )
            }
            _effects.trySend(HomeEffect.LaunchPhotoPicker)
            return
        }

        if (result.imageUri == null && result.candidates.isEmpty()) {
            _uiState.update {
                it.copy(
                    isScanningScreenshot = false,
                    snackbarMessage = result.message
                        ?: "No recent screenshots found. Choose an image from the photo picker.",
                )
            }
            if (result.fallbackToPickerSuggested) {
                _effects.trySend(HomeEffect.LaunchPhotoPicker)
            }
            return
        }

        val topCandidate = result.candidates.firstOrNull()
        val shouldAutoLookup =
            _uiState.value.autoSearchAfterOcr &&
                topCandidate != null &&
                !topCandidate.isAutoModerator &&
                topCandidate.confidence >= AUTO_LOOKUP_CONFIDENCE_THRESHOLD

        if (shouldAutoLookup && topCandidate != null) {
            val normalized = UsernameNormalizer.normalize(topCandidate.username)
            if (normalized != null) {
                _uiState.update {
                    it.copy(
                        isScanningScreenshot = false,
                        usernameInput = normalized,
                        inputError = null,
                        screenshotConfirmation = null,
                    )
                }
                _effects.trySend(HomeEffect.NavigateToProfile(normalized))
                return
            }
        }

        val preselected = topCandidate?.username.orEmpty()
        _uiState.update {
            it.copy(
                isScanningScreenshot = false,
                screenshotConfirmation = ScreenshotConfirmationState(
                    imageUri = result.imageUri,
                    candidates = result.candidates,
                    selectedUsername = preselected,
                    editableUsername = preselected,
                    validationError = null,
                    tierUsed = result.tierUsed,
                    isRedditScreenshot = result.isRedditScreenshot,
                    fallbackToPickerSuggested = result.fallbackToPickerSuggested,
                    statusMessage = result.message,
                ),
            )
        }
    }

    companion object {
        const val AUTO_LOOKUP_CONFIDENCE_THRESHOLD = 0.75f

        private const val PARTIAL_ACCESS_HINT =
            "Limited photo access granted. Allow full photo access in Settings for instant 1-tap auto-detection, or select a screenshot with the Photo Picker."
        private const val DENIED_ACCESS_HINT =
            "Photo access was not granted. Using the zero-permission Android Photo Picker — grant full photo access anytime for 1-tap auto-detection."
    }
}
