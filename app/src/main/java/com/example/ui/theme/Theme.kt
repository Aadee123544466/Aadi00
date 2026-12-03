package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val ProDarkColorScheme = darkColorScheme(
    primary = ShutterAmber,
    onPrimary = ObsidianVoid,
    primaryContainer = ShutterAmberDeep,
    onPrimaryContainer = TitaniumWhite,
    secondary = LaserCyan,
    onSecondary = ObsidianVoid,
    secondaryContainer = ElevatedDialSurface,
    onSecondaryContainer = TitaniumWhite,
    tertiary = LevelEmerald,
    onTertiary = ObsidianVoid,
    background = ObsidianVoid,
    onBackground = TitaniumWhite,
    surface = GunmetalSurface,
    onSurface = TitaniumWhite,
    surfaceVariant = ElevatedDialSurface,
    onSurfaceVariant = SlateSecondary,
    surfaceContainerHigh = HighSurface,
    outline = SteelBorder,
    error = ClippingRed,
    onError = TitaniumWhite
)

@Composable
fun ApertureProTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = ProDarkColorScheme,
        typography = Typography,
        content = content
    )
}
