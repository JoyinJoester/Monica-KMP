package com.monicapass.kmp.platform

/** The caller retains its bytes until open returns and must then erase them. */
interface ExternalAttachmentGateway {
    suspend fun open(fileName: String, mimeType: String, bytes: ByteArray, isCurrent: () -> Boolean): Boolean
    fun updateSession(unlocked: Boolean, resumed: Boolean)
    fun close()
}

object UnavailableExternalAttachmentGateway : ExternalAttachmentGateway {
    override suspend fun open(fileName: String, mimeType: String, bytes: ByteArray, isCurrent: () -> Boolean): Boolean =
        error("External attachment viewing is unavailable")
    override fun updateSession(unlocked: Boolean, resumed: Boolean) = Unit
    override fun close() = Unit
}
