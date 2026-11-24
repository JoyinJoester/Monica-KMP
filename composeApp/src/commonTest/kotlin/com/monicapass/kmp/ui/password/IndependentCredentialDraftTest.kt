package com.monicapass.kmp.ui.password

import com.monicapass.kmp.domain.*
import kotlin.test.*

class IndependentCredentialDraftTest {
    @Test fun commonShellAndFullPrivateContentRemainInTheirOwnAccounts() {
        val opaque = VaultCustomField("opaque", "monica.content.future", "{\"future\":true}", true)
        val common = VaultCustomField("common", "Same title", "shared", true)
        val block = PasswordContentBlocks.create(PasswordContentBlocks.Kind.API_TOKEN).edited("Token A", mapOf("token" to "private-token"))
        val base = PasswordEntryDraft(title = "Shared", username = "a", password = "secret-a", notes = "long-a",
            email = "a@example.invalid", phone = "phone-a", addressLine = "address-a", city = "city-a", state = "state-a", zipCode = "zip-a", country = "country-a",
            creditCardNumber = "number-a", creditCardHolder = "holder-a", creditCardExpiry = "expiry-a", creditCardCVV = "cvv-a",
            authenticatorKey = "otp-a", boundNoteId = "note-a", website = "https://example.invalid", websites = listOf("https://second.invalid"),
            customFields = PasswordContentBlocks.put(listOf(common, opaque), block), attachments = listOf(attachment("a")))
        var session = IndependentCredentialSession.start(base, emptyList(), "short-a", "owner-a")
        val b = session.accounts[1].id
        session = session.update(b) { it.copy(draft = it.draft.copy(username = "b", password = "secret-b", notes = "long-b",
            customFields = listOf(VaultCustomField("private-b", "Same title", "private-b", true)), attachments = listOf(attachment("b"))), shortNote = "short-b") }
        val rows = session.saveDrafts().map { it.second }
        assertTrue(rows.all { it.title == base.title && it.website == base.website && it.websites == base.websites })
        assertTrue(rows.all { it.passwordGroupId == null })
        assertEquals(base.email, rows[0].email); assertEquals(base.phone, rows[0].phone)
        assertEquals(base.addressLine, rows[0].addressLine); assertEquals(base.country, rows[0].country)
        assertEquals(base.creditCardNumber, rows[0].creditCardNumber); assertEquals(base.creditCardCVV, rows[0].creditCardCVV)
        assertEquals(base.authenticatorKey, rows[0].authenticatorKey); assertEquals("note-a", rows[0].boundNoteId)
        assertEquals("long-a", rows[0].notes); assertEquals("long-b", rows[1].notes)
        assertTrue(rows[1].email.isEmpty() && rows[1].phone.isEmpty() && rows[1].addressLine.isEmpty() && rows[1].creditCardNumber.isEmpty())
        assertTrue(rows[1].authenticatorKey.isEmpty()); assertNull(rows[1].boundNoteId)
        assertEquals(listOf("a"), rows[0].attachments.map { it.id }); assertEquals(listOf("b"), rows[1].attachments.map { it.id })
        assertEquals(opaque, rows[0].customFields.single { it.id == opaque.id })
        assertFalse(rows[1].customFields.any { it.id == opaque.id || it.title.startsWith("monica.content.block") })
        assertEquals(1, PasswordContentBlocks.read(rows[0].customFields).size); assertTrue(PasswordContentBlocks.read(rows[1].customFields).isEmpty())
        assertEquals(listOf("shared", "private-b"), rows[1].customFields.filter { it.title == "Same title" }.map { it.value })
        assertEquals("short-a", ProjectCredentialGroup.read(rows[0].customFields)?.note)
        assertEquals("short-b", ProjectCredentialGroup.read(rows[1].customFields)?.note)
        assertNull(ProjectCredentialGroup.read(rows[0].customFields)?.projectId)
        assertNotEquals(ProjectCredentialGroup.read(rows[0].customFields)?.groupId, ProjectCredentialGroup.read(rows[1].customFields)?.groupId)
    }

