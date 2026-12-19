package com.sdm.mobile.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.sdm.mobile.storage.StoragePreferences

data class SdmColors(
    val window: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val border: Color,
    val accent: Color,
    val text: Color,
    val dim: Color,
    val error: Color,
    val success: Color,
    val warn: Color
)

private val SdmDarkColors = SdmColors(
    window = Color(0xFF1B1C1F),
    surface = Color(0xFF24262B),
    surfaceAlt = Color(0xFF2E3138),
    border = Color(0xFF363A43),
    accent = Color(0xFF3584E4),
    text = Color(0xFFF3F4F6),
    dim = Color(0xFF9CA3AF),
    error = Color(0xFFEF4444),
    success = Color(0xFF22C55E),
    warn = Color(0xFFF59E0B)
)

private val SdmLightColors = SdmColors(
    window = Color(0xFFF2F5FA),
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Color(0xFFE7EDF6),
    border = Color(0xFFD5DDE8),
    accent = Color(0xFF2563EB),
    text = Color(0xFF0F172A),
    dim = Color(0xFF64748B),
    error = Color(0xFFDC2626),
    success = Color(0xFF16A34A),
    warn = Color(0xFFD97706)
)

val LocalSdmColors = staticCompositionLocalOf { SdmDarkColors }
val LocalSdmIsDark = staticCompositionLocalOf { true }

val SdmWindow: Color @Composable get() = LocalSdmColors.current.window
val SdmSurface: Color @Composable get() = LocalSdmColors.current.surface
val SdmSurfaceAlt: Color @Composable get() = LocalSdmColors.current.surfaceAlt
val SdmBorder: Color @Composable get() = LocalSdmColors.current.border
val SdmAccent: Color @Composable get() = LocalSdmColors.current.accent
val SdmText: Color @Composable get() = LocalSdmColors.current.text
val SdmDim: Color @Composable get() = LocalSdmColors.current.dim
val SdmError: Color @Composable get() = LocalSdmColors.current.error
val SdmSuccess: Color @Composable get() = LocalSdmColors.current.success
val SdmWarn: Color @Composable get() = LocalSdmColors.current.warn
val SdmIsDark: Boolean @Composable get() = LocalSdmIsDark.current

private val SdmDarkScheme = darkColorScheme(
    primary = SdmDarkColors.accent,
    onPrimary = Color.White,
    background = SdmDarkColors.window,
    onBackground = SdmDarkColors.text,
    surface = SdmDarkColors.surface,
    onSurface = SdmDarkColors.text,
    surfaceVariant = SdmDarkColors.surfaceAlt,
    onSurfaceVariant = SdmDarkColors.dim,
    outline = SdmDarkColors.border,
    error = SdmDarkColors.error
)

private val SdmLightScheme = lightColorScheme(
    primary = SdmLightColors.accent,
    onPrimary = Color.White,
    background = SdmLightColors.window,
    onBackground = SdmLightColors.text,
    surface = SdmLightColors.surface,
    onSurface = SdmLightColors.text,
    surfaceVariant = SdmLightColors.surfaceAlt,
    onSurfaceVariant = SdmLightColors.dim,
    outline = SdmLightColors.border,
    error = SdmLightColors.error
)

@Composable
fun SdmTheme(content: @Composable () -> Unit) {
    val mode by StoragePreferences.themeMode.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val useDark = when (mode) {
        StoragePreferences.THEME_LIGHT -> false
        StoragePreferences.THEME_DARK -> true
        else -> systemDark
    }
    val palette = if (useDark) SdmDarkColors else SdmLightColors
    val colorScheme = if (useDark) SdmDarkScheme else SdmLightScheme

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                @Suppress("DEPRECATION")
                window.statusBarColor = palette.surface.toArgb()
                @Suppress("DEPRECATION")
                window.navigationBarColor = palette.surface.toArgb()
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDark
                controller.isAppearanceLightNavigationBars = !useDark
            }
        }
    }

    CompositionLocalProvider(
        LocalSdmColors provides palette,
        LocalSdmIsDark provides useDark
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            content = content
        )
    }
}
