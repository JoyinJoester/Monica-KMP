package com.monicapass.kmp.ui.settings

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal data class HsvColor(
    val hue: Float,
    val saturation: Float,
    val value: Float,
)

internal fun argbToHsv(argb: Long): HsvColor {
    val red = ((argb shr 16) and 0xFF).toFloat() / 255f
    val green = ((argb shr 8) and 0xFF).toFloat() / 255f
    val blue = (argb and 0xFF).toFloat() / 255f
    val maximum = max(red, max(green, blue))
    val minimum = min(red, min(green, blue))
    val delta = maximum - minimum

    var hue = when {
        delta == 0f -> 0f
        maximum == red -> 60f * (((green - blue) / delta) % 6f)
        maximum == green -> 60f * (((blue - red) / delta) + 2f)
        else -> 60f * (((red - green) / delta) + 4f)
    }
    if (hue < 0f) hue += 360f

    return HsvColor(
        hue = hue,
        saturation = if (maximum == 0f) 0f else delta / maximum,
        value = maximum,
    )
}

internal fun hsvToArgb(hue: Float, saturation: Float, value: Float): Long {
    val normalizedHue = ((hue % 360f) + 360f) % 360f
    val normalizedSaturation = saturation.coerceIn(0f, 1f)
    val normalizedValue = value.coerceIn(0f, 1f)
    val chroma = normalizedValue * normalizedSaturation
    val hueSection = normalizedHue / 60f
    val secondary = chroma * (1f - abs((hueSection % 2f) - 1f))
    val offset = normalizedValue - chroma
    val (redBase, greenBase, blueBase) = when (hueSection.toInt()) {
        0 -> Triple(chroma, secondary, 0f)
        1 -> Triple(secondary, chroma, 0f)
        2 -> Triple(0f, chroma, secondary)
        3 -> Triple(0f, secondary, chroma)
        4 -> Triple(secondary, 0f, chroma)
        else -> Triple(chroma, 0f, secondary)
    }
    val red = ((redBase + offset) * 255f).roundToInt().coerceIn(0, 255)
    val green = ((greenBase + offset) * 255f).roundToInt().coerceIn(0, 255)
    val blue = ((blueBase + offset) * 255f).roundToInt().coerceIn(0, 255)
    return 0xFF000000L or (red.toLong() shl 16) or (green.toLong() shl 8) or blue.toLong()
}

internal fun formatRgbHex(argb: Long): String =
    "#" + (argb and 0xFFFFFFL).toString(16).uppercase().padStart(6, '0')

internal fun parseRgbHexOrNull(text: String): Long? {
    val normalized = text.trim().removePrefix("#")
    if (normalized.length != 6 || normalized.any { !it.isDigit() && it.uppercaseChar() !in 'A'..'F' }) {
        return null
    }
    return normalized.toLongOrNull(16)?.let { 0xFF000000L or it }
}

internal fun normalizeHexInput(input: String): String {
    val digits = input.uppercase().filter { it.isDigit() || it in 'A'..'F' }.take(6)
    return "#$digits"
}
