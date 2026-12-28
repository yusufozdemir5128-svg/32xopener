package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val XopenerDarkColorScheme = darkColorScheme(
    primary = XopenerViolet,
    onPrimary = Color(0xFF140824),
    primaryContainer = XopenerVioletContainer,
    onPrimaryContainer = XopenerViolet,
    secondary = XopenerTeal,
    onSecondary = Color(0xFF00201D),
    secondaryContainer = XopenerTealContainer,
    onSecondaryContainer = XopenerTeal,
    tertiary = XopenerAmber,
    onTertiary = Color(0xFF281700),
    tertiaryContainer = XopenerAmberContainer,
    onTertiaryContainer = XopenerAmber,
    background = ObsidianBg,
    onBackground = TextPrimaryDark,
    surface = SurfaceDark,
    onSurface = TextPrimaryDark,
    surfaceVariant = SurfaceContainerDark,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = ObsidianBg,
    surfaceContainerLow = SurfaceDark,
    surfaceContainer = SurfaceContainerDark,
    surfaceContainerHigh = SurfaceContainerHighDark,
    surfaceContainerHighest = Color(0xFF2E2E3E),
    outline = OutlineDark,
    outlineVariant = OutlineSubtleDark,
    error = XopenerDanger,
    onError = Color(0xFF2C0003),
    errorContainer = XopenerDangerContainer,
    onErrorContainer = XopenerDanger
)

private val XopenerLightColorScheme = lightColorScheme(
    primary = LightViolet,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEDE2FF),
    onPrimaryContainer = Color(0xFF24005A),
    secondary = LightTeal,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCDEEEB),
    onSecondaryContainer = Color(0xFF00201F),
    tertiary = Color(0xFFD97706),
    onTertiary = Color.White,
    background = LightBg,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightContainer,
    onSurfaceVariant = LightTextSecondary,
    outline = LightOutline,
    outlineVariant = Color(0xFFE2E5EC),
    error = Color(0xFFE11D48),
    onError = Color.White
)

private val XopenerShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable
fun XopenerTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) XopenerDarkColorScheme else XopenerLightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = XopenerTypography,
        shapes = XopenerShapes,
        content = content
    )
}
