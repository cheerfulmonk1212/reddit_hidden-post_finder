package com.redtrace.app.feature.settings

import com.redtrace.app.core.security.BiometricAvailability
import com.redtrace.app.domain.model.AppSettings
import com.redtrace.app.domain.model.BookmarkedProfile
import com.redtrace.app.domain.model.ProfileStatus
import com.redtrace.app.domain.model.RecentSearch
import com.redtrace.app.domain.model.RedditActivityItem
import com.redtrace.app.domain.repository.LocalVaultRepository
import com.redtrace.app.domain.repository.SettingsRepository
import com.redtrace.app.feature.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SettingsViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeSettings(initial: AppSettings = AppSettings()) : SettingsRepository {
        val state = MutableStateFlow(initial)
        override val settings: Flow<AppSettings> = state
        override suspend fun setCacheTtlHours(hours: Int) { state.value = state.value.copy(cacheTtlHours = hours) }
        override suspend fun setAutoSearchAfterOcr(enabled: Boolean) { state.value = state.value.copy(autoSearchAfterOcr = enabled) }
        override suspend fun setBiometricLockEnabled(enabled: Boolean) { state.value = state.value.copy(biometricLockEnabled = enabled) }
        override suspend fun setAmoledDarkModeEnabled(enabled: Boolean) { state.value = state.value.copy(amoledDarkModeEnabled = enabled) }
        override suspend fun resetDefaults() { state.value = AppSettings() }
    }

    private class FakeVault : LocalVaultRepository {
        var wipeCount = 0
        var shouldFailWipe = false
        override fun observeRecentSearches(): Flow<List<RecentSearch>> = emptyFlow()
        override suspend fun recordRecentSearch(username: String, status: ProfileStatus) = Unit
        override fun observeBookmarkedProfiles(): Flow<List<BookmarkedProfile>> = emptyFlow()
        override suspend fun toggleProfileBookmark(username: String, status: ProfileStatus) = Unit
        override fun observeBookmarkedItems(): Flow<List<RedditActivityItem>> = emptyFlow()
        override suspend fun toggleItemBookmark(fullname: String) = Unit
        override suspend fun isCacheValid(username: String, ttlHours: Int, nowEpochMillis: Long) = false
        override suspend fun clearExpiredCache(ttlHours: Int, nowEpochMillis: Long) = Unit
        override suspend fun wipeAllLocalData() {
            if (shouldFailWipe) throw IllegalStateException("disk busy")
            wipeCount++
        }
    }

    @Test
    fun updatesCacheTtlAutoLookupAndAmoledSettings() = runTest {
        val settings = FakeSettings()
        val vault = FakeVault()
        val vm = SettingsViewModel(settings, vault) { BiometricAvailability.AVAILABLE }

        assertEquals(24, vm.uiState.value.cacheTtlHours)
        assertFalse(vm.uiState.value.autoSearchAfterOcr)
        assertFalse(vm.uiState.value.amoledDarkModeEnabled)

        vm.onSelectCacheTtlHours(72)
        vm.onToggleAutoSearchAfterOcr(true)
        vm.onToggleAmoledDarkMode(true)

        assertEquals(72, vm.uiState.value.cacheTtlHours)
        assertTrue(vm.uiState.value.autoSearchAfterOcr)
        assertTrue(vm.uiState.value.amoledDarkModeEnabled)
    }

    @Test
    fun biometricToggleEnablesWhenAvailableAndDisablesCleanly() = runTest {
        val settings = FakeSettings()
        val vm = SettingsViewModel(settings, FakeVault()) { BiometricAvailability.AVAILABLE }

        vm.onToggleBiometricLock(true)
        assertTrue(vm.uiState.value.biometricLockEnabled)
        assertNull(vm.uiState.value.statusMessage)

        vm.onToggleBiometricLock(false)
        assertFalse(vm.uiState.value.biometricLockEnabled)
    }

    @Test
    fun biometricToggleBlockedWhenUnavailableAndShowsHelpfulMessage() = runTest {
        val settings = FakeSettings()
        var availability = BiometricAvailability.NONE_ENROLLED
        val vm = SettingsViewModel(settings, FakeVault()) { availability }

        vm.onToggleBiometricLock(true)
        assertFalse(vm.uiState.value.biometricLockEnabled)
        assertEquals(BiometricAvailability.NONE_ENROLLED, vm.uiState.value.biometricAvailability)
        assertNotNull(vm.uiState.value.statusMessage)
        assertTrue(vm.uiState.value.statusMessage!!.contains("Settings", ignoreCase = true))

        // Refresh picks up newly enrolled biometrics
        availability = BiometricAvailability.AVAILABLE
        vm.refreshBiometricAvailability()
        assertEquals(BiometricAvailability.AVAILABLE, vm.uiState.value.biometricAvailability)
        vm.onToggleBiometricLock(true)
        assertTrue(vm.uiState.value.biometricLockEnabled)
    }

    @Test
    fun wipeAllLocalDataDialogAndSuccessAndFailureHandling() = runTest {
        val vault = FakeVault()
        val vm = SettingsViewModel(FakeSettings(), vault) { BiometricAvailability.AVAILABLE }

        vm.onRequestWipeLocalData()
        assertTrue(vm.uiState.value.showWipeConfirmationDialog)

        vm.onDismissWipeDialog()
        assertFalse(vm.uiState.value.showWipeConfirmationDialog)
        assertEquals(0, vault.wipeCount)

        vm.onRequestWipeLocalData()
        vm.onConfirmWipeLocalData()

        assertFalse(vm.uiState.value.showWipeConfirmationDialog)
        assertFalse(vm.uiState.value.isWipingData)
        assertEquals(1, vault.wipeCount)
        assertNotNull(vm.uiState.value.statusMessage)

        vm.onStatusMessageShown()
        assertNull(vm.uiState.value.statusMessage)

        // Failure path reports error without getting stuck in isWipingData
        vault.shouldFailWipe = true
        vm.onConfirmWipeLocalData()
        assertFalse(vm.uiState.value.isWipingData)
        assertNotNull(vm.uiState.value.statusMessage)
        assertTrue(vm.uiState.value.statusMessage!!.contains("Failed", ignoreCase = true))
    }

    @Test
    fun unavailableBiometricMessagesAreNonBlankForEveryUnavailableState() {
        for (state in BiometricAvailability.entries) {
            val msg = SettingsViewModel.unavailableBiometricMessage(state)
            if (state == BiometricAvailability.AVAILABLE) {
                assertEquals("", msg)
            } else {
                assertTrue("blank message for $state", msg.isNotBlank())
            }
        }
    }
}
