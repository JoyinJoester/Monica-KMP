package com.monicapass.kmp.ui.password

import com.monicapass.kmp.domain.*
import kotlinx.serialization.json.*
import kotlin.test.*

class PasswordDetailContentPlanTest {
    @Test fun savedInterleavingKeepsPrimarySeparateAndRemovesOnlyMissingOrDuplicateLayoutTokens() {
        val block = block(BLOCK_ID)
        val savedOrder = listOf("NOTES", credential(B), blockToken(BLOCK_ID), "DOCUMENT", "CUSTOM_FIELDS", "PAYMENT",
            "ATTACHMENTS", "CONTACT", "ADDRESS", credential(A), credential(MISSING), blockToken(MISSING), "FUTURE_SECTION", "NOTES")
        val shared = PasswordContentBlocks.put(listOf(field(EntryContentFields.ORDER, savedOrder.joinToString(",")),
            field("monica.content.wallet.document", "opaque document")), block)
        val rows = rows(shared)
        val before = rows.toList()
        val plan = passwordDetailContentPlan(rows.first(), rows.reversed())

        assertEquals(A, plan.primaryGroup?.id)
        assertEquals("primary-user", plan.primaryGroup?.username)
        assertEquals(listOf("primary-secret"), plan.primaryGroup?.passwords?.map { it.value })
        assertEquals(setOf(credential(B)), plan.additionalGroups.keys)
        assertEquals("additional-user", plan.additionalGroups.getValue(credential(B)).username)
        assertEquals(listOf("NOTES", credential(B), blockToken(BLOCK_ID), "DOCUMENT", "CUSTOM_FIELDS", "PAYMENT",
            "ATTACHMENTS", "ADDRESS", "AUTHENTICATOR"), plan.tokens)
        assertEquals("DOCUMENT", plan.firstWalletToken)
        assertEquals(block, plan.blocks.getValue(blockToken(BLOCK_ID)).block)
        assertTrue(plan.unreadableCredentialRows.isEmpty())
        assertEquals(before, rows)
        assertEquals(savedOrder.joinToString(","), rows.first().customFields.single { it.title == EntryContentFields.ORDER }.value)
    }

    @Test fun missingOrderAppendsEveryExistingGroupAndBlockAndSpecializedEntriesOmitCredentialProjection() {
        val shared = PasswordContentBlocks.put(emptyList(), block(BLOCK_ID))
        val rows = rows(shared)
        val plan = passwordDetailContentPlan(rows.last(), rows)
        assertEquals(A, plan.primaryGroup?.id, "Selecting a secondary row must not turn it into the primary group")
        assertEquals(listOf(credential(B), blockToken(BLOCK_ID), "AUTHENTICATOR", "PAYMENT", "DOCUMENT", "CUSTOM_FIELDS",
            "ATTACHMENTS", "NOTES", "ADDRESS"), plan.tokens)
        assertNull(plan.firstWalletToken)
        val specialized = passwordDetailContentPlan(rows.first(), rows, includeCredentials = false)
        assertNull(specialized.primaryGroup)
        assertTrue(specialized.additionalGroups.isEmpty())
        assertTrue(specialized.unreadableCredentialRows.isEmpty())
        assertEquals(listOf(blockToken(BLOCK_ID), "AUTHENTICATOR", "PAYMENT", "DOCUMENT", "CUSTOM_FIELDS",
            "ATTACHMENTS", "NOTES", "ADDRESS"), specialized.tokens)
        assertEquals(block(BLOCK_ID), specialized.blocks.getValue(blockToken(BLOCK_ID)).block)
        assertTrue(rows.all { row -> row.customFields.none { it.title == EntryContentFields.ORDER } })
    }

    @Test fun unreadableCredentialsKeepOriginalRowsAtTheFrontAndBrokenBlocksKeepTheirSavedPosition() {
        val brokenValue = "{future encrypted content}"
        val shared = listOf(field(EntryContentFields.ORDER, "NOTES,${blockToken(BLOCK_ID)},${credential(B)},CUSTOM_FIELDS"),
            field(PasswordContentBlocks.PREFIX + BLOCK_ID, brokenValue))
        val valid = rows(shared)
        val broken = valid.last().copy(customFields = valid.last().customFields.map {
            if (it.title == ProjectCredentialGroup.FIELD) it.copy(value = "{unknown credential v9}") else it
        })
        val unrelated = VaultEntry("unrelated", "Unrelated", "different", "retain")
        val project = listOf(valid.first(), broken)
        val plan = passwordDetailContentPlan(valid.first(), project + unrelated)

        assertNull(plan.primaryGroup)
        assertTrue(plan.additionalGroups.isEmpty())
        assertEquals(project, plan.unreadableCredentialRows)
        assertEquals(PasswordContentBlocks.Stored(blockToken(BLOCK_ID), null), plan.blocks.getValue(blockToken(BLOCK_ID)))
        assertEquals(listOf("NOTES", blockToken(BLOCK_ID), "CUSTOM_FIELDS", "AUTHENTICATOR", "PAYMENT", "DOCUMENT",
            "ATTACHMENTS", "ADDRESS"), plan.tokens)
        assertEquals(brokenValue, plan.unreadableCredentialRows.first().customFields.single { it.title == PasswordContentBlocks.PREFIX + BLOCK_ID }.value)
        assertEquals("{unknown credential v9}", broken.customFields.single { it.title == ProjectCredentialGroup.FIELD }.value)
    }

