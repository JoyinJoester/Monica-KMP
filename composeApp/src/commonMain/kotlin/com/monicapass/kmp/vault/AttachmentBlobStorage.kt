package com.monicapass.kmp.vault

interface AttachmentBlobStorage {
    suspend fun write(attachmentId: String, data: ByteArray): String
    /** Never replace bytes that appeared after a preflight read. */
    suspend fun create(attachmentId: String, data: ByteArray): String = error("Exclusive attachment creation unavailable")
    suspend fun read(attachmentId: String): ByteArray?
    suspend fun delete(attachmentId: String)
}

object UnavailableAttachmentBlobStorage : AttachmentBlobStorage {
    override suspend fun write(attachmentId: String, data: ByteArray): String =
        error("Attachment storage is unavailable")

    override suspend fun read(attachmentId: String): ByteArray? = null
    override suspend fun delete(attachmentId: String) = Unit
}

class MemoryAttachmentBlobStorage : AttachmentBlobStorage {
    private val values = mutableMapOf<String, ByteArray>()

    override suspend fun write(attachmentId: String, data: ByteArray): String {
        values[attachmentId] = data.copyOf()
        return "memory:$attachmentId"
    }
    override suspend fun create(attachmentId: String, data: ByteArray): String {
        check(attachmentId !in values) { "Attachment already exists" }
        return write(attachmentId, data)
    }

    override suspend fun read(attachmentId: String): ByteArray? = values[attachmentId]?.copyOf()

    override suspend fun delete(attachmentId: String) {
        values.remove(attachmentId)?.fill(0)
    }
}
