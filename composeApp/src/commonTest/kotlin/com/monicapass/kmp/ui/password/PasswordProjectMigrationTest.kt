package com.monicapass.kmp.ui.password

import com.monicapass.kmp.domain.*
import kotlinx.serialization.json.*
import kotlin.test.*

class PasswordProjectMigrationTest {
    private val project = "11111111-1111-4111-8111-111111111111"
    private val group = "22222222-2222-4222-8222-222222222222"
    private val first = "33333333-3333-4333-8333-333333333333"
    private val second = "44444444-4444-4444-8444-444444444444"

    private fun metadata(passwordId: String, order: Int = 0, extra: String = "kept") = ProjectCredentialGroup.Metadata(buildJsonObject {
        put("version", 1); put("projectId", project); put("groupId", group); put("passwordId", passwordId)
        put("label", "Account"); put("primary", true); put("groupOrder", 0); put("passwordOrder", order)
        put("future", extra)
    })
    private fun row(id: String, passwordId: String, order: Int = 0, otp: String = "") = VaultEntry(
        id, "Shared title", "account", "secret-$id", passwordGroupId = project, authenticatorKey = otp,
        customFields = listOf(VaultCustomField("metadata-$id", ProjectCredentialGroup.FIELD, metadata(passwordId, order).raw.toString(), true)),
    )

    @Test fun selectionUsesExplicitProjectsAndSourceBoundary() {
        val a = row("a", first)
        val b = row("b", second)
        val sameTitle = a.copy(id = "independent", passwordGroupId = null, customFields = emptyList())
        val external = b.copy(id = "external", keepassDatabaseId = 10)
        val deleted = b.copy(id = "deleted", isDeleted = true)
        val entries = listOf(a, b, sameTitle, external, deleted)
        assertEquals(setOf("a", "b"), expandPasswordProjectSelection(setOf("a"), entries))
        assertEquals(1, passwordProjectSelectionCount(setOf("a", "b"), entries))
        assertEquals(emptySet(), togglePasswordProjectSelection(setOf("a", "b"), "b", entries))
        assertEquals(setOf("independent"), expandPasswordProjectSelection(setOf("independent"), entries))
    }

    @Test fun identicalDuplicateMetadataCollapsesWithoutDroppingUnknownPropertiesOrProtection() {
        val field = VaultCustomField("original", ProjectCredentialGroup.FIELD, metadata(first).raw.toString())
        val fields = listOf(field, field.copy(id = "duplicate", isProtected = true))
        val read = assertNotNull(ProjectCredentialGroup.read(fields))
        val normalized = ProjectCredentialGroup.put(fields, read)
        assertEquals(1, normalized.size)
        assertEquals("original", normalized.single().id)
        assertTrue(normalized.single().isProtected)
        assertEquals("kept", ProjectCredentialGroup.read(normalized)?.raw?.get("future")?.jsonPrimitive?.content)
        val conflict = fields + field.copy(id = "conflict", value = metadata(first, extra = "different").raw.toString())
        assertNull(ProjectCredentialGroup.read(conflict))
        assertFailsWith<IllegalArgumentException> { ProjectCredentialGroup.put(conflict, read) }
    }

    @Test fun unchangedPartialLegacyOtpRemainsOnItsOriginalRows() {
        val a = row("a", first, otp = "")
        val b = row("b", second, 1, "JBSWY3DPEHPK3PXP")
        val entries = listOf(a, b)
        val groups = ProjectCredentialGroup.restoreForEditing(entries, entries.associate { it.id to it.customFields })
        assertEquals("JBSWY3DPEHPK3PXP", groups.single().otp)
        val unchanged = ProjectCredentialGroup.rows(groups)
        assertEquals(listOf("", "JBSWY3DPEHPK3PXP"), unchanged.map { it.otp })
        val changed = ProjectCredentialGroup.rows(groups.map { it.copy(otp = "NEW") })
        assertEquals(listOf("NEW", "NEW"), changed.map { it.otp })
        assertFailsWith<ProjectCredentialGroup.RestoreException> {
            ProjectCredentialGroup.restore(entries, entries.associate { it.id to it.customFields })
        }
    }

    @Test fun projectSaveKeepsRowsAndReportsOnlyExplicitRemoval() {
        val a = row("a", first)
        val b = row("b", second, 1)
        val entries = listOf(a, b)
        val loaded = ProjectCredentialGroup.restoreForEditing(entries, entries.associate { it.id to it.customFields })
        val save = buildPasswordProjectSave(PasswordEntryDraft.fromEntry(a).copy(title = "Renamed"), loaded, entries, project)
        assertEquals(setOf("a", "b"), save.drafts.map { it.first }.toSet())
        assertEquals(emptySet(), save.removedEntryIds)
        assertTrue(save.drafts.all { it.second.passwordGroupId == project && it.second.title == "Renamed" })
        assertTrue(save.drafts.all { ProjectCredentialGroup.read(it.second.customFields)?.raw?.get("future")?.jsonPrimitive?.content == "kept" })
        val removed = buildPasswordProjectSave(PasswordEntryDraft.fromEntry(a), loaded.map { it.copy(passwords = it.passwords.take(1)) }, entries, project)
        assertEquals(setOf("b"), removed.removedEntryIds)
    }

