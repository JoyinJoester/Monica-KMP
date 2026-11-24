package com.monicapass.kmp.platform

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.lang.management.ManagementFactory
import javax.imageio.ImageIO
import kotlin.test.*

class PhotoPreviewPerformanceTest {
    @Test fun previewRetainsImportDimensionsPixelsAndTransparencyAfterSourceIsCleared() = runBlocking {
        val image = BufferedImage(128, 80, BufferedImage.TYPE_INT_ARGB)
        val rgba = IntArray(128 * 80) { i ->
            ((i % 256) shl 24) or ((i % 128) shl 16) or (((i / 128) * 3) shl 8) or 0x55
        }
        image.setRGB(0, 0, 128, 80, rgba, 0, 128)
        val png = PhotoImportProcessorTest.png(image)
        val jpeg = encodeImportedPhoto(assertNotNull(preparePhotoImport(png)), 80)
        val webp = org.jetbrains.skia.Image.makeFromEncoded(png).use { decoded ->
            assertNotNull(decoded.encodeToData(org.jetbrains.skia.EncodedImageFormat.WEBP, 90)).use { it.bytes }
        }
        for (bytes in listOf(png, jpeg, webp)) {
            val original = bytes.copyOf()
            val reference = assertNotNull(preparePhotoImport(bytes)).preview
            val note = assertNotNull(prepareNoteImagePreview(bytes))
            val attachment = assertNotNull(prepareAttachmentImagePreview(bytes))
            assertContentEquals(original, bytes)
            bytes.fill(0)
            System.gc()
            assertEquals(reference.width, note.width); assertEquals(reference.height, note.height)
            assertContentEquals(pixels(reference), pixels(note))
            assertContentEquals(pixels(reference), pixels(attachment))
            assertNull(prepareNoteImagePreview(original.copyOf(original.size - 4)))
            original.fill(0)
        }
    }

    @Test fun notePreviewKeepsItsOriginalFormatAndSourceBounds() = runBlocking {
        assertNull(prepareNoteImagePreview("not an image".encodeToByteArray()))
        assertFailsWith<IllegalArgumentException> { prepareNoteImagePreview(ByteArray(0)) }
        assertFailsWith<IllegalArgumentException> { prepareNoteImagePreview(ByteArray(PHOTO_MAX_BYTES + 1)) }
        assertFailsWith<IllegalArgumentException> { prepareNoteImagePreview(PhotoImportProcessorTest.fixture(32769, 1)) }
        val image = BufferedImage(16, 8, BufferedImage.TYPE_INT_RGB)
        try {
            for (format in listOf("gif", "bmp")) {
                val bytes = ByteArrayOutputStream().use { output ->
                    check(ImageIO.write(image, format, output)); output.toByteArray()
                }
                assertNull(prepareNoteImagePreview(bytes))
                assertNotNull(prepareAttachmentImagePreview(bytes))
                bytes.fill(0)
            }
        } finally { image.flush() }
    }

    @Test fun largePngPreviewAvoidsTheUnusedImportPixelCopy() = runBlocking {
        val bytes = PhotoImportProcessorTest.fixture(2048, 2048)
        val bean = ManagementFactory.getThreadMXBean() as com.sun.management.ThreadMXBean
        assertTrue(bean.isThreadAllocatedMemorySupported)
        bean.isThreadAllocatedMemoryEnabled = true
        // Warm both paths, then alternate their order to avoid charging first-use initialization to either.
        assertNotNull(preparePhotoImport(bytes)); assertNotNull(prepareNoteImagePreview(bytes))
        val old = mutableListOf<Measurement>(); val preview = mutableListOf<Measurement>()
        repeat(3) { round ->
            for (original in if (round % 2 == 0) listOf(true, false) else listOf(false, true)) {
                System.gc()
                val result = withContext(Dispatchers.Default) {
                    val thread = Thread.currentThread().id
                    val allocation = bean.getThreadAllocatedBytes(thread)
                    val started = System.nanoTime()
                    val bitmap = assertNotNull(if (original) preparePhotoImport(bytes)?.preview else prepareNoteImagePreview(bytes))
                    val elapsed = (System.nanoTime() - started) / 1_000_000
                    val allocated = bean.getThreadAllocatedBytes(thread) - allocation
                    assertEquals(2048, bitmap.width); assertEquals(2048, bitmap.height)
                    assertEquals(0xffff0000.toInt(), pixelsAtCenter(bitmap))
                    Measurement(allocated, elapsed)
                }
                (if (original) old else preview) += result
            }
        }
        println("[photo-preview-performance] pixels=4194304 original=$old preview=$preview")
        // Same bounded PNG decoder, with exactly one 4-byte-per-pixel import copy removed.
        // Allow initialization/counter noise; latency is recorded without a machine-dependent threshold.
        assertTrue(old.map { it.bytes }.sorted()[1] - preview.map { it.bytes }.sorted()[1] >= 12L * 1024 * 1024)
        bytes.fill(0)
    }

    private data class Measurement(val bytes: Long, val millis: Long)
    private fun pixels(bitmap: ImageBitmap) = IntArray(bitmap.width * bitmap.height).also { bitmap.readPixels(it) }
    private fun pixelsAtCenter(bitmap: ImageBitmap) = IntArray(1).also {
        bitmap.readPixels(it, bitmap.width / 2, bitmap.height / 2, 1, 1)
    }.single()
}
