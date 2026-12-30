package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.data.model.ThemeMode

val LocalIsDarkTheme = staticCompositionLocalOf { false }

private val LightColors = lightColorScheme(
    primary = TealPrimary,
    onPrimary = TealOnPrimary,
    primaryContainer = TealPrimaryContainer,
    onPrimaryContainer = TealOnPrimaryContainer,
    secondary = AquaSecondary,
    onSecondary = AquaOnSecondary,
    secondaryContainer = AquaSecondaryContainer,
    onSecondaryContainer = AquaOnSecondaryContainer,
    tertiary = SkyTertiary,
    onTertiary = SkyOnTertiary,
    tertiaryContainer = SkyTertiaryContainer,
    onTertiaryContainer = SkyOnTertiaryContainer,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    error = BadgeError,
    onError = Color.White
)

private val DarkColors = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = DarkOnPrimary,
    primaryContainer = DarkPrimaryContainer,
    onPrimaryContainer = DarkOnPrimaryContainer,
    secondary = DarkSecondary,
    onSecondary = DarkOnSecondary,
    secondaryContainer = DarkSecondaryContainer,
    onSecondaryContainer = DarkOnSecondaryContainer,
    tertiary = DarkTertiary,
    onTertiary = DarkOnTertiary,
    tertiaryContainer = DarkTertiaryContainer,
    onTertiaryContainer = DarkOnTertiaryContainer,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = BadgeErrorDark,
    onError = Color(0xFF3E0003)
)

@Composable
@ReadOnlyComposable
fun vacanteColor(): Color = if (LocalIsDarkTheme.current) BadgeVacanteDark else BadgeVacante

@Composable
@ReadOnlyComposable
fun sustitucionColor(): Color = if (LocalIsDarkTheme.current) BadgeSustitucionDark else BadgeSustitucion

@Composable
@ReadOnlyComposable
fun indeterminadaColor(): Color = if (LocalIsDarkTheme.current) BadgeIndeterminadaDark else BadgeIndeterminada

@Composable
@ReadOnlyComposable
fun nuevaColor(): Color = if (LocalIsDarkTheme.current) BadgeNuevaDark else BadgeNueva

@Composable
@ReadOnlyComposable
fun warningColor(): Color = if (LocalIsDarkTheme.current) BadgeWarningDark else BadgeWarning

@Composable
@ReadOnlyComposable
fun warningBgColor(): Color = if (LocalIsDarkTheme.current) BadgeWarningBgDark else BadgeWarningBg

@Composable
@ReadOnlyComposable
fun errorAccentColor(): Color = if (LocalIsDarkTheme.current) BadgeErrorDark else BadgeError

fun onAccentColor(background: Color): Color =
    if (background.luminance() > 0.42f) Color(0xFF06161C) else Color(0xFFFFFFFF)

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun PlazasDocentesCVTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    largeText: Boolean = false,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val baseDensity = LocalDensity.current
    val effectiveDensity = if (largeText) {
        Density(density = baseDensity.density, fontScale = (baseDensity.fontScale * 1.12f).coerceAtMost(1.5f))
    } else baseDensity

    CompositionLocalProvider(
        LocalDensity provides effectiveDensity,
        LocalIsDarkTheme provides darkTheme
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = Typography,
            shapes = AppShapes,
            content = content
        )
    }
}
