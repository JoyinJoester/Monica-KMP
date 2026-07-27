package com.monicapass.kmp.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.sp
import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.presentation.VaultColorScheme

private val LightColors = lightColorScheme(
    primary = Color(0xFF6650A4),
    secondary = Color(0xFF625B71),
    tertiary = Color(0xFF7D5260),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFD0BCFF),
    secondary = Color(0xFFCCC2DC),
    tertiary = Color(0xFFEFB8C8),
)

private val BaseTypography = Typography()

private val MonicaTypography = Typography(
    displayLarge = BaseTypography.displayLarge.copy(letterSpacing = 0.sp),
    displayMedium = BaseTypography.displayMedium.copy(letterSpacing = 0.sp),
    displaySmall = BaseTypography.displaySmall.copy(letterSpacing = 0.sp),
    headlineLarge = BaseTypography.headlineLarge.copy(letterSpacing = 0.sp),
    headlineMedium = BaseTypography.headlineMedium.copy(letterSpacing = 0.sp),
    headlineSmall = BaseTypography.headlineSmall.copy(letterSpacing = 0.sp),
    titleLarge = BaseTypography.titleLarge.copy(letterSpacing = 0.sp),
    titleMedium = BaseTypography.titleMedium.copy(letterSpacing = 0.sp),
    titleSmall = BaseTypography.titleSmall.copy(letterSpacing = 0.sp),
    bodyLarge = BaseTypography.bodyLarge.copy(letterSpacing = 0.sp),
    bodyMedium = BaseTypography.bodyMedium.copy(letterSpacing = 0.sp),
    bodySmall = BaseTypography.bodySmall.copy(letterSpacing = 0.sp),
    labelLarge = BaseTypography.labelLarge.copy(letterSpacing = 0.sp),
    labelMedium = BaseTypography.labelMedium.copy(letterSpacing = 0.sp),
    labelSmall = BaseTypography.labelSmall.copy(letterSpacing = 0.sp),
)

@Composable
fun MonicaTheme(
    themeMode: VaultThemeMode = VaultThemeMode.SYSTEM,
    selectedColorScheme: VaultColorScheme = VaultColorScheme.DEFAULT,
    customColorSeeds: CustomColorSeeds = CustomColorSeeds(),
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (themeMode) {
        VaultThemeMode.SYSTEM -> systemDark
        VaultThemeMode.LIGHT -> false
        VaultThemeMode.DARK -> true
    }
    val colors = when (selectedColorScheme) {
        VaultColorScheme.DEFAULT -> if (dark) DarkColors else LightColors
        VaultColorScheme.CUSTOM -> generateCustomMaterialColorScheme(dark, customColorSeeds)
        else -> {
            val primary = schemePrimary(selectedColorScheme, dark)
            val secondary = lerp(primary, if (dark) Color(0xFFE0E0E0) else Color(0xFF343434), 0.28f)
            val contrast = if (selectedColorScheme.ordinal % 2 == 0) Color(0xFF00796B) else Color(0xFFB85C00)
            val tertiary = lerp(primary, contrast, 0.45f)
            if (dark) darkColorScheme(primary = primary, secondary = secondary, tertiary = tertiary)
            else lightColorScheme(primary = primary, secondary = secondary, tertiary = tertiary)
        }
    }
    MaterialTheme(
        colorScheme = colors,
        typography = MonicaTypography,
        content = content,
    )
}

private fun schemePrimary(scheme: VaultColorScheme, dark: Boolean): Color {
    val lightValue = when (scheme) {
        VaultColorScheme.DEFAULT -> 0xFF6650A4
        VaultColorScheme.OCEAN_BLUE -> 0xFF00639A
        VaultColorScheme.SUNSET_ORANGE -> 0xFF984900
        VaultColorScheme.FOREST_GREEN -> 0xFF286C3A
        VaultColorScheme.TECH_PURPLE -> 0xFF6750A4
        VaultColorScheme.BLACK_MAMBA -> 0xFF303034
        VaultColorScheme.GREY_STYLE -> 0xFF5E5A68
        VaultColorScheme.WATER_LILIES -> 0xFF386675
        VaultColorScheme.IMPRESSION_SUNRISE -> 0xFF914E48
        VaultColorScheme.JAPANESE_BRIDGE -> 0xFF24675D
        VaultColorScheme.HAYSTACKS -> 0xFF735B16
        VaultColorScheme.ROUEN_CATHEDRAL -> 0xFF5D5D7D
        VaultColorScheme.PARLIAMENT_FOG -> 0xFF4E6172
        VaultColorScheme.CATPPUCCIN_LATTE -> 0xFF4C4F69
        VaultColorScheme.CATPPUCCIN_FRAPPE -> 0xFF8CAAEE
        VaultColorScheme.CATPPUCCIN_MACCHIATO -> 0xFF8AADF4
        VaultColorScheme.CATPPUCCIN_MOCHA -> 0xFF89B4FA
        VaultColorScheme.CUSTOM -> 0xFF9A3E72
    }
    val darkValue = when (scheme) {
        VaultColorScheme.DEFAULT -> 0xFFD0BCFF
        VaultColorScheme.OCEAN_BLUE -> 0xFF91CDFF
        VaultColorScheme.SUNSET_ORANGE -> 0xFFFFB77D
        VaultColorScheme.FOREST_GREEN -> 0xFF91D69D
        VaultColorScheme.TECH_PURPLE -> 0xFFD0BCFF
        VaultColorScheme.BLACK_MAMBA -> 0xFFD6D4DC
        VaultColorScheme.GREY_STYLE -> 0xFFCAC3D4
        VaultColorScheme.WATER_LILIES -> 0xFFA0CDDE
        VaultColorScheme.IMPRESSION_SUNRISE -> 0xFFFFB4AB
        VaultColorScheme.JAPANESE_BRIDGE -> 0xFF8FD5C8
        VaultColorScheme.HAYSTACKS -> 0xFFE2C465
        VaultColorScheme.ROUEN_CATHEDRAL -> 0xFFC6C4EA
        VaultColorScheme.PARLIAMENT_FOG -> 0xFFB6CADB
        VaultColorScheme.CATPPUCCIN_LATTE -> 0xFFB4BEFE
        VaultColorScheme.CATPPUCCIN_FRAPPE -> 0xFFBABBf1
        VaultColorScheme.CATPPUCCIN_MACCHIATO -> 0xFFB7BDF8
        VaultColorScheme.CATPPUCCIN_MOCHA -> 0xFFCBA6F7
        VaultColorScheme.CUSTOM -> 0xFFFFAFD6
    }
    return Color(if (dark) darkValue else lightValue)
}
