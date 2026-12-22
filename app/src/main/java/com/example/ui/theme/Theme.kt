package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class SemanticStatusColors(
    val warningContainer: Color,
    val onWarningContainer: Color,
    val warning: Color,
)

val LocalStatusColors = staticCompositionLocalOf {
    SemanticStatusColors(
        warningContainer = WarningContainerLight,
        onWarningContainer = OnWarningContainerLight,
        warning = WarningLight,
    )
}

private val CardRakhoLightColors = lightColorScheme(
    primary = AccentGreenLight,
    onPrimary = OnAccentGreenLight,
    primaryContainer = AccentGreenContainerLight,
    onPrimaryContainer = OnAccentGreenContainerLight,
    secondary = AccentGreenLight,
    onSecondary = OnAccentGreenLight,
    secondaryContainer = LightSurfaceVariant,
    onSecondaryContainer = LightOnSurface,
    tertiary = AccentGreenLight,
    onTertiary = OnAccentGreenLight,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightBackground,
    surfaceContainer = LightSurface,
    surfaceContainerHigh = LightSurfaceVariant,
    surfaceContainerHighest = LightOutlineVariant,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    error = ErrorLight,
    onError = Color.White,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
)

private val CardRakhoDarkColors = darkColorScheme(
    primary = AccentGreenDark,
    onPrimary = OnAccentGreenDark,
    primaryContainer = AccentGreenContainerDark,
    onPrimaryContainer = OnAccentGreenContainerDark,
    secondary = AccentGreenDark,
    onSecondary = OnAccentGreenDark,
    secondaryContainer = DarkSurfaceVariant,
    onSecondaryContainer = DarkOnSurface,
    tertiary = AccentGreenDark,
    onTertiary = OnAccentGreenDark,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLowest = DarkBackground,
    surfaceContainerLow = DarkSurface,
    surfaceContainer = DarkSurface,
    surfaceContainerHigh = DarkSurfaceVariant,
    surfaceContainerHighest = DarkOutlineVariant,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = ErrorDark,
    onError = Color(0xFF2B0D0D),
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
)

// Flat 8dp corner system across all surfaces and controls
private val CardRakhoShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(8.dp),
    extraLarge = RoundedCornerShape(8.dp),
)

@Composable
fun CardRakhoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    // Dynamic color intentionally disabled per design specification.
    val colorScheme = if (darkTheme) CardRakhoDarkColors else CardRakhoLightColors
    val statusColors = if (darkTheme) {
        SemanticStatusColors(
            warningContainer = WarningContainerDark,
            onWarningContainer = OnWarningContainerDark,
            warning = WarningDark,
        )
    } else {
        SemanticStatusColors(
            warningContainer = WarningContainerLight,
            onWarningContainer = OnWarningContainerLight,
            warning = WarningLight,
        )
    }

    CompositionLocalProvider(LocalStatusColors provides statusColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = CardRakhoShapes,
            content = content,
        )
    }
}
