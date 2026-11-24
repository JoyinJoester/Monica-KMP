package com.monicapass.kmp.platform

import com.monicapass.kmp.domain.VaultBoardingPassBarcode
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

internal actual fun renderBoardingPassBarcodePng(code: VaultBoardingPassBarcode, width: Int, height: Int, rotateToFit: Boolean): ByteArray? {
    val raster = renderBoardingPassBarcodeRaster(code, width, height, rotateToFit) ?: return null
    return try {
        val image = BufferedImage(raster.width, raster.height, BufferedImage.TYPE_INT_RGB)
        try {
            image.setRGB(0, 0, raster.width, raster.height, raster.pixels, 0, raster.width)
            ByteArrayOutputStream().use { output -> if (ImageIO.write(image, "png", output)) output.toByteArray() else null }
        } finally { image.flush() }
    } catch (_: Exception) { null }
    finally { raster.pixels.fill(0) }
}
