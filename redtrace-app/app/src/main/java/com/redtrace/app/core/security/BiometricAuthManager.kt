package com.redtrace.app.core.security

import android.content.Context
import android.os.Build
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

enum class BiometricAvailability {
    AVAILABLE,
    NONE_ENROLLED,
    NO_HARDWARE,
    HARDWARE_UNAVAILABLE,
    SECURITY_UPDATE_REQUIRED,
    UNSUPPORTED,
}

sealed interface BiometricAuthResult {
    data object Succeeded : BiometricAuthResult
    data object Cancelled : BiometricAuthResult
    data class Failed(val errorCode: Int, val message: String) : BiometricAuthResult
    data class Unavailable(val availability: BiometricAvailability) : BiometricAuthResult
}

/**
 * Safe wrapper around AndroidX [BiometricManager] and [BiometricPrompt].
 *
 * Uses `BIOMETRIC_STRONG or DEVICE_CREDENTIAL` on API 30+ and falls back to the
 * API-compatible `BIOMETRIC_WEAK or DEVICE_CREDENTIAL` (or `BIOMETRIC_STRONG` if
 * unsupported) on API 26–29 so devices without biometric hardware or strong sensors
 * never crash.
 */
class BiometricAuthManager(
    private val context: Context,
) {
    fun checkAvailability(): BiometricAvailability {
        val biometricManager = BiometricManager.from(context)
        val primaryAuthenticators = allowedAuthenticatorsForSdk(Build.VERSION.SDK_INT)
        val primaryStatus = runCatching {
            biometricManager.canAuthenticate(primaryAuthenticators)
        }.getOrDefault(BiometricManager.BIOMETRIC_ERROR_UNSUPPORTED)

        val primaryAvailability = mapCanAuthenticateCode(primaryStatus)
        if (primaryAvailability == BiometricAvailability.AVAILABLE) {
            return BiometricAvailability.AVAILABLE
        }

        // On API 26-29, some OEM ROMs report UNSUPPORTED for combined flags even when strong
        // biometric auth is enrolled; probe BIOMETRIC_STRONG before reporting unavailable.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R &&
            primaryAvailability == BiometricAvailability.UNSUPPORTED
        ) {
            val fallbackStatus = runCatching {
                biometricManager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            }.getOrDefault(BiometricManager.BIOMETRIC_ERROR_UNSUPPORTED)
            return mapCanAuthenticateCode(fallbackStatus)
        }

        return primaryAvailability
    }

    fun canAuthenticate(): Boolean = checkAvailability() == BiometricAvailability.AVAILABLE

    fun authenticate(
        activity: FragmentActivity,
        title: String = "Unlock RedTrace",
        subtitle: String = "Verify your identity to access your local vault",
        negativeButtonText: String = "Cancel",
        onResult: (BiometricAuthResult) -> Unit,
    ) {
        val resolvedAuthenticators = resolveWorkingAuthenticators()
        if (resolvedAuthenticators == null) {
            onResult(BiometricAuthResult.Unavailable(checkAvailability()))
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                onResult(BiometricAuthResult.Succeeded)
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                when (errorCode) {
                    BiometricPrompt.ERROR_USER_CANCELED,
                    BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                    BiometricPrompt.ERROR_CANCELED,
                    -> onResult(BiometricAuthResult.Cancelled)

                    BiometricPrompt.ERROR_HW_NOT_PRESENT ->
                        onResult(BiometricAuthResult.Unavailable(BiometricAvailability.NO_HARDWARE))

                    BiometricPrompt.ERROR_HW_UNAVAILABLE ->
                        onResult(BiometricAuthResult.Unavailable(BiometricAvailability.HARDWARE_UNAVAILABLE))

                    BiometricPrompt.ERROR_NO_BIOMETRICS,
                    BiometricPrompt.ERROR_NO_DEVICE_CREDENTIAL,
                    -> onResult(BiometricAuthResult.Unavailable(BiometricAvailability.NONE_ENROLLED))

                    else -> onResult(
                        BiometricAuthResult.Failed(
                            errorCode = errorCode,
                            message = errString.toString(),
                        ),
                    )
                }
            }

            override fun onAuthenticationFailed() {
                // System BiometricPrompt keeps the sheet open for retries; no terminal callback needed.
            }
        }

        val promptInfo = try {
            buildPromptInfo(
                title = title,
                subtitle = subtitle,
                negativeButtonText = negativeButtonText,
                authenticators = resolvedAuthenticators,
            )
        } catch (_: IllegalArgumentException) {
            onResult(BiometricAuthResult.Unavailable(BiometricAvailability.UNSUPPORTED))
            return
        }

        try {
            BiometricPrompt(activity, executor, callback).authenticate(promptInfo)
        } catch (e: Exception) {
            onResult(
                BiometricAuthResult.Failed(
                    errorCode = BiometricPrompt.ERROR_UNABLE_TO_PROCESS,
                    message = e.message ?: "Unable to launch biometric prompt.",
                ),
            )
        }
    }

    private fun resolveWorkingAuthenticators(): Int? {
        val biometricManager = BiometricManager.from(context)
        val primary = allowedAuthenticatorsForSdk(Build.VERSION.SDK_INT)
        val primaryCode = runCatching {
            biometricManager.canAuthenticate(primary)
        }.getOrDefault(BiometricManager.BIOMETRIC_ERROR_UNSUPPORTED)

        if (primaryCode == BiometricManager.BIOMETRIC_SUCCESS) {
            return primary
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            val strongOnly = BiometricManager.Authenticators.BIOMETRIC_STRONG
            val fallbackCode = runCatching {
                biometricManager.canAuthenticate(strongOnly)
            }.getOrDefault(BiometricManager.BIOMETRIC_ERROR_UNSUPPORTED)
            if (fallbackCode == BiometricManager.BIOMETRIC_SUCCESS) {
                return strongOnly
            }
        }

        return null
    }

    private fun buildPromptInfo(
        title: String,
        subtitle: String,
        negativeButtonText: String,
        authenticators: Int,
    ): BiometricPrompt.PromptInfo {
        val builder = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(authenticators)

        val allowsDeviceCredential =
            (authenticators and BiometricManager.Authenticators.DEVICE_CREDENTIAL) != 0
        if (!allowsDeviceCredential) {
            builder.setNegativeButtonText(negativeButtonText)
        }

        return builder.build()
    }

    companion object {
        /**
         * Returns the AndroidX-supported authenticator combination for the given [sdkInt].
         *
         * `BIOMETRIC_STRONG or DEVICE_CREDENTIAL` is supported on API 30+ (Android 11+).
         * On API 26–29, AndroidX Biometric requires `BIOMETRIC_WEAK or DEVICE_CREDENTIAL`.
         */
        fun allowedAuthenticatorsForSdk(sdkInt: Int): Int =
            if (sdkInt >= Build.VERSION_CODES.R) {
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            } else {
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            }

        fun mapCanAuthenticateCode(code: Int): BiometricAvailability = when (code) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricAvailability.AVAILABLE
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricAvailability.NONE_ENROLLED
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> BiometricAvailability.NO_HARDWARE
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> BiometricAvailability.HARDWARE_UNAVAILABLE
            BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED ->
                BiometricAvailability.SECURITY_UPDATE_REQUIRED
            else -> BiometricAvailability.UNSUPPORTED
        }
    }
}
