package com.sdm.mobile.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val SdmWindow = Color(0xFF1B1C1F)
val SdmSurface = Color(0xFF24262B)
val SdmSurfaceAlt = Color(0xFF2E3138)
val SdmBorder = Color(0xFF363A43)
val SdmAccent = Color(0xFF3584E4)
val SdmText = Color(0xFFF3F4F6)
val SdmDim = Color(0xFF9CA3AF)
val SdmError = Color(0xFFEF4444)
val SdmSuccess = Color(0xFF22C55E)
val SdmWarn = Color(0xFFF59E0B)

private val SdmDarkScheme = darkColorScheme(
    primary = SdmAccent,
    onPrimary = Color.White,
    background = SdmWindow,
    onBackground = SdmText,
    surface = SdmSurface,
    onSurface = SdmText,
    surfaceVariant = SdmSurfaceAlt,
    onSurfaceVariant = SdmDim,
    outline = SdmBorder,
    error = SdmError
)

@Composable
fun SdmTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = SdmDarkScheme,
        content = content
    )
}
