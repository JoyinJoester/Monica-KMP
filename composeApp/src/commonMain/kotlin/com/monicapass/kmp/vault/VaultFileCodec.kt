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
        val snapshot = reader.readBytes(maxFieldBytes)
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
        if (salt.size != 16 || keyNonce.size != 12 || snapshotNonce.size != 12) {
            throw VaultFormatException("Invalid vault cryptographic field length")
        }
        return VaultFile(
            iterations = iterations,
            salt = salt,
            wrappedKey = EncryptedPayload(keyNonce, wrappedKey),
            encryptedSnapshot = EncryptedPayload(snapshotNonce, snapshot),
            questionRecovery = recovery,
        )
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
