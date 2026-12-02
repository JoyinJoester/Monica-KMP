package com.monicapass.kmp.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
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
fun MonicaTheme(
    themeMode: VaultThemeMode = VaultThemeMode.SYSTEM,
    selectedColorScheme: VaultColorScheme = VaultColorScheme.DEFAULT,
    customColorSeeds: CustomColorSeeds = CustomColorSeeds(),
    oledPureBlackEnabled: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        VaultThemeMode.SYSTEM -> isSystemInDarkTheme()
        VaultThemeMode.LIGHT -> false
        VaultThemeMode.DARK -> true
    }
    val colors = (if (selectedColorScheme == VaultColorScheme.DEFAULT) platformDynamicColorScheme(dark) else null)
        ?: monicaPalette(dark, selectedColorScheme, customColorSeeds)
    platformSystemBarAppearance(dark)
    MaterialTheme(colorScheme = if (dark && oledPureBlackEnabled) colors.withPureBlackSurfaces() else colors, typography = MonicaTypography, content = content)
}

private fun androidx.compose.material3.ColorScheme.withPureBlackSurfaces(): androidx.compose.material3.ColorScheme {
    val pureBlack = androidx.compose.ui.graphics.Color(0xFF000000)
    val elevatedBlack = androidx.compose.ui.graphics.Color(0xFF050505)
    val outlineBlack = androidx.compose.ui.graphics.Color(0xFF141414)
    return copy(background = pureBlack, surface = pureBlack, surfaceDim = pureBlack,
        surfaceBright = elevatedBlack, surfaceContainerLowest = pureBlack, surfaceContainerLow = pureBlack,
        surfaceContainer = pureBlack, surfaceContainerHigh = elevatedBlack, surfaceContainerHighest = outlineBlack,
        inverseSurface = androidx.compose.ui.graphics.Color(0xFFF2F2F2), surfaceVariant = outlineBlack,
        outlineVariant = androidx.compose.ui.graphics.Color(0xFF1F1F1F), scrim = pureBlack)
}
