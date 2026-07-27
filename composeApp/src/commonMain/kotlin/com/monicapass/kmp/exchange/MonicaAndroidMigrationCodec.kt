package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultBankCardData
import com.monicapass.kmp.domain.VaultBillingAddressData
import com.monicapass.kmp.domain.VaultDocumentData
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultNoteData
import com.monicapass.kmp.domain.VaultOtpType
import com.monicapass.kmp.domain.VaultPaymentAccountData
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.vault.EncryptedPayload
import com.monicapass.kmp.vault.VaultAuthenticationException
import com.monicapass.kmp.vault.VaultCrypto
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

data class MonicaMigrationSkippedItem(
    val recordNumber: Int,
    val legacyId: Long?,
    val itemType: String,
    val title: String,
    val reason: String,
)

data class MonicaMigrationPreview(
    val sourceName: String,
    val authenticated: Boolean,
    val passwordCount: Int,
    val secureItemCount: Int,
    val passkeyCount: Int,
    val skippedItems: List<MonicaMigrationSkippedItem> = emptyList(),
) {
    val importCount: Int get() = passwordCount + secureItemCount + passkeyCount
}

data class MonicaAndroidMigrationResult(
    val data: PortableVaultData,
    val preview: MonicaMigrationPreview,
)

class MonicaMigrationFormatException(message: String) : Exception(message)
class MonicaMigrationAuthenticationException : Exception("Migration password is incorrect or the file was modified")

