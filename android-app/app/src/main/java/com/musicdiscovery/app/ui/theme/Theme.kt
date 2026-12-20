package com.musicdiscovery.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Deep Midnight Blue Material 3 Palette inspired by the app icon's
// midnight navy canvas, electric sky-blue notes, soft violet accents, and warm gold highlights.
val MidnightNavy = Color(0xFF070E24)
val DeepOceanSurface = Color(0xFF0B1533)
val ElevatedNavy = Color(0xFF122048)
val AccentRoyalBlue = Color(0xFF153D7A)
val ElectricSkyBlue = Color(0xFF64B5FF)
val LuminousViolet = Color(0xFFC292FF)
val WarmAmberGold = Color(0xFFFFBE76)

private val DarkBlueColorScheme = darkColorScheme(
    primary = ElectricSkyBlue,
    onPrimary = Color(0xFF00254D),
    primaryContainer = AccentRoyalBlue,
    onPrimaryContainer = Color(0xFFD9EDFF),
    secondary = LuminousViolet,
    onSecondary = Color(0xFF2E1259),
    secondaryContainer = Color(0xFF33215E),
    onSecondaryContainer = Color(0xFFEDD9FF),
    tertiary = WarmAmberGold,
    onTertiary = Color(0xFF422600),
    tertiaryContainer = Color(0xFF4F3412),
    onTertiaryContainer = Color(0xFFFFE5C2),
    background = MidnightNavy,
    onBackground = Color(0xFFE6EEFF),
    surface = DeepOceanSurface,
    onSurface = Color(0xFFE6EEFF),
    surfaceVariant = Color(0xFF15254F),
    onSurfaceVariant = Color(0xFFAEC0E6),
    surfaceContainerLowest = Color(0xFF050A1C),
    surfaceContainerLow = Color(0xFF0D183B),
    surfaceContainer = ElevatedNavy,
    surfaceContainerHigh = Color(0xFF182A5C),
    surfaceContainerHighest = Color(0xFF213772),
    outline = Color(0xFF3D568C),
    outlineVariant = Color(0xFF223666),
    error = Color(0xFFFF8A8A),
    onError = Color(0xFF4D0009),
    errorContainer = Color(0xFF691420),
    onErrorContainer = Color(0xFFFFDAD6)
)

private val LightBlueColorScheme = lightColorScheme(
    primary = Color(0xFF154E9B),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E4FF),
    onPrimaryContainer = Color(0xFF001B44),
    secondary = Color(0xFF5B3F9E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8DDFF),
    onSecondaryContainer = Color(0xFF1E0B4B),
    tertiary = Color(0xFF9C5E14),
    onTertiary = Color.White,
    background = Color(0xFFF3F6FC),
    onBackground = Color(0xFF0D1B3E),
    surface = Color(0xFFF8FAFF),
    onSurface = Color(0xFF0D1B3E),
    surfaceVariant = Color(0xFFE1E8F8),
    onSurfaceVariant = Color(0xFF3F5177),
    outline = Color(0xFF7283A8)
)

@Composable
fun MusicDiscoveryTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkBlueColorScheme else LightBlueColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
