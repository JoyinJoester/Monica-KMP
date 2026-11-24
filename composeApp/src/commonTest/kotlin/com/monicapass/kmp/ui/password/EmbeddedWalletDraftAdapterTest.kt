package com.monicapass.kmp.ui.password

import com.monicapass.kmp.domain.*
import kotlinx.serialization.json.*
import kotlin.test.*

class EmbeddedWalletDraftAdapterTest {
    private val hash = "a".repeat(64)
    private val json = Json { encodeDefaults = true }
    private fun file(id: String, name: String = "$id.bin") = VaultAttachment(id, VaultAttachment.SOURCE_LOCAL,
        name, "image/png", 4, sha256Hex = hash, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
    private fun snapshot(name: String = "wallet-photo") = EmbeddedWalletContent.create(EmbeddedWalletContent.Kind.BANK_CARD,
        "Card", json.encodeToJsonElement(VaultBankCardData("1234", "Owner", "09", "2030",
            cardFace = VaultCardFaceConfig(name))).jsonObject).withAssets(listOf(
        EmbeddedWalletContent.Asset(name, "$name.png", "image/png", EmbeddedWalletContent.AssetRole.CARD_FACE, 4, hash)))

    @Test fun legacyFilenameReferencesProjectToRealIdsAndReturnWithoutLosingFutureData() {
        val original = snapshot("wallet-legacy")
        val raw = JsonObject(original.raw + mapOf(
            "futureEnvelope" to JsonPrimitive(7),
            "data" to JsonObject(original.itemData + ("futureData" to buildJsonObject { put("nested", true) })),
            "assets" to JsonArray(original.raw.getValue("assets").jsonArray.map { JsonObject(it.jsonObject + ("futureAsset" to JsonPrimitive("keep"))) })))
        val snapshot = assertIs<EmbeddedWalletContent.ReadResult.Available>(EmbeddedWalletContent.read(raw.toString())).snapshot
        val parentFile = file("legacy-id", "wallet-legacy")
        val adapter = EmbeddedWalletDraftAdapter(snapshot, listOf(parentFile))
        assertEquals("legacy-id", adapter.initial.bankCard!!.cardFace!!.imageAttachmentName)
        val result = adapter.complete(adapter.initial.copy(title = "Updated", isFavorite = true,
            bankCard = adapter.initial.bankCard!!.copy(cardholderName = "Changed")))
        assertEquals("wallet-legacy", result.snapshot.itemData.getValue("cardFace").jsonObject.getValue("imageAttachmentName").jsonPrimitive.content)
        assertEquals(raw["futureEnvelope"], result.snapshot.raw["futureEnvelope"])
        assertEquals(snapshot.itemData["futureData"], result.snapshot.itemData["futureData"])
        assertEquals("keep", result.snapshot.raw.getValue("assets").jsonArray.single().jsonObject.getValue("futureAsset").jsonPrimitive.content)
        assertEquals(listOf(parentFile), result.attachments)
        assertEquals(true, result.snapshot.raw.getValue("favorite").jsonPrimitive.boolean)
    }

    @Test fun childAssetRemovalRetainsSharedAndOpaqueParentReferences() {
        val photo = file("wallet-photo")
        val original = snapshot()
        val adapter = EmbeddedWalletDraftAdapter(original, listOf(photo))
        val removed = adapter.complete(adapter.initial.copy(attachments = emptyList(), bankCard = adapter.initial.bankCard!!.copy(cardFace = null)))
        val ownFields = EmbeddedWalletContent.put(emptyList(), original)
        val sibling = file("parent-sibling")
        val draft = PasswordEntryDraft(title = "Parent", username = "unchanged", customFields = ownFields, attachments = listOf(photo, sibling))
        val updated = applyEmbeddedWalletDraft(draft, removed, ownFields, "owner")
        assertEquals(listOf(sibling), updated.attachments)
        assertEquals("unchanged", updated.username)
        val shared = EmbeddedWalletContent.create(EmbeddedWalletContent.Kind.DOCUMENT, "Shared", buildJsonObject {})
            .withAssets(original.assets)
        val sharedDraft = draft.copy(customFields = EmbeddedWalletContent.put(ownFields, shared))
        assertEquals(listOf(photo, sibling), applyEmbeddedWalletDraft(sharedDraft, removed, ownFields, "owner").attachments)
        val opaque = VaultCustomField("future", "monica.content.wallet.future", """{"version":2,"assets":["wallet-photo"]}""", true)
        assertEquals(listOf(photo, sibling), applyEmbeddedWalletDraft(draft.copy(customFields = ownFields + opaque), removed, ownFields, "owner").attachments)
    }

    @Test fun newAssetsAndMetadataPublishTogetherOnlyToCapturedSlot() {
        val initial = EmbeddedWalletContent.create(EmbeddedWalletContent.Kind.BANK_CARD, "Empty", json.encodeToJsonElement(VaultBankCardData("", "", "", "")).jsonObject)
        val adapter = EmbeddedWalletDraftAdapter(initial, emptyList())
        val photo = file("wallet-new").copy(walletPhotoRole = VaultAttachment.PHOTO_FRONT)
        val result = adapter.complete(adapter.initial.copy(attachments = listOf(photo)))
        val draft = PasswordEntryDraft(title = "Parent", password = "same")
        val updated = applyEmbeddedWalletDraft(draft, result, emptyList(), "captured-owner")
        assertEquals("same", updated.password)
        assertEquals("captured-owner", updated.attachmentDraftOwnerId)
        assertEquals(listOf(photo), updated.attachments)
        assertEquals(EmbeddedWalletContent.AssetRole.FRONT, result.snapshot.assets.single().role)
        assertFails { applyEmbeddedWalletDraft(updated, result, emptyList(), "other-owner") }
        assertTrue(draft.customFields.isEmpty()); assertTrue(draft.attachments.isEmpty())
    }

    @Test fun missingAmbiguousChangedIdentityAndDanglingFaceCannotBeProjectedOrPublished() {
        val original = snapshot()
        assertFails { EmbeddedWalletDraftAdapter(original, emptyList()) }
        assertFails { EmbeddedWalletDraftAdapter(original, listOf(file("wallet-photo"), file("other", "wallet-photo"))) }
        val adapter = EmbeddedWalletDraftAdapter(original, listOf(file("wallet-photo")))
        assertFails { adapter.complete(adapter.initial.copy(id = "different")) }
        assertFails { adapter.complete(adapter.initial.copy(attachments = emptyList())) }
        assertFails { EmbeddedWalletDraftAdapter(original, listOf(file("wallet-photo").copy(sha256Hex = "b".repeat(64)))) }
    }

    @Test fun noteInlineReferencesRoundTripThroughRealAttachmentIdentity() {
        val original = EmbeddedWalletContent.create(EmbeddedWalletContent.Kind.NOTE, "Note", json.encodeToJsonElement(
            VaultNoteData("![photo](monica-image://wallet-inline)", isMarkdown = true)).jsonObject).withAssets(listOf(
            EmbeddedWalletContent.Asset("wallet-inline", "photo.png", "image/png", EmbeddedWalletContent.AssetRole.INLINE_IMAGE, 4, hash)))
        val adapter = EmbeddedWalletDraftAdapter(original, listOf(file("stored-inline-id", "wallet-inline")))
        assertEquals("![photo](monica-image://stored-inline-id)", adapter.initial.note!!.content)
        val result = adapter.complete(adapter.initial.copy(note = adapter.initial.note!!.copy(content = adapter.initial.note!!.content + "\nchanged")))
        assertEquals("![photo](monica-image://wallet-inline)\nchanged", result.snapshot.itemData.getValue("content").jsonPrimitive.content)
        assertEquals(EmbeddedWalletContent.AssetRole.INLINE_IMAGE, result.snapshot.assets.single().role)
    }

    @Test fun cardPickerSearchesTitleSourceBankAndLastDigitsWithoutUnindexedSecretMatching() {
        val item = VaultSecureItem("card", VaultSecureItemType.BANK_CARD, "Everyday card",
            bankCard = VaultBankCardData("4111 2222 3333 4444", "Example Holder", "", "", bankName = "Example Bank", brand = "Visa", nickname = "Travel"))
        listOf("everyday", "bank", "Monica", "4444", " 4444 ", "").forEach { assertTrue(matchesEmbeddedWalletQuery(item, it), it) }
        assertFalse(matchesEmbeddedWalletQuery(item, "2222"))
        listOf("holder", "VISA", "travel").forEach { assertFalse(matchesEmbeddedWalletQuery(item, it), it) }
        assertFalse(matchesEmbeddedWalletQuery(item, "unrelated"))
        assertEquals("Example Bank · Example Holder", embeddedWalletCopyDetail(item))
    }

    @Test fun newBlankChildCanReplacePreviousEmbeddedAssetsWithoutRemovingParentSibling() {
        val original = snapshot()
        val fields = EmbeddedWalletContent.put(emptyList(), original)
        val sibling = file("parent-file")
        val draft = PasswordEntryDraft(title = "Parent", customFields = fields, attachments = listOf(file("wallet-photo"), sibling))
        val replacement = EmbeddedWalletContent.create(EmbeddedWalletContent.Kind.BANK_CARD, "Replacement",
            json.encodeToJsonElement(VaultBankCardData("", "", "", "")).jsonObject)
        val adapter = EmbeddedWalletDraftAdapter(replacement, draft.attachments)
        val changed = applyEmbeddedWalletDraft(draft, adapter.complete(adapter.initial), fields, "owner")
        assertEquals(listOf(sibling), changed.attachments)
        assertEquals("Replacement", assertIs<EmbeddedWalletContent.ReadResult.Available>(readPasswordWallet(changed.customFields,
            EmbeddedWalletContent.Kind.BANK_CARD)).snapshot.title)
    }
}
