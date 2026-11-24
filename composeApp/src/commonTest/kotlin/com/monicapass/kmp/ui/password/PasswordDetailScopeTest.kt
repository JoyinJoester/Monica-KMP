package com.monicapass.kmp.ui.password

import com.monicapass.kmp.domain.*
import kotlinx.serialization.json.*
import kotlin.test.*

class PasswordDetailScopeTest {
    @Test fun secondaryNavigationResolvesOnlyTheExplicitSameSourcePrimary() {
        val (p, s) = rows()
        val other = p.copy(id = "same-title", passwordGroupId = "other-project")
        val foreign = p.copy(id = "same-group-foreign", keepassDatabaseId = 9)
        val scope = resolvePasswordDetailScope(s, listOf(other, foreign, s, p))
        assertTrue(scope.ownerResolved); assertEquals(s, scope.navigationEntry); assertEquals(p, scope.contentOwner)
        assertEquals(listOf(p, s), scope.projectEntries)
        assertTrue(scope.matches(listOf(p, s, other, foreign)))
        assertFalse(scope.matches(listOf(p, s, other, foreign, s.copy(id = "new-member"))))
        assertFalse(scope.matches(listOf(p.copy(notes = "changed"), s, other, foreign)))
    }

    @Test fun unknownMissingContradictoryAndAmbiguousMetadataNeverSelectAnotherOwner() {
        val (p, s) = rows()
        val broken = s.copy(customFields = s.customFields.map { if (it.title == ProjectCredentialGroup.FIELD) it.copy(value = "{future:9}") else it })
        val missing = s.copy(customFields = emptyList())
        val ambiguous = s.copy(customFields = p.customFields)
        val wrongProject = s.copy(customFields = s.customFields.map { field -> if (field.title != ProjectCredentialGroup.FIELD) field else {
            val raw = Json.parseToJsonElement(field.value).jsonObject
            field.copy(value = JsonObject(raw + ("projectId" to JsonPrimitive(OTHER))).toString())
        } })
        for (selected in listOf(broken, missing, ambiguous, wrongProject)) {
            val scope = resolvePasswordDetailScope(selected, listOf(p, selected))
            assertFalse(scope.ownerResolved); assertEquals(selected, scope.contentOwner)
        }
        val legacy = s.copy(customFields = emptyList())
        assertFalse(resolvePasswordDetailScope(legacy, listOf(p.copy(customFields = emptyList()), legacy)).ownerResolved)
        assertTrue(resolvePasswordDetailScope(legacy.copy(passwordGroupId = null), listOf(legacy.copy(passwordGroupId = null))).ownerResolved)
    }

    @Test fun firstPasswordWithinPrimaryGroupOwnsSharedContentRegardlessOfInputOrder() {
        val (p, s) = rows()
        val second = p.copy(id = "primary-second", password = "another", customFields = p.customFields.map {
            if (it.title != ProjectCredentialGroup.FIELD) it else {
                val raw = Json.parseToJsonElement(it.value).jsonObject
                it.copy(value = JsonObject(raw + mapOf("passwordId" to JsonPrimitive(OTHER), "passwordOrder" to JsonPrimitive(1))).toString())
            }
        })
        assertEquals(p, resolvePasswordDetailScope(second, listOf(second, s, p)).contentOwner)
        val collision = second.copy(customFields = second.customFields.map {
            if (it.title != ProjectCredentialGroup.FIELD) it else it.copy(value = it.value.replace("\"passwordOrder\":1", "\"passwordOrder\":0"))
        })
        assertFalse(resolvePasswordDetailScope(collision, listOf(p, s, collision)).ownerResolved)
    }

