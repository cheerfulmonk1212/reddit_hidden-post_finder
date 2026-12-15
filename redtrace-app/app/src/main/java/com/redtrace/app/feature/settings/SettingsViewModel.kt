package com.redtrace.app.feature.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.redtrace.app.core.security.BiometricAvailability
import com.redtrace.app.domain.repository.LocalVaultRepository
import com.redtrace.app.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val localVaultRepository: LocalVaultRepository,
    private val biometricAvailabilityChecker: BiometricAvailabilityChecker,
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        SettingsUiState(
            biometricAvailability = biometricAvailabilityChecker.checkAvailability(),
        ),
    )
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _uiState.update { state ->
                    state.copy(
                        cacheTtlHours = settings.cacheTtlHours,
                        autoSearchAfterOcr = settings.autoSearchAfterOcr,
                        biometricLockEnabled = settings.biometricLockEnabled,
                        amoledDarkModeEnabled = settings.amoledDarkModeEnabled,
                    )
                }
            }
        }
    }

    fun refreshBiometricAvailability() {
        val availability = biometricAvailabilityChecker.checkAvailability()
        _uiState.update { it.copy(biometricAvailability = availability) }
    }

    fun onSelectCacheTtlHours(hours: Int) {
        viewModelScope.launch {
            settingsRepository.setCacheTtlHours(hours)
        }
    }

    fun onToggleAutoSearchAfterOcr(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAutoSearchAfterOcr(enabled)
        }
    }

    fun onToggleBiometricLock(enabled: Boolean) {
        if (!enabled) {
            viewModelScope.launch {
                settingsRepository.setBiometricLockEnabled(false)
            }
            return
        }

        val availability = biometricAvailabilityChecker.checkAvailability()
        _uiState.update { it.copy(biometricAvailability = availability) }

        if (availability != BiometricAvailability.AVAILABLE) {
            _uiState.update {
                it.copy(statusMessage = unavailableBiometricMessage(availability))
            }
            return
        }

        viewModelScope.launch {
            settingsRepository.setBiometricLockEnabled(true)
        }
    }

    fun onToggleAmoledDarkMode(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAmoledDarkModeEnabled(enabled)
        }
    }

    fun onRequestWipeLocalData() {
        _uiState.update { it.copy(showWipeConfirmationDialog = true) }
    }

    fun onDismissWipeDialog() {
        _uiState.update { it.copy(showWipeConfirmationDialog = false) }
    }

    fun onConfirmWipeLocalData() {
        if (_uiState.value.isWipingData) return
        _uiState.update {
            it.copy(
                showWipeConfirmationDialog = false,
                isWipingData = true,
            )
        }

        viewModelScope.launch {
            try {
                localVaultRepository.wipeAllLocalData()
                _uiState.update {
                    it.copy(
                        isWipingData = false,
                        statusMessage = "All local cache, search history, bookmarks, image caches, and temporary exports have been wiped.",
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isWipingData = false,
                        statusMessage = "Failed to wipe local data completely. Please try again.",
                    )
                }
            }
        }
    }

    fun onStatusMessageShown() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    companion object {
        fun unavailableBiometricMessage(availability: BiometricAvailability): String = when (availability) {
            BiometricAvailability.AVAILABLE -> ""
            BiometricAvailability.NONE_ENROLLED ->
                "No biometric or device screen lock is set up. Enable a PIN, pattern, password, or fingerprint in Android Settings first."
            BiometricAvailability.NO_HARDWARE ->
                "This device does not support biometric or device-credential authentication."
            BiometricAvailability.HARDWARE_UNAVAILABLE ->
                "Biometric hardware is currently unavailable. Please try again later."
            BiometricAvailability.SECURITY_UPDATE_REQUIRED ->
                "A system security update is required before enabling app lock."
            BiometricAvailability.UNSUPPORTED ->
                "Biometric and device-credential app lock is not supported on this device."
        }
    }
}
