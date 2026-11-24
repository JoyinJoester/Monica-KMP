package com.monicapass.kmp.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.presentation.VaultColorScheme
import com.monicapass.kmp.ui.generateCustomMaterialColorScheme

/** Original palette selection with platform dynamic colors supplied by the app host. */
internal fun monicaPalette(darkTheme: Boolean, colorScheme: VaultColorScheme, seeds: CustomColorSeeds): ColorScheme {
    return when {
        colorScheme == VaultColorScheme.OCEAN_BLUE -> {
            if (darkTheme) OceanBlueDarkColorScheme else OceanBlueLightColorScheme
        }
        
        colorScheme == VaultColorScheme.SUNSET_ORANGE -> {
            if (darkTheme) SunsetOrangeDarkColorScheme else SunsetOrangeLightColorScheme
        }
        
        colorScheme == VaultColorScheme.FOREST_GREEN -> {
            if (darkTheme) ForestGreenDarkColorScheme else ForestGreenLightColorScheme
        }
        
        colorScheme == VaultColorScheme.TECH_PURPLE -> {
            if (darkTheme) TechPurpleDarkColorScheme else TechPurpleLightColorScheme
        }
        
        colorScheme == VaultColorScheme.BLACK_MAMBA -> {
            if (darkTheme) BlackMambaDarkColorScheme else BlackMambaLightColorScheme
        }
        
        colorScheme == VaultColorScheme.GREY_STYLE -> {
            if (darkTheme) GreyStyleDarkColorScheme else GreyStyleLightColorScheme
        }

        colorScheme == VaultColorScheme.WATER_LILIES -> {
            if (darkTheme) {
                generatedSchemeForMonet(
                    darkTheme = true,
                    primary = WaterLiliesPrimaryDark,
                    secondary = WaterLiliesSecondaryDark,
                    tertiary = WaterLiliesTertiaryDark,
                    neutral = WaterLiliesBackgroundDark,
                    neutralVariant = WaterLiliesSurfaceDark
                )
            } else {
                generatedSchemeForMonet(
                    darkTheme = false,
                    primary = WaterLiliesPrimary,
                    secondary = WaterLiliesSecondary,
                    tertiary = WaterLiliesTertiary,
                    neutral = WaterLiliesBackground,
                    neutralVariant = WaterLiliesSurface
                )
            }
        }

        colorScheme == VaultColorScheme.IMPRESSION_SUNRISE -> {
            if (darkTheme) {
                generatedSchemeForMonet(
                    darkTheme = true,
                    primary = ImpressionSunrisePrimaryDark,
                    secondary = ImpressionSunriseSecondaryDark,
                    tertiary = ImpressionSunriseTertiaryDark,
                    neutral = ImpressionSunriseBackgroundDark,
                    neutralVariant = ImpressionSunriseSurfaceDark
                )
            } else {
                generatedSchemeForMonet(
                    darkTheme = false,
                    primary = ImpressionSunrisePrimary,
                    secondary = ImpressionSunriseSecondary,
                    tertiary = ImpressionSunriseTertiary,
                    neutral = ImpressionSunriseBackground,
                    neutralVariant = ImpressionSunriseSurface
                )
            }
        }

        colorScheme == VaultColorScheme.JAPANESE_BRIDGE -> {
            if (darkTheme) {
                generatedSchemeForMonet(
                    darkTheme = true,
                    primary = JapaneseBridgePrimaryDark,
                    secondary = JapaneseBridgeSecondaryDark,
                    tertiary = JapaneseBridgeTertiaryDark,
                    neutral = JapaneseBridgeBackgroundDark,
                    neutralVariant = JapaneseBridgeSurfaceDark
                )
            } else {
                generatedSchemeForMonet(
                    darkTheme = false,
                    primary = JapaneseBridgePrimary,
                    secondary = JapaneseBridgeSecondary,
                    tertiary = JapaneseBridgeTertiary,
                    neutral = JapaneseBridgeBackground,
                    neutralVariant = JapaneseBridgeSurface
                )
            }
        }

        colorScheme == VaultColorScheme.HAYSTACKS -> {
            if (darkTheme) {
                generatedSchemeForMonet(
                    darkTheme = true,
                    primary = HaystacksPrimaryDark,
                    secondary = HaystacksSecondaryDark,
                    tertiary = HaystacksTertiaryDark,
                    neutral = HaystacksBackgroundDark,
                    neutralVariant = HaystacksSurfaceDark
                )
            } else {
                generatedSchemeForMonet(
                    darkTheme = false,
                    primary = HaystacksPrimary,
                    secondary = HaystacksSecondary,
                    tertiary = HaystacksTertiary,
                    neutral = HaystacksBackground,
                    neutralVariant = HaystacksSurface
                )
            }
        }

        colorScheme == VaultColorScheme.ROUEN_CATHEDRAL -> {
            if (darkTheme) {
                generatedSchemeForMonet(
                    darkTheme = true,
                    primary = RouenCathedralPrimaryDark,
                    secondary = RouenCathedralSecondaryDark,
                    tertiary = RouenCathedralTertiaryDark,
                    neutral = RouenCathedralBackgroundDark,
                    neutralVariant = RouenCathedralSurfaceDark
                )
            } else {
                generatedSchemeForMonet(
                    darkTheme = false,
                    primary = RouenCathedralPrimary,
                    secondary = RouenCathedralSecondary,
                    tertiary = RouenCathedralTertiary,
                    neutral = RouenCathedralBackground,
                    neutralVariant = RouenCathedralSurface
                )
            }
        }

        colorScheme == VaultColorScheme.PARLIAMENT_FOG -> {
            if (darkTheme) {
                generatedSchemeForMonet(
                    darkTheme = true,
                    primary = ParliamentFogPrimaryDark,
                    secondary = ParliamentFogSecondaryDark,
                    tertiary = ParliamentFogTertiaryDark,
                    neutral = ParliamentFogBackgroundDark,
                    neutralVariant = ParliamentFogSurfaceDark
                )
            } else {
                generatedSchemeForMonet(
                    darkTheme = false,
                    primary = ParliamentFogPrimary,
                    secondary = ParliamentFogSecondary,
                    tertiary = ParliamentFogTertiary,
                    neutral = ParliamentFogBackground,
                    neutralVariant = ParliamentFogSurface
                )
            }
        }

        colorScheme == VaultColorScheme.CATPPUCCIN_LATTE -> {
            if (darkTheme) {
                generatedSchemeForCatppuccin(
                    darkTheme = true,
                    primary = CatLattePrimaryDark,
                    secondary = CatLatteSecondaryDark,
                    tertiary = CatLatteTertiaryDark,
                    neutral = CatLatteBackgroundDark,
                    neutralVariant = CatLatteSurfaceVariantDark
                )
            } else {
                generatedSchemeForCatppuccin(
                    darkTheme = false,
                    primary = CatLattePrimary,
                    secondary = CatLatteSecondary,
                    tertiary = CatLatteTertiary,
                    neutral = CatLatteBackground,
                    neutralVariant = CatLatteSurfaceVariant
                )
            }
        }

        colorScheme == VaultColorScheme.CATPPUCCIN_FRAPPE -> {
            if (darkTheme) {
                generatedSchemeForCatppuccin(
                    darkTheme = true,
                    primary = CatFrappePrimary,
                    secondary = CatFrappeSecondary,
                    tertiary = CatFrappeTertiary,
                    neutral = CatFrappeBackground,
                    neutralVariant = CatFrappeSurfaceVariant
                )
            } else {
                generatedSchemeForCatppuccin(
                    darkTheme = false,
                    primary = CatFrappePrimaryLight,
                    secondary = CatFrappeSecondaryLight,
                    tertiary = CatFrappeTertiaryLight,
                    neutral = CatFrappeBackgroundLight,
                    neutralVariant = CatFrappeSurfaceVariantLight
                )
            }
        }

        colorScheme == VaultColorScheme.CATPPUCCIN_MACCHIATO -> {
            if (darkTheme) {
                generatedSchemeForCatppuccin(
                    darkTheme = true,
                    primary = CatMacchiatoPrimary,
                    secondary = CatMacchiatoSecondary,
                    tertiary = CatMacchiatoTertiary,
                    neutral = CatMacchiatoBackground,
                    neutralVariant = CatMacchiatoSurfaceVariant
                )
            } else {
                generatedSchemeForCatppuccin(
                    darkTheme = false,
                    primary = CatMacchiatoPrimaryLight,
                    secondary = CatMacchiatoSecondaryLight,
                    tertiary = CatMacchiatoTertiaryLight,
                    neutral = CatMacchiatoBackgroundLight,
                    neutralVariant = CatMacchiatoSurfaceVariantLight
                )
            }
        }

        colorScheme == VaultColorScheme.CATPPUCCIN_MOCHA -> {
            if (darkTheme) {
                generatedSchemeForCatppuccin(
                    darkTheme = true,
                    primary = CatMochaPrimary,
                    secondary = CatMochaSecondary,
                    tertiary = CatMochaTertiary,
                    neutral = CatMochaBackground,
                    neutralVariant = CatMochaSurfaceVariant
                )
            } else {
                generatedSchemeForCatppuccin(
                    darkTheme = false,
                    primary = CatMochaPrimaryLight,
                    secondary = CatMochaSecondaryLight,
                    tertiary = CatMochaTertiaryLight,
                    neutral = CatMochaBackgroundLight,
                    neutralVariant = CatMochaSurfaceVariantLight
                )
            }
        }
        
        colorScheme == VaultColorScheme.CUSTOM -> generateCustomMaterialColorScheme(darkTheme, seeds)
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }
}

private fun generatedSchemeForMonet(darkTheme: Boolean, primary: Color, secondary: Color, tertiary: Color, neutral: Color, neutralVariant: Color) =
    generateCustomMaterialColorScheme(darkTheme, CustomColorSeeds(primary.toArgb().toLong(), secondary.toArgb().toLong(), tertiary.toArgb().toLong(), neutral.toArgb().toLong(), neutralVariant.toArgb().toLong()))
private fun generatedSchemeForCatppuccin(darkTheme: Boolean, primary: Color, secondary: Color, tertiary: Color, neutral: Color, neutralVariant: Color) =
    generatedSchemeForMonet(darkTheme, primary, secondary, tertiary, neutral, neutralVariant)
