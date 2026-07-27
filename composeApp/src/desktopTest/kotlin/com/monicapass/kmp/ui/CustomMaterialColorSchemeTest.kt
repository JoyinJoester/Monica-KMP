package com.monicapass.kmp.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.toArgb
import com.monicapass.kmp.domain.CustomColorSeeds
import kotlin.test.Test
import kotlin.test.assertEquals

class CustomMaterialColorSchemeTest {
    @Test
    fun defaultSeedsMatchAndroidMaterialColorUtilitiesLightRoles() {
        val scheme = generateCustomMaterialColorScheme(darkTheme = false, seeds = CustomColorSeeds())

        assertEquals(
            listOf(
                0xFF6650A4u, 0xFFFFFFFFu, 0xFFE8DDFFu, 0xFF21005Du,
                0xFF625B71u, 0xFFFFFFFFu, 0xFFE8DEF9u, 0xFF1E192Bu,
                0xFF7D5260u, 0xFFFFFFFFu, 0xFFFFD9E3u, 0xFF31111Du,
                0xFFFDF8FFu, 0xFF1C1B22u, 0xFFFDF8FFu, 0xFF1C1B22u,
                0xFFE8DEF9u, 0xFF4A4358u, 0xFF7B738Au, 0xFFCCC2DCu,
                0xFFF7F1FCu, 0xFFF1ECF7u, 0xFFECE6F1u, 0xFFE6E0EBu,
            ),
            scheme.androidReferenceRoles(),
        )
    }

    @Test
    fun defaultSeedsMatchAndroidMaterialColorUtilitiesDarkRoles() {
        val scheme = generateCustomMaterialColorScheme(darkTheme = true, seeds = CustomColorSeeds())

        assertEquals(
            listOf(
                0xFFCFBDFFu, 0xFF371F72u, 0xFF4E388Au, 0xFFE8DDFFu,
                0xFFCCC2DCu, 0xFF332D41u, 0xFF4A4358u, 0xFFE8DEF9u,
                0xFFEEB8C8u, 0xFF492532u, 0xFF633B48u, 0xFFFFD9E3u,
                0xFF14121Au, 0xFFE6E0EBu, 0xFF14121Au, 0xFFE6E0EBu,
                0xFF4A4358u, 0xFFCCC2DCu, 0xFF958DA5u, 0xFF4A4358u,
                0xFF1C1B22u, 0xFF201F26u, 0xFF2B2931u, 0xFF36343Cu,
            ),
            scheme.androidReferenceRoles(),
        )
    }

    @Test
    fun seedAlphaIsNormalizedBeforePaletteGeneration() {
        val translucent = CustomColorSeeds(primary = 0x006650A4L)
        val scheme = generateCustomMaterialColorScheme(darkTheme = false, seeds = translucent)

        assertEquals(0xFF6650A4u, scheme.primary.toArgb().toUInt())
    }

    @Test
    fun fiveIndependentOceanSeedsMatchAndroidReferenceRoles() {
        val seeds = CustomColorSeeds(
            primary = 0xFF1565C0L,
            secondary = 0xFF0277BDL,
            tertiary = 0xFF26C6DAL,
            neutral = 0xFF4F616EL,
            neutralVariant = 0xFF4A6376L,
        )
        val light = generateCustomMaterialColorScheme(darkTheme = false, seeds = seeds)
        val dark = generateCustomMaterialColorScheme(darkTheme = true, seeds = seeds)

        assertEquals(
            listOf(
                0xFF005DB7u,
                0xFF001B3Du,
                0xFF00629Eu,
                0xFF001D34u,
                0xFF006874u,
                0xFF001F24u,
                0xFFF6FAFFu,
                0xFFCBE6FCu,
            ),
            listOf(
                light.primary,
                light.onPrimaryContainer,
                light.secondary,
                light.onSecondaryContainer,
                light.tertiary,
                light.onTertiaryContainer,
                light.background,
                light.surfaceVariant,
            ).map { it.toArgb().toUInt() },
        )
        assertEquals(
            listOf(
                0xFFA9C7FFu,
                0xFF99CBFFu,
                0xFF45D8EDu,
                0xFF031520u,
                0xFF304A5Cu,
            ),
            listOf(dark.primary, dark.secondary, dark.tertiary, dark.background, dark.surfaceVariant)
                .map { it.toArgb().toUInt() },
        )
    }
}

private fun ColorScheme.androidReferenceRoles(): List<UInt> = listOf(
    primary,
    onPrimary,
    primaryContainer,
    onPrimaryContainer,
    secondary,
    onSecondary,
    secondaryContainer,
    onSecondaryContainer,
    tertiary,
    onTertiary,
    tertiaryContainer,
    onTertiaryContainer,
    background,
    onBackground,
    surface,
    onSurface,
    surfaceVariant,
    onSurfaceVariant,
    outline,
    outlineVariant,
    surfaceContainerLow,
    surfaceContainer,
    surfaceContainerHigh,
    surfaceContainerHighest,
).map { it.toArgb().toUInt() }
