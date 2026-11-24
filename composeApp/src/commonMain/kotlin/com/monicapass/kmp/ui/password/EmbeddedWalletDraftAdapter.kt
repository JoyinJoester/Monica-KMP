package com.monicapass.kmp.ui.password

import com.monicapass.kmp.domain.*
import kotlinx.serialization.json.*

private val embeddedDraftJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

internal data class EmbeddedWalletDraftResult(
    val snapshot: EmbeddedWalletContent.Snapshot,
    val attachments: List<VaultAttachment>,
    val originalAttachmentIds: Set<String>,
)

/** The editable model is a projection; publication always patches the original envelope. */
internal class EmbeddedWalletDraftAdapter(val snapshot: EmbeddedWalletContent.Snapshot,
    parentAttachments: List<VaultAttachment>) {
    private val originals = snapshot.assets.associate { asset -> asset.name to resolveEmbeddedWalletAttachment(
        EmbeddedWalletAssetRequirement(asset.name, asset.size, asset.sha256), parentAttachments) }
    private val namesById = originals.entries.associate { (name, file) -> file.id to name }
    init { require(namesById.size == originals.size) { "Ambiguous embedded attachment identity" } }

    val initial: VaultSecureItem = run {
        val data = remapReferences(snapshot.itemData) { name -> originals[name]?.id ?: error("Missing embedded asset") }
        val attachments = snapshot.assets.map { asset -> originals.getValue(asset.name).copy(walletPhotoRole = when (asset.role) {
            EmbeddedWalletContent.AssetRole.FRONT -> VaultAttachment.PHOTO_FRONT
            EmbeddedWalletContent.AssetRole.BACK -> VaultAttachment.PHOTO_BACK
            else -> originals.getValue(asset.name).walletPhotoRole
        }) }
        VaultSecureItem(snapshot.id, snapshot.kind.itemType, snapshot.title, notes = snapshot.notes,
            isFavorite = (snapshot.raw["favorite"] as? JsonPrimitive)?.booleanOrNull == true, attachments = attachments,
            bankCard = if (snapshot.kind == EmbeddedWalletContent.Kind.BANK_CARD) embeddedDraftJson.decodeFromJsonElement<VaultBankCardData>(data) else null,
            document = if (snapshot.kind == EmbeddedWalletContent.Kind.DOCUMENT) embeddedDraftJson.decodeFromJsonElement<VaultDocumentData>(data) else null,
            billingAddress = if (snapshot.kind == EmbeddedWalletContent.Kind.ADDRESS) embeddedDraftJson.decodeFromJsonElement<VaultBillingAddressData>(data) else null,
            note = if (snapshot.kind == EmbeddedWalletContent.Kind.NOTE) embeddedDraftJson.decodeFromJsonElement<VaultNoteData>(data) else null)
    }

    fun complete(item: VaultSecureItem): EmbeddedWalletDraftResult {
        require(item.id == snapshot.id && item.itemType == snapshot.kind.itemType)
        val files = item.attachments.filterNot { it.isDeleted }
        require(files.map { it.id }.distinct().size == files.size)
        fun name(id: String): String = namesById[id] ?: id.also { require(it.matches(Regex("wallet-[a-zA-Z0-9-]+"))) }
        var data = when (snapshot.kind) {
            EmbeddedWalletContent.Kind.BANK_CARD -> embeddedDraftJson.encodeToJsonElement(requireNotNull(item.bankCard))
            EmbeddedWalletContent.Kind.DOCUMENT -> embeddedDraftJson.encodeToJsonElement(requireNotNull(item.document))
            EmbeddedWalletContent.Kind.ADDRESS -> embeddedDraftJson.encodeToJsonElement(requireNotNull(item.billingAddress))
            EmbeddedWalletContent.Kind.NOTE -> embeddedDraftJson.encodeToJsonElement(requireNotNull(item.note))
        }.jsonObject
        val faceId = (data["cardFace"] as? JsonObject)?.get("imageAttachmentName")?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
        val inlineIds = if (snapshot.kind == EmbeddedWalletContent.Kind.NOTE)
            inlineImage.findAll(data["content"]?.jsonPrimitive?.contentOrNull.orEmpty()).map { it.groupValues[1] }.toSet() else emptySet()
        require(listOfNotNull(faceId).all { id -> files.any { it.id == id } } && inlineIds.all { id -> files.any { it.id == id } }) { "Missing child asset" }
        data = remapReferences(data, ::name)
        val assets = files.map { file ->
            require(file.source == VaultAttachment.SOURCE_LOCAL)
            EmbeddedWalletContent.Asset(name(file.id), file.fileName, file.mimeType, when {
                file.id == faceId -> EmbeddedWalletContent.AssetRole.CARD_FACE
                file.id in inlineIds -> EmbeddedWalletContent.AssetRole.INLINE_IMAGE
                file.walletPhotoRole == VaultAttachment.PHOTO_FRONT -> EmbeddedWalletContent.AssetRole.FRONT
                file.walletPhotoRole == VaultAttachment.PHOTO_BACK -> EmbeddedWalletContent.AssetRole.BACK
                else -> EmbeddedWalletContent.AssetRole.ATTACHMENT
            }, file.sizeBytes, requireNotNull(file.sha256Hex))
        }
        val updated = snapshot.edited(item.title, item.notes, data).withFavorite(item.isFavorite).withAssets(assets)
        // Role projection must not silently replace a parent's shared attachment descriptor.
        val stored = files.map { file -> namesById[file.id]?.let(originals::get) ?: file }
        return EmbeddedWalletDraftResult(updated, stored, originals.values.mapTo(hashSetOf()) { it.id })
    }

    private fun remapReferences(data: JsonObject, map: (String) -> String): JsonObject {
        var result = data
        val face = data["cardFace"] as? JsonObject
        val name = face?.get("imageAttachmentName")?.jsonPrimitive?.contentOrNull?.takeIf(String::isNotBlank)
        if (name != null) result = JsonObject(result + ("cardFace" to JsonObject(requireNotNull(face) + ("imageAttachmentName" to JsonPrimitive(map(name))))))
        if (snapshot.kind == EmbeddedWalletContent.Kind.NOTE) {
            val content = data["content"]?.jsonPrimitive?.contentOrNull.orEmpty()
            result = JsonObject(result + ("content" to JsonPrimitive(inlineImage.replace(content) { "monica-image://${map(it.groupValues[1])}" })))
        }
        return result
    }

    private companion object { val inlineImage = Regex("monica-image://([^\\)\\s]+)") }
}

