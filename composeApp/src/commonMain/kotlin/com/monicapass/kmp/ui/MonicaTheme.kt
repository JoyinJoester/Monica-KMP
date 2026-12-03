package com.monicapass.kmp.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.presentation.VaultColorScheme
import com.monicapass.kmp.ui.theme.monicaPalette

// Exact original Type.kt typography; do not globally remove Material letter spacing.
private val MonicaTypography = platformTypography(Typography(bodyLarge = TextStyle(
    fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
    fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.5.sp,
)))

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
fun MonicaTheme(
    themeMode: VaultThemeMode = VaultThemeMode.SYSTEM,
    selectedColorScheme: VaultColorScheme = VaultColorScheme.DEFAULT,
    customColorSeeds: CustomColorSeeds = CustomColorSeeds(),
    oledPureBlackEnabled: Boolean = false,
    reduceAnimations: Boolean = false,
    content: @Composable () -> Unit,
) {
    configurePlatformDialogPolicy()
    val dark = when (themeMode) {
        VaultThemeMode.SYSTEM -> isSystemInDarkTheme()
        VaultThemeMode.LIGHT -> false
        VaultThemeMode.DARK -> true
    }
    val colors = (if (selectedColorScheme == VaultColorScheme.DEFAULT) platformDynamicColorScheme(dark) else null)
        ?: monicaPalette(dark, selectedColorScheme, customColorSeeds)
    platformSystemBarAppearance(dark)
    CompositionLocalProvider(LocalMaterialMotionEnabled provides !reduceAnimations) {
        MaterialExpressiveTheme(
            colorScheme = if (dark && oledPureBlackEnabled) colors.withPureBlackSurfaces() else colors,
            typography = MonicaTypography,
            motionScheme = if (reduceAnimations) ReducedMaterialMotion else MotionScheme.expressive(),
            content = content,
        )
    }
}

// Preserve a readable tonal ladder above pure black so cards, rail and popovers stay distinct in OLED mode.
private fun androidx.compose.material3.ColorScheme.withPureBlackSurfaces(): androidx.compose.material3.ColorScheme {
    val pureBlack = Color(0xFF000000)
    return copy(
        background = pureBlack,
        surface = pureBlack,
        surfaceDim = pureBlack,
        surfaceContainerLowest = Color(0xFF09090B),
        surfaceContainerLow = Color(0xFF101014),
        surfaceContainer = Color(0xFF15151A),
        surfaceContainerHigh = Color(0xFF1C1C22),
        surfaceContainerHighest = Color(0xFF24242C),
        surfaceBright = Color(0xFF2A2A33),
        surfaceVariant = Color(0xFF1C1C22),
        inverseSurface = Color(0xFFF2F2F2),
        outline = Color(0xFF5A5A66),
        outlineVariant = Color(0xFF2C2C35),
        scrim = pureBlack,
    )
}
