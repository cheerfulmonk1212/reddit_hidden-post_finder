package com.redtrace.app.domain.repository

import com.redtrace.app.domain.model.AppSettings
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    val settings: Flow<AppSettings>

    suspend fun setCacheTtlHours(hours: Int)

    suspend fun setAutoSearchAfterOcr(enabled: Boolean)

    suspend fun setBiometricLockEnabled(enabled: Boolean)

    suspend fun setAmoledDarkModeEnabled(enabled: Boolean)

    suspend fun resetDefaults()
}
