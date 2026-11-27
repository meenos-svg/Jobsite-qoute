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

// Outdoor mode: pure white/black surfaces, near-black secondary text and darker outlines for direct sunlight.
// Primary is darkened so white button text keeps >= 4.5:1 contrast.
private val OutdoorDaylightColorScheme = DaylightColorScheme.copy(
    primary = Color(0xFF8A4B00),
    onPrimary = Color.White,
    background = Color.White,
    onBackground = Color.Black,
    surface = Color.White,
    onSurface = Color.Black,
    surfaceVariant = Color(0xFFE2E5EA),
    onSurfaceVariant = Color(0xFF1A1A1A),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF3F4F6),
    surfaceContainer = Color(0xFFF3F4F6),
    surfaceContainerHigh = Color(0xFFE2E5EA),
    outline = Color(0xFF3F3F46),
    outlineVariant = Color(0xFF71717A),
)

private val OutdoorDarkColorScheme = JobsiteDarkColorScheme.copy(
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
    surfaceVariant = Color(0xFF1F1F23),
    onSurfaceVariant = Color(0xFFEDEDED),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF111113),
    surfaceContainer = Color(0xFF111113),
    surfaceContainerHigh = Color(0xFF1F1F23),
    outline = Color(0xFFD4D4D8),
    outlineVariant = Color(0xFFA1A1AA),
)

@Composable
fun JobSiteQuoteTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    highContrast: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        highContrast && darkTheme -> OutdoorDarkColorScheme
        highContrast -> OutdoorDaylightColorScheme
        darkTheme -> JobsiteDarkColorScheme
        else -> DaylightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = JobSiteShapes,
        content = content
    )
}
