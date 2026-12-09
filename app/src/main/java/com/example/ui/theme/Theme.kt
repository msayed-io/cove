package com.example.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

// Stealth Silver & Refined Glass — Material3 Dark Scheme
private val StealthDarkColorScheme = darkColorScheme(
    primary = DarkCovePalette.accentPrimary,
    onPrimary = DarkCovePalette.onAccentPrimary,
    primaryContainer = Color(0xFF1E2026),
    onPrimaryContainer = Color(0xFFFFFFFF),
    inversePrimary = Color(0xFF000000),
    secondary = DarkCovePalette.accentSecondary,
    onSecondary = Color(0xFF000000),
    secondaryContainer = Color(0xFF262830),
    onSecondaryContainer = Color(0xFFF1F5F9),
    tertiary = Color(0xFFCBD5E1),
    onTertiary = Color(0xFF000000),
    tertiaryContainer = Color(0xFF1E2026),
    onTertiaryContainer = Color(0xFFEDF0FF),
    background = DarkCovePalette.void,
    onBackground = DarkCovePalette.textPrimary,
    surface = DarkCovePalette.void,
    onSurface = DarkCovePalette.textPrimary,
    surfaceVariant = DarkCovePalette.surfaceSubtle,
    onSurfaceVariant = DarkCovePalette.textSecondary,
    surfaceTint = DarkCovePalette.accentPrimary,
    inverseSurface = DarkCovePalette.textPrimary,
    inverseOnSurface = DarkCovePalette.void,
    outline = Color(0x338D90A0),
    outlineVariant = Color(0xFF434655),
    error = DarkCovePalette.error,
    onError = DarkCovePalette.onError,
    errorContainer = DarkCovePalette.errorContainer,
    onErrorContainer = Color(0xFFFFDAD6)
)

// Frosted Alabaster & Onyx Slate — Material3 Light Scheme
private val AlabasterLightColorScheme = lightColorScheme(
    primary = LightCovePalette.accentPrimary,
    onPrimary = LightCovePalette.onAccentPrimary,
    primaryContainer = Color(0xFFE2E8F0),
    onPrimaryContainer = Color(0xFF0F172A),
    inversePrimary = Color(0xFFF1F5F9),
    secondary = LightCovePalette.accentSecondary,
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFE8EDF5),
    onSecondaryContainer = Color(0xFF1E293B),
    tertiary = LightCovePalette.accentGlow,
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFDBEAFE),
    onTertiaryContainer = Color(0xFF1E3A8A),
    background = LightCovePalette.void,
    onBackground = LightCovePalette.textPrimary,
    surface = LightCovePalette.elevated,
    onSurface = LightCovePalette.textPrimary,
    surfaceVariant = LightCovePalette.surfaceSubtle,
    onSurfaceVariant = LightCovePalette.textSecondary,
    surfaceTint = LightCovePalette.accentPrimary,
    inverseSurface = Color(0xFF0F172A),
    inverseOnSurface = Color(0xFFFFFFFF),
    outline = Color(0x330F172A),
    outlineVariant = Color(0x1F0F172A),
    error = LightCovePalette.error,
    onError = LightCovePalette.onError,
    errorContainer = LightCovePalette.errorContainer,
    onErrorContainer = Color(0xFF7F1D1D)
)

private tailrec fun Context.findActivityWindow(): android.view.Window? = when (this) {
    is Activity -> window
    is ContextWrapper -> baseContext.findActivityWindow()
    else -> null
}

@Composable
fun CoveTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    reducedTransparency: Boolean? = null,
    content: @Composable () -> Unit,
) {
    val covePalette = if (darkTheme) DarkCovePalette else LightCovePalette
    val colorScheme = if (darkTheme) StealthDarkColorScheme else AlabasterLightColorScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivityWindow()
            if (window != null) {
                runCatching {
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = !darkTheme
                    controller.isAppearanceLightNavigationBars = !darkTheme
                }
            }
        }
    }

    ObserveSpecularRims(reducedTransparencyOverride = reducedTransparency) {
        CompositionLocalProvider(LocalCovePalette provides covePalette) {
            MaterialTheme(
                colorScheme = colorScheme,
                typography = Typography,
                content = content
            )
        }
    }
}
