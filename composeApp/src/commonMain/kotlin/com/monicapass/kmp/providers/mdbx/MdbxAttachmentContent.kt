package com.monicapass.kmp.providers.mdbx

import com.monicapass.kmp.platform.prepareNoteImagePreview

/** Content signatures allow generic SAF MIME types and extensionless images. */
internal fun mdbxSelectedMimeType(bytes: ByteArray, declared: String?, name: String): String {
    fun prefix(vararg values: Int) = bytes.size >= values.size && values.indices.all { (bytes[it].toInt() and 255) == values[it] }
    fun tag(offset: Int, value: String) = bytes.size >= offset + value.length && value.indices.all { bytes[offset + it].toInt() == value[it].code }
    return when {
        prefix(137, 80, 78, 71, 13, 10, 26, 10) -> "image/png"
        prefix(255, 216, 255) -> "image/jpeg"
        tag(0, "RIFF") && tag(8, "WEBP") -> "image/webp"
        else -> declared?.substringBefore(';')?.trim()?.lowercase()?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?: when (name.substringAfterLast('.', "").lowercase()) {
                "png" -> "image/png"
                "jpg", "jpeg" -> "image/jpeg"
                "webp" -> "image/webp"
                "txt" -> "text/plain"
                "pdf" -> "application/pdf"
                else -> "application/octet-stream"
            }
    }
}

/** Keep the original encoded bytes, but require the existing bounded decoder. */
internal suspend fun MdbxUpload.validatedMdbxImage(): MdbxUpload {
    val type = mdbxSelectedMimeType(bytes, mimeType, name)
    require(type in setOf("image/png", "image/jpeg", "image/webp"))
    requireNotNull(prepareNoteImagePreview(bytes))
    return MdbxUpload(name, type, bytes)
}