    @Test fun ownerSavePreservesSiblingPrivateFieldsAndAttachmentsWithoutCopyingSharedSections() {
        val (p, s) = rows()
        val groups = ProjectCredentialGroup.restoreForEditing(listOf(p, s), mapOf(p.id to p.customFields, s.id to s.customFields))
        val newFile = file("new-shared", "same-name.txt")
        val draft = PasswordEntryDraft.fromEntry(p).copy(notes = "edited shared note", attachments = listOf(newFile),
            customFields = p.customFields.map { if (it.title == "Shared field") it.copy(value = "changed shared") else it })
        val saved = buildPasswordProjectSave(draft, groups, listOf(p, s), PROJECT, p.id, preservePrivateRows = true)
        val owner = saved.drafts.single { it.first == p.id }.second
        val sibling = saved.drafts.single { it.first == s.id }.second
        assertEquals("edited shared note", owner.notes); assertEquals(listOf(newFile), owner.attachments)
        assertEquals(s.notes, sibling.notes); assertEquals(s.boundNoteId, sibling.boundNoteId)
        assertEquals(s.customFields, sibling.customFields); assertEquals(s.attachments, sibling.attachments)
        assertTrue(sibling.customFields.none { it.title == "Shared field" })
    }

    @Test fun removingPrimaryWithConflictingPrivateFlatContentFailsWithoutDroppingEitherRow() {
        val (p, s) = rows()
        val groups = ProjectCredentialGroup.restoreForEditing(listOf(p, s), mapOf(p.id to p.customFields, s.id to s.customFields))
        assertFailsWith<IllegalArgumentException> {
            buildPasswordProjectSave(PasswordEntryDraft.fromEntry(p), groups.drop(1), listOf(p, s), PROJECT, p.id, preservePrivateRows = true)
        }
        assertEquals("private short note", s.notes); assertEquals("shared short note", p.notes)
    }

    @Test fun unreadableWalletMetadataNeverHidesAnOrdinaryAttachmentBasedOnItsGeneratedId() {
        val (p, _) = rows()
        val ordinary = file("wallet-generated-ordinary", "ordinary.txt")
        val retained = p.copy(customFields = p.customFields + VaultCustomField("future-wallet", "monica.content.wallet.document", "{future:9}"),
            attachments = listOf(ordinary))
        assertEquals(setOf(ordinary.id), passwordEmbeddedAssetIds(retained))
        assertTrue(passwordEmbeddedPreviewAssetIds(retained).isEmpty())
        assertEquals(listOf(ordinary), retained.attachments)
    }

    private fun rows(): Pair<VaultEntry, VaultEntry> {
        val groups = listOf(ProjectCredentialGroup.Group(GROUP_P, "Primary", "p-user", listOf(ProjectCredentialGroup.Password(PASS_P, "p-secret"))),
            ProjectCredentialGroup.Group(GROUP_S, "Secondary", "s-user", listOf(ProjectCredentialGroup.Password(PASS_S, "s-secret"))))
        val rows = ProjectCredentialGroup.rows(groups).mapIndexed { index, row ->
            val p = index == 0
            VaultEntry(if (p) "P" else "S", "Same project", row.username, row.password.value, passwordGroupId = PROJECT,
                notes = if (p) "shared short note" else "private short note", boundNoteId = if (p) "bound-p" else "bound-s",
                customFields = ProjectCredentialGroup.put(listOf(VaultCustomField(if (p) "p-field" else "s-field",
                    if (p) "Shared field" else "Private field", if (p) "shared" else "private")), row.metadata.forProject(PROJECT)),
                attachments = listOf(file(if (p) "p-file" else "s-file", "same-name.txt")))
        }
        return rows[0] to rows[1]
    }
    private fun file(id: String, name: String) = VaultAttachment(id, VaultAttachment.SOURCE_LOCAL, name, "text/plain", 4,
        createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
    private companion object {
        const val PROJECT = "81000000-0000-4000-8000-000000000001"
        const val OTHER = "81000000-0000-4000-8000-000000000002"
        const val GROUP_P = "82000000-0000-4000-8000-000000000001"
        const val GROUP_S = "82000000-0000-4000-8000-000000000002"
        const val PASS_P = "83000000-0000-4000-8000-000000000001"
        const val PASS_S = "83000000-0000-4000-8000-000000000002"
    }
}
