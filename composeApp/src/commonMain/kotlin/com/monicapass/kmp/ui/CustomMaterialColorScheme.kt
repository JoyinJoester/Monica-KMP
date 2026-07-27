package com.monicapass.kmp.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.PaletteStyle
import com.materialkolor.dynamicColorScheme
import com.materialkolor.palettes.TonalPalette
import com.monicapass.kmp.domain.CustomColorSeeds

/**
 * Builds the same five-palette Material dynamic scheme used by Monica for Android.
 * Each stored seed owns its HCT tonal palette instead of being blended into one accent color.
 */
fun generateCustomMaterialColorScheme(
    darkTheme: Boolean,
    seeds: CustomColorSeeds,
): ColorScheme {
    val normalized = seeds.normalized()
    val primary = Color(normalized.primary)
    val secondary = Color(normalized.secondary)
    val tertiary = Color(normalized.tertiary)
    val generated = dynamicColorScheme(
        primary = primary,
        secondary = secondary,
        tertiary = tertiary,
        neutral = Color(normalized.neutral),
        neutralVariant = Color(normalized.neutralVariant),
        isDark = darkTheme,
        isAmoled = false,
        style = PaletteStyle.TonalSpot,
    )
    if (darkTheme) return generated

    // Monica for Android currently uses Material Components 1.11.0. Its light
    // on-container roles resolve at tone 10; newer Material utilities use tone 30.
    return generated.copy(
        onPrimaryContainer = primary.androidContainerForeground(),
        onSecondaryContainer = secondary.androidContainerForeground(),
        onTertiaryContainer = tertiary.androidContainerForeground(),
    )
}

private fun Color.androidContainerForeground(): Color =
    Color(TonalPalette.fromInt(toArgb()).tone(10))
