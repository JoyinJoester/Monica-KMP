package com.monicapass.kmp.vault

internal data class EncryptedAttachmentFile(
    val wrappedKey: EncryptedPayload,
    val encryptedContent: EncryptedPayload,
    val plaintextSize: Int,
    val sha256: ByteArray,
)

internal object AttachmentBlobCodec {
    private val magic = "MONICAA1".encodeToByteArray()
    private const val maxAttachmentBytes = 64 * 1024 * 1024

    fun encode(value: EncryptedAttachmentFile): ByteArray {
        require(value.wrappedKey.nonce.size == 12)
        require(value.encryptedContent.nonce.size == 12)
        require(value.sha256.size == 32)
        require(value.plaintextSize in 0..maxAttachmentBytes)
        val parts = listOf(
            magic,
            intBytes(value.plaintextSize),
            field(value.sha256),
            field(value.wrappedKey.nonce),
            field(value.wrappedKey.ciphertext),
            field(value.encryptedContent.nonce),
            field(value.encryptedContent.ciphertext),
        )
        val size = parts.sumOf(ByteArray::size)
        return ByteArray(size).also { output ->
            var offset = 0
            parts.forEach { part ->
                part.copyInto(output, offset)
                offset += part.size
            }
        }
    }

    fun decode(data: ByteArray): EncryptedAttachmentFile {
        val reader = Reader(data)
        if (!reader.raw(magic.size).contentEquals(magic)) error("Unsupported attachment header")
        val plaintextSize = reader.int()
        require(plaintextSize in 0..maxAttachmentBytes) { "Invalid attachment size" }
        val sha256 = reader.field(32)
        val keyNonce = reader.field(32)
        val wrappedKey = reader.field(256)
        val contentNonce = reader.field(32)
        val encryptedContent = reader.field(maxAttachmentBytes + 32)
        require(reader.finished) { "Unexpected attachment data" }
        require(sha256.size == 32 && keyNonce.size == 12 && contentNonce.size == 12) {
            "Invalid attachment cryptographic fields"
        }
        return EncryptedAttachmentFile(
            wrappedKey = EncryptedPayload(keyNonce, wrappedKey),
            encryptedContent = EncryptedPayload(contentNonce, encryptedContent),
            plaintextSize = plaintextSize,
            sha256 = sha256,
        )
    }

    private fun field(value: ByteArray): ByteArray = intBytes(value.size) + value

    private fun intBytes(value: Int): ByteArray = byteArrayOf(
        (value ushr 24).toByte(),
        (value ushr 16).toByte(),
        (value ushr 8).toByte(),
        value.toByte(),
    )

    private class Reader(private val data: ByteArray) {
        private var offset = 0
        val finished: Boolean get() = offset == data.size

        fun int(): Int {
            val value = raw(4)
            return ((value[0].toInt() and 0xff) shl 24) or
                ((value[1].toInt() and 0xff) shl 16) or
                ((value[2].toInt() and 0xff) shl 8) or
                (value[3].toInt() and 0xff)
        }

        fun field(maxSize: Int): ByteArray {
            val size = int()
            require(size in 0..maxSize && offset <= data.size - size) { "Invalid attachment field" }
            return raw(size)
        }

        fun raw(size: Int): ByteArray {
            require(size >= 0 && offset <= data.size - size) { "Truncated attachment data" }
            return data.copyOfRange(offset, offset + size).also { offset += size }
        }
    }
}
