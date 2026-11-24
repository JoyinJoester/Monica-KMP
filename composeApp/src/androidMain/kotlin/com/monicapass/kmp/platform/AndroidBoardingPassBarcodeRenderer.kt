package com.monicapass.kmp.platform

import android.graphics.Bitmap
import com.monicapass.kmp.domain.VaultBoardingPassBarcode
import java.io.ByteArrayOutputStream

internal actual fun renderBoardingPassBarcodePng(code: VaultBoardingPassBarcode, width: Int, height: Int, rotateToFit: Boolean): ByteArray? {
    val raster = renderBoardingPassBarcodeRaster(code, width, height, rotateToFit) ?: return null
    return try {
        val bitmap = Bitmap.createBitmap(raster.pixels, raster.width, raster.height, Bitmap.Config.ARGB_8888)
        try { ByteArrayOutputStream().use { output ->
            if (bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) output.toByteArray() else null
        } } finally { bitmap.recycle() }
    } catch (_: Exception) { null }
    finally { raster.pixels.fill(0) }
}
