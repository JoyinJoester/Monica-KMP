package com.monicapass.kmp.platform

import java.awt.Desktop
import java.io.File
import javax.swing.SwingUtilities
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class DesktopExternalAttachmentGateway(cacheDirectory: File) : ExternalAttachmentGateway by
    LeasedExternalAttachmentGateway(cacheDirectory, launchFile = { file, _, _, isCurrent ->
        suspendCancellableCoroutine { continuation ->
            SwingUtilities.invokeLater {
                if (!continuation.isActive) return@invokeLater
                try {
                    if (!isCurrent()) continuation.resume(false) else {
                        check(Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN))
                        Desktop.getDesktop().open(file)
                        continuation.resume(true)
                    }
                } catch (failure: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(failure)
                }
            }
        }
    }, validateFile = ::requireViewableDesktopAttachment)

/** Desktop.open uses the shell's default action, which can execute non-document attachments. */
internal fun requireViewableDesktopAttachment(fileName: String) {
    val extension = fileName.substringAfterLast('.', "").lowercase()
    require(extension in desktopViewableExtensions) { "This attachment can be saved but has no supported document preview" }
}

private val desktopViewableExtensions = setOf(
    "pdf", "txt", "log", "md", "json", "csv", "tsv", "xml", "yaml", "yml",
    "jpg", "jpeg", "png", "webp", "gif", "bmp", "ico", "tif", "tiff", "avif", "heic",
    "mp3", "wav", "ogg", "flac", "m4a", "aac", "mp4", "webm", "mkv", "mov", "avi",
    "docx", "xlsx", "pptx", "odt", "ods", "odp", "rtf",
)
