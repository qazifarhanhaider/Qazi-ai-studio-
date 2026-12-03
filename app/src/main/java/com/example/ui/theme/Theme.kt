package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val VisionDarkColorScheme = darkColorScheme(
    primary = NeonCyan,
    onPrimary = PureBlack,
    primaryContainer = GlassSurfaceElevated,
    onPrimaryContainer = SoftCyan,
    secondary = ElectricBlue,
    onSecondary = TextPrimary,
    secondaryContainer = GlassSurface,
    onSecondaryContainer = TextPrimary,
    tertiary = CyberViolet,
    onTertiary = TextPrimary,
    background = PureBlack,
    onBackground = TextPrimary,
    surface = ObsidianSurface,
    onSurface = TextPrimary,
    surfaceVariant = GlassSurface,
    onSurfaceVariant = TextSecondary,
    outline = GlassBorder,
    error = SignalSellRed,
    onError = TextPrimary
)

val VisionShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun TradingVisionTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = VisionDarkColorScheme,
        typography = AppTypography,
        shapes = VisionShapes,
        content = content
    )
}
