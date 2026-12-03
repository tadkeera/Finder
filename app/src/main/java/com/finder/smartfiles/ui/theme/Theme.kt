package com.finder.smartfiles.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// FINDER brand palette — modern violet, inspired by the new UI design.
private val Violet = Color(0xFF7B61FF)
private val VioletLight = Color(0xFFB8A9FF)
private val BlueAccent = Color(0xFF5A8DFF)
private val Lavender = Color(0xFFF4F2FC)
private val VioletContainer = Color(0xFFEDE9FF)
private val Amber = Color(0xFFFFB74D)
private val Pink = Color(0xFFFF6B8A)
private val Teal = Color(0xFF26C6DA)

private val LightColors = lightColorScheme(
    primary = Violet,
    onPrimary = Color.White,
    primaryContainer = VioletContainer,
    onPrimaryContainer = Color(0xFF2E1A6E),
    secondary = BlueAccent,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCE7FF),
    onSecondaryContainer = Color(0xFF0A2A66),
    tertiary = Amber,
    onTertiary = Color(0xFF3D2E00),
    tertiaryContainer = Color(0xFFFFE9C2),
    onTertiaryContainer = Color(0xFF4A3200),
    background = Lavender,
    surface = Color.White,
    surfaceVariant = Color(0xFFE8E4F5),
    onBackground = Color(0xFF1D1B26),
    onSurface = Color(0xFF1D1B26),
    onSurfaceVariant = Color(0xFF5A5470),
    error = Color(0xFFE5484D)
)

private val DarkColors = darkColorScheme(
    primary = VioletLight,
    onPrimary = Color(0xFF2E1A6E),
    primaryContainer = Color(0xFF4A37A8),
    onPrimaryContainer = Color(0xFFEDE9FF),
    secondary = Color(0xFF9DBAFF),
    onSecondary = Color(0xFF0A2A66),
    secondaryContainer = Color(0xFF27407A),
    onSecondaryContainer = Color(0xFFDCE7FF),
    tertiary = Amber,
    background = Color(0xFF14121C),
    surface = Color(0xFF1D1B26),
    surfaceVariant = Color(0xFF2B2838),
    onBackground = Color(0xFFECEAF4),
    onSurface = Color(0xFFECEAF4),
    onSurfaceVariant = Color(0xFFB6B0CC)
)

private val AppTypography = Typography(
    headlineMedium = Typography().headlineMedium.copy(fontWeight = FontWeight.Bold),
    titleLarge = Typography().titleLarge.copy(fontWeight = FontWeight.Bold),
    titleMedium = Typography().titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = Typography().labelLarge.copy(letterSpacing = 0.2.sp)
)

@Composable
fun FinderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        content = content
    )
}

/** Brand accent colors for custom cards (storage bar, category tiles). */
object FinderColors {
    val violet = Violet
    val violetLight = VioletLight
    val blue = BlueAccent
    val amber = Amber
    val pink = Pink
    val teal = Teal
    val lavender = Lavender
}