    @Test fun updatingCommonShellNeverCopiesTheFirstAccountsSecrets() {
        val base = PasswordEntryDraft(title = "Before", username = "original", password = "first", notes = "private", email = "private-email",
            customFields = listOf(VaultCustomField("dup1", "Same", "one"), VaultCustomField("dup2", "Same", "two")))
        val session = IndependentCredentialSession.start(base, emptyList(), "", "owner").let {
            it.copy(common = it.common.copy(title = "After", website = "shared.invalid", category = "Common category", isFavorite = true))
        }
        val rows = session.saveDrafts().map { it.second }
        assertTrue(rows.all { it.title == "After" && it.website == "shared.invalid" && it.category == "Common category" && it.isFavorite })
        assertEquals(listOf("one", "two"), rows[1].customFields.map { it.value })
        assertEquals("first", rows[0].password); assertTrue(rows[1].password.isEmpty() && rows[1].notes.isEmpty() && rows[1].email.isEmpty())
    }

    @Test fun exactFieldIdentityConflictStopsWholeBatchAndRequiredCommonFieldsApplyToEveryAccount() {
        var session = IndependentCredentialSession.start(PasswordEntryDraft(title = "Batch", customFields = listOf(VaultCustomField("id", "Common", "value"))), emptyList(), "", "owner")
        val id = session.accounts[1].id
        session = session.update(id) { it.copy(draft = it.draft.copy(customFields = listOf(VaultCustomField("id", "Private", "different")))) }
        assertFailsWith<IllegalArgumentException> { session.saveDrafts() }
        session = session.update(id) { it.copy(draft = it.draft.copy(customFields = emptyList())) }
        session = session.copy(common = session.common.copy(customFields = listOf(VaultCustomField("required", "Required", "", isRequired = true))))
        assertFailsWith<IllegalArgumentException> { session.saveDrafts() }
    }

    @Test fun deletingNewAccountCannotDeleteOriginalOrReuseAnAttachmentOwner() {
        val entry = VaultEntry("original", "Title", "a", "secret")
        var session = IndependentCredentialSession.start(PasswordEntryDraft.fromEntry(entry), listOf(entry), "", "owner")
        assertFailsWith<IllegalArgumentException> { session.remove(session.accounts.first().id) }
        val removedId = session.accounts.last().id
        session = session.remove(removedId)
        assertEquals(listOf("original"), session.saveDrafts().map { it.first })
        assertEquals(session, session.update(removedId) { it.copy(shortNote = "late result") })
        val duplicate = session.add().let { it.copy(accounts = it.accounts.map { account -> account.copy(attachmentOwner = "owner") }) }
        assertFailsWith<IllegalArgumentException> { duplicate.saveDrafts() }
    }

    @Test fun existingCredentialMetadataStaysOnTheProjectPathIncludingIdenticalLegacyCopies() {
        val metadata = ProjectCredentialGroup.rows(listOf(ProjectCredentialGroup.Group(username = "a", note = "legacy"))).single().metadata
        val field = VaultCustomField("meta", ProjectCredentialGroup.FIELD, metadata.raw.toString(), true)
        val entry = VaultEntry("existing", "Legacy", "a", "secret", customFields = listOf(field, field.copy(id = "meta2")))
        assertEquals("legacy", ProjectCredentialGroup.restoreForEditing(listOf(entry), mapOf(entry.id to entry.customFields)).single().note)
        assertFailsWith<IllegalArgumentException> { IndependentCredentialSession.start(PasswordEntryDraft.fromEntry(entry), listOf(entry), "", "owner") }
        assertEquals(listOf(field, field.copy(id = "meta2")), entry.customFields)
    }

    @Test fun privateAliasAndOldOriginalOpaqueFieldsAreNotBroadcast() {
        val fields = listOf(VaultCustomField("alias", VaultCustomField.USERNAME_ALIAS_FIELD_TITLE, "first-alias"),
            VaultCustomField("meta", VaultCustomField.USERNAME_ALIAS_META_FIELD_TITLE, VaultCustomField.USERNAME_ALIAS_META_VALUE),
            VaultCustomField("future", "__provider_future", "opaque", true))
        val rows = IndependentCredentialSession.start(PasswordEntryDraft(title = "Title", customFields = fields), emptyList(), "", "owner").saveDrafts().map { it.second }
        assertEquals("first-alias", rows[0].customFields.single { it.title == VaultCustomField.USERNAME_ALIAS_FIELD_TITLE }.value)
        assertEquals(fields.last(), rows[0].customFields.single { it.id == "future" })
        assertTrue(rows[1].customFields.isEmpty())
    }

    private fun attachment(id: String) = VaultAttachment(id, VaultAttachment.SOURCE_LOCAL, "$id.txt", sizeBytes = 1, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
}
