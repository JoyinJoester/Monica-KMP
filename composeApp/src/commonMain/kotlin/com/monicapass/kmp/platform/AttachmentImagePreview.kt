package com.monicapass.kmp.platform

import androidx.compose.ui.graphics.ImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** First-frame display shares the bounded platform decoder, without changing photo-import formats. */
internal suspend fun prepareAttachmentImagePreview(bytes: ByteArray): ImageBitmap? = withContext(Dispatchers.Default) {
    require(bytes.size in 1..ATTACHMENT_PREVIEW_MAX_BYTES)
    fun tag(value: String) = bytes.size >= value.length && value.indices.all { (bytes[it].toInt() and 255) == value[it].code }
    val gif = bytes.size >= 14 && (tag("GIF87a") || tag("GIF89a")) && bytes.last() == 0x3b.toByte()
    val bitmap = bytes.size >= 54 && tag("BM") && (0..3).fold(0L) { value, i ->
        value or ((bytes[i + 2].toLong() and 255L) shl (i * 8))
    } == bytes.size.toLong()
    if (!hasCompletePhotoContainer(bytes) && !gif && !bitmap) return@withContext null
    decodePhotoPreview(bytes)
}
