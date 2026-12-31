package com.playnest.player.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily

private val Ink = Color(0xFF0C0D0F)
private val Surface = Color(0xFF17191C)
private val SurfaceVariant = Color(0xFF24272B)
private val WarmWhite = Color(0xFFF2F0EA)
private val Muted = Color(0xFFAAA9A4)
private val Amber = Color(0xFFE8A33D)

private val PlayNestColorScheme = darkColorScheme(
    primary = Amber,
    onPrimary = Ink,
    primaryContainer = Color(0xFF4A3518),
    onPrimaryContainer = WarmWhite,
    secondary = Color(0xFFD4D0C5),
    onSecondary = Ink,
    background = Ink,
    onBackground = WarmWhite,
    surface = Surface,
    onSurface = WarmWhite,
    surfaceVariant = SurfaceVariant,
    onSurfaceVariant = Muted,
    outline = Color(0xFF55575B),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF381E1E),
)

private val PlayNestTypography = Typography(
    displaySmall = androidx.compose.material3.Typography().displaySmall.copy(fontFamily = FontFamily.SansSerif),
    headlineMedium = androidx.compose.material3.Typography().headlineMedium.copy(fontFamily = FontFamily.SansSerif),
    titleLarge = androidx.compose.material3.Typography().titleLarge.copy(fontFamily = FontFamily.SansSerif),
    bodyLarge = androidx.compose.material3.Typography().bodyLarge.copy(fontFamily = FontFamily.SansSerif),
    bodyMedium = androidx.compose.material3.Typography().bodyMedium.copy(fontFamily = FontFamily.SansSerif),
    labelLarge = androidx.compose.material3.Typography().labelLarge.copy(fontFamily = FontFamily.SansSerif),
)

@Composable
fun PlayNestTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = PlayNestColorScheme,
        typography = PlayNestTypography,
        content = content,
    )
}