    @Test fun firstWalletUsesStoredAddressAliasAndPreservesUnknownWalletNoticeWithoutInventingANoteCard() {
        val legacy = VaultEntry("legacy", "Legacy", "user", "secret", creditCardNumber = "4111", addressLine = "Synthetic Street",
            customFields = listOf(field(EntryContentFields.ORDER, "NOTES,CONTACT,PAYMENT,ADDRESS")))
        val legacyPlan = passwordDetailContentPlan(legacy, listOf(legacy))
        assertEquals("ADDRESS", legacyPlan.firstWalletToken)
        assertEquals(listOf("NOTES", "ADDRESS", "PAYMENT", "AUTHENTICATOR", "DOCUMENT", "CUSTOM_FIELDS", "ATTACHMENTS"), legacyPlan.tokens)

        val opaque = legacy.copy(creditCardNumber = "", addressLine = "", customFields = listOf(
            field(EntryContentFields.ORDER, "DOCUMENT,NOTES,PAYMENT"), field("monica.content.wallet.future-kind", "unchanged future envelope")))
        assertEquals("PAYMENT", passwordDetailContentPlan(opaque, listOf(opaque)).firstWalletToken)
        val malformedDocument = opaque.copy(customFields = listOf(field(EntryContentFields.ORDER, "DOCUMENT,NOTES,PAYMENT"),
            field("monica.content.wallet.document", "unreadable but retained")))
        assertEquals("DOCUMENT", passwordDetailContentPlan(malformedDocument, listOf(malformedDocument)).firstWalletToken)
        val noteOnly = opaque.copy(customFields = listOf(field("monica.content.wallet.note", "unknown note envelope")))
        assertNull(passwordDetailContentPlan(noteOnly, listOf(noteOnly)).firstWalletToken)
        assertEquals("unchanged future envelope", opaque.customFields.last().value)
    }

    @Test fun emptyProjectStillShowsItsSelectedLegacyCredentialWithoutWritingGeneratedIdsBack() {
        val ordinary = field("Recovery question", "Synthetic answer")
        val entry = VaultEntry("opaque-row", "Plain legacy row", "legacy-user", "legacy-secret", customFields = listOf(ordinary))
        val plan = passwordDetailContentPlan(entry, emptyList())
        val primary = assertNotNull(plan.primaryGroup)
        assertEquals("legacy-user", primary.username)
        assertEquals("legacy-secret", primary.passwords.single().value)
        assertEquals(entry.id, primary.passwords.single().originalEntryId)
        assertTrue(plan.additionalGroups.isEmpty())
        assertTrue(plan.blocks.isEmpty())
        assertTrue(plan.unreadableCredentialRows.isEmpty())
        assertEquals(listOf("AUTHENTICATOR", "PAYMENT", "DOCUMENT", "CUSTOM_FIELDS", "ATTACHMENTS", "NOTES", "ADDRESS"), plan.tokens)
        assertEquals(listOf(ordinary), entry.customFields)
        assertNull(entry.passwordGroupId)
    }

    private fun rows(shared: List<VaultCustomField>): List<VaultEntry> {
        val groups = listOf(
            ProjectCredentialGroup.Group(A, "Primary account", "primary-user", listOf(ProjectCredentialGroup.Password(PA, "primary-secret"))),
            ProjectCredentialGroup.Group(B, "Additional account", "additional-user", listOf(ProjectCredentialGroup.Password(PB, "additional-secret"))))
        return ProjectCredentialGroup.rows(groups).mapIndexed { index, row ->
            VaultEntry("row-$index", "Shared project", row.username, row.password.value, passwordGroupId = PROJECT,
                customFields = ProjectCredentialGroup.put(shared, row.metadata.forProject(PROJECT)))
        }
    }
    private fun block(id: String) = PasswordContentBlocks.Block(id, buildJsonObject {
        put("version", 1); put("id", id); put("kind", "API_TOKEN"); put("title", "Synthetic API token")
        put("data", buildJsonObject { put("provider", "Example"); put("token", "synthetic-token"); put("future", "retain") })
    })
    private fun field(title: String, value: String) = VaultCustomField("field-$title", title, value, isProtected = true)
    private fun credential(id: String) = ProjectCredentialGroup.token(id)
    private fun blockToken(id: String) = PasswordContentBlocks.token(id)

    private companion object {
        const val PROJECT = "10000000-0000-4000-8000-000000000001"
        const val A = "20000000-0000-4000-8000-000000000001"
        const val B = "20000000-0000-4000-8000-000000000002"
        const val PA = "30000000-0000-4000-8000-000000000001"
        const val PB = "30000000-0000-4000-8000-000000000002"
        const val BLOCK_ID = "40000000-0000-4000-8000-000000000001"
        const val MISSING = "50000000-0000-4000-8000-000000000001"
    }
}
