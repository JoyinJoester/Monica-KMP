package com.monicapass.kmp.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.pdfbox.Loader
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.rendering.ImageType
import org.apache.pdfbox.rendering.PDFRenderer

@Composable
internal actual fun rememberAttachmentPdfRenderer(): AttachmentPdfRenderer = remember { DesktopAttachmentPdfRenderer() }

internal class DesktopAttachmentPdfRenderer : AttachmentPdfRenderer {
    override suspend fun open(bytes: ByteArray): AttachmentPdfDocument {
        require(bytes.size in 1..ATTACHMENT_PREVIEW_MAX_BYTES)
        var document: PDDocument? = null
        try {
            return withContext(Dispatchers.Default) {
                currentCoroutineContext().ensureActive()
                val pdf = Loader.loadPDF(bytes).also { document = it }
                require(pdf.numberOfPages > 0)
                currentCoroutineContext().ensureActive()
                DesktopPdfDocument(pdf)
            }
        } catch (failure: Throwable) {
            withContext(NonCancellable + Dispatchers.IO) { document?.close() }
            throw failure
        }
    }
}

private class DesktopPdfDocument(private val document: PDDocument) : AttachmentPdfDocument {
    private val mutex = Mutex()
    private var closed = false
    override val pageCount: Int = document.numberOfPages

    override suspend fun render(page: Int): ImageBitmap = withContext(Dispatchers.Default) { mutex.withLock {
        check(!closed)
        require(page in 0 until pageCount)
        currentCoroutineContext().ensureActive()
        val bounds = document.getPage(page).cropBox
        require(bounds.width.isFinite() && bounds.height.isFinite() && bounds.width > 0 && bounds.height > 0)
        val scale = minOf(2f, ATTACHMENT_PDF_MAX_DIMENSION.toFloat() / maxOf(bounds.width, bounds.height))
        val renderer = PDFRenderer(document).apply { isSubsamplingAllowed = true }
        val bitmap = renderer.renderImage(page, scale, ImageType.RGB)
        try {
            currentCoroutineContext().ensureActive()
            bitmap.toComposeImageBitmap()
        } finally { bitmap.flush() }
    } }

    override suspend fun close() = withContext(NonCancellable + Dispatchers.IO) { mutex.withLock {
        if (!closed) { closed = true; document.close() }
    } }
}
