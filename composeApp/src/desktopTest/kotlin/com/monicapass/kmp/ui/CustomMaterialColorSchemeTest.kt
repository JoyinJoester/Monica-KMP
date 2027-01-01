package com.monicapass.kmp.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.domain.PaletteStyle
import com.monicapass.kmp.domain.PaletteTuning
import com.monicapass.kmp.presentation.VaultColorScheme
import com.monicapass.kmp.ui.theme.monicaPalette
import com.monicapass.kmp.ui.theme.tunePalette
import kotlin.test.assertNotEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.test.Test
import kotlin.test.assertEquals

class CustomMaterialColorSchemeTest {
    @Test fun monetCanvasAndAccentsMatchAndroidDayAndNight() {
        fun check(preset: VaultColorScheme, day: String, night: String) {
            for ((dark, reference) in listOf(false to day, true to night)) {
                val colors = monicaPalette(dark, preset, CustomColorSeeds())
                val roles = listOf(colors.primary, colors.secondary, colors.tertiary, colors.surfaceContainerHighest, colors.background)
                assertEquals(reference, roles.joinToString(" ") { "%06X".format(it.toArgb() and 0xFFFFFF) }, "$preset dark=$dark")
                assertEquals(colors.background, colors.surface)
            }
        }
        check(VaultColorScheme.WATER_LILIES, "3B6569 55624D 824E6A CDDDDA E4F4F1", "A3CED2 BCCBB1 F4B4D4 223E3B 011E1B")
        check(VaultColorScheme.IMPRESSION_SUNRISE, "914B34 486174 7A5829 D2DBE9 E9F1FF", "FFB59E B0CAE0 EDBE86 293B4E 071B2D")
        check(VaultColorScheme.JAPANESE_BRIDGE, "4C6635 29685D 765932 D6DDC4 EDF4DA", "B2D095 93D3C5 E6C090 323D1F 131D04")
        check(VaultColorScheme.HAYSTACKS, "7D5719 87503E 6C5771 EAD7C1 FFEEDB", "F1BE76 FDB69E D8BEDC 47361C 251702")
        check(VaultColorScheme.ROUEN_CATHEDRAL, "7F5064 645A70 77583C EBD4DB FFECF1", "F1B6CD CFC1DB E8BF9D 4A323C 27131C")
        check(VaultColorScheme.PARLIAMENT_FOG, "685682 446272 805445 E0D6E9 F7EDFF", "D3BDF0 ABCBDD F3B9A8 3E354E 1D152D")
    }

    @Test fun tuningPreservesReadableTextAndBlackOledAtBothContrastLimits() {
        fun readable(ink: Color, fill: Color): Boolean {
            val a = ink.luminance() + .05f
            val b = fill.luminance() + .05f
            return maxOf(a, b) / minOf(a, b) >= 4.48f
        }
        for (preset in VaultColorScheme.entries) for ((dark, oled) in listOf(false to false, true to false, true to true)) {
            val base = monicaPalette(dark, preset, CustomColorSeeds(), oled)
            assertSame(base, tunePalette(base, PaletteTuning.Default))
            for (level in listOf(-100, 100)) {
                val colors = tunePalette(base, PaletteTuning(PaletteStyle.VIVID, level, true, 0xFFED9529.toInt()))
                for (fill in listOf(colors.surface, colors.surfaceContainerLow, colors.surfaceContainerHighest)) {
                    assertTrue(readable(colors.onSurface, fill), "$preset $level onSurface")
                    assertTrue(readable(colors.onSurfaceVariant, fill), "$preset $level onSurfaceVariant")
                }
                assertTrue(readable(colors.onPrimary, colors.primary), "$preset $level onPrimary")
                if (oled) {
                    assertEquals(Color.Black, colors.background)
                    assertNotEquals(colors.background, colors.surfaceContainerLow)
                }
                assertEquals(base.error, colors.error)
            }
        }
    }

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
