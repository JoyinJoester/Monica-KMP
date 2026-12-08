package com.monicapass.kmp.ui

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

/** Optional raster evidence from production composables, using synthetic test data only. */
@OptIn(ExperimentalTestApi::class)
internal fun SemanticsNodeInteraction.capturePageDesign(name: String) {
    val output = System.getProperty("monica.kmp.uiEvidenceDir") ?: return
    val file = File(output, "deep-pages/$name.png").apply { parentFile.mkdirs() }
    val bitmap = captureToImage()
    val pixels = IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }
    val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
    image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
    check(ImageIO.write(image, "png", file))
}
