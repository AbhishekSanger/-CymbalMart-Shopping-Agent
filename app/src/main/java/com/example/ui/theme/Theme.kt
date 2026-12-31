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

private val LightColorScheme = lightColorScheme(
    primary = Persimmon,
    onPrimary = Color.White,
    primaryContainer = PersimmonContainer,
    onPrimaryContainer = OnPersimmonContainer,
    secondary = Eucalyptus,
    onSecondary = Color.White,
    secondaryContainer = EucalyptusContainer,
    onSecondaryContainer = OnEucalyptusContainer,
    tertiary = Marigold,
    onTertiary = PlumInk,
    tertiaryContainer = MarigoldContainer,
    onTertiaryContainer = OnMarigoldContainer,
    background = LinenBg,
    onBackground = PlumInk,
    surface = CreamSurface,
    onSurface = PlumInk,
    surfaceVariant = SandVariant,
    onSurfaceVariant = PlumInkMuted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = PeachTint,
    surfaceContainer = Color(0xFFFBF1E8),
    surfaceContainerHigh = SandVariant,
    surfaceContainerHighest = Color(0xFFECE0D5),
    outline = HairlineLight,
    outlineVariant = Color(0xFFF0E4D9),
    error = DangerCrimson,
    onError = Color.White,
    errorContainer = DangerContainer,
    onErrorContainer = Color(0xFF5D0C0C),
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFFF7D66),
    onPrimary = Color(0xFF470D04),
    primaryContainer = Color(0xFF7D2315),
    onPrimaryContainer = Color(0xFFFFDBD3),
    secondary = EucalyptusLight,
    onSecondary = Color(0xFF003732),
    secondaryContainer = Color(0xFF0E544D),
    onSecondaryContainer = Color(0xFFC5F2ED),
    tertiary = MarigoldLight,
    onTertiary = Color(0xFF422600),
    tertiaryContainer = Color(0xFF664000),
    onTertiaryContainer = Color(0xFFFFE5B8),
    background = PlumSurfaceDark,
    onBackground = Color(0xFFF6EFE9),
    surface = PlumSurfaceElevatedDark,
    onSurface = Color(0xFFF6EFE9),
    surfaceVariant = PlumSurfaceHighDark,
    onSurfaceVariant = Color(0xFFC9C0D8),
    surfaceContainerLowest = Color(0xFF100E1B),
    surfaceContainerLow = Color(0xFF1D182C),
    surfaceContainer = PlumSurfaceElevatedDark,
    surfaceContainerHigh = PlumSurfaceHighDark,
    surfaceContainerHighest = Color(0xFF393253),
    outline = HairlineDark,
    outlineVariant = Color(0xFF2F2844),
    error = Color(0xFFFF8F8B),
    onError = Color(0xFF570D0D),
    errorContainer = Color(0xFF7C1C1C),
    onErrorContainer = Color(0xFFFFDAD8),
)

val ConfettiShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun ConfettiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    // Use our intentional Festive Editorial Boutique palette (not generic dynamic wallpaper wash)
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = ConfettiShapes,
        content = content,
    )
}
