package com.monicapass.kmp.domain

import kotlinx.serialization.json.*

/** A complete copy is private to one password editor until its single parent save succeeds. */
data class PreparedLocalWalletCopy(
    val ownerId: String,
    val generation: Long,
    val fieldName: String,
    val snapshotJson: String,
    val attachments: List<VaultAttachment>,
) {
    override fun toString() = "PreparedLocalWalletCopy(assets=${attachments.size}, redacted)"
}

internal data class EmbeddedWalletAssetRequirement(val name: String, val size: Long, val sha256: String)
internal data class LocalWalletCopyAsset(val source: VaultAttachment, val name: String, val role: String)
internal data class LocalWalletCopyPlan(val fieldName: String, val snapshot: JsonObject, val assets: List<LocalWalletCopyAsset>)

private const val EMBEDDED_WALLET_PREFIX = "monica.content.wallet."
private val walletJson = Json { encodeDefaults = true }
private val inlineWalletReference = Regex("monica-image://([^\\)\\s]+)")
private val supportedWalletKinds = setOf("BANK_CARD", "DOCUMENT", "ADDRESS", "NOTE")
private val supportedAssetRoles = setOf("CARD_FACE", "FRONT", "BACK", "INLINE_IMAGE", "ATTACHMENT")

internal fun VaultSecureItem.canCopyLocalWallet(): Boolean = !isDeleted &&
    itemType in setOf(VaultSecureItemType.BANK_CARD, VaultSecureItemType.DOCUMENT, VaultSecureItemType.BILLING_ADDRESS, VaultSecureItemType.NOTE) &&
    keepassDatabaseId == null && mdbxDatabaseId == null && bitwardenVaultId == null &&
    keepassEntryUuid == null && keepassGroupUuid == null && keepassGroupPath == null &&
    mdbxFolderId == null && bitwardenCipherId == null && bitwardenFolderId == null && bitwardenRevisionDate == null &&
    !bitwardenLocalModified && replicaGroupId == null && syncStatus == "NONE"

