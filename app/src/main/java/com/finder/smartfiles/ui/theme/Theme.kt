package com.finder.smartfiles.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// FINDER brand palette — deep indigo/teal, professional and calm.
private val Indigo80 = Color(0xFFB6C2FF)
private val Indigo40 = Color(0xFF3F51B5)
private val Teal80 = Color(0xFF4DD0E1)
private val Teal40 = Color(0xFF00838F)
private val Sand80 = Color(0xFFFFE0B2)
private val Sand40 = Color(0xFFEF6C00)

private val LightColors = lightColorScheme(
    primary = Indigo40,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3E8FF),
    onPrimaryContainer = Color(0xFF0A1B64),
    secondary = Teal40,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCCEFF3),
    onSecondaryContainer = Color(0xFF00252A),
    tertiary = Sand40,
    background = Color(0xFFF8F9FC),
    surface = Color.White,
    surfaceVariant = Color(0xFFE7E9F2),
    onBackground = Color(0xFF1A1C22),
    onSurface = Color(0xFF1A1C22)
)

private val DarkColors = darkColorScheme(
    primary = Indigo80,
    onPrimary = Color(0xFF12225E),
    primaryContainer = Color(0xFF2A3A8F),
    onPrimaryContainer = Color(0xFFE3E8FF),
    secondary = Teal80,
    onSecondary = Color(0xFF00363D),
    secondaryContainer = Color(0xFF004D56),
    onSecondaryContainer = Color(0xFFCCEFF3),
    tertiary = Sand80,
    background = Color(0xFF121318),
    surface = Color(0xFF1A1C22),
    surfaceVariant = Color(0xFF2A2C36),
    onBackground = Color(0xFFE3E4EC),
    onSurface = Color(0xFFE3E4EC)
)

private val FinderTypography = Typography(
    headlineMedium = Typography().headlineMedium.copy(fontWeight = FontWeight.Bold),
    titleLarge = Typography().titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = Typography().titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = Typography().labelLarge.copy(letterSpacing = 0.2.sp)
)

/**
 * FINDER theme. Material Design 3, light/dark, dynamic color on Android 12+.
 * RTL is automatic (Compose mirrors layouts for Arabic locales).
 */
@Composable
fun FinderTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(
        colorScheme = colorScheme,
        typography = FinderTypography,
        content = content
    )
}
