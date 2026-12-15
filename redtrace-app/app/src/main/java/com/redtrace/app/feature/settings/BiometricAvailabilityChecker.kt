package com.redtrace.app.feature.settings

import com.redtrace.app.core.security.BiometricAuthManager
import com.redtrace.app.core.security.BiometricAvailability
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * Pure JVM-testable seam over [BiometricAuthManager.checkAvailability] so [SettingsViewModel]
 * holds zero Android `Context` dependencies.
 */
fun interface BiometricAvailabilityChecker {
    fun checkAvailability(): BiometricAvailability
}

@Module
@InstallIn(SingletonComponent::class)
object SettingsModule {

    @Provides
    @Singleton
    fun provideBiometricAvailabilityChecker(
        biometricAuthManager: BiometricAuthManager,
    ): BiometricAvailabilityChecker = BiometricAvailabilityChecker {
        biometricAuthManager.checkAvailability()
    }
}