    @Test fun opaqueStorageIdentityCanGainPasswordsWithoutWritingUnreadableCredentialMetadata() {
        val original = VaultEntry("opaque-row-7", "Legacy local item", "account", "first-secret",
            passwordGroupId = "opaque-legacy-group", customFields = listOf(VaultCustomField("opaque-field", "Future", "kept")))
        val loaded = ProjectCredentialGroup.restoreForEditing(listOf(original), mapOf(original.id to original.customFields)).single()
        val added = loaded.copy(passwords = loaded.passwords + ProjectCredentialGroup.Password(value = "second-secret"), note = "Credential note")
        assertFailsWith<IllegalArgumentException> {
            buildPasswordProjectSave(PasswordEntryDraft.fromEntry(original), listOf(added), listOf(original), "opaque-legacy-group")
        }
        val projectId = passwordEditorProjectId(original)
        val save = buildPasswordProjectSave(PasswordEntryDraft.fromEntry(original), listOf(added), listOf(original), projectId)
        assertEquals(listOf("opaque-row-7", null), save.drafts.map { it.first })
        assertTrue(save.removedEntryIds.isEmpty())
        val restoredRows = save.drafts.mapIndexed { index, (id, draft) -> original.copy(
            id = id ?: "opaque-new-row-$index", password = draft.password, passwordGroupId = draft.passwordGroupId,
            customFields = draft.customFields,
        ) }
        restoredRows.forEach { row ->
            val meta = assertNotNull(ProjectCredentialGroup.read(row.customFields))
            assertEquals(projectId, meta.projectId)
            assertEquals("kept", row.customFields.single { it.id == "opaque-field" }.value)
        }
        val reopened = ProjectCredentialGroup.restore(restoredRows, restoredRows.associate { it.id to it.customFields }).single()
        assertEquals(listOf("first-secret", "second-secret"), reopened.passwords.map { it.value })
        assertEquals("Credential note", reopened.note)
        assertEquals(projectId, passwordEditorProjectId(restoredRows.first()))
        assertEquals(project, passwordEditorProjectId(row("existing", first)))
    }

    @Test fun protectedUnknownContentNeverBecomesAnOrdinaryEditableField() {
        val ordinary = VaultCustomField("normal", "Question", "answer")
        val future = VaultCustomField("future", "monica.content.future.object", "opaque", true)
        val fields = listOf(ordinary, future)
        assertEquals(listOf(ordinary), editablePasswordCustomFields(fields))
        assertEquals(listOf(future), replaceEditablePasswordCustomFields(fields, emptyList()))
    }

    @Test fun contradictoryContentOrderCannotBeSilentlyRewritten() {
        val fields = listOf(VaultCustomField("a", EntryContentFields.ORDER, "NOTES,ADDRESS"),
            VaultCustomField("b", EntryContentFields.ORDER, "ADDRESS,NOTES"))
        assertFailsWith<IllegalArgumentException> { EntryContentFields.withOrder(fields, listOf("PAYMENT")) }
    }

    @Test fun contentBlocksPreserveUnknownPropertiesAndRejectCorruptOrFuturePayloads() {
        val created = PasswordContentBlocks.create(PasswordContentBlocks.Kind.API_TOKEN)
        val block = created.copy(raw = JsonObject(created.raw + ("future" to JsonPrimitive("kept"))))
            .edited("API", mapOf("token" to "secret", "provider" to "Example"))
        val fields = PasswordContentBlocks.put(emptyList(), block)
        val restored = assertNotNull(PasswordContentBlocks.read(fields).single().block)
        assertEquals("secret", restored.value("token"))
        assertEquals("kept", restored.raw["future"]?.jsonPrimitive?.content)
        val changed = PasswordContentBlocks.put(fields, restored.edited("Renamed", mapOf("token" to "new")))
        assertEquals(fields.map { it.id }, changed.map { it.id })
        val corrupt = fields.mapIndexed { index, field -> if (index == 1) field.copy(value = "AAAA") else field }
        assertNull(PasswordContentBlocks.read(corrupt).single().block)
        assertFailsWith<IllegalArgumentException> { PasswordContentBlocks.put(corrupt, restored) }
        assertFailsWith<IllegalArgumentException> { PasswordContentBlocks.remove(corrupt, PasswordContentBlocks.token(block.id)) }
    }

