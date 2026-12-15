package com.redtrace.app.feature.settings

import com.redtrace.app.core.security.BiometricAvailability
import com.redtrace.app.domain.model.AppSettings

data class SettingsUiState(
    val cacheTtlHours: Int = AppSettings.DEFAULT_CACHE_TTL_HOURS,
    val autoSearchAfterOcr: Boolean = false,
    val biometricLockEnabled: Boolean = false,
    val amoledDarkModeEnabled: Boolean = false,
    val biometricAvailability: BiometricAvailability = BiometricAvailability.AVAILABLE,
    val showWipeConfirmationDialog: Boolean = false,
    val isWipingData: Boolean = false,
    val statusMessage: String? = null,
) {
    companion object {
        val CACHE_TTL_PRESETS_HOURS: List<Int> = listOf(6, 12, 24, 72, 168)
    }
}
