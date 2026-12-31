package com.playnest.player.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import com.playnest.player.data.AppearanceMode

/** Style 14 — Simple Dark Charcoal Minimal: #111111, white, mint #7EE0B8. */
val Charcoal = Color(0xFF111111)
val CharcoalSurface = Color(0xFF1A1A1A)
val CharcoalVariant = Color(0xFF232323)
val Mint = Color(0xFF7EE0B8)
val MintDark = Color(0xFF123528)
val PureWhite = Color(0xFFFFFFFF)
val SoftWhite = Color(0xFFF5F5F5)
val MutedText = Color(0xFF9A9A9A)
val Hairline = Color(0xFF2B2B2B)

private val DarkScheme = darkColorScheme(
    primary = Mint,
    onPrimary = Color(0xFF0B1512),
    primaryContainer = MintDark,
    onPrimaryContainer = Mint,
    secondary = SoftWhite,
    onSecondary = Charcoal,
    background = Charcoal,
    onBackground = PureWhite,
    surface = CharcoalSurface,
    onSurface = PureWhite,
    surfaceVariant = CharcoalVariant,
    onSurfaceVariant = MutedText,
    outline = Hairline,
    outlineVariant = Hairline,
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF381E1E),
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF0E7A55),
    onPrimary = PureWhite,
    primaryContainer = Color(0xFFD6F5E7),
    onPrimaryContainer = Color(0xFF073B2A),
    secondary = Charcoal,
    onSecondary = PureWhite,
    background = Color(0xFFF7F7F7),
    onBackground = Charcoal,
    surface = PureWhite,
    onSurface = Charcoal,
    surfaceVariant = Color(0xFFECECEC),
    onSurfaceVariant = Color(0xFF5F5F5F),
    outline = Color(0xFFD8D8D8),
    outlineVariant = Color(0xFFE3E3E3),
)

private val PlayNestTypography = Typography().let { base ->
    Typography(
        displaySmall = base.displaySmall.copy(fontFamily = FontFamily.SansSerif),
        headlineLarge = base.headlineLarge.copy(fontFamily = FontFamily.SansSerif),
        headlineMedium = base.headlineMedium.copy(fontFamily = FontFamily.SansSerif),
        titleLarge = base.titleLarge.copy(fontFamily = FontFamily.SansSerif),
        titleMedium = base.titleMedium.copy(fontFamily = FontFamily.SansSerif),
        bodyLarge = base.bodyLarge.copy(fontFamily = FontFamily.SansSerif),
        bodyMedium = base.bodyMedium.copy(fontFamily = FontFamily.SansSerif),
        bodySmall = base.bodySmall.copy(fontFamily = FontFamily.SansSerif),
        labelLarge = base.labelLarge.copy(fontFamily = FontFamily.SansSerif),
        labelSmall = base.labelSmall.copy(fontFamily = FontFamily.SansSerif),
    )
}

@Composable
fun PlayNestTheme(
    appearance: AppearanceMode = AppearanceMode.DARK,
    content: @Composable () -> Unit,
) {
    val dark = when (appearance) {
        AppearanceMode.DARK -> true
        AppearanceMode.LIGHT -> false
        AppearanceMode.SYSTEM -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (dark) DarkScheme else LightScheme,
        typography = PlayNestTypography,
        content = content,
    )
}
