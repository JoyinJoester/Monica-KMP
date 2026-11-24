package com.monicapass.kmp.platform

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal actual fun rememberAttachmentPdfRenderer(): AttachmentPdfRenderer {
    val context = LocalContext.current.applicationContext
    return remember(context) { AndroidAttachmentPdfRenderer(File(context.cacheDir, "internal-pdf-preview")) }
}

internal class AndroidAttachmentPdfRenderer(private val directory: File) : AttachmentPdfRenderer {
    override suspend fun open(bytes: ByteArray): AttachmentPdfDocument {
        require(bytes.size in 1..ATTACHMENT_PREVIEW_MAX_BYTES)
        var file: File? = null
        var descriptor: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        var document: AndroidPdfDocument? = null
        try {
            return withContext(Dispatchers.IO) { preparationMutex.withLock {
                check(directory.isDirectory || directory.mkdirs())
                // Successful opens unlink immediately; leftovers can only be interrupted preparations.
                directory.listFiles()?.filter { it.isFile && it.name.matches(Regex("page-[-0-9]+\\.pdf")) }
                    ?.forEach { check(it.delete()) { "Unable to remove interrupted PDF preview" } }
                file = File.createTempFile("page-", ".pdf", directory)
                file!!.outputStream().use { output ->
                    var offset = 0
                    while (offset < bytes.size) {
                        currentCoroutineContext().ensureActive()
                        val count = minOf(64 * 1024, bytes.size - offset)
                        output.write(bytes, offset, count)
                        offset += count
                    }
                }
                currentCoroutineContext().ensureActive()
                descriptor = ParcelFileDescriptor.open(file!!, ParcelFileDescriptor.MODE_READ_ONLY)
                renderer = PdfRenderer(descriptor!!)
                require(renderer!!.pageCount > 0)
                // The open descriptor remains readable after unlinking; previews need no named plaintext file.
                check(file!!.delete()) { "Unable to remove PDF preview path" }
                AndroidPdfDocument(file!!, descriptor!!, renderer!!).also { document = it }
            } }
        } catch (failure: Throwable) {
            withContext(NonCancellable + Dispatchers.IO) {
                if (document != null) document!!.close() else {
                    runCatching { renderer?.close() }
                    runCatching { descriptor?.close() }
                    file?.delete()
                }
            }
            throw failure
        }
    }
    private companion object { val preparationMutex = Mutex() }
}

private class AndroidPdfDocument(private val file: File, private val descriptor: ParcelFileDescriptor,
    private val renderer: PdfRenderer) : AttachmentPdfDocument {
    private val mutex = Mutex()
    private var closed = false
    override val pageCount: Int = renderer.pageCount

    override suspend fun render(page: Int): ImageBitmap = withContext(Dispatchers.IO) { mutex.withLock {
        check(!closed)
        require(page in 0 until pageCount)
        currentCoroutineContext().ensureActive()
        renderer.openPage(page).use { source ->
            require(source.width > 0 && source.height > 0)
            val scale = minOf(2.0, ATTACHMENT_PDF_MAX_DIMENSION.toDouble() / maxOf(source.width, source.height))
            val bitmap = Bitmap.createBitmap((source.width * scale).roundToInt().coerceAtLeast(1),
                (source.height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
            try {
                bitmap.eraseColor(Color.WHITE)
                source.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                currentCoroutineContext().ensureActive()
                bitmap.asImageBitmap()
            } catch (failure: Throwable) { bitmap.recycle(); throw failure }
        }
    } }

    override suspend fun close() = withContext(NonCancellable + Dispatchers.IO) { mutex.withLock {
        if (!closed) {
            closed = true
            try { renderer.close() } finally { try { descriptor.close() } finally { file.delete() } }
        }
    } }
}
