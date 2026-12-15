package com.redtrace.app.feature.home

import com.redtrace.app.core.security.IncomingShareResult
import com.redtrace.app.domain.model.ActivityKind
import com.redtrace.app.domain.model.AppSettings
import com.redtrace.app.domain.model.BookmarkedProfile
import com.redtrace.app.domain.model.ProfileStatus
import com.redtrace.app.domain.model.RecentSearch
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.model.ScreenshotScanResult
import com.redtrace.app.domain.model.UsernameCandidate
import com.redtrace.app.domain.repository.LocalVaultRepository
import com.redtrace.app.domain.repository.ScreenshotScannerRepository
import com.redtrace.app.domain.repository.SettingsRepository
import com.redtrace.app.feature.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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
class HomeViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeVault : LocalVaultRepository {
        val recent = MutableStateFlow<List<RecentSearch>>(emptyList())
        val bookmarkedProfiles = MutableStateFlow<List<BookmarkedProfile>>(emptyList())
        val bookmarkedItems = MutableStateFlow<List<RedditActivityItem>>(emptyList())
        val toggledProfiles = mutableListOf<Pair<String, ProfileStatus>>()
        val toggledItems = mutableListOf<String>()

        override fun observeRecentSearches(): Flow<List<RecentSearch>> = recent
        override suspend fun recordRecentSearch(username: String, status: ProfileStatus) = Unit
        override fun observeBookmarkedProfiles(): Flow<List<BookmarkedProfile>> = bookmarkedProfiles
        override suspend fun toggleProfileBookmark(username: String, status: ProfileStatus) {
            toggledProfiles += username to status
        }
        override fun observeBookmarkedItems(): Flow<List<RedditActivityItem>> = bookmarkedItems
        override suspend fun toggleItemBookmark(fullname: String) {
            toggledItems += fullname
        }
        override suspend fun isCacheValid(username: String, ttlHours: Int, nowEpochMillis: Long) = false
        override suspend fun clearExpiredCache(ttlHours: Int, nowEpochMillis: Long) = Unit
        override suspend fun wipeAllLocalData() = Unit
    }

    private class FakeSettings(initial: AppSettings = AppSettings()) : SettingsRepository {
        val flow = MutableStateFlow(initial)
        override val settings: Flow<AppSettings> = flow
        override suspend fun setCacheTtlHours(hours: Int) { flow.value = flow.value.copy(cacheTtlHours = hours) }
        override suspend fun setAutoSearchAfterOcr(enabled: Boolean) { flow.value = flow.value.copy(autoSearchAfterOcr = enabled) }
        override suspend fun setBiometricLockEnabled(enabled: Boolean) { flow.value = flow.value.copy(biometricLockEnabled = enabled) }
        override suspend fun setAmoledDarkModeEnabled(enabled: Boolean) { flow.value = flow.value.copy(amoledDarkModeEnabled = enabled) }
        override suspend fun resetDefaults() { flow.value = AppSettings() }
    }

    private class FakeScanner : ScreenshotScannerRepository {
        var recentResult: () -> ScreenshotScanResult = { ScreenshotScanResult(fallbackToPickerSuggested = true) }
        var uriResult: (String) -> ScreenshotScanResult = { ScreenshotScanResult(imageUri = it) }
        val scannedUris = mutableListOf<String>()
        var recentScanCalls = 0
        var closed = false

        override suspend fun scanMostRecentRedditScreenshot(): ScreenshotScanResult {
            recentScanCalls++
            return recentResult()
        }

        override suspend fun scanImageUri(contentUri: String): ScreenshotScanResult {
            scannedUris += contentUri
            return uriResult(contentUri)
        }

        override fun close() {
            closed = true
        }
    }

    private fun createVm(
        vault: FakeVault = FakeVault(),
        settings: FakeSettings = FakeSettings(),
        scanner: FakeScanner = FakeScanner(),
    ) = Triple(HomeViewModel(vault, settings, scanner), vault, scanner)

    // ---------------- Username / URL normalization ----------------

    @Test
    fun submitNormalizesHandleAndUrlAndEmitsNavigation() = runTest {
        val (vm, _, _) = createVm()
        val effects = mutableListOf<HomeEffect>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.collect { effects += it } }

        vm.onUsernameInputChanged("https://old.reddit.com/u/spez/?utm_source=share")
        vm.onSubmitLookup()

        assertEquals("spez", vm.uiState.value.usernameInput)
        assertNull(vm.uiState.value.inputError)
        assertEquals(listOf(HomeEffect.NavigateToProfile("spez")), effects)

        vm.onClearInput()
        assertEquals("", vm.uiState.value.usernameInput)
        assertNull(vm.uiState.value.inputError)
        job.cancel()
    }

    @Test
    fun submitInvalidUsernameSetsErrorWithoutNavigating() = runTest {
        val (vm, _, _) = createVm()
        val effects = mutableListOf<HomeEffect>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.collect { effects += it } }

        vm.onUsernameInputChanged("../etc/passwd")
        vm.onSubmitLookup()

        assertNotNull(vm.uiState.value.inputError)
        assertTrue(effects.isEmpty())

        // Editing clears validation error
        vm.onUsernameInputChanged("u/valid_user")
        assertNull(vm.uiState.value.inputError)
        job.cancel()
    }

    // ---------------- Recent searches & bookmarks flows ----------------

    @Test
    fun observesRecentSearchesAndBookmarksAndRemovesBookmarks() = runTest {
        val vault = FakeVault()
        val (vm, _, _) = createVm(vault = vault)

        val recent = listOf(RecentSearch("spez", ProfileStatus.ACTIVE_PUBLIC, 100L))
        val profile = BookmarkedProfile("kn0thing", ProfileStatus.CURATED_HIDDEN, 200L)
        val item = RedditActivityItem(
            fullname = "t3_abc", id = "abc", kind = ActivityKind.POST, author = "kn0thing",
            subreddit = "test", permalink = "/r/test/comments/abc/", createdUtcSeconds = 300L, isBookmarked = true,
        )

        vault.recent.value = recent
        vault.bookmarkedProfiles.value = listOf(profile)
        vault.bookmarkedItems.value = listOf(item)

        assertEquals(recent, vm.uiState.value.recentSearches)
        assertEquals(listOf(profile), vm.uiState.value.bookmarkedProfiles)
        assertEquals(listOf(item), vm.uiState.value.bookmarkedItems)

        vm.onRemoveBookmarkedProfile(profile)
        vm.onRemoveBookmarkedItem(item)

        assertEquals(listOf("kn0thing" to ProfileStatus.CURATED_HIDDEN), vault.toggledProfiles)
        assertEquals(listOf("t3_abc"), vault.toggledItems)
    }

    // ---------------- Screenshot scan, confirmation sheet & overrides ----------------

    @Test
    fun fullAccessScanPreselectsTopCandidateAllowsChipSwitchAndManualEdit() = runTest {
        val scanner = FakeScanner().apply {
            recentResult = {
                ScreenshotScanResult(
                    imageUri = "content://media/external/images/media/77",
                    candidates = listOf(
                        UsernameCandidate("spez_l", 0.95f, "explicit_u_prefix"),
                        UsernameCandidate("AutoModerator", 0.15f, "explicit_u_prefix", isAutoModerator = true),
                    ),
                    tierUsed = 1,
                    isRedditScreenshot = true,
                )
            }
        }
        val (vm, _, _) = createVm(scanner = scanner)
        val effects = mutableListOf<HomeEffect>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.collect { effects += it } }

        vm.onScreenshotPermissionResult(ScreenshotPermissionState.FULL_ACCESS)

        val sheet = vm.uiState.value.screenshotConfirmation
        assertNotNull(sheet)
        assertEquals("content://media/external/images/media/77", sheet!!.imageUri)
        assertEquals("spez_l", sheet.selectedUsername)
        assertEquals("spez_l", sheet.editableUsername)
        assertEquals(1, sheet.tierUsed)
        assertTrue(sheet.isRedditScreenshot)
        assertFalse(vm.uiState.value.isScanningScreenshot)

        // Tap chip
        vm.onSelectOcrCandidate("AutoModerator")
        assertEquals("AutoModerator", vm.uiState.value.screenshotConfirmation!!.editableUsername)

        // Manual edit to fix OCR I/l ambiguity
        vm.onEditableOcrUsernameChanged("spez_I")
        vm.onConfirmScreenshotLookup()

        assertNull(vm.uiState.value.screenshotConfirmation)
        assertEquals("spez_I", vm.uiState.value.usernameInput)
        assertEquals(listOf(HomeEffect.NavigateToProfile("spez_I")), effects)
        job.cancel()
    }

    @Test
    fun confirmScreenshotWithInvalidEditShowsValidationError() = runTest {
        val scanner = FakeScanner().apply {
            recentResult = {
                ScreenshotScanResult(
                    imageUri = "content://media/external/images/media/88",
                    candidates = listOf(UsernameCandidate("spez", 0.95f, "explicit_u_prefix")),
                    tierUsed = 2,
                    isRedditScreenshot = true,
                )
            }
        }
        val (vm, _, _) = createVm(scanner = scanner)
        val effects = mutableListOf<HomeEffect>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.collect { effects += it } }

        vm.onScanMostRecentScreenshot()
        vm.onEditableOcrUsernameChanged("x") // < 3 chars
        vm.onConfirmScreenshotLookup()

        assertNotNull(vm.uiState.value.screenshotConfirmation?.validationError)
        assertTrue(effects.isEmpty())
        job.cancel()
    }

    @Test
    fun autoSearchAfterOcrNavigatesDirectlyOnlyForConfidentNonAutoModHandle() = runTest {
        val settings = FakeSettings(AppSettings(autoSearchAfterOcr = true))
        val scanner = FakeScanner().apply {
            recentResult = {
                ScreenshotScanResult(
                    imageUri = "content://media/external/images/media/1",
                    candidates = listOf(UsernameCandidate("human_user", 0.95f, "explicit_u_prefix")),
                    tierUsed = 1,
                    isRedditScreenshot = true,
                )
            }
        }
        val (vm, _, _) = createVm(settings = settings, scanner = scanner)
        val effects = mutableListOf<HomeEffect>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.collect { effects += it } }

        vm.onScanMostRecentScreenshot()
        assertNull(vm.uiState.value.screenshotConfirmation)
        assertEquals(listOf(HomeEffect.NavigateToProfile("human_user")), effects)

        // AutoModerator must NEVER auto-lookup even when autoSearchAfterOcr is true
        scanner.recentResult = {
            ScreenshotScanResult(
                imageUri = "content://media/external/images/media/2",
                candidates = listOf(UsernameCandidate("AutoModerator", 0.99f, "explicit_u_prefix", isAutoModerator = true)),
                tierUsed = 1,
                isRedditScreenshot = true,
            )
        }
        vm.onScanMostRecentScreenshot()
        assertNotNull(vm.uiState.value.screenshotConfirmation)
        assertEquals(1, effects.size)

        // Low-confidence human candidate must also open confirmation sheet rather than auto-jumping
        scanner.recentResult = {
            ScreenshotScanResult(
                imageUri = "content://media/external/images/media/3",
                candidates = listOf(UsernameCandidate("maybe_user", 0.70f, "top_third_header")),
                tierUsed = 2,
                isRedditScreenshot = true,
            )
        }
        vm.onScanMostRecentScreenshot()
        assertNotNull(vm.uiState.value.screenshotConfirmation)
        assertEquals(1, effects.size)
        job.cancel()
    }

    @Test
    fun permissionDeniedAndEmptyPartialAccessFallbackToPhotoPicker() = runTest {
        val scanner = FakeScanner().apply {
            recentResult = {
                ScreenshotScanResult(
                    imageUri = null,
                    candidates = emptyList(),
                    tierUsed = 0,
                    isRedditScreenshot = false,
                    fallbackToPickerSuggested = true,
                )
            }
        }
        val (vm, _, _) = createVm(scanner = scanner)
        val effects = mutableListOf<HomeEffect>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.collect { effects += it } }

        vm.onScreenshotPermissionResult(ScreenshotPermissionState.DENIED)
        assertNotNull(vm.uiState.value.permissionHint)
        assertEquals(0, scanner.recentScanCalls)
        assertEquals(listOf(HomeEffect.LaunchPhotoPicker), effects)

        // Partial access tries auto-detect; if nothing usable in subset, falls back to picker
        vm.onScreenshotPermissionResult(ScreenshotPermissionState.PARTIAL_ACCESS)
        assertEquals(1, scanner.recentScanCalls)
        assertEquals(listOf(HomeEffect.LaunchPhotoPicker, HomeEffect.LaunchPhotoPicker), effects)

        vm.onDismissPermissionHint()
        assertNull(vm.uiState.value.permissionHint)
        job.cancel()
    }

    @Test
    fun scannerExceptionShowsSnackbarAndLaunchesPicker() = runTest {
        val scanner = FakeScanner().apply {
            recentResult = { throw IllegalStateException("disk error") }
        }
        val (vm, _, _) = createVm(scanner = scanner)
        val effects = mutableListOf<HomeEffect>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.collect { effects += it } }

        vm.onScanMostRecentScreenshot()
        assertFalse(vm.uiState.value.isScanningScreenshot)
        assertNotNull(vm.uiState.value.snackbarMessage)
        assertEquals(listOf(HomeEffect.LaunchPhotoPicker), effects)
        job.cancel()
    }

    // ---------------- Incoming ACTION_SEND text/plain & image/* ----------------

    @Test
    fun incomingSharedTextValidAndInvalid() = runTest {
        val (vm, _, _) = createVm()
        val effects = mutableListOf<HomeEffect>()
        val job = launch(UnconfinedTestDispatcher(testScheduler)) { vm.effects.collect { effects += it } }

        vm.onIncomingSharedText("Check out https://www.reddit.com/user/spez/ via Reddit")
        assertEquals(listOf(HomeEffect.NavigateToProfile("spez")), effects)
        assertEquals("spez", vm.uiState.value.usernameInput)

        vm.onIncomingSharedText("just some random non-reddit message")
        assertNotNull(vm.uiState.value.snackbarMessage)
        assertEquals(1, effects.size)

        vm.onSnackbarDismissed()
        assertNull(vm.uiState.value.snackbarMessage)
        job.cancel()
    }

    @Test
    fun incomingSharedImageUriRejectsHostileUrisAndScansSafeContentUri() = runTest {
        val scanner = FakeScanner().apply {
            uriResult = { uri ->
                ScreenshotScanResult(
                    imageUri = uri,
                    candidates = listOf(UsernameCandidate("shared_user", 0.95f, "explicit_u_prefix")),
                    isRedditScreenshot = true,
                )
            }
        }
        val (vm, _, _) = createVm(scanner = scanner)

        // Reject file://, traversal, and own-app internal provider
        for (hostile in listOf(
            "file:///sdcard/Pictures/secret.png",
            "content://media/external/../secret.png",
            "content://com.redtrace.app.fileprovider/exports/dump.json",
            "android.resource://com.redtrace.app/1",
        )) {
            vm.onIncomingSharedImageUri(hostile)
            assertNotNull("expected rejection for $hostile", vm.uiState.value.snackbarMessage)
            assertNull(vm.uiState.value.screenshotConfirmation)
        }
        assertTrue(scanner.scannedUris.isEmpty())

        // Safe content:// URI triggers OCR scan
        val safeUri = "content://media/external/images/media/42"
        vm.onIncomingShareResult(IncomingShareResult.ImageUri(safeUri))
        assertEquals(listOf(safeUri), scanner.scannedUris)
        assertEquals("shared_user", vm.uiState.value.screenshotConfirmation?.selectedUsername)

        // Rejected share result surfaces reason in snackbar
        vm.onIncomingShareResult(IncomingShareResult.Rejected("Rejected unsafe shared image URI."))
        assertEquals("Rejected unsafe shared image URI.", vm.uiState.value.snackbarMessage)
    }

    @Test
    fun onClearedClosesScreenshotScanner() {
        val (vm, _, scanner) = createVm()
        assertFalse(scanner.closed)
        HomeViewModel::class.java.getDeclaredMethod("onCleared").apply { isAccessible = true }.invoke(vm)
        assertTrue(scanner.closed)
    }
}
