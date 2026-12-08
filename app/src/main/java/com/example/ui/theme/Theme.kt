package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import com.example.data.ThemeMode

@Immutable
data class PontoExtendedColors(
    val emerald: Color,
    val emeraldContainer: Color,
    val onEmeraldContainer: Color,
    val overtime50: Color,
    val overtime50Container: Color,
    val overtime100: Color,
    val overtime100Container: Color,
    val nightShift: Color,
    val nightShiftContainer: Color,
    val cardElevated: Color
)

val LocalPontoColors = staticCompositionLocalOf {
    PontoExtendedColors(
        emerald = EmeraldPrimary,
        emeraldContainer = EmeraldContainerLight,
        onEmeraldContainer = OnEmeraldContainerLight,
        overtime50 = AmberOvertimeLight,
        overtime50Container = AmberOvertimeContainerLight,
        overtime100 = CoralHolidayLight,
        overtime100Container = CoralHolidayContainerLight,
        nightShift = IndigoNightLight,
        nightShiftContainer = IndigoNightContainerLight,
        cardElevated = SurfaceCardLight
    )
}

private val LightColors = lightColorScheme(
    primary = PetroleumDeep,
    onPrimary = Color.White,
    primaryContainer = PetroleumContainerLight,
    onPrimaryContainer = OnPetroleumContainerLight,
    secondary = EmeraldPrimary,
    onSecondary = Color.White,
    secondaryContainer = EmeraldContainerLight,
    onSecondaryContainer = OnEmeraldContainerLight,
    tertiary = IndigoNightLight,
    onTertiary = Color.White,
    tertiaryContainer = IndigoNightContainerLight,
    onTertiaryContainer = IndigoNightLight,
    background = SurfaceLight,
    onBackground = OnSurfaceLight,
    surface = SurfaceCardLight,
    onSurface = OnSurfaceLight,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = OnSurfaceVariantLight,
    outline = OutlineLight,
    error = CoralHolidayLight,
    onError = Color.White,
    errorContainer = CoralHolidayContainerLight,
    onErrorContainer = CoralHolidayLight
)

private val DarkColors = darkColorScheme(
    primary = PetroleumBrightDark,
    onPrimary = OnPetroleumDark,
    primaryContainer = PetroleumContainerDark,
    onPrimaryContainer = OnPetroleumContainerDark,
    secondary = EmeraldBrightDark,
    onSecondary = OnEmeraldDark,
    secondaryContainer = EmeraldContainerDark,
    onSecondaryContainer = OnEmeraldContainerDark,
    tertiary = IndigoNightDark,
    onTertiary = Color(0xFF101038),
    tertiaryContainer = IndigoNightContainerDark,
    onTertiaryContainer = Color(0xFFE0E7FF),
    background = SurfaceDark,
    onBackground = OnSurfaceDark,
    surface = SurfaceCardDark,
    onSurface = OnSurfaceDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = OnSurfaceVariantDark,
    outline = OutlineDark,
    error = CoralHolidayDark,
    onError = Color(0xFF450A0A),
    errorContainer = CoralHolidayContainerDark,
    onErrorContainer = Color(0xFFFECACA)
)

private val ExtendedLight = PontoExtendedColors(
    emerald = EmeraldPrimary,
    emeraldContainer = EmeraldContainerLight,
    onEmeraldContainer = OnEmeraldContainerLight,
    overtime50 = AmberOvertimeLight,
    overtime50Container = AmberOvertimeContainerLight,
    overtime100 = CoralHolidayLight,
    overtime100Container = CoralHolidayContainerLight,
    nightShift = IndigoNightLight,
    nightShiftContainer = IndigoNightContainerLight,
    cardElevated = SurfaceCardLight
)

private val ExtendedDark = PontoExtendedColors(
    emerald = EmeraldBrightDark,
    emeraldContainer = EmeraldContainerDark,
    onEmeraldContainer = OnEmeraldContainerDark,
    overtime50 = AmberOvertimeDark,
    overtime50Container = AmberOvertimeContainerDark,
    overtime100 = CoralHolidayDark,
    overtime100Container = CoralHolidayContainerDark,
    nightShift = IndigoNightDark,
    nightShiftContainer = IndigoNightContainerDark,
    cardElevated = SurfaceCardDark
)

@Composable
fun PontoCertTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    val colorScheme = if (useDark) DarkColors else LightColors
    val extendedColors = if (useDark) ExtendedDark else ExtendedLight

    CompositionLocalProvider(LocalPontoColors provides extendedColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content
        )
    }
}
