package com.monicapass.kmp.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.hct.Hct
import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.domain.PaletteTuning
import com.monicapass.kmp.presentation.VaultColorScheme
import com.monicapass.kmp.ui.generateCustomMaterialColorScheme

/** Original palette selection with Android's Monet tonal ladders, OLED tonal steps, and per-palette tuning. */
internal fun monicaPalette(
    darkTheme: Boolean,
    colorScheme: VaultColorScheme,
    seeds: CustomColorSeeds,
    oledPureBlackEnabled: Boolean = false,
    tuning: PaletteTuning = PaletteTuning.Default,
): ColorScheme {
    val base = baseMonicaPalette(darkTheme, colorScheme, seeds, oledPureBlackEnabled)
    return tunePalette(base, tuning)
}

internal fun baseMonicaPalette(
    darkTheme: Boolean,
    colorScheme: VaultColorScheme,
    seeds: CustomColorSeeds,
    oledPureBlackEnabled: Boolean = false,
    platformDynamic: ColorScheme? = null,
): ColorScheme {
    MonetPalette.forPreset(colorScheme)?.let { return it.colors(darkTheme, oledPureBlackEnabled) }
    val resolved = when {
        colorScheme == VaultColorScheme.DEFAULT && platformDynamic != null -> platformDynamic
        colorScheme == VaultColorScheme.OCEAN_BLUE -> if (darkTheme) OceanBlueDarkColorScheme else OceanBlueLightColorScheme
        colorScheme == VaultColorScheme.SUNSET_ORANGE -> if (darkTheme) SunsetOrangeDarkColorScheme else SunsetOrangeLightColorScheme
        colorScheme == VaultColorScheme.FOREST_GREEN -> if (darkTheme) ForestGreenDarkColorScheme else ForestGreenLightColorScheme
        colorScheme == VaultColorScheme.TECH_PURPLE -> if (darkTheme) TechPurpleDarkColorScheme else TechPurpleLightColorScheme
        colorScheme == VaultColorScheme.BLACK_MAMBA -> if (darkTheme) BlackMambaDarkColorScheme else BlackMambaLightColorScheme
        colorScheme == VaultColorScheme.GREY_STYLE -> if (darkTheme) GreyStyleDarkColorScheme else GreyStyleLightColorScheme
        colorScheme == VaultColorScheme.CATPPUCCIN_LATTE -> generatedSchemeForCatppuccin(
            darkTheme = darkTheme,
            primary = if (darkTheme) CatLattePrimaryDark else CatLattePrimary,
            secondary = if (darkTheme) CatLatteSecondaryDark else CatLatteSecondary,
            tertiary = if (darkTheme) CatLatteTertiaryDark else CatLatteTertiary,
            neutral = if (darkTheme) CatLatteBackgroundDark else CatLatteBackground,
            neutralVariant = if (darkTheme) CatLatteSurfaceVariantDark else CatLatteSurfaceVariant,
        )
        colorScheme == VaultColorScheme.CATPPUCCIN_FRAPPE -> generatedSchemeForCatppuccin(
            darkTheme = darkTheme,
            primary = if (darkTheme) CatFrappePrimary else CatFrappePrimaryLight,
            secondary = if (darkTheme) CatFrappeSecondary else CatFrappeSecondaryLight,
            tertiary = if (darkTheme) CatFrappeTertiary else CatFrappeTertiaryLight,
            neutral = if (darkTheme) CatFrappeBackground else CatFrappeBackgroundLight,
            neutralVariant = if (darkTheme) CatFrappeSurfaceVariant else CatFrappeSurfaceVariantLight,
        )
        colorScheme == VaultColorScheme.CATPPUCCIN_MACCHIATO -> generatedSchemeForCatppuccin(
            darkTheme = darkTheme,
            primary = if (darkTheme) CatMacchiatoPrimary else CatMacchiatoPrimaryLight,
            secondary = if (darkTheme) CatMacchiatoSecondary else CatMacchiatoSecondaryLight,
            tertiary = if (darkTheme) CatMacchiatoTertiary else CatMacchiatoTertiaryLight,
            neutral = if (darkTheme) CatMacchiatoBackground else CatMacchiatoBackgroundLight,
            neutralVariant = if (darkTheme) CatMacchiatoSurfaceVariant else CatMacchiatoSurfaceVariantLight,
        )
        colorScheme == VaultColorScheme.CATPPUCCIN_MOCHA -> generatedSchemeForCatppuccin(
            darkTheme = darkTheme,
            primary = if (darkTheme) CatMochaPrimary else CatMochaPrimaryLight,
            secondary = if (darkTheme) CatMochaSecondary else CatMochaSecondaryLight,
            tertiary = if (darkTheme) CatMochaTertiary else CatMochaTertiaryLight,
            neutral = if (darkTheme) CatMochaBackground else CatMochaBackgroundLight,
            neutralVariant = if (darkTheme) CatMochaSurfaceVariant else CatMochaSurfaceVariantLight,
        )
        colorScheme == VaultColorScheme.CUSTOM -> generateCustomMaterialColorScheme(darkTheme, seeds)
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }
    return if (darkTheme && oledPureBlackEnabled) resolved.withPureBlackSurfaces() else resolved
}

// OLED uses one near-black tonal ladder matching Monica for Android, keeping folder/card fills legible on pure black.
internal fun ColorScheme.withPureBlackSurfaces(
    tone: (Int) -> Color = { Color(Hct.from(0.0, 0.0, it.toDouble()).toInt()) },
): ColorScheme = copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceDim = Color.Black,
    surfaceContainerLowest = tone(8),
    surfaceContainerLow = tone(13),
    surfaceContainer = tone(14),
    surfaceContainerHigh = tone(15),
    surfaceContainerHighest = tone(16),
    surfaceBright = tone(19),
    surfaceVariant = tone(16),
    inverseSurface = Color(0xFFF2F2F2),
    outlineVariant = tone(29),
    scrim = Color.Black,
)

private fun generatedSchemeForCatppuccin(
    darkTheme: Boolean,
    primary: Color,
    secondary: Color,
    tertiary: Color,
    neutral: Color,
    neutralVariant: Color,
) = generateCustomMaterialColorScheme(
    darkTheme = darkTheme,
    seeds = CustomColorSeeds(
        primary.toArgb().toLong(),
        secondary.toArgb().toLong(),
        tertiary.toArgb().toLong(),
        neutral.toArgb().toLong(),
        neutralVariant.toArgb().toLong(),
    ),
)
