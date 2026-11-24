package com.monicapass.kmp.ui.password

import com.monicapass.kmp.domain.*
import kotlinx.serialization.json.*
import kotlin.test.*

class EmbeddedWalletCopyMappingTest {
    private val hash = "a".repeat(64)
    private fun file(id: String = "wallet-file") = VaultAttachment(id, VaultAttachment.SOURCE_LOCAL, "proof.bin", sizeBytes = 3,
        sha256Hex = hash, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
    private fun wallet() = EmbeddedWalletContent.create(EmbeddedWalletContent.Kind.NOTE, "Note",
        buildJsonObject { put("content", "![proof](monica-image://wallet-file)"); put("futureData", buildJsonObject { put("nested", 17) }) })
        .withAssets(listOf(EmbeddedWalletContent.Asset("wallet-file", "proof.bin", "application/octet-stream", EmbeddedWalletContent.AssetRole.INLINE_IMAGE, 3, hash)))

    @Test fun retainedAssetsAndNestedEnvelopeExtensionsRemainVerbatimDuringEditing() {
        val initial = wallet()
        val raw = JsonObject(initial.raw + mapOf("futureEnvelope" to JsonPrimitive("keep"), "assets" to JsonArray(initial.raw.getValue("assets").jsonArray.map {
            JsonObject(it.jsonObject + ("futureAsset" to buildJsonObject { put("value", "keep") }))
        })))
        val original = assertIs<EmbeddedWalletContent.ReadResult.Available>(EmbeddedWalletContent.read(raw.toString())).snapshot
        val edited = original.edited("Renamed", "", buildJsonObject { put("content", "![proof](monica-image://wallet-file)\nchanged") })
            .withAssets(original.assets)
        assertEquals(raw["futureEnvelope"], edited.raw["futureEnvelope"])
        assertEquals(raw.getValue("assets"), edited.raw.getValue("assets"))
        assertEquals(initial.itemData["futureData"], edited.itemData["futureData"])
    }

    @Test fun copyResultChangesOnlyCapturedSlotAndKeepsOtherFieldsAndAttachmentIdentity() {
        val snapshot = wallet()
        val copy = PreparedLocalWalletCopy("owner", 5, EmbeddedWalletContent.fieldName(snapshot.kind), snapshot.encode(), listOf(file()))
        val unrelated = VaultCustomField("unrelated", "monica.content.future", "opaque", true)
        val original = PasswordEntryDraft(title = "Parent", username = "current", customFields = listOf(unrelated))
        val changed = applyPreparedWalletCopy(original, copy, emptyList())
        assertEquals("current", changed.username)
        assertTrue(unrelated in changed.customFields)
        assertEquals(listOf(file()), changed.attachments)
        assertEquals("owner", changed.attachmentDraftOwnerId)
        assertEquals(snapshot.encode(), changed.customFields.single { it.title == copy.fieldName }.value)
        assertFails { applyPreparedWalletCopy(changed, copy, emptyList()) }
        assertEquals(listOf(unrelated), original.customFields)
    }

    @Test fun sharedExistingPrimaryAssetBecomesReadableOnEveryFinalProjectRow() {
        val snapshot = wallet()
        val shared = EmbeddedWalletContent.put(emptyList(), snapshot)
        val primary = VaultEntry("one", "Project", "a", "one", customFields = shared, attachments = listOf(file()))
        val sibling = VaultEntry("two", "Project", "b", "two")
        val groups = listOf(ProjectCredentialGroup.Group(username = "a", passwords = listOf(ProjectCredentialGroup.Password(value = "one", originalEntryId = "one"))),
            ProjectCredentialGroup.Group(username = "b", passwords = listOf(ProjectCredentialGroup.Password(value = "two", originalEntryId = "two"))))
        val saved = buildPasswordProjectSave(PasswordEntryDraft.fromEntry(primary), groups, listOf(primary, sibling), "00000000-0000-4000-8000-000000000001", "one")
        assertEquals(2, saved.drafts.size)
        saved.drafts.forEach { (_, row) ->
            val requirements = embeddedWalletAssetRequirements(row.customFields)
            assertEquals(1, requirements.size)
            assertEquals(file(), resolveEmbeddedWalletAttachment(requirements.single(), row.attachments))
        }
        assertTrue(sibling.attachments.isEmpty())
    }

    @Test fun conflictingOrMissingAssetCannotBePublishedAndUnknownOldMetadataRemainsOpaque() {
        val snapshot = wallet()
        val fields = EmbeddedWalletContent.put(emptyList(), snapshot)
        assertFails { completeEmbeddedWalletAttachments(fields, emptyList(), emptyList()) }
        assertFails { completeEmbeddedWalletAttachments(fields, listOf(file()), listOf(file().copy(sha256Hex = "b".repeat(64)))) }
        val future = listOf(VaultCustomField("future", "monica.content.wallet.note", """{"version":{"future":2},"kind":"NOTE","assets":[]}""", true))
        assertTrue(embeddedWalletAssetRequirements(future).isEmpty())
        assertEquals(emptyList(), completeEmbeddedWalletAttachments(future, emptyList(), emptyList()))
    }
}