class MonicaAndroidMigrationCodec(
    private val crypto: VaultCrypto,
) {
    fun encodeAuthenticatedBundle(data: PortableVaultData, password: String): ByteArray {
        require(password.isNotBlank()) { "Migration password is required" }
        data.validate()
        val plaintext = PortableVaultCodec.encode(data)
        val salt = crypto.randomBytes(SALT_BYTES)
        val iterations = crypto.defaultKdfIterations.coerceAtLeast(MIN_ITERATIONS)
        val passwordChars = password.toCharArray()
        val key = crypto.deriveKey(passwordChars, salt, iterations)
        return try {
            val header = authenticatedHeader(MigrationPayloadType.ANDROID_PORTABLE, iterations, salt)
            val encrypted = crypto.encrypt(key, plaintext, header)
            MigrationEnvelopeCodec.encode(
                payloadType = MigrationPayloadType.ANDROID_PORTABLE,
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

    fun decodeAuthenticatedBundle(encoded: ByteArray, password: String): MonicaAndroidMigrationResult {
        require(password.isNotBlank()) { "Migration password is required" }
        val envelope = MigrationEnvelopeCodec.decode(encoded)
        if (envelope.payloadType != MigrationPayloadType.ANDROID_PORTABLE) {
            throw MonicaMigrationFormatException("Unsupported Monica migration payload type")
        }
        val passwordChars = password.toCharArray()
        val key = crypto.deriveKey(passwordChars, envelope.salt, envelope.iterations)
        val plaintext = try {
            crypto.decrypt(
                key,
                envelope.encrypted,
                authenticatedHeader(envelope.payloadType, envelope.iterations, envelope.salt),
            )
        } catch (_: VaultAuthenticationException) {
            throw MonicaMigrationAuthenticationException()
        } finally {
            passwordChars.fill('\u0000')
            crypto.clear(key)
        }
        return try {
            val data = PortableVaultCodec.decode(plaintext)
            MonicaAndroidMigrationResult(
                data = data,
                preview = data.preview(AUTHENTICATED_SOURCE, authenticated = true),
            )
        } catch (failure: SerializationException) {
            throw MonicaMigrationFormatException("Authenticated Monica migration payload is invalid: ${failure.message}")
        } catch (failure: IllegalArgumentException) {
            throw MonicaMigrationFormatException("Authenticated Monica migration payload is invalid: ${failure.message}")
        } finally {
            crypto.clear(plaintext)
        }
    }

    fun decodeLegacyCsv(encoded: ByteArray, importedAtEpochMillis: Long): MonicaAndroidMigrationResult {
        if (encoded.size > MAX_CSV_BYTES) throw MonicaMigrationFormatException("Monica CSV is too large")
        require(importedAtEpochMillis >= 0) { "Invalid import timestamp" }
        val text = try {
            encoded.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
        } catch (_: IllegalArgumentException) {
            throw MonicaMigrationFormatException("Monica CSV is not valid UTF-8")
        }
        val records = StrictCsv.parse(text)
        if (records.isEmpty()) throw MonicaMigrationFormatException("Monica CSV is empty")
        if (records.size > MAX_RECORDS + 1) throw MonicaMigrationFormatException("Monica CSV has too many records")
        requireLegacyHeader(records.first())

        val entries = mutableListOf<VaultEntry>()
        val secureItems = mutableListOf<VaultSecureItem>()
        val skipped = mutableListOf<MonicaMigrationSkippedItem>()
        val seenIds = mutableSetOf<String>()

        records.drop(1).forEachIndexed { index, fields ->
            val recordNumber = index + 2
            if (fields.all(String::isBlank)) return@forEachIndexed
            if (fields.size !in MIN_FIELDS..MAX_FIELDS) {
                skipped += fields.skipped(recordNumber, "Expected 9 to 14 fields, found ${fields.size}")
                return@forEachIndexed
            }
            val legacyId = fields[0].toLongOrNull()
            val itemType = fields[1].trim().uppercase()
            val title = fields[2].trim()
            if (legacyId == null || legacyId < 0) {
                skipped += fields.skipped(recordNumber, "Invalid legacy ID")
                return@forEachIndexed
            }
            if (title.isBlank()) {
                skipped += fields.skipped(recordNumber, "Title is required")
                return@forEachIndexed
            }
            val duplicateKey = "$itemType:$legacyId"
            if (!seenIds.add(duplicateKey)) {
                throw MonicaMigrationFormatException("Duplicate Monica record ID $duplicateKey")
            }
            if (containsPrivateAppCiphertext(fields[3])) {
                skipped += fields.skipped(recordNumber, "Field is encrypted by the original app Keystore")
                return@forEachIndexed
            }
            try {
                when (itemType) {
                    "PASSWORD" -> entries += fields.toPassword(recordNumber)
                    "TOTP", "NOTE", "BANK_CARD", "DOCUMENT", "BILLING_ADDRESS", "PAYMENT_ACCOUNT" ->
                        secureItems += fields.toSecureItem(recordNumber)
                    else -> skipped += fields.skipped(recordNumber, "Unsupported Monica item type")
                }
            } catch (failure: Exception) {
                skipped += fields.skipped(recordNumber, failure.message ?: "Invalid item payload")
            }
        }
        val data = PortableVaultData(
            exportedAtEpochMillis = importedAtEpochMillis,
            entries = entries,
            secureItems = secureItems,
        ).also(PortableVaultData::validate)
        return MonicaAndroidMigrationResult(
            data = data,
            preview = MonicaMigrationPreview(
                sourceName = LEGACY_CSV_SOURCE,
                authenticated = false,
                passwordCount = entries.size,
                secureItemCount = secureItems.size,
                passkeyCount = 0,
                skippedItems = skipped,
            ),
        )
    }

    fun decodeOriginalAndroidBackup(
        encoded: ByteArray,
        password: String,
        importedAtEpochMillis: Long,
    ): MonicaAndroidMigrationResult {
        if (encoded.size > MAX_ORIGINAL_BACKUP_BYTES) {
            throw MonicaMigrationFormatException("Monica Android backup is too large")
        }
        val authenticated = isOriginalEncryptedBackup(encoded)
        val zipBytes = if (authenticated) {
            require(password.isNotBlank()) { "Monica Android backup password is required" }
            if (encoded.size < ORIGINAL_HEADER_BYTES + 16) {
                throw MonicaMigrationFormatException("Truncated Monica Android encrypted backup")
            }
            val saltStart = ORIGINAL_BACKUP_MAGIC.size
            val nonceStart = saltStart + ORIGINAL_SALT_BYTES
            val ciphertextStart = nonceStart + ORIGINAL_NONCE_BYTES
            val salt = encoded.copyOfRange(saltStart, nonceStart)
            val nonce = encoded.copyOfRange(nonceStart, ciphertextStart)
            val ciphertext = encoded.copyOfRange(ciphertextStart, encoded.size)
            val passwordChars = password.toCharArray()
            val key = crypto.deriveKey(passwordChars, salt, ORIGINAL_KDF_ITERATIONS)
            try {
                crypto.decrypt(key, EncryptedPayload(nonce, ciphertext), ByteArray(0))
            } catch (_: VaultAuthenticationException) {
                throw MonicaMigrationAuthenticationException()
            } finally {
                passwordChars.fill('\u0000')
                crypto.clear(key)
                crypto.clear(salt)
                crypto.clear(ciphertext)
            }
        } else {
            encoded
        }
        return try {
            if (!looksLikeZip(zipBytes)) throw MonicaMigrationFormatException("Monica Android backup payload is not a ZIP archive")
            val result = decodeLegacyMonicaZip(zipBytes, importedAtEpochMillis, this)
            result.copy(
                preview = result.preview.copy(
                    sourceName = if (authenticated) {
                        "Monica Android MONICA_ENC_V1 backup"
                    } else {
                        "Monica Android ZIP backup"
                    },
                    authenticated = authenticated,
                ),
            )
        } finally {
            if (authenticated) crypto.clear(zipBytes)
        }
    }

    fun isAuthenticatedBundle(encoded: ByteArray): Boolean = MigrationEnvelopeCodec.hasMagic(encoded)

    fun isOriginalEncryptedBackup(encoded: ByteArray): Boolean =
        encoded.size >= ORIGINAL_BACKUP_MAGIC.size &&
            encoded.copyOfRange(0, ORIGINAL_BACKUP_MAGIC.size).contentEquals(ORIGINAL_BACKUP_MAGIC)

    fun looksLikeZip(encoded: ByteArray): Boolean =
        encoded.size >= 4 && encoded[0] == 0x50.toByte() && encoded[1] == 0x4b.toByte() &&
            encoded[2] in setOf(0x03.toByte(), 0x05.toByte(), 0x07.toByte()) &&
            encoded[3] in setOf(0x04.toByte(), 0x06.toByte(), 0x08.toByte())

    private fun List<String>.toPassword(recordNumber: Int): VaultEntry {
        val values = parsePasswordData(this[3])
        val password = values["password"].orEmpty()
        if (containsPrivateAppCiphertext(password)) {
            throw IllegalArgumentException("Password is encrypted by the original app Keystore")
        }
        val legacyId = this[0].toLong()
        return VaultEntry(
            id = "android-password:$legacyId",
            title = this[2].trim(),
            username = values["username"].orEmpty(),
            password = password,
            website = values["website"] ?: values["url"].orEmpty(),
            notes = this[4],
            isFavorite = parseBoolean(this[5], recordNumber),
            sourceLabel = "Monica Android",
            legacyAndroidId = legacyId,
            createdAtEpochMillis = parseTimestamp(this[7], recordNumber, "created"),
            updatedAtEpochMillis = parseTimestamp(this[8], recordNumber, "updated"),
            email = values["email"].orEmpty(),
            phone = values["phone"].orEmpty(),
            legacyCategoryId = getOrNull(9).nullLong(recordNumber, "category"),
            keepassDatabaseId = getOrNull(10).nullLong(recordNumber, "KeePass database"),
            keepassGroupPath = getOrNull(11).nullText(),
            bitwardenVaultId = getOrNull(12).nullLong(recordNumber, "Bitwarden vault"),
            bitwardenFolderId = getOrNull(13).nullText(),
        )
    }

    private fun List<String>.toSecureItem(recordNumber: Int): VaultSecureItem {
        val legacyId = this[0].toLong()
        val rawType = this[1].trim().uppercase()
        val rawPayload = this[3]
        val type = when (rawType) {
            "TOTP" -> VaultSecureItemType.AUTHENTICATOR
            "NOTE" -> VaultSecureItemType.NOTE
            "BANK_CARD" -> VaultSecureItemType.BANK_CARD
            "DOCUMENT" -> VaultSecureItemType.DOCUMENT
            "BILLING_ADDRESS" -> VaultSecureItemType.BILLING_ADDRESS
            "PAYMENT_ACCOUNT" -> VaultSecureItemType.PAYMENT_ACCOUNT
            else -> throw IllegalArgumentException("Unsupported Monica secure item type")
        }
        return VaultSecureItem(
            id = "android-secure:${rawType.lowercase()}:$legacyId",
            itemType = type,
            title = this[2].trim(),
            notes = this[4],
            isFavorite = parseBoolean(this[5], recordNumber),
            createdAtEpochMillis = parseTimestamp(this[7], recordNumber, "created"),
            updatedAtEpochMillis = parseTimestamp(this[8], recordNumber, "updated"),
            imageReferences = parseImageReferences(this[6]),
            legacyAndroidId = legacyId,
            legacyCategoryId = getOrNull(9).nullLong(recordNumber, "category"),
            keepassDatabaseId = getOrNull(10).nullLong(recordNumber, "KeePass database"),
            keepassGroupPath = getOrNull(11).nullText(),
            bitwardenVaultId = getOrNull(12).nullLong(recordNumber, "Bitwarden vault"),
            bitwardenFolderId = getOrNull(13).nullText(),
            authenticator = if (type == VaultSecureItemType.AUTHENTICATOR) rawPayload.decodeAuthenticator() else null,
            note = if (type == VaultSecureItemType.NOTE) decodePayload<VaultNoteData>(rawPayload) else null,
            bankCard = if (type == VaultSecureItemType.BANK_CARD) decodePayload<VaultBankCardData>(rawPayload) else null,
            document = if (type == VaultSecureItemType.DOCUMENT) decodePayload<VaultDocumentData>(rawPayload) else null,
            billingAddress = if (type == VaultSecureItemType.BILLING_ADDRESS) decodePayload<VaultBillingAddressData>(rawPayload) else null,
            paymentAccount = if (type == VaultSecureItemType.PAYMENT_ACCOUNT) decodePayload<VaultPaymentAccountData>(rawPayload) else null,
        ).also { it.normalized(it.updatedAtEpochMillis) }
    }

    private fun String.decodeAuthenticator(): VaultAuthenticatorData {
        val value = parseObject(this)
        val type = value.string("otpType").ifBlank { "TOTP" }.let { raw ->
            runCatching { VaultOtpType.valueOf(raw.uppercase()) }
                .getOrElse { throw IllegalArgumentException("Unsupported OTP type: $raw") }
        }
        return VaultAuthenticatorData(
            secret = value.string("secret").also { require(it.isNotBlank()) { "OTP secret is required" } },
            issuer = value.string("issuer"),
            accountName = value.string("accountName"),
            period = value.int("period", 30),
            digits = value.int("digits", 6),
            algorithm = value.string("algorithm").ifBlank { "SHA1" },
            otpType = type,
            counter = value.long("counter", 0),
            pin = value.string("pin"),
            link = value.string("link"),
            associatedApp = value.string("associatedApp"),
            customIconType = value.string("customIconType").ifBlank { VaultEntry.ICON_TYPE_NONE },
            customIconValue = value.string("customIconValue").takeIf(String::isNotBlank),
            customIconUpdatedAt = value.long("customIconUpdatedAt", 0),
            legacyBoundPasswordId = value.nullLong("boundPasswordId"),
            steamFingerprint = value.string("steamFingerprint"),
            steamId = value.string("steamId"),
            steamDeviceId = value.string("steamDeviceId"),
            steamSerialNumber = value.string("steamSerialNumber"),
            steamSharedSecretBase64 = value.string("steamSharedSecretBase64"),
            steamRevocationCode = value.string("steamRevocationCode"),
            steamIdentitySecret = value.string("steamIdentitySecret"),
            steamTokenGid = value.string("steamTokenGid"),
            steamAccessToken = value.string("steamAccessToken"),
            steamRefreshToken = value.string("steamRefreshToken"),
            steamLoginSecure = value.string("steamLoginSecure"),
            steamSessionId = value.string("steamSessionId"),
            steamRawJson = value.string("steamRawJson"),
        ).normalized()
    }

    private inline fun <reified T> decodePayload(raw: String): T {
        if (raw.isBlank()) throw IllegalArgumentException("Secure item payload is empty")
        return try {
            json.decodeFromString<T>(raw)
        } catch (failure: SerializationException) {
            throw IllegalArgumentException("Invalid secure item payload: ${failure.message}")
        }
    }

    private fun parseObject(raw: String): JsonObject {
        if (raw.isBlank()) throw IllegalArgumentException("Secure item payload is empty")
        return try {
            json.parseToJsonElement(raw) as? JsonObject
                ?: throw IllegalArgumentException("Secure item payload must be a JSON object")
        } catch (failure: SerializationException) {
            throw IllegalArgumentException("Invalid secure item payload: ${failure.message}")
        }
    }

    private fun parseImageReferences(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        val jsonValues = runCatching {
            (json.parseToJsonElement(raw) as? JsonArray)
                ?.mapNotNull { it.jsonPrimitive.contentOrNull }
        }.getOrNull()
        return (jsonValues ?: raw.split('|'))
            .map(String::trim)
            .filter(String::isNotBlank)
            .distinct()
    }

    private companion object {
        const val MIN_FIELDS = 9
        const val MAX_FIELDS = 14
        const val MAX_RECORDS = 100_000
        const val MAX_CSV_BYTES = 32 * 1024 * 1024
        const val MAX_ORIGINAL_BACKUP_BYTES = 96 * 1024 * 1024
        const val MIN_ITERATIONS = 100_000
        const val SALT_BYTES = 16
        const val LEGACY_CSV_SOURCE = "Monica Android plaintext CSV"
        const val AUTHENTICATED_SOURCE = "Monica authenticated migration bundle"
        val ORIGINAL_BACKUP_MAGIC = "MONICA_ENC_V1".encodeToByteArray()
        const val ORIGINAL_SALT_BYTES = 32
        const val ORIGINAL_NONCE_BYTES = 12
        const val ORIGINAL_KDF_ITERATIONS = 100_000
        val ORIGINAL_HEADER_BYTES = ORIGINAL_BACKUP_MAGIC.size + ORIGINAL_SALT_BYTES + ORIGINAL_NONCE_BYTES
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun authenticatedHeader(payloadType: Int, iterations: Int, salt: ByteArray): ByteArray =
            MigrationEnvelopeCodec.header(payloadType, iterations, salt)

        fun requireLegacyHeader(fields: List<String>) {
            val expected = listOf("ID", "TYPE", "TITLE", "DATA")
            if (fields.size < MIN_FIELDS || fields.take(4).map { it.trim().uppercase() } != expected) {
                throw MonicaMigrationFormatException("Unsupported Monica CSV header")
            }
            if (fields.size > MAX_FIELDS) throw MonicaMigrationFormatException("Monica CSV header has too many fields")
        }

        fun parsePasswordData(raw: String): Map<String, String> = buildMap {
            raw.split(';').forEach { pair ->
                val parts = pair.split(':', limit = 2)
                if (parts.size == 2) put(parts[0].trim().lowercase(), parts[1].trim())
            }
        }

        fun containsPrivateAppCiphertext(value: String): Boolean {
            val trimmed = value.trim()
            return listOf("MDK|", "V2|", "C2|", "AU|", "CP|").any(trimmed::startsWith)
        }

        fun parseBoolean(raw: String, recordNumber: Int): Boolean = when (raw.trim().lowercase()) {
            "true", "1" -> true
            "false", "0", "" -> false
            else -> throw IllegalArgumentException("Invalid favorite flag at record $recordNumber")
        }

        fun parseTimestamp(raw: String, recordNumber: Int, name: String): Long =
            raw.trim().toLongOrNull()?.takeIf { it >= 0 }
                ?: throw IllegalArgumentException("Invalid $name timestamp at record $recordNumber")

        fun String?.nullLong(recordNumber: Int, name: String): Long? {
            val value = this?.trim().orEmpty()
            if (value.isBlank()) return null
            return value.toLongOrNull()?.takeIf { it >= 0 }
                ?: throw IllegalArgumentException("Invalid $name ID at record $recordNumber")
        }

        fun String?.nullText(): String? = this?.trim()?.takeIf(String::isNotBlank)

        fun List<String>.skipped(recordNumber: Int, reason: String): MonicaMigrationSkippedItem =
            MonicaMigrationSkippedItem(
                recordNumber = recordNumber,
                legacyId = getOrNull(0)?.trim()?.toLongOrNull(),
                itemType = getOrNull(1)?.trim().orEmpty(),
                title = getOrNull(2)?.trim().orEmpty(),
                reason = reason,
            )
    }
}

internal expect fun decodeLegacyMonicaZip(
    encoded: ByteArray,
    importedAtEpochMillis: Long,
    codec: MonicaAndroidMigrationCodec,
): MonicaAndroidMigrationResult

internal object MigrationPayloadType {
    const val ANDROID_PORTABLE = 1
    const val MDBX_SNAPSHOT = 2
}

internal data class MigrationEnvelope(
    val payloadType: Int,
    val iterations: Int,
    val salt: ByteArray,
    val encrypted: EncryptedPayload,
)

internal object MigrationEnvelopeCodec {
    private val magic = "MONICAM1".encodeToByteArray()
    private const val VERSION = 1
    private const val KDF_PBKDF2_SHA256 = 1
    private const val MAX_PAYLOAD_BYTES = 64 * 1024 * 1024

    fun hasMagic(encoded: ByteArray): Boolean =
        encoded.size >= magic.size && encoded.copyOfRange(0, magic.size).contentEquals(magic)

    fun header(payloadType: Int, iterations: Int, salt: ByteArray): ByteArray = BinaryWriter().apply {
        raw(magic)
        int(VERSION)
        int(KDF_PBKDF2_SHA256)
        int(payloadType)
        int(iterations)
        bytes(salt)
    }.toByteArray()

    fun encode(
        payloadType: Int,
        iterations: Int,
        salt: ByteArray,
        encrypted: EncryptedPayload,
    ): ByteArray = BinaryWriter().apply {
        raw(header(payloadType, iterations, salt))
        bytes(encrypted.nonce)
        bytes(encrypted.ciphertext)
    }.toByteArray()

    fun decode(encoded: ByteArray): MigrationEnvelope {
        if (encoded.size > MAX_PAYLOAD_BYTES) throw MonicaMigrationFormatException("Migration bundle is too large")
        val reader = BinaryReader(encoded)
        if (!reader.raw(magic.size).contentEquals(magic)) {
            throw MonicaMigrationFormatException("Unsupported Monica migration header")
        }
        if (reader.int() != VERSION) throw MonicaMigrationFormatException("Unsupported Monica migration version")
        if (reader.int() != KDF_PBKDF2_SHA256) throw MonicaMigrationFormatException("Unsupported migration KDF")
        val payloadType = reader.int()
        val iterations = reader.int()
        if (iterations !in 100_000..10_000_000) throw MonicaMigrationFormatException("Invalid migration KDF cost")
        val salt = reader.bytes(64)
        val nonce = reader.bytes(32)
        val ciphertext = reader.bytes(MAX_PAYLOAD_BYTES)
        if (!reader.finished()) throw MonicaMigrationFormatException("Unexpected data after migration payload")
        if (salt.size != 16 || nonce.size != 12 || ciphertext.size < 16) {
            throw MonicaMigrationFormatException("Invalid migration cryptographic field length")
        }
        return MigrationEnvelope(payloadType, iterations, salt, EncryptedPayload(nonce, ciphertext))
    }
}

private object StrictCsv {
    private const val MAX_RECORD_CHARS = 2 * 1024 * 1024

    fun parse(text: String): List<List<String>> {
        val records = mutableListOf<List<String>>()
        val fields = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var quotedField = false
        var recordChars = 0
        var index = 0

        fun finishField() {
            fields += if (quotedField) field.toString() else field.toString().trim()
            field.clear()
            quotedField = false
        }
        fun finishRecord() {
            finishField()
            records += fields.toList()
            fields.clear()
            recordChars = 0
        }

        while (index < text.length) {
            val char = text[index]
            recordChars++
            if (recordChars > MAX_RECORD_CHARS) throw MonicaMigrationFormatException("Monica CSV record is too large")
            when {
                inQuotes && char == '"' && index + 1 < text.length && text[index + 1] == '"' -> {
                    field.append('"')
                    index++
                    recordChars++
                }
                inQuotes && char == '"' -> inQuotes = false
                inQuotes -> field.append(char)
                char == '"' && field.isEmpty() -> {
                    inQuotes = true
                    quotedField = true
                }
                char == ',' -> finishField()
                char == '\r' || char == '\n' -> {
                    if (char == '\r' && index + 1 < text.length && text[index + 1] == '\n') index++
                    finishRecord()
                }
                else -> field.append(char)
            }
            index++
        }
        if (inQuotes) throw MonicaMigrationFormatException("Monica CSV contains an unterminated quoted field")
        if (field.isNotEmpty() || fields.isNotEmpty()) finishRecord()
        return records
    }
}

private class BinaryWriter {
    private val output = mutableListOf<Byte>()
    fun raw(value: ByteArray) = value.forEach(output::add)
    fun int(value: Int) {
        output += (value ushr 24).toByte()
        output += (value ushr 16).toByte()
        output += (value ushr 8).toByte()
        output += value.toByte()
    }
    fun bytes(value: ByteArray) {
        int(value.size)
        raw(value)
    }
    fun toByteArray(): ByteArray = output.toByteArray()
}

private class BinaryReader(private val input: ByteArray) {
    private var position = 0
    fun int(): Int {
        available(4)
        return ((input[position++].toInt() and 0xff) shl 24) or
            ((input[position++].toInt() and 0xff) shl 16) or
            ((input[position++].toInt() and 0xff) shl 8) or
            (input[position++].toInt() and 0xff)
    }
    fun raw(size: Int): ByteArray {
        available(size)
        return input.copyOfRange(position, position + size).also { position += size }
    }
    fun bytes(maxSize: Int): ByteArray {
        val size = int()
        if (size !in 0..maxSize) throw MonicaMigrationFormatException("Invalid migration field length")
        return raw(size)
    }
    fun finished(): Boolean = position == input.size
    private fun available(size: Int) {
        if (size < 0 || position > input.size - size) throw MonicaMigrationFormatException("Truncated migration bundle")
    }
}

private fun PortableVaultData.preview(source: String, authenticated: Boolean) = MonicaMigrationPreview(
    sourceName = source,
    authenticated = authenticated,
    passwordCount = entries.size,
    secureItemCount = secureItems.size,
    passkeyCount = passkeys.size,
)

private fun JsonObject.string(name: String): String = this[name]?.let { value ->
    if (value is JsonNull) null else value.jsonPrimitive.contentOrNull
}.orEmpty()
private fun JsonObject.int(name: String, default: Int): Int = this[name]?.jsonPrimitive?.intOrNull ?: default
private fun JsonObject.long(name: String, default: Long): Long = this[name]?.jsonPrimitive?.longOrNull ?: default
private fun JsonObject.nullLong(name: String): Long? = this[name]?.jsonPrimitive?.longOrNull
