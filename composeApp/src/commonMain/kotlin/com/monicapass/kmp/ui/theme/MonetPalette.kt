package com.monicapass.kmp.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.materialkolor.hct.Hct
import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.ui.generateCustomMaterialColorScheme
import com.monicapass.kmp.presentation.VaultColorScheme as Preset

/** Pigments are shared between day and night; the last seed gives the painting its canvas hue. */
internal enum class MonetPalette(
    val preset: Preset,
    private val primary: Long,
    private val secondary: Long,
    private val tertiary: Long,
    private val canvas: Long,
) {
    WaterLilies(Preset.WATER_LILIES, 0xFF527C80, 0xFF717F68, 0xFFA9718E, 0xFF708D89),
    Sunrise(Preset.IMPRESSION_SUNRISE, 0xFFB6684F, 0xFF60798D, 0xFFB48B57, 0xFF74869C),
    Bridge(Preset.JAPANESE_BRIDGE, 0xFF617C49, 0xFF468478, 0xFFA08055, 0xFF83906B),
    Haystacks(Preset.HAYSTACKS, 0xFFA27737, 0xFFA36854, 0xFF8A748F, 0xFFAA9271),
    Cathedral(Preset.ROUEN_CATHEDRAL, 0xFFA37085, 0xFF81768D, 0xFFAA8667, 0xFFA2838E),
    Parliament(Preset.PARLIAMENT_FOG, 0xFF806D9B, 0xFF648393, 0xFFB78474, 0xFF8C819E);

    private val light by lazy { build(dark = false, oled = false) }
    private val night by lazy { build(dark = true, oled = false) }
    private val black by lazy { build(dark = true, oled = true) }

    fun colors(dark: Boolean, oled: Boolean): ColorScheme = when {
        !dark -> light
        oled -> black
        else -> night
    }

    private fun build(dark: Boolean, oled: Boolean): ColorScheme {
        val pigment = Hct.fromInt(canvas.toInt())
        // Pale surfaces take less pigment; shadows can carry more without looking saturated.
        val chroma = pigment.chroma * if (dark) 1.0 else 0.62
        fun paperArgb(tone: Int) = Hct.from(pigment.hue, chroma, tone.toDouble()).toInt()
        fun tone(value: Int) = Color(paperArgb(value))
        val neutral = paperArgb(50).toLong() and 0xFFFFFFFFL
        val base = generateCustomMaterialColorScheme(dark, CustomColorSeeds(primary, secondary, tertiary, neutral, canvas))
        if (oled) return base.withPureBlackSurfaces(::tone)
        val background = tone(if (dark) 9 else 95)
        val low = if (dark) 14 else 92
        return base.copy(
            background = background,
            surface = background,
            surfaceDim = if (dark) background else tone(87),
            surfaceBright = if (dark) tone(29) else tone(98),
            surfaceContainerLowest = tone(if (dark) 5 else 99),
            surfaceContainerLow = tone(low),
            surfaceContainer = tone(if (dark) 17 else 90),
            surfaceContainerHigh = tone(if (dark) 20 else 88),
            surfaceContainerHighest = tone(if (dark) 24 else 87),
        )
    }

    companion object {
        fun forPreset(preset: Preset): MonetPalette? = entries.firstOrNull { it.preset == preset }
    }
}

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
