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

private val CockpitDarkScheme = darkColorScheme(
  primary = ElectricCyan,
  onPrimary = ObsidianBg,
  primaryContainer = ElectricCyanContainer,
  onPrimaryContainer = ElectricCyan,
  secondary = SignalEmerald,
  onSecondary = ObsidianBg,
  secondaryContainer = SignalEmeraldContainer,
  onSecondaryContainer = SignalEmerald,
  tertiary = AmberVolt,
  onTertiary = ObsidianBg,
  tertiaryContainer = AmberVoltContainer,
  onTertiaryContainer = AmberVolt,
  error = CoralPulse,
  onError = ObsidianBg,
  errorContainer = CoralPulseContainer,
  onErrorContainer = CoralPulse,
  background = ObsidianBg,
  onBackground = CockpitTextMain,
  surface = ObsidianSurface,
  onSurface = CockpitTextMain,
  surfaceVariant = ObsidianSurfaceHigh,
  onSurfaceVariant = CockpitTextMuted,
  surfaceContainerLowest = ObsidianBg,
  surfaceContainerLow = ObsidianSurface,
  surfaceContainer = ObsidianSurfaceHigh,
  surfaceContainerHigh = ObsidianSurfaceHighest,
  outline = ObsidianBorder,
  outlineVariant = Color(0xFF17243A),
)

private val CockpitLightScheme = lightColorScheme(
  primary = DaylightPrimary,
  onPrimary = Color.White,
  primaryContainer = DaylightPrimaryContainer,
  onPrimaryContainer = Color(0xFF003857),
  secondary = DaylightSecondary,
  onSecondary = Color.White,
  secondaryContainer = Color(0xFFD2F7E8),
  onSecondaryContainer = Color(0xFF034731),
  tertiary = Color(0xFFD97706),
  onTertiary = Color.White,
  tertiaryContainer = Color(0xFFFEF3C7),
  onTertiaryContainer = Color(0xFF78350F),
  error = Color(0xFFE11D48),
  onError = Color.White,
  background = DaylightBg,
  onBackground = DaylightTextMain,
  surface = DaylightSurface,
  onSurface = DaylightTextMain,
  surfaceVariant = DaylightSurfaceHigh,
  onSurfaceVariant = DaylightTextMuted,
  surfaceContainerLowest = Color.White,
  surfaceContainerLow = Color(0xFFF8FAFE),
  surfaceContainer = DaylightSurfaceHigh,
  surfaceContainerHigh = Color(0xFFDEE7F5),
  outline = DaylightBorder,
  outlineVariant = Color(0xFFE2EBF7),
)

val CockpitShapes = Shapes(
  small = RoundedCornerShape(10.dp),
  medium = RoundedCornerShape(16.dp),
  large = RoundedCornerShape(22.dp),
  extraLarge = RoundedCornerShape(28.dp),
)

enum class AppThemeMode(val label: String) {
  DARK("Tối Cockpit"),
  LIGHT("Sáng Daylight"),
  SYSTEM("Theo hệ thống"),
}

@Composable
fun CydMapHudTheme(
  themeMode: AppThemeMode = AppThemeMode.DARK,
  content: @Composable () -> Unit,
) {
  val useDark = when (themeMode) {
    AppThemeMode.DARK -> true
    AppThemeMode.LIGHT -> false
    AppThemeMode.SYSTEM -> isSystemInDarkTheme()
  }
  MaterialTheme(
    colorScheme = if (useDark) CockpitDarkScheme else CockpitLightScheme,
    typography = AppTypography,
    shapes = CockpitShapes,
    content = content,
  )
}
