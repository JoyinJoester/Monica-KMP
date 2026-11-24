package com.monicapass.kmp.platform

import java.io.ByteArrayOutputStream
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlinx.coroutines.*
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.junit.Test
import kotlin.test.*

class AttachmentPdfPreviewTest {
    @Test fun gifAndBitmapAttachmentsRenderFirstFrameWithoutChangingPhotoImportFormats() = runBlocking {
        val image = BufferedImage(80, 40, BufferedImage.TYPE_INT_RGB)
        image.createGraphics().let { drawing -> try { drawing.color = java.awt.Color.GREEN; drawing.fillRect(0, 0, 80, 40) } finally { drawing.dispose() } }
        try { listOf("gif", "bmp").forEach { format ->
            val bytes = ByteArrayOutputStream().use { output -> check(ImageIO.write(image, format, output)); output.toByteArray() }
            try {
                val bitmap = assertNotNull(prepareAttachmentImagePreview(bytes))
                assertEquals(80, bitmap.width); assertEquals(40, bitmap.height)
                assertTrue((pixel(bitmap) and 0xff00) > 0x8000)
                assertNull(preparePhotoImport(bytes))
                assertNull(prepareAttachmentImagePreview(bytes.copyOf(bytes.size - 1)))
            } finally { bytes.fill(0) }
        } } finally { image.flush() }
    }

    @Test fun realTwoPagePdfRendersDifferentPixelsAndClosesBeforeSourceIsCleared() = runBlocking {
        val bytes = twoPagePdf()
        val original = bytes.copyOf()
        val document = DesktopAttachmentPdfRenderer().open(bytes)
        try {
            assertEquals(2, document.pageCount)
            val red = document.render(0)
            val blue = document.render(1)
            assertTrue(red.width <= ATTACHMENT_PDF_MAX_DIMENSION && red.height <= ATTACHMENT_PDF_MAX_DIMENSION)
            assertTrue((pixel(red) and 0x00ff0000) > 0x00800000)
            assertTrue((pixel(blue) and 0x000000ff) > 0x00000080)
            assertContentEquals(original, bytes)
            assertFailsWith<IllegalArgumentException> { document.render(2) }
        } finally { document.close(); bytes.fill(0); original.fill(0) }
        assertFailsWith<IllegalStateException> { document.render(0) }
        document.close()
    }

    @Test fun malformedAndOversizedPdfAreRejected(): Unit = runBlocking {
        assertFails { DesktopAttachmentPdfRenderer().open("%PDF-1.7\nbroken".encodeToByteArray()) }
        assertFailsWith<IllegalArgumentException> { DesktopAttachmentPdfRenderer().open(ByteArray(ATTACHMENT_PREVIEW_MAX_BYTES + 1)) }
    }

    companion object {
        fun twoPagePdf(): ByteArray = PDDocument().use { pdf ->
            listOf(java.awt.Color.RED, java.awt.Color.BLUE).forEach { color ->
                val page = PDPage(PDRectangle(120f, 80f))
                pdf.addPage(page)
                PDPageContentStream(pdf, page).use { drawing ->
                    drawing.setNonStrokingColor(color)
                    drawing.addRect(0f, 0f, 120f, 80f)
                    drawing.fill()
                }
            }
            ByteArrayOutputStream().use { output -> pdf.save(output); output.toByteArray() }
        }

        private fun pixel(bitmap: androidx.compose.ui.graphics.ImageBitmap): Int =
            IntArray(1).also { bitmap.readPixels(it, bitmap.width / 2, bitmap.height / 2, 1, 1) }.single()
    }
}
