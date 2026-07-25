package com.monicapass.kmp.exchange

import com.monicapass.kmp.vault.VaultAuthenticationException
import com.monicapass.kmp.vault.VaultCrypto
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class MdbxMigrationBundleCodec(
    private val crypto: VaultCrypto,
) {
    fun encode(snapshot: MdbxDecryptedSnapshot, password: String): ByteArray {
        require(password.isNotBlank()) { "MDBX migration password is required" }
        require(snapshot.formatVersion == MdbxDecryptedSnapshot.FORMAT_VERSION) {
            "Only the official MDBX-1 snapshot format can be bundled"
        }
        require(snapshot.databaseId >= 0) { "Invalid MDBX database ID" }
        val plaintext = json.encodeToString(snapshot).encodeToByteArray().also { value ->
            require(value.size <= MAX_SNAPSHOT_BYTES) { "MDBX migration snapshot is too large" }
        }
        val salt = crypto.randomBytes(SALT_BYTES)
        val iterations = crypto.defaultKdfIterations.coerceAtLeast(MIN_ITERATIONS)
        val passwordChars = password.toCharArray()
        val key = crypto.deriveKey(passwordChars, salt, iterations)
        return try {
            val header = MigrationEnvelopeCodec.header(MigrationPayloadType.MDBX_SNAPSHOT, iterations, salt)
            val encrypted = crypto.encrypt(key, plaintext, header)
            MigrationEnvelopeCodec.encode(
                payloadType = MigrationPayloadType.MDBX_SNAPSHOT,
                iterations = iterations,
                salt = salt,
                encrypted = encrypted,
            )
        } finally {
            passwordChars.fill('\u0000')
            crypto.clear(key)
            crypto.clear(plaintext)
        }
    }

    fun decode(
        encoded: ByteArray,
        password: String,
        importedAtEpochMillis: Long,
    ): MdbxImportResult {
        require(password.isNotBlank()) { "MDBX migration password is required" }
        require(importedAtEpochMillis >= 0) { "Invalid import timestamp" }
        val envelope = MigrationEnvelopeCodec.decode(encoded)
        if (envelope.payloadType != MigrationPayloadType.MDBX_SNAPSHOT) {
            throw MonicaMigrationFormatException("File is not an MDBX migration bundle")
        }
        val passwordChars = password.toCharArray()
        val key = crypto.deriveKey(passwordChars, envelope.salt, envelope.iterations)
        val plaintext = try {
            crypto.decrypt(
                key = key,
                payload = envelope.encrypted,
                authenticatedData = MigrationEnvelopeCodec.header(
                    envelope.payloadType,
                    envelope.iterations,
                    envelope.salt,
                ),
            )
        } catch (_: VaultAuthenticationException) {
            throw MonicaMigrationAuthenticationException()
        } finally {
            passwordChars.fill('\u0000')
            crypto.clear(key)
        }
        return try {
            if (plaintext.size > MAX_SNAPSHOT_BYTES) {
                throw MonicaMigrationFormatException("MDBX migration snapshot is too large")
            }
            val snapshot = json.decodeFromString<MdbxDecryptedSnapshot>(
                plaintext.decodeToString(throwOnInvalidSequence = true),
            )
            if (snapshot.formatVersion != MdbxDecryptedSnapshot.FORMAT_VERSION) {
                throw MonicaMigrationFormatException("Unsupported MDBX migration format: ${snapshot.formatVersion}")
            }
            MdbxProviderCodec.decode(snapshot, importedAtEpochMillis)
        } catch (failure: MonicaMigrationFormatException) {
            throw failure
        } catch (failure: SerializationException) {
            throw MonicaMigrationFormatException("Invalid MDBX migration snapshot: ${failure.message}")
        } catch (failure: IllegalArgumentException) {
            throw MonicaMigrationFormatException("Invalid MDBX migration snapshot: ${failure.message}")
        } finally {
            crypto.clear(plaintext)
        }
    }

    fun isMdbxBundle(encoded: ByteArray): Boolean = runCatching {
        MigrationEnvelopeCodec.decode(encoded).payloadType == MigrationPayloadType.MDBX_SNAPSHOT
    }.getOrDefault(false)

    private companion object {
        const val MIN_ITERATIONS = 100_000
        const val SALT_BYTES = 16
        const val MAX_SNAPSHOT_BYTES = 64 * 1024 * 1024
        val json = Json { ignoreUnknownKeys = false; encodeDefaults = true }
    }
}