    @Test fun qrTemplatesAreSinglePassAndDoNotGuessDuplicateCustomFields() {
        val token = PasswordQrTemplate.customToken("标签")
        assertEquals("%PASSWORD%", PasswordQrTemplate.render("%ACCOUNT%", PasswordQrTemplate.Values(mapOf("ACCOUNT" to "%PASSWORD%"))))
        assertEquals("WIFI:S:a\\;b;", PasswordQrTemplate.render("WIFI:S:%ACCOUNT%;", PasswordQrTemplate.Values(mapOf("ACCOUNT" to "a;b"))))
        assertFailsWith<PasswordQrTemplate.Invalid> {
            PasswordQrTemplate.render(token, PasswordQrTemplate.Values(emptyMap(), listOf("标签" to "one", "标签" to "two")))
        }
    }

    @Test fun passivePreviewsMaskCardsAndShortSecretsIncludingUnicode() {
        assertEquals("Card •••• 1234", maskCardNumbersInPasswordPreview("Card 4111 1111 1111 1234"))
        assertEquals("••••••", maskPasswordNotePreview("秘密🔑🔒"))
        assertEquals("🔑a••••••d🔒", maskPasswordNotePreview("🔑abcd🔒"))
    }

    @Test fun websiteActionsDoNotLaunchNonWebSchemes() {
        assertNull(normalizedPasswordWebsite("javascript:alert(1)"))
        assertNull(normalizedPasswordWebsite("file:///secret"))
        assertEquals("https://example.test", normalizedPasswordWebsite("example.test"))
    }

    @Test fun embeddedWalletPatchesKnownDataAndKeepsUnknownEnvelopeAssetsAndCustomTypes() {
        val raw = buildJsonObject {
            put("version", 1); put("id", "embedded"); put("kind", "NOTE"); put("title", "note"); put("notes", "")
            put("futureEnvelope", "retained")
            putJsonObject("data") {
                put("content", "old"); put("futureData", "retained")
                putJsonArray("customFields") { add(buildJsonObject { put("label", "future"); put("type", "NEXT_VERSION"); put("value", "opaque") }) }
            }
            putJsonArray("assets") { add(buildJsonObject {
                put("name", "wallet-123"); put("displayName", "image"); put("mimeType", "image/png"); put("role", "INLINE_IMAGE")
                put("size", 42); put("sha256", "a".repeat(64))
            }) }
        }
        val snapshot = assertIs<EmbeddedWalletContent.ReadResult.Available>(EmbeddedWalletContent.read(raw.toString())).snapshot
        val changed = snapshot.edited("renamed", "notes", buildJsonObject { put("content", "edited"); put("customFields", JsonArray(emptyList())) })
        assertEquals("retained", changed.raw["futureEnvelope"]?.jsonPrimitive?.content)
        assertEquals("retained", changed.itemData["futureData"]?.jsonPrimitive?.content)
        assertEquals("edited", changed.itemData["content"]?.jsonPrimitive?.content)
        assertEquals("NEXT_VERSION", changed.itemData["customFields"]?.jsonArray?.single()?.jsonObject?.get("type")?.jsonPrimitive?.content)
        assertEquals(snapshot.assets, changed.assets)
        val existing = VaultCustomField("same-field-id", EmbeddedWalletContent.fieldName(EmbeddedWalletContent.Kind.NOTE), raw.toString(), false)
        val saved = EmbeddedWalletContent.put(listOf(existing), changed).single()
        assertEquals(existing.id, saved.id)
        assertTrue(saved.isProtected)
    }

    @Test fun embeddedUnsupportedVersionDuplicateAndMismatchedKindCannotBeOverwritten() {
        val note = EmbeddedWalletContent.create(EmbeddedWalletContent.Kind.NOTE, "note", buildJsonObject { put("content", "keep") })
        val future = JsonObject(note.raw + ("version" to JsonPrimitive(99))).toString()
        val field = VaultCustomField("original", EmbeddedWalletContent.fieldName(EmbeddedWalletContent.Kind.NOTE), future, true)
        assertIs<EmbeddedWalletContent.ReadResult.Unavailable>(readPasswordWallet(listOf(field), EmbeddedWalletContent.Kind.NOTE))
        assertFailsWith<IllegalArgumentException> { EmbeddedWalletContent.put(listOf(field), note) }
        val supported = field.copy(value = note.encode())
        assertIs<EmbeddedWalletContent.ReadResult.Unavailable>(readPasswordWallet(listOf(supported, supported.copy(id = "duplicate")), EmbeddedWalletContent.Kind.NOTE))
        val mismatched = supported.copy(title = EmbeddedWalletContent.fieldName(EmbeddedWalletContent.Kind.BANK_CARD))
        assertIs<EmbeddedWalletContent.ReadResult.Unavailable>(readPasswordWallet(listOf(mismatched), EmbeddedWalletContent.Kind.BANK_CARD))
        val card = EmbeddedWalletContent.create(EmbeddedWalletContent.Kind.BANK_CARD, "card", JsonObject(emptyMap()))
        assertFailsWith<IllegalArgumentException> { EmbeddedWalletContent.put(listOf(mismatched), card) }
    }

