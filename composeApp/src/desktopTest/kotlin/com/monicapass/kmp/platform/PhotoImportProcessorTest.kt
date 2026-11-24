package com.monicapass.kmp.platform

import com.monicapass.kmp.domain.VaultCardCropGeometry
import kotlinx.coroutines.runBlocking
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.*

class PhotoImportProcessorTest {
    @Test fun largeSourceIsDownsampledAndEveryQualityProducesRealBoundedJpeg() = runBlocking {
        val source = fixture(4096, 1024)
        val photo = assertNotNull(preparePhotoImport(source))
        assertEquals(2048, photo.width); assertEquals(512, photo.height)
        assertEquals(source.size.toLong(), photo.originalSizeBytes)
        for (quality in 40..100 step 5) {
            val encoded = encodeImportedPhoto(photo, quality)
            assertEquals(255, encoded[0].toInt() and 255); assertEquals(216, encoded[1].toInt() and 255)
            val decoded = assertNotNull(ImageIO.read(encoded.inputStream()))
            assertEquals(2048, decoded.width); assertEquals(512, decoded.height)
            assertTrue((decoded.getRGB(100, 100) and 0xff0000) > 0x800000)
            decoded.flush()
        }
    }

    @Test fun cropRotationAndMirrorsRetainTheSelectedPixels() = runBlocking {
        val image = BufferedImage(3, 2, BufferedImage.TYPE_INT_ARGB)
        val pixels = intArrayOf(0xff110000.toInt(), 0xff220000.toInt(), 0xff330000.toInt(),
            0xff440000.toInt(), 0xff550000.toInt(), 0xff660000.toInt())
        image.setRGB(0, 0, 3, 2, pixels, 0, 3)
        val photo = assertNotNull(preparePhotoImport(png(image)))
        val rotated = cropPhotoPixels(photo, VaultCardCropGeometry(0f, 0f, 2f, 3f, 1))
        assertContentEquals(intArrayOf(pixels[3], pixels[0], pixels[4], pixels[1], pixels[5], pixels[2]), rotated.first)
        val mirrored = cropPhotoPixels(photo, VaultCardCropGeometry(0f, 0f, 3f, 2f, flipHorizontal = true))
        assertContentEquals(intArrayOf(pixels[2], pixels[1], pixels[0], pixels[5], pixels[4], pixels[3]), mirrored.first)
        val crop = VaultCardCropGeometry(1f, 0f, 2f, 2f)
        assertContentEquals(intArrayOf(pixels[1], pixels[2], pixels[4], pixels[5]), cropPhotoPixels(photo, crop).first)
        val encoded = ImageIO.read(encodeImportedPhoto(photo, 80, crop).inputStream())
        assertEquals(2, encoded.width); assertEquals(2, encoded.height)
    }

    @Test fun malformedHugeAndOutOfBoundsInputsFailBeforeCreatingAttachments(): Unit = runBlocking {
        assertNull(preparePhotoImport("not an image".encodeToByteArray()))
        assertFailsWith<IllegalArgumentException> { preparePhotoImport(ByteArray(0)) }
        assertFailsWith<IllegalArgumentException> { preparePhotoImport(fixture(32769, 1)) }
        val photo = assertNotNull(preparePhotoImport(fixture()))
        assertFailsWith<IllegalArgumentException> { encodeImportedPhoto(photo, 81) }
        assertFailsWith<IllegalArgumentException> { encodeImportedPhoto(photo, 80, VaultCardCropGeometry(-1f, 0f, 1f, 1f)) }
    }

    @Test fun transparentPixelsUseWhiteJpegBackgroundOnBothPlatforms() = runBlocking {
        val image = BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB)
        val photo = assertNotNull(preparePhotoImport(png(image)))
        val jpeg = ImageIO.read(encodeImportedPhoto(photo, 100).inputStream())
        assertEquals(0xffffff, jpeg.getRGB(4, 4) and 0xffffff)
    }

    @Test fun webpUsesBoundedSkiaFallbackAndCanBeImportedAsJpeg() = runBlocking {
        val webp = org.jetbrains.skia.Image.makeFromEncoded(fixture(4096, 512)).use { image ->
            assertNotNull(image.encodeToData(org.jetbrains.skia.EncodedImageFormat.WEBP, 90)).use { it.bytes }
        }
        val photo = assertNotNull(preparePhotoImport(webp))
        assertEquals(2048, photo.width); assertEquals(256, photo.height)
        val jpeg = ImageIO.read(encodeImportedPhoto(photo, 80).inputStream())
        assertEquals(2048, jpeg.width)
        assertTrue((jpeg.getRGB(100, 100) and 0xff0000) > 0x800000)
    }

    @Test fun truncatedPngJpegAndWebpNeverBecomePartiallyDecodedPhotos() = runBlocking {
        val png = fixture()
        val jpeg = encodeImportedPhoto(assertNotNull(preparePhotoImport(png)), 80)
        val webp = org.jetbrains.skia.Image.makeFromEncoded(png).use { image ->
            assertNotNull(image.encodeToData(org.jetbrains.skia.EncodedImageFormat.WEBP, 80)).use { it.bytes }
        }
        for (source in listOf(png, jpeg, webp)) {
            assertTrue(hasCompletePhotoContainer(source))
            assertNull(preparePhotoImport(source.copyOf(source.size - 4)))
            assertNull(preparePhotoImport(source.copyOf(source.size / 2)))
        }
    }

    companion object {
        fun fixture(width: Int = 128, height: Int = 80): ByteArray {
            val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
            image.createGraphics().let { g -> try { g.color = java.awt.Color.RED; g.fillRect(0, 0, width, height) } finally { g.dispose() } }
            return png(image)
        }
        fun png(image: BufferedImage): ByteArray = ByteArrayOutputStream().use { ImageIO.write(image, "png", it); image.flush(); it.toByteArray() }
    }
}
