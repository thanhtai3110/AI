package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val StudioColorScheme = darkColorScheme(
    primary = CinemaCoral,
    onPrimary = Color.White,
    primaryContainer = CinemaCoralContainer,
    onPrimaryContainer = OnCinemaCoralContainer,
    secondary = ElectricCyan,
    onSecondary = StudioObsidian,
    secondaryContainer = ElectricCyanContainer,
    onSecondaryContainer = OnElectricCyanContainer,
    tertiary = AmberGold,
    onTertiary = StudioObsidian,
    tertiaryContainer = AmberGoldContainer,
    onTertiaryContainer = Color(0xFFFFE08A),
    background = StudioObsidian,
    onBackground = TextPrimaryDark,
    surface = StudioSlate,
    onSurface = TextPrimaryDark,
    surfaceVariant = StudioSurface,
    onSurfaceVariant = TextSecondaryDark,
    outline = BorderSubtleDark,
    error = RoseWarning,
    onError = Color.White
)

@Composable
fun MyApplicationTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = StudioColorScheme,
        typography = Typography,
        content = content
    )
}
