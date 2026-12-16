package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.domain.VaultSecureItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

@Serializable
data class PortableVaultData(
    val format: String = FORMAT,
    val version: Int = CURRENT_VERSION,
    val exportedAtEpochMillis: Long,
    val entries: List<VaultEntry> = emptyList(),
    val categories: List<VaultCategory> = emptyList(),
    val secureItems: List<VaultSecureItem> = emptyList(),
    val passkeys: List<VaultPasskey> = emptyList(),
    /** Portable bytes are consumed into fresh local encrypted blobs on import. */
    val attachmentPayloads: Map<String, String> = emptyMap(),
    /** Unprojected Android assets are retained encrypted, never applied as local settings or credentials. */
    val androidBackupExtras: Map<String, String> = emptyMap(),
) {
    fun validate() {
        require(format == FORMAT) { "Unsupported portable vault format" }
        require(version == CURRENT_VERSION) { "Unsupported portable vault version" }
        require(exportedAtEpochMillis >= 0) { "Invalid export timestamp" }
        requireUniqueIds("password", entries.map(VaultEntry::id))
        requireUniqueIds("category", categories.map(VaultCategory::id))
        requireUniqueIds("secure item", secureItems.map(VaultSecureItem::id))
        requireUniqueIds("passkey", passkeys.map(VaultPasskey::id))
        entries.forEach { require(it.id.isNotBlank() && it.title.isNotBlank()) }
        categories.forEach { require(it.id.isNotBlank() && it.name.isNotBlank()) }
    }

    companion object {
        const val FORMAT = "monica-portable-vault"
        const val CURRENT_VERSION = 1

        private fun requireUniqueIds(kind: String, ids: List<String>) {
            require(ids.none(String::isBlank)) { "$kind ID cannot be blank" }
            require(ids.size == ids.distinct().size) { "Duplicate $kind ID" }
        }
    }
}

enum class PortableImportMode { MERGE, REPLACE }

object PortableVaultCodec {
    private const val MAX_BYTES = 64 * 1024 * 1024
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    fun encode(data: PortableVaultData): ByteArray {
        require(data.passkeys.none { it.privateKeyPkcs8 != null || it.androidBackupMetadata != null || it.mdbxMetadata != null }) {
            "Passkeys require a protected backup"
        }
        return encodeProtectedPayload(data)
    }

    internal fun encodeProtectedPayload(data: PortableVaultData): ByteArray {
        data.validate()
        return json.encodeToString(data).encodeToByteArray().also { encoded ->
            require(encoded.size <= MAX_BYTES) { "Portable export is too large" }
        }
    }

    fun decode(encoded: ByteArray): PortableVaultData = decode(parseRoot(encoded))

    internal fun decode(root: JsonObject): PortableVaultData = decodeProtectedPayload(root).also { data ->
        require(data.passkeys.none { it.privateKeyPkcs8 != null || it.androidBackupMetadata != null || it.mdbxMetadata != null }) {
            "Passkeys require a protected backup"
        }
    }

    internal fun decodeProtectedPayload(encoded: ByteArray): PortableVaultData = decodeProtectedPayload(parseRoot(encoded))

    private fun parseRoot(encoded: ByteArray): JsonObject {
        if (encoded.size > MAX_BYTES) throw SerializationException("Portable import is too large")
        return json.parseToJsonElement(encoded.decodeToString().removePrefix("\uFEFF")) as? JsonObject
            ?: throw TransferBlocked(TransferIssue.INCOMPLETE)
    }

    private fun decodeProtectedPayload(root: JsonObject): PortableVaultData {
        if ("items" in root || "encrypted" in root) throw TransferBlocked(TransferIssue.INCOMPLETE)
        val data = json.decodeFromJsonElement(PortableVaultData.serializer(), root)
        data.validate()
        return data
    }
}
