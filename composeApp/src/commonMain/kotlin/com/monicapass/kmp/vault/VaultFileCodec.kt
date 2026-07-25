package com.monicapass.kmp.vault

internal data class VaultFile(
    val iterations: Int,
    val salt: ByteArray,
    val wrappedKey: EncryptedPayload,
    val encryptedSnapshot: EncryptedPayload,
)

internal object VaultFileCodec {
    private val magic = "MONICAK1".encodeToByteArray()
    private const val formatVersion = 1
    private const val kdfPbkdf2Sha256 = 1
    private const val maxFieldBytes = 64 * 1024 * 1024

    fun encode(file: VaultFile): ByteArray {
        val writer = ByteWriter()
        writer.writeRaw(magic)
        writer.writeInt(formatVersion)
        writer.writeInt(kdfPbkdf2Sha256)
        writer.writeInt(file.iterations)
        writer.writeBytes(file.salt)
        writer.writeBytes(file.wrappedKey.nonce)
        writer.writeBytes(file.wrappedKey.ciphertext)
        writer.writeBytes(file.encryptedSnapshot.nonce)
        writer.writeBytes(file.encryptedSnapshot.ciphertext)
        return writer.toByteArray()
    }

    fun decode(data: ByteArray): VaultFile {
        val reader = ByteReader(data)
        if (!reader.readRaw(magic.size).contentEquals(magic)) {
            throw VaultFormatException("Unsupported vault header")
        }
        if (reader.readInt() != formatVersion) {
            throw VaultFormatException("Unsupported vault format version")
        }
        if (reader.readInt() != kdfPbkdf2Sha256) {
            throw VaultFormatException("Unsupported key derivation algorithm")
        }
        val iterations = reader.readInt()
        if (iterations !in 10_000..10_000_000) {
            throw VaultFormatException("Invalid key derivation cost")
        }
        val salt = reader.readBytes(64)
        val keyNonce = reader.readBytes(32)
        val wrappedKey = reader.readBytes(256)
        val snapshotNonce = reader.readBytes(32)
        val snapshot = reader.readBytes(maxFieldBytes)
        if (!reader.isFinished()) {
            throw VaultFormatException("Unexpected data after vault payload")
        }
        if (salt.size != 16 || keyNonce.size != 12 || snapshotNonce.size != 12) {
            throw VaultFormatException("Invalid vault cryptographic field length")
        }
        return VaultFile(
            iterations = iterations,
            salt = salt,
            wrappedKey = EncryptedPayload(keyNonce, wrappedKey),
            encryptedSnapshot = EncryptedPayload(snapshotNonce, snapshot),
        )
    }
}

class VaultFormatException(message: String) : Exception(message)

private class ByteWriter {
    private val bytes = mutableListOf<Byte>()

    fun writeRaw(value: ByteArray) {
        value.forEach(bytes::add)
    }

    fun writeInt(value: Int) {
        bytes += (value ushr 24).toByte()
        bytes += (value ushr 16).toByte()
        bytes += (value ushr 8).toByte()
        bytes += value.toByte()
    }

    fun writeBytes(value: ByteArray) {
        writeInt(value.size)
        writeRaw(value)
    }

    fun toByteArray(): ByteArray = bytes.toByteArray()
}

private class ByteReader(private val data: ByteArray) {
    private var position = 0

    fun readInt(): Int {
        requireAvailable(4)
        return ((data[position++].toInt() and 0xff) shl 24) or
            ((data[position++].toInt() and 0xff) shl 16) or
            ((data[position++].toInt() and 0xff) shl 8) or
            (data[position++].toInt() and 0xff)
    }

    fun readRaw(size: Int): ByteArray {
        requireAvailable(size)
        return data.copyOfRange(position, position + size).also { position += size }
    }

    fun readBytes(maxSize: Int): ByteArray {
        val size = readInt()
        if (size < 0 || size > maxSize) {
            throw VaultFormatException("Invalid vault field length")
        }
        return readRaw(size)
    }

    fun isFinished(): Boolean = position == data.size

    private fun requireAvailable(size: Int) {
        if (size < 0 || position > data.size - size) {
            throw VaultFormatException("Truncated vault file")
        }
    }
}
