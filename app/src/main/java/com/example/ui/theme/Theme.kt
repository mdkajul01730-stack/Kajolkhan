package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val BhashaPlayColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = OnCyan,
    primaryContainer = CyanContainer,
    onPrimaryContainer = ElectricCyan,
    secondary = WarmAmber,
    onSecondary = OnAmber,
    secondaryContainer = AmberContainer,
    onSecondaryContainer = WarmAmber,
    tertiary = EmeraldLive,
    background = ObsidianBg,
    onBackground = TextPrimary,
    surface = MidnightSurface,
    onSurface = TextPrimary,
    surfaceVariant = SlateSurfaceVariant,
    onSurfaceVariant = TextSecondary,
    surfaceContainerHigh = ElevatedCard,
    outline = OutlineSubtle,
    error = CoralError,
    onError = TextPrimary,
    errorContainer = ErrorContainerDark,
    onErrorContainer = CoralError
)

@Composable
fun BhashaPlayTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = BhashaPlayColorScheme,
        typography = AppTypography,
        content = content
    )
}
