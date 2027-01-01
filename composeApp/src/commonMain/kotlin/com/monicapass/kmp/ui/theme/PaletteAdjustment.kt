package com.monicapass.kmp.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.materialkolor.hct.Hct
import com.monicapass.kmp.domain.PaletteStyle
import com.monicapass.kmp.domain.PaletteTuning

/** Adjust resolved roles, so wallpaper, custom seeds and authored presets all retain their surface hierarchy. */
internal fun tunePalette(base: ColorScheme, tuning: PaletteTuning): ColorScheme {
    if (tuning == PaletteTuning.Default) return base
    val level = tuning.contrast.coerceIn(-100, 100) / 100.0
    val paper = Hct.fromInt(base.surface.toArgb()).tone
    val direction = if (paper < 50) 1 else -1
    val primarySeed = tuning.primary?.let { Hct.fromInt(it) }

    fun pigment(color: Color, delta: Double = 0.0, primary: Boolean = false): Color {
        if (delta == 0.0 && tuning.style == PaletteStyle.ORIGINAL && !tuning.invert && !(primary && primarySeed != null)) return color
        val original = Hct.fromInt(color.toArgb())
        val seed = if (primary && primarySeed != null && original.chroma > 3) primarySeed else original
        val hue = if (tuning.invert) Hct.fromInt(seed.toInt() xor 0x00FFFFFF).hue else seed.hue
        val chroma = when (tuning.style) {
            PaletteStyle.ORIGINAL -> seed.chroma
            PaletteStyle.SOFT -> seed.chroma * .52
            PaletteStyle.VIVID -> seed.chroma * 1.55
            PaletteStyle.MONO -> 0.0
        }
        return Color(Hct.from(hue, chroma, (original.tone + delta).coerceIn(0.0, 100.0)).toInt())
    }
    fun layer(color: Color): Color {
        val distance = Hct.fromInt(color.toArgb()).tone - paper
        return pigment(color, distance * .38 * level)
    }
    val bg = pigment(base.background)
    val surface = pigment(base.surface)
    val low = layer(base.surfaceContainerLow)
    val mid = layer(base.surfaceContainer)
    val high = layer(base.surfaceContainerHigh)
    val highest = layer(base.surfaceContainerHighest)
    val lowest = layer(base.surfaceContainerLowest)
    val variant = layer(base.surfaceVariant)
    val surfaces = listOf(surface, low, mid, high, highest, lowest)
    val minimum = (4.5 + 2.5 * level.coerceAtLeast(0.0)).toFloat()
    fun ink(color: Color, fills: List<Color>, primary: Boolean = false): Color {
        val brighter = color.luminance() > fills.first().luminance()
        val initial = pigment(color, (if (brighter) 1 else -1) * level * 16, primary)
        return readableOn(initial, fills, minimum)
    }
    fun accent(color: Color, primary: Boolean = false) =
        readableOn(pigment(color, direction * level * 12, primary), listOf(surface), 4.5f)
    val primary = accent(base.primary, true)
    val secondary = accent(base.secondary)
    val tertiary = accent(base.tertiary)
    val primaryContainer = if (primarySeed == null) layer(base.primaryContainer) else pigment(base.primaryContainer, primary = true)
    val secondaryContainer = layer(base.secondaryContainer)
    val tertiaryContainer = layer(base.tertiaryContainer)
    val inverseSurface = pigment(base.inverseSurface)
    val primaryFixed = pigment(base.primaryFixed, primary = true)
    val primaryFixedDim = pigment(base.primaryFixedDim, primary = true)
    val secondaryFixed = pigment(base.secondaryFixed)
    val secondaryFixedDim = pigment(base.secondaryFixedDim)
    val tertiaryFixed = pigment(base.tertiaryFixed)
    val tertiaryFixedDim = pigment(base.tertiaryFixedDim)
    return base.copy(
        primary = primary, onPrimary = ink(base.onPrimary, listOf(primary), true), surfaceTint = primary,
        primaryContainer = primaryContainer, onPrimaryContainer = ink(base.onPrimaryContainer, listOf(primaryContainer), true),
        secondary = secondary, onSecondary = ink(base.onSecondary, listOf(secondary)),
        secondaryContainer = secondaryContainer, onSecondaryContainer = ink(base.onSecondaryContainer, listOf(secondaryContainer)),
        tertiary = tertiary, onTertiary = ink(base.onTertiary, listOf(tertiary)),
        tertiaryContainer = tertiaryContainer, onTertiaryContainer = ink(base.onTertiaryContainer, listOf(tertiaryContainer)),
        background = bg, onBackground = ink(base.onBackground, listOf(bg)),
        surface = surface, onSurface = ink(base.onSurface, surfaces),
        surfaceContainer = mid, surfaceContainerLow = low, surfaceContainerHigh = high,
        surfaceContainerLowest = lowest, surfaceContainerHighest = highest,
        surfaceBright = layer(base.surfaceBright), surfaceDim = layer(base.surfaceDim),
        surfaceVariant = variant, onSurfaceVariant = ink(base.onSurfaceVariant, surfaces + variant),
        outline = pigment(base.outline, direction * level * 10), outlineVariant = layer(base.outlineVariant),
        inverseSurface = inverseSurface, inverseOnSurface = ink(base.inverseOnSurface, listOf(inverseSurface)),
        inversePrimary = ink(base.inversePrimary, listOf(inverseSurface), true),
        primaryFixed = primaryFixed, primaryFixedDim = primaryFixedDim, onPrimaryFixed = ink(base.onPrimaryFixed, listOf(primaryFixed, primaryFixedDim), true),
        onPrimaryFixedVariant = ink(base.onPrimaryFixedVariant, listOf(primaryFixed, primaryFixedDim), true),
        secondaryFixed = secondaryFixed, secondaryFixedDim = secondaryFixedDim, onSecondaryFixed = ink(base.onSecondaryFixed, listOf(secondaryFixed, secondaryFixedDim)),
        onSecondaryFixedVariant = ink(base.onSecondaryFixedVariant, listOf(secondaryFixed, secondaryFixedDim)),
        tertiaryFixed = tertiaryFixed, tertiaryFixedDim = tertiaryFixedDim, onTertiaryFixed = ink(base.onTertiaryFixed, listOf(tertiaryFixed, tertiaryFixedDim)),
        onTertiaryFixedVariant = ink(base.onTertiaryFixedVariant, listOf(tertiaryFixed, tertiaryFixedDim)),
        // Error roles, security indicators and scrims retain their meaning even in monochrome.
    )
}

private fun readableOn(ink: Color, fills: List<Color>, minimum: Float): Color {
    val backgrounds = fills.map { it.luminance() }
    fun contrast(c: Color): Float {
        val luminance = c.luminance()
        return backgrounds.minOf { (maxOf(luminance, it) + .05f) / (minOf(luminance, it) + .05f) }
    }
    if (contrast(ink) >= minimum) return ink
    val end = if (contrast(Color.Black) >= contrast(Color.White)) Color.Black else Color.White
    if (contrast(end) <= minimum) return end
    var lo = 0f
    var hi = 1f
    repeat(9) {
        val mid = (lo + hi) / 2
        if (contrast(lerp(ink, end, mid)) >= minimum) hi = mid else lo = mid
    }
    return lerp(ink, end, hi)
}
