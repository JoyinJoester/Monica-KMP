package com.monicapass.kmp.ui.providers

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.password.*
import kotlinx.serialization.json.*

/** Native numeric field identities stay in the original JSON; UI projections never become local records. */
internal object MdbxTokenContent {
    fun managed(title: String) = title.startsWith("monica.content.")
    fun managedAssetNames(metadata: String): Set<String> = fields(metadata).filter { EmbeddedWalletContent.isMetadata(it.title) }
        .mapNotNull { (EmbeddedWalletContent.read(it.value) as? EmbeddedWalletContent.ReadResult.Available)?.snapshot }
        .flatMap { it.assets }.mapTo(hashSetOf()) { it.name }
    fun fields(metadata: String): List<VaultCustomField> = MdbxApiTokenMetadata.fields(metadata).mapIndexed { index, value ->
        val field = value.jsonObject
        VaultCustomField(id = ((field["id"] as? JsonPrimitive)?.longOrNull ?: -(index + 1L)).toString(),
            title = field.getValue("title").jsonPrimitive.content, value = field.getValue("value").jsonPrimitive.content,
            isProtected = field.getValue("protected").jsonPrimitive.boolean)
    }
    fun withFields(metadata: String, next: List<VaultCustomField>): String {
        val old = fields(metadata).zip(MdbxApiTokenMetadata.fields(metadata)).associate { it.first.id to it.second.jsonObject }
        val used = old.keys.mapNotNull(String::toLongOrNull).toMutableSet()
        var fresh = -1L
        val replacement = next.map { field ->
            val previous = old[field.id]
            val id = if (previous != null) field.id.toLong() else { while (fresh in used) fresh--; fresh.also { used += it; fresh-- } }
            JsonObject(previous.orEmpty() + (if (previous == null) mapOf("id" to JsonPrimitive(id)) else emptyMap()) + mapOf("title" to JsonPrimitive(field.title),
                "value" to JsonPrimitive(field.value), "protected" to JsonPrimitive(field.isProtected)))
        }
        val result = JsonObject(requireNotNull(MdbxApiTokenMetadata.decode(metadata)) + ("custom_fields" to JsonArray(replacement))).toString()
        require(MdbxApiTokenMetadata.valid(result))
        return result
    }
    /** Future/damaged content is retained verbatim; known references must have exactly one authenticated owner asset. */
    fun validateChange(previous: String, next: String, attachments: List<VaultAttachment>): List<VaultAttachment> {
        val old = fields(previous); val current = fields(next)
        val unavailable = PasswordContentBlocks.read(old).filter { it.block == null }.map { it.token.removePrefix("BLOCK:") }
        unavailable.forEach { id ->
            val prefix = PasswordContentBlocks.PREFIX + id
            require(old.filter { it.title == prefix || it.title.startsWith("$prefix.") } == current.filter { it.title == prefix || it.title.startsWith("$prefix.") })
        }
        old.filter { EmbeddedWalletContent.isMetadata(it.title) }.groupBy { it.title }.forEach { (name, rows) ->
            if (rows.size != 1 || EmbeddedWalletContent.read(rows.single().value) !is EmbeddedWalletContent.ReadResult.Available)
                require(rows == current.filter { it.title == name }) { "Unsupported wallet content must be retained" }
        }
        PasswordContentBlocks.read(current).filter { it.block == null }.forEach { stored ->
            val prefix = PasswordContentBlocks.PREFIX + stored.token.removePrefix("BLOCK:")
            require(old.filter { it.title == prefix || it.title.startsWith("$prefix.") } == current.filter { it.title == prefix || it.title.startsWith("$prefix.") })
        }
        current.filter { EmbeddedWalletContent.isMetadata(it.title) }.groupBy { it.title }.forEach { (name, rows) ->
            if (rows.size != 1 || EmbeddedWalletContent.read(rows.single().value) !is EmbeddedWalletContent.ReadResult.Available)
                require(rows == old.filter { it.title == name }) { "Unreadable new wallet content" }
        }
        val oldNames = old.filter { managed(it.title) }.mapTo(hashSetOf()) { it.title }
        old.filter { managed(it.title) && !PasswordContentBlocks.owns(it.title) && !EmbeddedWalletContent.isMetadata(it.title) &&
            it.title != EntryContentFields.ORDER }.groupBy { it.title }.forEach { (name, rows) -> require(rows == current.filter { it.title == name }) }
        current.filter { managed(it.title) && it.title !in oldNames && !PasswordContentBlocks.owns(it.title) &&
            !EmbeddedWalletContent.isMetadata(it.title) && it.title != EntryContentFields.ORDER }.forEach { error("Unknown content kind") }
        return embeddedWalletAssetRequirements(current).map { resolveEmbeddedWalletAttachment(it, attachments) }
    }
    fun attachment(file: MdbxAttachment) = VaultAttachment(file.id, VaultAttachment.SOURCE_LOCAL, file.name,
        file.mimeType ?: "application/octet-stream", file.size, file.sha256, createdAtEpochMillis = 0, updatedAtEpochMillis = 0)
    fun attachment(upload: MdbxUpload, id: String) = VaultAttachment(id, VaultAttachment.SOURCE_LOCAL, upload.name,
        upload.mimeType ?: "application/octet-stream", upload.bytes.size.toLong(), digest(upload.bytes), createdAtEpochMillis = 0, updatedAtEpochMillis = 0)
    fun digest(bytes: ByteArray): String = passwordContentSha256(bytes).let { hash ->
        try { hash.joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') } } finally { hash.fill(0) }
    }
}
