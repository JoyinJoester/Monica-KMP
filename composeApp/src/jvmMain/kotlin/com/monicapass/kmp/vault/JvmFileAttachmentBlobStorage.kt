package com.monicapass.kmp.vault

import java.io.File
import java.io.FileOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class JvmFileAttachmentBlobStorage(
    private val directory: File,
) : AttachmentBlobStorage {
    override suspend fun create(attachmentId: String, data: ByteArray): String = withContext(Dispatchers.IO) {
        require(data.size <= MAX_BLOB_BYTES)
        check(directory.exists() || directory.mkdirs())
        val target = file(attachmentId)
        java.nio.channels.FileChannel.open(target.toPath(), java.nio.file.StandardOpenOption.CREATE_NEW,
            java.nio.file.StandardOpenOption.WRITE, java.nio.file.LinkOption.NOFOLLOW_LINKS).use { channel ->
            val buffer = java.nio.ByteBuffer.wrap(data)
            while (buffer.hasRemaining()) channel.write(buffer)
            channel.force(true)
        }
        target.name
    }
    override suspend fun write(attachmentId: String, data: ByteArray): String = withContext(Dispatchers.IO) {
        require(data.size <= MAX_BLOB_BYTES) { "Attachment blob exceeds the supported size" }
        check(directory.exists() || directory.mkdirs()) { "Cannot create attachment directory" }
        val target = file(attachmentId)
        val temporary = File(directory, ".${target.name}.${System.nanoTime()}.tmp")
        try {
            FileOutputStream(temporary).use { output ->
                output.write(data)
                output.fd.sync()
            }
            try {
                Files.move(
                    temporary.toPath(),
                    target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temporary.toPath())
        }
        target.name
    }

    override suspend fun read(attachmentId: String): ByteArray? = withContext(Dispatchers.IO) {
        val target = file(attachmentId)
        if (!target.isFile) return@withContext null
        check(target.length() <= MAX_BLOB_BYTES) { "Attachment blob exceeds the supported size" }
        target.readBytes()
    }

    override suspend fun delete(attachmentId: String) = withContext(Dispatchers.IO) {
        Files.deleteIfExists(file(attachmentId).toPath())
        Unit
    }

    private fun file(attachmentId: String): File {
        require(attachmentId.isNotBlank()) { "Attachment id must not be blank" }
        val digest = MessageDigest.getInstance("SHA-256").digest(attachmentId.encodeToByteArray())
        val name = digest.joinToString("") { "%02x".format(it) } + ".mab"
        return File(directory, name)
    }

    private companion object {
        const val MAX_BLOB_BYTES = 64 * 1024 * 1024 + 1_024
    }
}
