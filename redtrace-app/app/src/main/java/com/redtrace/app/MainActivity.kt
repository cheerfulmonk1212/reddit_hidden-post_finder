package com.redtrace.app

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.redtrace.app.core.security.BiometricAuthManager
import com.redtrace.app.core.security.BiometricAuthResult
import com.redtrace.app.core.security.IncomingIntentSanitizer
import com.redtrace.app.core.security.IncomingShareResult
import com.redtrace.app.domain.model.AppSettings
import com.redtrace.app.domain.repository.SettingsRepository
import com.redtrace.app.feature.settings.SettingsViewModel
import com.redtrace.app.ui.navigation.PendingShareIntent
import com.redtrace.app.ui.navigation.RedTraceNavHost
import com.redtrace.app.ui.theme.RedTraceTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject

private data class AppLockUiState(
    val settingsLoaded: Boolean = false,
    val isLocked: Boolean = false,
    val errorMessage: String? = null,
)

@AndroidEntryPoint
class MainActivity : FragmentActivity() {

    @Inject
    lateinit var incomingIntentSanitizer: IncomingIntentSanitizer

    @Inject
    lateinit var biometricAuthManager: BiometricAuthManager

    @Inject
    lateinit var settingsRepository: SettingsRepository

    private val shareIdGenerator = AtomicLong(0L)
    private val pendingShare = MutableStateFlow<PendingShareIntent?>(null)
    private val appSettings = MutableStateFlow(AppSettings())
    private val lockUiState = MutableStateFlow(AppLockUiState())

    private var isAuthenticatedForSession: Boolean = false
    private var isPromptInFlight: Boolean = false
    private var hasAutoPromptedForCurrentLock: Boolean = false
    private var isActivityResumed: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        } else {
            isAuthenticatedForSession = savedInstanceState.getBoolean(KEY_AUTHENTICATED, false)
        }

        observeSettings()

        setContent {
            val settings by appSettings.collectAsStateWithLifecycle()
            val lockState by lockUiState.collectAsStateWithLifecycle()
            val shareIntent by pendingShare.collectAsStateWithLifecycle()

            val systemDark = isSystemInDarkTheme()
            val useDarkBars = systemDark || settings.amoledDarkModeEnabled

            DisposableEffect(useDarkBars) {
                enableEdgeToEdge(
                    statusBarStyle = if (useDarkBars) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    },
                    navigationBarStyle = if (useDarkBars) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    },
                )
                onDispose {}
            }

            RedTraceTheme(
                darkTheme = systemDark,
                amoledDarkMode = settings.amoledDarkModeEnabled,
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    when {
                        !lockState.settingsLoaded -> {
                            Box(modifier = Modifier.fillMaxSize())
                        }

                        lockState.isLocked -> {
                            AppLockOverlay(
                                errorMessage = lockState.errorMessage,
                                onUnlockClick = { triggerBiometricPrompt(forcePrompt = true) },
                            )
                        }

                        else -> {
                            RedTraceNavHost(
                                pendingShare = shareIntent,
                                onPendingShareConsumed = { consumedId ->
                                    pendingShare.update { current ->
                                        if (current?.id == consumedId) null else current
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_AUTHENTICATED, isAuthenticatedForSession)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        isActivityResumed = true
        val currentLock = lockUiState.value
        if (currentLock.settingsLoaded && appSettings.value.biometricLockEnabled && !isAuthenticatedForSession) {
            lockUiState.update { it.copy(isLocked = true) }
            triggerBiometricPrompt(forcePrompt = false)
        }
    }

    override fun onPause() {
        isActivityResumed = false
        super.onPause()
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations && appSettings.value.biometricLockEnabled) {
            isAuthenticatedForSession = false
            hasAutoPromptedForCurrentLock = false
            lockUiState.update {
                it.copy(
                    isLocked = true,
                    errorMessage = null,
                )
            }
        }
    }

    private fun observeSettings() {
        lifecycleScope.launch {
            settingsRepository.settings.collect { settings ->
                val wasLoaded = lockUiState.value.settingsLoaded
                appSettings.value = settings

                if (!wasLoaded) {
                    if (settings.biometricLockEnabled && !isAuthenticatedForSession) {
                        hasAutoPromptedForCurrentLock = false
                        lockUiState.value = AppLockUiState(
                            settingsLoaded = true,
                            isLocked = true,
                            errorMessage = null,
                        )
                        if (isActivityResumed) {
                            triggerBiometricPrompt(forcePrompt = false)
                        }
                    } else {
                        isAuthenticatedForSession = true
                        lockUiState.value = AppLockUiState(
                            settingsLoaded = true,
                            isLocked = false,
                            errorMessage = null,
                        )
                    }
                } else if (!settings.biometricLockEnabled) {
                    isAuthenticatedForSession = true
                    hasAutoPromptedForCurrentLock = false
                    lockUiState.update {
                        it.copy(
                            isLocked = false,
                            errorMessage = null,
                        )
                    }
                }
            }
        }
    }

    private fun triggerBiometricPrompt(forcePrompt: Boolean) {
        if (!appSettings.value.biometricLockEnabled || isAuthenticatedForSession) return
        if (isPromptInFlight) return
        if (!forcePrompt && hasAutoPromptedForCurrentLock) return

        isPromptInFlight = true
        hasAutoPromptedForCurrentLock = true
        lockUiState.update { it.copy(errorMessage = null) }

        biometricAuthManager.authenticate(
            activity = this,
            title = "Unlock RedTrace",
            subtitle = "Authenticate with biometrics or your device screen lock",
            onResult = { result ->
                isPromptInFlight = false
                when (result) {
                    BiometricAuthResult.Succeeded -> {
                        isAuthenticatedForSession = true
                        lockUiState.update {
                            it.copy(
                                isLocked = false,
                                errorMessage = null,
                            )
                        }
                    }

                    BiometricAuthResult.Cancelled -> {
                        lockUiState.update {
                            it.copy(
                                isLocked = true,
                                errorMessage = "Authentication cancelled. Tap Unlock to try again.",
                            )
                        }
                    }

                    is BiometricAuthResult.Failed -> {
                        lockUiState.update {
                            it.copy(
                                isLocked = true,
                                errorMessage = result.message.ifBlank {
                                    "Authentication failed. Tap Unlock to try again."
                                },
                            )
                        }
                    }

                    is BiometricAuthResult.Unavailable -> {
                        lockUiState.update {
                            it.copy(
                                isLocked = true,
                                errorMessage = SettingsViewModel.unavailableBiometricMessage(result.availability),
                            )
                        }
                    }
                }
            },
        )
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val result = incomingIntentSanitizer.sanitize(intent)
        if (result !is IncomingShareResult.Ignored) {
            pendingShare.value = PendingShareIntent(
                id = shareIdGenerator.incrementAndGet(),
                result = result,
            )
        }
    }

    companion object {
        private const val KEY_AUTHENTICATED = "redtrace_authenticated_session"
    }
}

@Composable
private fun AppLockOverlay(
    errorMessage: String?,
    onUnlockClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(72.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(34.dp),
                    )
                }
            }

            Text(
                text = "RedTrace Locked",
                style = MaterialTheme.typography.headlineSmall,
                textAlign = TextAlign.Center,
            )

            Text(
                text = "Verify your identity to access your local lookup history and saved items.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Button(onClick = onUnlockClick) {
                Icon(
                    imageVector = Icons.Rounded.Fingerprint,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Unlock RedTrace")
            }
        }
    }
}
