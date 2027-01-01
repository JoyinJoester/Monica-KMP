package com.monicapass.kmp.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.presentation.VaultAppearance
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.presentation.VaultColorScheme
import com.monicapass.kmp.ui.theme.animatedPalette
import com.monicapass.kmp.ui.theme.monicaPalette
import com.monicapass.kmp.ui.theme.tunePalette
import com.monicapass.kmp.ui.theme.withPureBlackSurfaces

// Exact original Type.kt typography; do not globally remove Material letter spacing.
private val MonicaTypography = platformTypography(Typography(bodyLarge = TextStyle(
    fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
    fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.5.sp,
)))

@Composable
fun MonicaTheme(
    themeMode: VaultThemeMode = VaultThemeMode.SYSTEM,
    selectedColorScheme: VaultColorScheme = VaultColorScheme.DEFAULT,
    customColorSeeds: CustomColorSeeds = CustomColorSeeds(),
    oledPureBlackEnabled: Boolean = false,
    reduceAnimations: Boolean = false,
    content: @Composable () -> Unit,
) {
    MonicaTheme(VaultAppearance(themeMode, selectedColorScheme, customColorSeeds, oledPureBlackEnabled), reduceAnimations, content)
}

@Composable
internal fun VaultThemeMode.isDark(): Boolean = when (this) {
    VaultThemeMode.SYSTEM -> isSystemInDarkTheme()
    VaultThemeMode.LIGHT -> false
    VaultThemeMode.DARK -> true
}

@Composable
internal fun rememberBasePalette(dark: Boolean, scheme: VaultColorScheme, seeds: CustomColorSeeds, oled: Boolean): ColorScheme {
    val dynamic = if (scheme == VaultColorScheme.DEFAULT) platformDynamicColorScheme(dark) else null
    return remember(dark, scheme, seeds, oled, dynamic) {
        when {
            dynamic == null -> monicaPalette(dark, scheme, seeds, oled)
            dark && oled -> dynamic.withPureBlackSurfaces()
            else -> dynamic
        }
    }
}

@Composable
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun MonicaTheme(appearance: VaultAppearance, reduceAnimations: Boolean, content: @Composable () -> Unit) {
    configurePlatformDialogPolicy()
    val dark = appearance.themeMode.isDark()
    val base = rememberBasePalette(dark, appearance.colorScheme, appearance.customColorSeeds, appearance.oledPureBlackEnabled)
    val target = remember(base, appearance.tuning) { tunePalette(base, appearance.tuning) }
    platformSystemBarAppearance(dark)
    CompositionLocalProvider(LocalMaterialMotionEnabled provides !reduceAnimations) {
        MaterialExpressiveTheme(
            colorScheme = animatedPalette(target, materialMotionEnabled()),
            typography = MonicaTypography,
            motionScheme = if (reduceAnimations) ReducedMaterialMotion else MotionScheme.expressive(),
            content = content,
        )
    }
}
