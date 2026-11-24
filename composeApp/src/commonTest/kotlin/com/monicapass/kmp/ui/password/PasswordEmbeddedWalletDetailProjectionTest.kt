package com.monicapass.kmp.ui.password

import com.monicapass.kmp.domain.*
import kotlinx.serialization.json.*
import kotlin.test.*

class PasswordEmbeddedWalletDetailProjectionTest {
    @Test fun legacyContactAndAddressMergeOnceInStoredOrderAndPreserveConflictingExtras() {
        val fields = listOf(
            field(EntryContentFields.ORDER, "CONTACT,PAYMENT,ADDRESS"),
            field(EntryContentFields.key("CONTACT", "fullName"), "Contact name", true),
            field(EntryContentFields.key("ADDRESS", "fullName"), "Address name"),
            field(EntryContentFields.key("ADDRESS", "company"), "Synthetic company"),
            field(EntryContentFields.key("PAYMENT", "bankName"), "Synthetic bank"))
        val entry = VaultEntry("parent", "Parent", "u", "p", addressLine = "42 Example St", email = "example@invalid.test",
            creditCardNumber = "4111", creditCardHolder = "Holder", creditCardExpiry = "12/2030", customFields = fields)
        val snapshots = passwordDetailWalletSnapshots(entry, "Payment", "Address")
        assertEquals(listOf(EmbeddedWalletContent.Kind.ADDRESS, EmbeddedWalletContent.Kind.BANK_CARD), snapshots.map { it.kind })
        val address = snapshots.first().itemData
        assertEquals("Address name", address.getValue("fullName").jsonPrimitive.content)
        val conflict = address.getValue("customFields").jsonArray.single().jsonObject
        assertEquals("contact.fullName", conflict.getValue("label").jsonPrimitive.content)
        assertEquals("Contact name", conflict.getValue("value").jsonPrimitive.content)
        assertEquals("HIDDEN", conflict.getValue("type").jsonPrimitive.content)
        assertEquals("Synthetic bank", snapshots.last().itemData.getValue("bankName").jsonPrimitive.content)
        assertEquals(fields, entry.customFields)
        assertTrue(snapshots.all { it.assets.isEmpty() })
    }

    @Test fun unknownOrDuplicateSavedWalletNeverFallsBackToLegacyFields() {
        val name = EmbeddedWalletContent.fieldName(EmbeddedWalletContent.Kind.BANK_CARD)
        val malformed = field(name, "{future-format}")
        val entry = VaultEntry("parent", "Parent", "u", "p", creditCardNumber = "4111", customFields = listOf(malformed))
        assertTrue(hasPasswordWalletSection(entry, EmbeddedWalletContent.Kind.BANK_CARD))
        assertTrue(passwordDetailWalletSnapshots(entry, "Payment", "Address").isEmpty())
        val snapshot = EmbeddedWalletContent.create(EmbeddedWalletContent.Kind.BANK_CARD, "Stored", buildJsonObject {
            put("cardNumber", "5555"); put("cardholderName", ""); put("expiryMonth", ""); put("expiryYear", "")
        })
        val duplicate = entry.copy(customFields = listOf(field(name, snapshot.encode()), field(name, snapshot.encode())))
        assertTrue(passwordDetailWalletSnapshots(duplicate, "Payment", "Address").isEmpty())
        assertEquals(malformed.value, entry.customFields.single().value)
    }

    @Test fun parentAttachmentListExcludesKnownAssetByIdOrLegacyNameAndPreservesOrdinaryFiles() {
        val asset = EmbeddedWalletContent.Asset("wallet-old-name", "shown.bin", "application/octet-stream",
            EmbeddedWalletContent.AssetRole.ATTACHMENT, 4, "a".repeat(64))
        val snapshot = EmbeddedWalletContent.create(EmbeddedWalletContent.Kind.NOTE, "Note", buildJsonObject { put("content", "text") }).withAssets(listOf(asset))
        val legacy = VaultAttachment("legacy-attachment-id", VaultAttachment.SOURCE_LOCAL, asset.name, asset.mimeType, 4,
            createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        val ordinary = VaultAttachment("ordinary", VaultAttachment.SOURCE_LOCAL, "ordinary.bin", "application/octet-stream", 2,
            createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        val entry = VaultEntry("parent", "Parent", "u", "p", customFields = listOf(field(EmbeddedWalletContent.fieldName(snapshot.kind), snapshot.encode())),
            attachments = listOf(legacy, ordinary))
        assertEquals(setOf(legacy.id), passwordEmbeddedAssetIds(entry))
        assertEquals(setOf(asset.name), passwordEmbeddedAssetIds(entry.copy(attachments = listOf(legacy.copy(id = asset.name, fileName = "shown.bin"), ordinary))))
    }

    @Test fun opaqueWalletKeepsPossibleManagedAssetsOutOfOrdinaryDeletionWithoutHidingOtherFiles() {
        val managed = VaultAttachment("wallet-unknown", VaultAttachment.SOURCE_LOCAL, "saved.bin", "application/octet-stream", 3,
            createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
        val ordinary = managed.copy(id = "ordinary", fileName = "report.bin")
        val entry = VaultEntry("parent", "Parent", "u", "p", customFields = listOf(field("monica.content.wallet.future", "unknown envelope")),
            attachments = listOf(managed, ordinary))
        assertEquals(setOf(managed.id), passwordEmbeddedAssetIds(entry))
        assertEquals(listOf(managed, ordinary), entry.attachments)
    }

    private fun field(name: String, value: String, hidden: Boolean = false) = VaultCustomField("field-$name-$value", name, value, isProtected = hidden)
}