/** Pure inventory and reference mapping. No file is written before all references are unambiguous. */
internal fun planLocalWalletCopy(source: VaultSecureItem, createId: () -> String): LocalWalletCopyPlan {
    require(source.canCopyLocalWallet()) { "Only an available local item can be copied" }
    val kind = when (source.itemType) {
        VaultSecureItemType.BANK_CARD -> "BANK_CARD"
        VaultSecureItemType.DOCUMENT -> "DOCUMENT"
        VaultSecureItemType.BILLING_ADDRESS -> "ADDRESS"
        VaultSecureItemType.NOTE -> "NOTE"
        else -> error("Unsupported wallet type")
    }
    var data = when (source.itemType) {
        VaultSecureItemType.BANK_CARD -> walletJson.encodeToJsonElement(requireNotNull(source.bankCard))
        VaultSecureItemType.DOCUMENT -> walletJson.encodeToJsonElement(requireNotNull(source.document))
        VaultSecureItemType.BILLING_ADDRESS -> walletJson.encodeToJsonElement(requireNotNull(source.billingAddress))
        VaultSecureItemType.NOTE -> walletJson.encodeToJsonElement(requireNotNull(source.note))
        else -> error("Unsupported wallet type")
    }.jsonObject
    val originals = source.attachments.filterNot { it.isDeleted }
    require(originals.map { it.id }.distinct().size == originals.size) { "Ambiguous attachment inventory" }
    require(originals.all { it.source == VaultAttachment.SOURCE_LOCAL && it.sizeBytes in 0..32L * 1024 * 1024 }) {
        "All copied attachments must be readable local files of at most 32 MB"
    }
    val names = originals.associate { it.id to "wallet-${createId()}" }
    require(names.values.distinct().size == originals.size)
    fun resolve(reference: String): VaultAttachment = originals.filter { it.id == reference || it.fileName == reference }
        .singleOrNull() ?: error("Missing or ambiguous wallet asset")
    val face = (data["cardFace"] as? JsonObject)?.get("imageAttachmentName")?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
    val faceId = face?.let { resolve(it).id }
    val legacyIds = source.imageReferences.map { resolve(it).id }.distinct()
    val oldContent = data["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
    val inlineIds = if (kind == "NOTE") inlineWalletReference.findAll(oldContent).map { resolve(it.groupValues[1]).id }.toSet() else emptySet()
    if (faceId != null) data = JsonObject(data + ("cardFace" to JsonObject(data.getValue("cardFace").jsonObject +
        ("imageAttachmentName" to JsonPrimitive(names.getValue(faceId))))))
    if (kind == "NOTE") {
        var content = inlineWalletReference.replace(oldContent) { match -> "monica-image://${names.getValue(resolve(match.groupValues[1]).id)}" }
        val missing = legacyIds.filterNot { it in inlineIds }
        if (missing.isNotEmpty()) content = content.trimEnd() + (if (content.isBlank()) "" else "\n\n") +
            missing.joinToString("\n") { "![](monica-image://${names.getValue(it)})" }
        data = JsonObject(data + ("content" to JsonPrimitive(content)))
    }
    val assets = originals.map { attachment -> LocalWalletCopyAsset(attachment, names.getValue(attachment.id), when {
        attachment.id == faceId -> "CARD_FACE"
        kind == "NOTE" && (attachment.id in inlineIds || attachment.id in legacyIds) -> "INLINE_IMAGE"
        attachment.walletPhotoRole == VaultAttachment.PHOTO_FRONT || attachment.id == legacyIds.getOrNull(0) -> "FRONT"
        attachment.walletPhotoRole == VaultAttachment.PHOTO_BACK || attachment.id == legacyIds.getOrNull(1) -> "BACK"
        else -> "ATTACHMENT"
    }) }
    val snapshot = buildJsonObject {
        put("version", 1); put("id", createId()); put("kind", kind); put("title", source.title)
        put("notes", source.notes); put("favorite", source.isFavorite); put("data", data)
        put("assets", JsonArray(emptyList()))
    }
    return LocalWalletCopyPlan(EMBEDDED_WALLET_PREFIX + kind.lowercase(), snapshot, assets)
}

internal fun LocalWalletCopyPlan.completedSnapshot(copied: List<VaultAttachment>): String {
    require(copied.size == assets.size)
    val values = assets.zip(copied).map { (asset, copy) ->
        require(asset.name == copy.id)
        buildJsonObject {
            put("name", asset.name); put("displayName", copy.fileName); put("mimeType", copy.mimeType)
            put("role", asset.role); put("size", copy.sizeBytes); put("sha256", requireNotNull(copy.sha256Hex))
            // Future photo-role metadata is retained even when this version cannot display it.
            asset.source.walletPhotoRole?.let { put("originalPhotoRole", it) }
        }
    }
    return JsonObject(snapshot + ("assets" to JsonArray(values))).toString()
}

/** Opaque/future envelopes are preserved without interpretation. Known envelopes require complete references. */
internal fun embeddedWalletAssetRequirements(fields: List<VaultCustomField>): List<EmbeddedWalletAssetRequirement> {
    val requirements = mutableListOf<EmbeddedWalletAssetRequirement>()
    fields.filter { it.title.startsWith(EMBEDDED_WALLET_PREFIX) }.forEach { field ->
        val raw = runCatching { Json.parseToJsonElement(field.value).jsonObject }.getOrNull() ?: return@forEach
        val kind = (raw["kind"] as? JsonPrimitive)?.contentOrNull
        if ((raw["version"] as? JsonPrimitive)?.intOrNull != 1 || kind !in supportedWalletKinds) return@forEach
        val array = raw["assets"] as? JsonArray ?: return@forEach
        if (array.any { ((it as? JsonObject)?.get("role") as? JsonPrimitive)?.contentOrNull !in supportedAssetRoles }) return@forEach
        require(field.title == EMBEDDED_WALLET_PREFIX + kind!!.lowercase()) { "Mismatched wallet metadata" }
        val assets = array.map { value ->
            val asset = value.jsonObject
            EmbeddedWalletAssetRequirement(asset.getValue("name").jsonPrimitive.content,
                asset.getValue("size").jsonPrimitive.long, asset.getValue("sha256").jsonPrimitive.content).also {
                require(it.name.matches(Regex("wallet-[a-zA-Z0-9-]+")) && it.size >= 0 && it.sha256.matches(Regex("[a-f0-9]{64}")))
            }
        }
        require(assets.map { it.name }.distinct().size == assets.size) { "Ambiguous wallet assets" }
        val data = raw["data"] as? JsonObject ?: error("Missing wallet content")
        val names = assets.mapTo(hashSetOf()) { it.name }
        (data["cardFace"] as? JsonObject)?.get("imageAttachmentName")?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)?.let {
            require(it in names) { "Missing card-face asset" }
        }
        if (kind == "NOTE") inlineWalletReference.findAll(data["content"]?.jsonPrimitive?.contentOrNull.orEmpty()).forEach {
            require(it.groupValues[1] in names) { "Missing inline-image asset" }
        }
        requirements += assets
    }
    require(requirements.groupBy { it.name }.values.all { it.distinct().size == 1 }) { "Conflicting wallet assets" }
    return requirements.distinct()
}

internal fun resolveEmbeddedWalletAttachment(requirement: EmbeddedWalletAssetRequirement, attachments: List<VaultAttachment>): VaultAttachment {
    val matching = attachments.filter { !it.isDeleted && (it.id == requirement.name || it.fileName == requirement.name) }.distinct()
    val file = matching.singleOrNull() ?: error("Missing or ambiguous parent wallet attachment")
    require(file.source == VaultAttachment.SOURCE_LOCAL && file.sizeBytes == requirement.size && file.sha256Hex == requirement.sha256) {
        "Parent wallet attachment metadata does not match"
    }
    return file
}

/** Shared project metadata may reuse an existing primary asset only when every row registers it. */
internal fun completeEmbeddedWalletAttachments(fields: List<VaultCustomField>, current: List<VaultAttachment>, candidates: List<VaultAttachment>,
    unchangedFields: List<VaultCustomField> = emptyList()): List<VaultAttachment> {
    val all = current + candidates
    require(all.groupBy { it.id }.values.all { it.distinct().size == 1 }) { "Conflicting attachment identities" }
    val required = embeddedWalletAssetRequirements(fields.filterNot { it in unchangedFields }).map { resolveEmbeddedWalletAttachment(it, all.distinct()) }
    return (current + required).distinctBy { it.id }
}
