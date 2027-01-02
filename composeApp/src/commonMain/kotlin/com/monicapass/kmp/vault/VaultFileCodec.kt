package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.VaultRecoveryQuestions
import kotlinx.serialization.json.Json
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString

internal data class VaultQuestionEnvelope(val questions: VaultRecoveryQuestions, val iterations: Int, val salt: ByteArray, val wrappedKey: EncryptedPayload)

internal object LocalVaultKdf {
    const val MEMORY_KIB = 32 * 1024
    const val PASSES = 3
    const val LANES = 1

    fun info() = "MONICA-KMP|VAULT-KEY|3|ARGON2ID-19|$MEMORY_KIB|$PASSES|$LANES|HKDF-SHA256|AES-256-GCM".encodeToByteArray()
}

data class RecoveryMetadata(val questions: VaultRecoveryQuestions? = null, val hasKey: Boolean = false)

internal data class VaultFile(
    // Portable PBKDF2 cost. Local v3 has one fixed, bounded Argon2id profile.
    val iterations: Int,
    val salt: ByteArray,
    val wrappedKey: EncryptedPayload,
    val encryptedSnapshot: EncryptedPayload,
    val questionRecovery: VaultQuestionEnvelope? = null,
    val sealedPortableWrap: EncryptedPayload? = null,
    val keyRecovery: EncryptedPayload? = null,
)

internal object VaultFileCodec {
    private val magic = "MONICAK1".encodeToByteArray()
    private const val localVersion = 3
    private const val kdfArgon2id = 2
    private const val kdfPbkdf2Sha256 = 1
    private const val maxFieldBytes = 64 * 1024 * 1024

    fun encode(file: VaultFile): ByteArray {
        val writer = VaultBinaryWriter()
        writer.writeRaw(magic)
        val sealed = file.sealedPortableWrap
        if (sealed == null) {
            require(file.keyRecovery == null)
            writer.writeInt(if (file.questionRecovery == null) 1 else 2)
            writer.writeInt(kdfPbkdf2Sha256)
        } else {
            require(file.questionRecovery == null || file.keyRecovery == null)
            writer.writeInt(localVersion)
            writer.writeInt(kdfArgon2id)
            writer.writeInt(LocalVaultKdf.MEMORY_KIB)
            writer.writeInt(LocalVaultKdf.PASSES)
            writer.writeInt(LocalVaultKdf.LANES)
            writer.writeBytes(sealed.nonce)
            writer.writeBytes(sealed.ciphertext)
        }
        writer.writeInt(file.iterations)
        writer.writeBytes(file.salt)
        writer.writeBytes(file.wrappedKey.nonce)
        writer.writeBytes(file.wrappedKey.ciphertext)
        writer.writeBytes(file.encryptedSnapshot.nonce)
        writer.writeBytes(file.encryptedSnapshot.ciphertext)
        if (sealed != null) {
            writer.writeInt(when {
                file.keyRecovery != null -> 2
                file.questionRecovery != null -> 1
                else -> 0
            })
            file.keyRecovery?.let { writer.writeBytes(it.nonce); writer.writeBytes(it.ciphertext) }
        }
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
        val recovery = readRecovery(reader, header.version)
        return VaultFile(
            iterations = header.iterations,
            salt = header.salt,
            wrappedKey = header.wrappedKey,
            encryptedSnapshot = EncryptedPayload(header.snapshotNonce, snapshot),
            questionRecovery = recovery.questions,
            keyRecovery = recovery.key,
            sealedPortableWrap = header.sealedPortableWrap,
        )
    }

    fun recoveryQuestions(data: ByteArray) = recoveryMetadata(data).questions

    fun recoveryQuestions(length: Int, readAt: (Int, Int) -> ByteArray) = recoveryMetadata(length, readAt).questions

    fun recoveryMetadata(data: ByteArray) = recoveryMetadata(ByteReader(data))

    fun recoveryMetadata(length: Int, readAt: (Int, Int) -> ByteArray) = recoveryMetadata(ByteReader(length, readAt))

    private fun recoveryMetadata(reader: ByteReader): RecoveryMetadata {
        val header = readHeader(reader)
        reader.skipBytes(maxFieldBytes)
        val recovery = readRecovery(reader, header.version)
        return RecoveryMetadata(recovery.questions?.questions, recovery.key != null)
    }

    private class Header(
        val version: Int,
        val iterations: Int,
        val salt: ByteArray,
        val wrappedKey: EncryptedPayload,
        val snapshotNonce: ByteArray,
        val sealedPortableWrap: EncryptedPayload?,
    )

    private fun readHeader(reader: ByteReader): Header {
        if (!reader.readRaw(magic.size).contentEquals(magic)) {
            throw VaultFormatException("Unsupported vault header")
        }
        val version = reader.readInt()
        if (version !in 1..localVersion) throw VaultFormatException("Unsupported vault format version")
        val kdf = reader.readInt()
        val sealed = if (version == localVersion) {
            if (kdf != kdfArgon2id || reader.readInt() != LocalVaultKdf.MEMORY_KIB ||
                reader.readInt() != LocalVaultKdf.PASSES || reader.readInt() != LocalVaultKdf.LANES) {
                throw VaultFormatException("Unsupported local KDF profile")
            }
            reader.readEnvelope(92) // salt (16), nonce (12), wrapped key (48), GCM tag (16)
        } else {
            if (kdf != kdfPbkdf2Sha256) throw VaultFormatException("Unsupported key derivation algorithm")
            null
        }
        val iterations = reader.readInt()
        if (iterations !in 10_000..10_000_000) {
            throw VaultFormatException("Invalid key derivation cost")
        }
        val salt = reader.readBytes(64)
        val keyNonce = reader.readBytes(32)
        val wrappedKey = reader.readBytes(256)
        val snapshotNonce = reader.readBytes(32)
        if (salt.size != 16 || keyNonce.size != 12 || wrappedKey.size != 48 || snapshotNonce.size != 12) {
            throw VaultFormatException("Invalid vault cryptographic field length")
        }
        return Header(version, iterations, salt, EncryptedPayload(keyNonce, wrappedKey), snapshotNonce, sealed)
    }

    private class Recovery(val questions: VaultQuestionEnvelope?, val key: EncryptedPayload?)

    private fun readRecovery(reader: ByteReader, version: Int): Recovery {
        val mode = if (version == localVersion) reader.readInt() else version - 1
        if (mode !in 0..2) throw VaultFormatException("Invalid recovery method")
        val key = if (mode == 2) reader.readEnvelope(48) else null
        val recovery = if (mode == 1) {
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
        return Recovery(recovery, key)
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

    fun readEnvelope(size: Int): EncryptedPayload {
        val nonce = readBytes(12)
        val ciphertext = readBytes(size)
        if (nonce.size != 12 || ciphertext.size != size) throw VaultFormatException("Invalid envelope size")
        return EncryptedPayload(nonce, ciphertext)
    }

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
