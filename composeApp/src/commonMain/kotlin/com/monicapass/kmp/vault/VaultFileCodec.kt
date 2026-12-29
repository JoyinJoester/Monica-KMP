package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.VaultRecoveryQuestions
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString

internal data class VaultQuestionEnvelope(val questions: VaultRecoveryQuestions, val iterations: Int, val salt: ByteArray, val wrappedKey: EncryptedPayload)


internal data class VaultFile(
    val iterations: Int,
    val salt: ByteArray,
    val wrappedKey: EncryptedPayload,
    val encryptedSnapshot: EncryptedPayload,
    val questionRecovery: VaultQuestionEnvelope? = null,
)

internal object VaultFileCodec {
    private val magic = "MONICAK1".encodeToByteArray()
    private const val formatVersion = 1
    private const val kdfPbkdf2Sha256 = 1
    private const val maxFieldBytes = 64 * 1024 * 1024

    fun encode(file: VaultFile): ByteArray {
        val writer = VaultBinaryWriter()
        writer.writeRaw(magic)
        writer.writeInt(if (file.questionRecovery == null) formatVersion else 2)
        writer.writeInt(kdfPbkdf2Sha256)
        writer.writeInt(file.iterations)
        writer.writeBytes(file.salt)
        writer.writeBytes(file.wrappedKey.nonce)
        writer.writeBytes(file.wrappedKey.ciphertext)
        writer.writeBytes(file.encryptedSnapshot.nonce)
        writer.writeBytes(file.encryptedSnapshot.ciphertext)
        file.questionRecovery?.let { recovery ->
            writer.writeBytes(Json.encodeToString(recovery.questions).encodeToByteArray())
            writer.writeInt(recovery.iterations)
            writer.writeBytes(recovery.salt)
            writer.writeBytes(recovery.wrappedKey.nonce)
            writer.writeBytes(recovery.wrappedKey.ciphertext)
        }
        return writer.toByteArray()
    }

    fun decode(data: ByteArray): VaultFile {
        val reader = ByteReader(data)
        val header = readHeader(reader)
        val snapshot = reader.readBytes(maxFieldBytes)
        return VaultFile(
            iterations = header.iterations,
            salt = header.salt,
            wrappedKey = header.wrappedKey,
            encryptedSnapshot = EncryptedPayload(header.snapshotNonce, snapshot),
            questionRecovery = readRecovery(reader, header.version),
        )
    }

    fun recoveryQuestions(data: ByteArray) = recoveryQuestions(ByteReader(data))

    fun recoveryQuestions(length: Int, readAt: (Int, Int) -> ByteArray) =
        recoveryQuestions(ByteReader(length, readAt))

    private fun recoveryQuestions(reader: ByteReader): VaultRecoveryQuestions? {
        val header = readHeader(reader)
        reader.skipBytes(maxFieldBytes)
        return readRecovery(reader, header.version)?.questions
    }

    private class Header(
        val version: Int,
        val iterations: Int,
        val salt: ByteArray,
        val wrappedKey: EncryptedPayload,
        val snapshotNonce: ByteArray,
    )

    private fun readHeader(reader: ByteReader): Header {
        if (!reader.readRaw(magic.size).contentEquals(magic)) {
            throw VaultFormatException("Unsupported vault header")
        }
        val version = reader.readInt()
        if (version !in 1..2) {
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
        if (salt.size != 16 || keyNonce.size != 12 || snapshotNonce.size != 12) {
            throw VaultFormatException("Invalid vault cryptographic field length")
        }
        return Header(version, iterations, salt, EncryptedPayload(keyNonce, wrappedKey), snapshotNonce)
    }

    private fun readRecovery(reader: ByteReader, version: Int): VaultQuestionEnvelope? {
        val recovery = if (version == 2) {
            val questions = try { Json.decodeFromString<VaultRecoveryQuestions>(reader.readBytes(8192).decodeToString(throwOnInvalidSequence = true)).also { it.validate() } }
                catch (_: Exception) { throw VaultFormatException("Invalid recovery questions") }
            val recoveryIterations = reader.readInt()
            val recoverySalt = reader.readBytes(64)
            val recoveryNonce = reader.readBytes(32)
            val recoveryKey = reader.readBytes(256)
            if (recoveryIterations !in 10_000..10_000_000 || recoverySalt.size != 16 || recoveryNonce.size != 12 || recoveryKey.size != 48) throw VaultFormatException("Invalid recovery envelope")
            VaultQuestionEnvelope(questions, recoveryIterations, recoverySalt, EncryptedPayload(recoveryNonce, recoveryKey))
        } else null
        if (!reader.isFinished()) {
            throw VaultFormatException("Unexpected data after vault payload")
        }
        return recovery
    }
}

class VaultFormatException(message: String) : Exception(message)

/** Hold field references until the final copy so large ciphertexts never become boxed bytes. */
internal class VaultBinaryWriter {
    private val parts = mutableListOf<ByteArray>()

    fun writeRaw(value: ByteArray) {
        parts.add(value)
    }

    fun writeInt(value: Int) {
        writeRaw(byteArrayOf(
            (value ushr 24).toByte(),
            (value ushr 16).toByte(),
            (value ushr 8).toByte(),
            value.toByte(),
        ))
    }

    fun writeBytes(value: ByteArray) {
        writeInt(value.size)
        writeRaw(value)
    }

    fun toByteArray(): ByteArray {
        val output = ByteArray(parts.sumOf { it.size })
        var offset = 0
        for (part in parts) {
            part.copyInto(output, offset)
            offset += part.size
        }
        return output
    }
}

private class ByteReader(private val length: Int, private val readAt: (Int, Int) -> ByteArray) {
    constructor(data: ByteArray) : this(data.size, { offset, size -> data.copyOfRange(offset, offset + size) })

    private var position = 0

    fun readInt(): Int {
        val bytes = readRaw(4)
        return ((bytes[0].toInt() and 0xff) shl 24) or
            ((bytes[1].toInt() and 0xff) shl 16) or
            ((bytes[2].toInt() and 0xff) shl 8) or
            (bytes[3].toInt() and 0xff)
    }

    fun readRaw(size: Int): ByteArray {
        requireAvailable(size)
        return readAt(position, size).also { position += size }
    }

    fun readBytes(maxSize: Int): ByteArray = readRaw(fieldSize(maxSize))

    fun skipBytes(maxSize: Int) {
        val size = fieldSize(maxSize)
        requireAvailable(size)
        position += size
    }

    private fun fieldSize(maxSize: Int): Int {
        val size = readInt()
        if (size < 0 || size > maxSize) {
            throw VaultFormatException("Invalid vault field length")
        }
        return size
    }

    fun isFinished(): Boolean = position == length

    private fun requireAvailable(size: Int) {
        if (size < 0 || position > length - size) {
            throw VaultFormatException("Truncated vault file")
        }
    }
}
