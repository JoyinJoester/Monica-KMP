package com.monicapass.kmp.platform

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.monicapass.kmp.domain.VaultBoardingPassBarcode

internal data class BoardingPassRaster(val width: Int, val height: Int, val pixels: IntArray,
    val moduleScale: Int, val rotated: Boolean)

/** Shared Android/Desktop raster: the original writer margin plus four explicit quiet modules. */
internal fun renderBoardingPassBarcodeRaster(code: VaultBoardingPassBarcode, width: Int, height: Int,
    rotateToFit: Boolean): BoardingPassRaster? {
    if (width <= 0 || height <= 0 || width.toLong() * height > 16_777_216L ||
        !ScannedBarcode(code.rawValue, code.format).isSupportedBoardingPass()) return null
    return try {
        val matrix = MultiFormatWriter().encode(code.rawValue, BarcodeFormat.valueOf(code.format), 0, 0,
            mapOf(EncodeHintType.MARGIN to 4, EncodeHintType.CHARACTER_SET to "ISO-8859-1"))
        val quiet = 4
        val rotate = rotateToFit && height > width && matrix.width > matrix.height * 2
        val availableWidth = if (rotate) height else width
        val availableHeight = if (rotate) width else height
        val scale = minOf(availableWidth / (matrix.width + quiet * 2), availableHeight / (matrix.height + quiet * 2))
        if (scale < 1) return null
        val w = (matrix.width + quiet * 2) * scale
        val h = (matrix.height + quiet * 2) * scale
        val pixels = IntArray(w * h) { index ->
            val x = index % w / scale - quiet
            val y = index / w / scale - quiet
            if (x in 0 until matrix.width && y in 0 until matrix.height && matrix[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        if (!rotate) BoardingPassRaster(w, h, pixels, scale, false)
        else {
            val rotated = IntArray(pixels.size) { index ->
                val x = index % h
                val y = index / h
                pixels[(h - 1 - x) * w + y]
            }
            pixels.fill(0)
            BoardingPassRaster(h, w, rotated, scale, true)
        }
    } catch (_: Exception) { null }
}