    @Test fun structuredTemplatePatchRetainsUnknownPropertiesAndRejectsUnreadableInput() {
        val before = """{"ssid":"old","future":{"keep":true},"hiddenNetwork":false}"""
        val changed = Json.parseToJsonElement(updatePasswordTemplateField(before, "ssid", "new")).jsonObject
        assertEquals("new", changed["ssid"]?.jsonPrimitive?.content)
        assertEquals(true, changed["future"]?.jsonObject?.get("keep")?.jsonPrimitive?.boolean)
        assertFailsWith<IllegalArgumentException> { updatePasswordTemplateField("not-json", "ssid", "new") }
    }

    @Test fun embeddedTemplateRequiredFieldsMatchOriginalSaveRules() {
        val api = PasswordContentBlocks.create(PasswordContentBlocks.Kind.API_KEY)
        assertFalse(passwordContentBlockValid(api))
        assertTrue(passwordContentBlockValid(api.edited("", mapOf("key" to "secret", "url" to "local-placeholder"))))
        val ssh = PasswordContentBlocks.create(PasswordContentBlocks.Kind.SSH_KEY)
        assertFalse(passwordContentBlockValid(ssh))
        assertTrue(passwordContentBlockValid(ssh.edited("", mapOf("publicKeyOpenSsh" to "imported public text"))))
        val gpg = PasswordContentBlocks.create(PasswordContentBlocks.Kind.GPG_KEY)
        assertFalse(passwordContentBlockValid(gpg))
        assertTrue(passwordContentBlockValid(gpg.edited("", mapOf("publicKey" to "checked at save time"))))
    }

    @Test fun sameIdFieldWithDifferentLoadedMeaningRejectsProjectWrite() {
        val custom = VaultCustomField("reused-id", "security question", "primary answer", true)
        val a = row("a", first).let { it.copy(customFields = it.customFields + custom) }
        val b = row("b", second, 1).let { it.copy(customFields = it.customFields + custom.copy(value = "sibling answer")) }
        val entries = listOf(a, b)
        val groups = ProjectCredentialGroup.restoreForEditing(entries, entries.associate { it.id to it.customFields })
        assertFailsWith<IllegalArgumentException> { buildPasswordProjectSave(PasswordEntryDraft.fromEntry(a).copy(title = "renamed"), groups, entries, project) }
        val identical = b.copy(customFields = b.customFields.filterNot { it.id == custom.id } + custom)
        val consistentRows = listOf(a, identical)
        val edited = PasswordEntryDraft.fromEntry(a).copy(customFields = a.customFields.map { if (it.id == custom.id) it.copy(value = "updated common answer") else it })
        val saved = buildPasswordProjectSave(edited, groups, consistentRows, project)
        assertTrue(saved.drafts.all { it.second.customFields.single { field -> field.id == custom.id }.value == "updated common answer" })
    }

    @Test fun siblingLongNoteAndCredentialSpecificFieldsArePreservedIndependentlyOfGroupNote() {
        val a = row("a", first).copy(notes = "primary long note", email = "primary@example.test", boundNoteId = "primary-note")
        val b = row("b", second, 1).copy(notes = "sibling long note", email = "sibling@example.test", boundNoteId = "sibling-note", sshKeyData = "opaque")
        val entries = listOf(a, b)
        val groups = ProjectCredentialGroup.restoreForEditing(entries, entries.associate { it.id to it.customFields }).map { it.copy(note = "credential group note") }
        val saved = buildPasswordProjectSave(PasswordEntryDraft.fromEntry(a).copy(title = "project", notes = "edited primary note"), groups, entries, project)
        val primary = saved.drafts.single { it.first == a.id }.second
        val sibling = saved.drafts.single { it.first == b.id }.second
        assertEquals("edited primary note", primary.notes)
        assertEquals("sibling long note", sibling.notes)
        assertEquals("sibling@example.test", sibling.email)
        assertEquals("sibling-note", sibling.boundNoteId)
        assertEquals("opaque", sibling.sshKeyData)
        assertEquals("credential group note", ProjectCredentialGroup.read(sibling.customFields)?.note)
    }
}
