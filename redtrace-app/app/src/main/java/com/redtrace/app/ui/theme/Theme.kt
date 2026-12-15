package com.redtrace.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val LightColorScheme = lightColorScheme(
    primary = RedTracePrimaryLight,
    onPrimary = RedTraceOnPrimaryLight,
    primaryContainer = RedTracePrimaryContainerLight,
    onPrimaryContainer = RedTraceOnPrimaryContainerLight,
    secondary = RedTraceSecondaryLight,
    onSecondary = RedTraceOnSecondaryLight,
    secondaryContainer = RedTraceSecondaryContainerLight,
    onSecondaryContainer = RedTraceOnSecondaryContainerLight,
    tertiary = RedTraceTertiaryLight,
    onTertiary = RedTraceOnTertiaryLight,
    tertiaryContainer = RedTraceTertiaryContainerLight,
    onTertiaryContainer = RedTraceOnTertiaryContainerLight,
    error = RedTraceErrorLight,
    onError = RedTraceOnErrorLight,
    errorContainer = RedTraceErrorContainerLight,
    onErrorContainer = RedTraceOnErrorContainerLight,
    background = RedTraceBackgroundLight,
    onBackground = RedTraceOnBackgroundLight,
    surface = RedTraceSurfaceLight,
    onSurface = RedTraceOnSurfaceLight,
    surfaceVariant = RedTraceSurfaceVariantLight,
    onSurfaceVariant = RedTraceOnSurfaceVariantLight,
    outline = RedTraceOutlineLight,
    outlineVariant = RedTraceOutlineVariantLight,
)

private val DarkColorScheme = darkColorScheme(
    primary = RedTracePrimaryDark,
    onPrimary = RedTraceOnPrimaryDark,
    primaryContainer = RedTracePrimaryContainerDark,
    onPrimaryContainer = RedTraceOnPrimaryContainerDark,
    secondary = RedTraceSecondaryDark,
    onSecondary = RedTraceOnSecondaryDark,
    secondaryContainer = RedTraceSecondaryContainerDark,
    onSecondaryContainer = RedTraceOnSecondaryContainerDark,
    tertiary = RedTraceTertiaryDark,
    onTertiary = RedTraceOnTertiaryDark,
    tertiaryContainer = RedTraceTertiaryContainerDark,
    onTertiaryContainer = RedTraceOnTertiaryContainerDark,
    error = RedTraceErrorDark,
    onError = RedTraceOnErrorDark,
    errorContainer = RedTraceErrorContainerDark,
    onErrorContainer = RedTraceOnErrorContainerDark,
    background = RedTraceBackgroundDark,
    onBackground = RedTraceOnBackgroundDark,
    surface = RedTraceSurfaceDark,
    onSurface = RedTraceOnSurfaceDark,
    surfaceVariant = RedTraceSurfaceVariantDark,
    onSurfaceVariant = RedTraceOnSurfaceVariantDark,
    outline = RedTraceOutlineDark,
    outlineVariant = RedTraceOutlineVariantDark,
)

private fun ColorScheme.asAmoledTrueBlack(): ColorScheme = copy(
    background = AmoledBlack,
    surface = AmoledBlack,
    surfaceDim = AmoledBlack,
    surfaceContainerLowest = AmoledSurfaceContainerLowest,
    surfaceContainerLow = AmoledSurfaceContainerLow,
    surfaceContainer = AmoledSurfaceContainer,
    surfaceContainerHigh = AmoledSurfaceContainerHigh,
    surfaceContainerHighest = AmoledSurfaceContainerHighest,
)

@Composable
fun RedTraceTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    amoledDarkMode: Boolean = false,
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val useDark = darkTheme || amoledDarkMode
    val baseScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        useDark -> DarkColorScheme
        else -> LightColorScheme
    }

    val colorScheme = if (amoledDarkMode) {
        baseScheme.asAmoledTrueBlack()
    } else {
        baseScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = RedTraceTypography,
        content = content,
    )
}