internal fun applyEmbeddedWalletDraft(draft: PasswordEntryDraft, result: EmbeddedWalletDraftResult,
    expectedSlot: List<VaultCustomField>, ownerId: String): PasswordEntryDraft {
    val name = EmbeddedWalletContent.fieldName(result.snapshot.kind)
    require(draft.customFields.filter { it.title == name } == expectedSlot) { "Wallet draft changed during editing" }
    val updated = applyPasswordWallet(draft, result.snapshot)
    val otherFields = updated.customFields.filter { EmbeddedWalletContent.isMetadata(it.title) && it.title != name }
    val unknownContent = otherFields.any { EmbeddedWalletContent.read(it.value) !is EmbeddedWalletContent.ReadResult.Available }
    val retained = result.attachments.mapTo(hashSetOf()) { it.id }
    val previousIds = result.originalAttachmentIds + embeddedWalletAssetRequirements(expectedSlot)
        .map { resolveEmbeddedWalletAttachment(it, draft.attachments).id }
    val otherNames = embeddedWalletAssetRequirements(otherFields).mapTo(hashSetOf()) { it.name }
    val current = draft.attachments.filter { file ->
        file.id !in previousIds || file.id in retained || !file.id.startsWith("wallet-") ||
            unknownContent || file.id in otherNames || file.fileName in otherNames
    }
    return updated.copy(attachments = completeEmbeddedWalletAttachments(updated.customFields, current,
        result.attachments, draft.customFields.filterNot { it.title == name }), attachmentDraftOwnerId = ownerId)
}
