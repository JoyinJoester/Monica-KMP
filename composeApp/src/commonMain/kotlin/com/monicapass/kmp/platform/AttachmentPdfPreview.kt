package com.monicapass.kmp.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap

internal const val ATTACHMENT_PREVIEW_MAX_BYTES = 32 * 1024 * 1024
internal const val ATTACHMENT_TEXT_PREVIEW_MAX_BYTES = 1024 * 1024
internal const val ATTACHMENT_PDF_MAX_DIMENSION = 2048

/** The caller keeps [bytes] intact until the returned document has finished closing. */
internal interface AttachmentPdfRenderer {
    suspend fun open(bytes: ByteArray): AttachmentPdfDocument
}

internal interface AttachmentPdfDocument {
    val pageCount: Int
    suspend fun render(page: Int): ImageBitmap
    suspend fun close()
}

@Composable
internal expect fun rememberAttachmentPdfRenderer(): AttachmentPdfRenderer
