package com.example.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import kotlin.math.max
import kotlin.math.min

data class ThemeAccentPreset(
    val id: String,
    val label: String,
    val hex: String
) {
    val color: Color get() = parseHexColorOrDefault(hex)
}

object XopenerAccentPalette {
    const val DEFAULT_HEX = "#EF4444"

    val presets: List<ThemeAccentPreset> = listOf(
        ThemeAccentPreset("red", "Kırmızı", "#EF4444"),
        ThemeAccentPreset("purple", "Mor", "#A855F7"),
        ThemeAccentPreset("green", "Yeşil", "#22C55E"),
        ThemeAccentPreset("orange", "Turuncu", "#F97316"),
        ThemeAccentPreset("blue", "Mavi", "#3B82F6"),
        ThemeAccentPreset("gold", "Altın", "#E6B032")
    )
}

fun parseHexColorOrNull(raw: String): Color? {
    val clean = raw.trim().removePrefix("#")
    if (clean.length != 6) return null
    val rgb = clean.toLongOrNull(16) ?: return null
    return Color((0xFF000000L or rgb).toInt())
}

fun parseHexColorOrDefault(raw: String): Color {
    return parseHexColorOrNull(raw) ?: Color(0xFFEF4444)
}

fun Color.toHexRgb(): String {
    val argb = this.toArgb() and 0x00FFFFFF
    return String.format("#%06X", argb)
}

fun hsvToColor(hue: Float, saturation: Float, value: Float): Color {
    val h = ((hue % 360f) + 360f) % 360f
    val s = saturation.coerceIn(0f, 1f)
    val v = value.coerceIn(0f, 1f)
    return Color(android.graphics.Color.HSVToColor(floatArrayOf(h, s, v)))
}

fun colorToHsv(color: Color): FloatArray {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(color.toArgb(), hsv)
    return hsv
}

private fun blendWith(base: Color, target: Color, ratio: Float): Color {
    val r = ratio.coerceIn(0f, 1f)
    val inv = 1f - r
    return Color(
        red = base.red * inv + target.red * r,
        green = base.green * inv + target.green * r,
        blue = base.blue * inv + target.blue * r,
        alpha = 1f
    )
}

private fun buildDarkColorScheme(accent: Color): ColorScheme {
    val primary = if (accent.luminance() < 0.08f) blendWith(accent, Color.White, 0.35f) else accent
    val onPrimary = if (primary.luminance() > 0.45f) Color(0xFF111114) else Color(0xFFFFFFFF)
    val primaryContainer = blendWith(primary, Color(0xFF0B0B0D), 0.68f)
    val onPrimaryContainer = blendWith(primary, Color.White, 0.72f)
    val secondary = blendWith(primary, Color(0xFF38BDF8), 0.55f)
    val secondaryContainer = blendWith(secondary, Color(0xFF0B0B0D), 0.72f)
    val onSecondaryContainer = blendWith(secondary, Color.White, 0.75f)
    return darkColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = if (secondary.luminance() > 0.45f) Color(0xFF062536) else Color(0xFFFFFFFF),
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = Color(0xFFF59E0B),
        onTertiary = Color(0xFF2B1800),
        tertiaryContainer = Color(0xFF4D2E00),
        onTertiaryContainer = Color(0xFFFDE68A),
        background = Color(0xFF0B0B0D),
        onBackground = Color(0xFFF2F2F5),
        surface = Color(0xFF111114),
        onSurface = Color(0xFFF2F2F5),
        surfaceVariant = Color(0xFF1D1D22),
        onSurfaceVariant = Color(0xFFA1A1AA),
        surfaceContainerLowest = Color(0xFF09090B),
        surfaceContainerLow = Color(0xFF141418),
        surfaceContainer = Color(0xFF18181C),
        surfaceContainerHigh = Color(0xFF222228),
        surfaceContainerHighest = Color(0xFF2B2B33),
        outline = Color(0xFF3F3F48),
        outlineVariant = Color(0xFF27272E),
        error = Color(0xFFF87171),
        onError = Color(0xFF3B0909),
        errorContainer = Color(0xFF5B1A1A),
        onErrorContainer = Color(0xFFFEE2E2)
    )
}

private fun buildLightColorScheme(accent: Color): ColorScheme {
    val hsv = colorToHsv(accent)
    // Slightly deepen overly bright colors on light backgrounds for crisp legibility
    val primary = if (accent.luminance() > 0.62f) {
        hsvToColor(hsv[0], max(hsv[1], 0.72f), min(hsv[2], 0.72f))
    } else {
        accent
    }
    val onPrimary = if (primary.luminance() > 0.45f) Color(0xFF18181B) else Color(0xFFFFFFFF)
    val primaryContainer = blendWith(primary, Color.White, 0.84f)
    val onPrimaryContainer = blendWith(primary, Color.Black, 0.62f)
    val secondary = blendWith(primary, Color(0xFF0284C7), 0.55f)
    val secondaryContainer = blendWith(secondary, Color.White, 0.85f)
    val onSecondaryContainer = blendWith(secondary, Color.Black, 0.55f)
    return lightColorScheme(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        secondary = secondary,
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = Color(0xFFD97706),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFFFEF3C7),
        onTertiaryContainer = Color(0xFF451A03),
        background = Color(0xFFF8F8FA),
        onBackground = Color(0xFF18181B),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF18181B),
        surfaceVariant = Color(0xFFF0F0F4),
        onSurfaceVariant = Color(0xFF52525B),
        surfaceContainerLowest = Color(0xFFFFFFFF),
        surfaceContainerLow = Color(0xFFF5F5F7),
        surfaceContainer = Color(0xFFEEEEF1),
        surfaceContainerHigh = Color(0xFFE7E7EC),
        surfaceContainerHighest = Color(0xFFDFDFE6),
        outline = Color(0xFFC4C4CE),
        outlineVariant = Color(0xFFE2E2E8),
        error = Color(0xFFDC2626),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFEE2E2),
        onErrorContainer = Color(0xFF7F1D1D)
    )
}

@Composable
fun XopenerTheme(
    darkTheme: Boolean = true,
    accentColorHex: String = XopenerAccentPalette.DEFAULT_HEX,
    content: @Composable () -> Unit
) {
    val accent = remember(accentColorHex) { parseHexColorOrDefault(accentColorHex) }
    val colorScheme = remember(darkTheme, accent) {
        if (darkTheme) buildDarkColorScheme(accent) else buildLightColorScheme(accent)
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
