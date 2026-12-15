package com.redtrace.app.core.database

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import com.redtrace.app.domain.model.AppSettings
import com.redtrace.app.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsRepositoryImpl @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) : SettingsRepository {

    override val settings: Flow<AppSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            AppSettings(
                cacheTtlHours = (prefs[KEY_CACHE_TTL_HOURS] ?: AppSettings.DEFAULT_CACHE_TTL_HOURS)
                    .coerceIn(MIN_CACHE_TTL_HOURS, MAX_CACHE_TTL_HOURS),
                autoSearchAfterOcr = prefs[KEY_AUTO_SEARCH_AFTER_OCR] ?: false,
                biometricLockEnabled = prefs[KEY_BIOMETRIC_LOCK_ENABLED] ?: false,
                amoledDarkModeEnabled = prefs[KEY_AMOLED_DARK_MODE_ENABLED] ?: false,
            )
        }

    override suspend fun setCacheTtlHours(hours: Int) {
        val clamped = hours.coerceIn(MIN_CACHE_TTL_HOURS, MAX_CACHE_TTL_HOURS)
        dataStore.edit { prefs ->
            prefs[KEY_CACHE_TTL_HOURS] = clamped
        }
    }

    override suspend fun setAutoSearchAfterOcr(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_AUTO_SEARCH_AFTER_OCR] = enabled
        }
    }

    override suspend fun setBiometricLockEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_BIOMETRIC_LOCK_ENABLED] = enabled
        }
    }

    override suspend fun setAmoledDarkModeEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_AMOLED_DARK_MODE_ENABLED] = enabled
        }
    }

    override suspend fun resetDefaults() {
        dataStore.edit { prefs ->
            prefs.clear()
        }
    }

    companion object {
        const val MIN_CACHE_TTL_HOURS = 1
        const val MAX_CACHE_TTL_HOURS = 720
        const val DATASTORE_NAME = "redtrace_settings"

        private val KEY_CACHE_TTL_HOURS = intPreferencesKey("cache_ttl_hours")
        private val KEY_AUTO_SEARCH_AFTER_OCR = booleanPreferencesKey("auto_search_after_ocr")
        private val KEY_BIOMETRIC_LOCK_ENABLED = booleanPreferencesKey("biometric_lock_enabled")
        private val KEY_AMOLED_DARK_MODE_ENABLED = booleanPreferencesKey("amoled_dark_mode_enabled")
    }
}
