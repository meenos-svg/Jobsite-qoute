package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val DaylightColorScheme = lightColorScheme(
    primary = SafetyAmber,
    onPrimary = Color.White,
    primaryContainer = SafetyAmberLightContainer,
    onPrimaryContainer = SafetyAmberOnLightContainer,
    secondary = StructuralSlate,
    onSecondary = Color.White,
    secondaryContainer = StructuralSlateContainer,
    onSecondaryContainer = StructuralSlateOnContainer,
    tertiary = VerifiedTeal,
    onTertiary = Color.White,
    tertiaryContainer = VerifiedTealContainer,
    onTertiaryContainer = VerifiedTealOnContainer,
    background = DaylightBackground,
    onBackground = DaylightInk,
    surface = DaylightSurface,
    onSurface = DaylightInk,
    surfaceVariant = DaylightSurfaceVariant,
    onSurfaceVariant = DaylightInkMuted,
    surfaceContainerLowest = DaylightSurface,
    surfaceContainerLow = DaylightSurfaceLow,
    surfaceContainer = DaylightSurfaceLow,
    surfaceContainerHigh = DaylightSurfaceVariant,
    outline = DaylightOutlineStrong,
    outlineVariant = DaylightOutline,
    error = AlertCrimson,
    onError = Color.White,
    errorContainer = AlertCrimsonContainer,
    onErrorContainer = AlertCrimsonOnContainer,
)

private val JobsiteDarkColorScheme = darkColorScheme(
    primary = SafetyAmberBright,
    onPrimary = Color(0xFF1F1200),
    primaryContainer = SafetyAmberDarkContainer,
    onPrimaryContainer = SafetyAmberOnDarkContainer,
    secondary = Color(0xFFCBD5E1),
    onSecondary = Color(0xFF0F172A),
    secondaryContainer = Color(0xFF283548),
    onSecondaryContainer = Color(0xFFE2E8F0),
    tertiary = VerifiedTealLight,
    onTertiary = Color(0xFF042F2E),
    tertiaryContainer = VerifiedTealDarkContainer,
    onTertiaryContainer = Color(0xFF99F6E4),
    background = JobsiteDarkBackground,
    onBackground = JobsiteDarkInk,
    surface = JobsiteDarkSurface,
    onSurface = JobsiteDarkInk,
    surfaceVariant = JobsiteDarkSurfaceHigh,
    onSurfaceVariant = JobsiteDarkInkMuted,
    surfaceContainerLowest = JobsiteDarkBackground,
    surfaceContainerLow = JobsiteDarkSurfaceLow,
    surfaceContainer = JobsiteDarkSurface,
    surfaceContainerHigh = JobsiteDarkSurfaceHigh,
    outline = JobsiteDarkOutline,
    outlineVariant = Color(0xFF253244),
    error = AlertCrimsonLight,
    onError = Color(0xFF450A0A),
    errorContainer = AlertCrimsonDarkContainer,
    onErrorContainer = Color(0xFFFECACA),
)

private val JobSiteShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun JobSiteQuoteTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) JobsiteDarkColorScheme else DaylightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = JobSiteShapes,
        content = content
    )
}
