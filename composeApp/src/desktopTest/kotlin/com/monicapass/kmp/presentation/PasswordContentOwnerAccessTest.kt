package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.ExchangeFile
import com.monicapass.kmp.ui.password.*
import com.monicapass.kmp.ui.password.PasswordContentOwnerFixture.Companion.MASTER
import com.monicapass.kmp.ui.password.PasswordContentOwnerFixture.Companion.P
import com.monicapass.kmp.ui.password.PasswordContentOwnerFixture.Companion.S
import com.monicapass.kmp.ui.password.PasswordContentOwnerFixture.Companion.PROJECT
import com.monicapass.kmp.ui.password.PasswordContentOwnerFixture.Companion.await
import kotlinx.coroutines.*
import org.junit.Test
import kotlin.test.*

class PasswordContentOwnerAccessTest {
    @Test fun secondaryCapabilityReadsAndExportsOnlyPrimaryOrdinaryAndEmbeddedBytes() = runBlocking<Unit> {
        PasswordContentOwnerFixture().use { f ->
            f.seed(); val state = f.open(this); val before = f.snapshot(); val scope = f.scope()
            val ordinary = state.createPasswordAttachmentDetailAccess(scope.contentOwner, scope)
            val bytes = assertNotNull(ordinary.read("p-file"))
            try { assertContentEquals(f.payloads.getValue("p-file"), bytes) } finally { bytes.fill(0) }
            assertNull(ordinary.read("s-file")); assertNull(ordinary.read("decoy-file")); assertNull(ordinary.read("foreign-file"))
            ordinary.export("p-file")
            assertContentEquals(f.payloads.getValue("p-file"), f.gateway.saved.single().second)
            assertTrue(assertNotNull(f.gateway.savedBuffer).all { it == 0.toByte() })
            val note = assertIs<EmbeddedWalletContent.ReadResult.Available>(readPasswordWallet(f.p.customFields, EmbeddedWalletContent.Kind.NOTE)).snapshot
            val assets = note.assets.map { EmbeddedWalletDetailAsset(EmbeddedWalletAssetRequirement(it.name, it.size, it.sha256), it.displayName, it.mimeType) }
            val embedded = state.createEmbeddedWalletDetailAccess(scope.contentOwner, assets, scope)
            val id = f.p.attachments.single { it.id != "p-file" }.id
            val embeddedBytes = assertNotNull(embedded.read(id))
            try { assertContentEquals(f.payloads.getValue(id), embeddedBytes) } finally { embeddedBytes.fill(0) }
            assertNull(embedded.read("s-file")); assertEquals(S, state.selectedEntryId)
            f.assertFiles(before); assertEquals(f.initialEntries, f.coldEntries()); f.assertPayloads()
        }
    }

    @Test fun completeServiceBaselineRejectsAddedMemberOwnerRevisionAndMovedSiblingBeforeReadOrSave() = runBlocking<Unit> {
        for (change in listOf("join", "owner", "move")) PasswordContentOwnerFixture().use { f ->
            f.seed(); f.open(this); val scope = f.scope(); val generation = f.service.sessionGeneration
            when (change) {
                "join" -> f.service.upsert(f.s.copy(id = "new-member"))
                "owner" -> f.service.saveEntry(f.p.copy(notes = "Concurrent owner edit"), 9)
                else -> f.service.saveEntry(f.s.copy(passwordGroupId = "moved-project"), 9)
            }
            val after = f.snapshot(); val cold = f.coldEntries()
            assertFailsWith<IllegalArgumentException> { f.service.readPasswordDetailAttachment(f.p, "p-file", generation, scope.projectEntries) }
            assertFailsWith<IllegalArgumentException> {
                f.service.savePasswordProject(scope.projectEntries.map { it.copy(title = "Stale save") }, scope.projectEntries.map { it.id }.toSet(),
                    10, expectedEntries = scope.projectEntries, expectedProjectMembers = scope.projectEntries)
            }
            assertFailsWith<IllegalArgumentException> {
                f.service.bindPasswordContentNote(f.p, scope.projectEntries, null, generation, 10) { true }
            }
            f.assertFiles(after); assertEquals(cold, f.coldEntries())
        }
    }

    @Test fun selectionAwayAndBackOrLockDuringRealReadCannotExportLateBytes() = runBlocking<Unit> {
        for (action in listOf("selection", "lock")) PasswordContentOwnerFixture().use { f ->
            f.seed(); val state = f.open(this); val before = f.snapshot(); val scope = f.scope()
            val access = state.createPasswordAttachmentDetailAccess(f.p, scope)
            f.blobs.blocked = true
            val job = async { runCatching { access.export("p-file") } }
            withTimeout(10_000) { f.blobs.entered.await() }
            if (action == "selection") { state.select(P); state.select(S) } else state.lock()
            f.blobs.release.complete(Unit); withTimeout(10_000) { job.await() }
            assertTrue(f.gateway.saved.isEmpty()); assertFalse(access.isCurrent); assertNull(access.read("p-file"))
            if (action == "lock") { await { !f.service.isUnlocked }; state.unlock(MASTER); await { !state.isBusy }; assertTrue(state.isUnlocked) }
            f.assertFiles(before); assertEquals(f.initialEntries, f.coldEntries())
        }
    }

    @Test fun cancelledEditorAndLatePickerCannotChangeEitherOwnerOrRetainNewBlobs() = runBlocking<Unit> {
        for (action in listOf("close", "selection", "lock")) PasswordContentOwnerFixture().use { f ->
            f.seed(); val state = f.open(this); val before = f.snapshot()
            val edit = assertNotNull(state.beginPasswordContentEdit(f.scope()))
            val pickedBytes = "late synthetic file".encodeToByteArray()
            f.gateway.next = ExchangeFile("same-name.txt", pickedBytes); f.gateway.blockOpen = true
            val job = async { runCatching { state.preparePasswordContentAttachment(edit, "late-editor") } }
            withTimeout(10_000) { f.gateway.entered.await() }
            when (action) { "close" -> state.isAddDialogOpen = false; "selection" -> { state.select(P); state.select(S) }; else -> state.lock() }
            f.gateway.release.complete(Unit)
            assertNull(withTimeout(10_000) { job.await() }.getOrNull())
            assertTrue(pickedBytes.all { it == 0.toByte() }); assertFalse(state.isPasswordContentEditCurrent(edit))
            if (action == "lock") { await { !f.service.isUnlocked }; state.unlock(MASTER); await { !state.isBusy } }
            f.assertFiles(before); assertEquals(f.initialEntries, f.coldEntries())
        }
    }

    @Test fun ownerEditorAddsDeletesAndSavesOnlySharedOwnerThenReturnsToSecondaryAndColdReadsPrivateContent() = runBlocking<Unit> {
        PasswordContentOwnerFixture().use { f ->
            f.seed(); val state = f.open(this); val scope = f.scope()
            val edit = assertNotNull(state.beginPasswordContentEdit(scope))
            val newBytes = "new primary shared file".encodeToByteArray()
            f.gateway.next = ExchangeFile("same-name.txt", newBytes.copyOf())
            val added = assertNotNull(state.preparePasswordContentAttachment(edit, "owner-edit"))
            val draft = PasswordEntryDraft.fromEntry(f.p).copy(notes = "EDITED PRIMARY SHORT NOTE", boundNoteId = "bound-s",
                attachmentDraftOwnerId = "owner-edit", attachments = f.p.attachments.filterNot { it.id == "p-file" } + added,
                customFields = f.p.customFields.map { if (it.id == "p-custom") it.copy(value = "EDITED PRIMARY VALUE") else it })
            val groups = ProjectCredentialGroup.restoreForEditing(scope.projectEntries, scope.projectEntries.associate { it.id to it.customFields })
            val saved = buildPasswordProjectSave(draft, groups, scope.projectEntries, PROJECT, P, preservePrivateRows = true)
            state.savePasswordProject(saved.drafts, saved.removedEntryIds, scope.projectEntries, contentEdit = edit)
            await { !state.editorSaveBusy && !state.isAddDialogOpen }
            assertNull(state.operationError); assertEquals(S, state.selectedEntryId)
            val cold = f.coldEntries(); val p = cold.single { it.id == P }; val s = cold.single { it.id == S }
            assertEquals("EDITED PRIMARY SHORT NOTE", p.notes); assertEquals("bound-s", p.boundNoteId)
            assertEquals("EDITED PRIMARY VALUE", p.customFields.single { it.id == "p-custom" }.value)
            assertEquals(f.s.customFields, s.customFields); assertEquals(f.s.attachments, s.attachments)
            assertEquals(f.s.notes, s.notes); assertEquals(f.s.boundNoteId, s.boundNoteId); assertEquals(f.s.passwordHistory, s.passwordHistory)
            assertTrue(p.attachments.none { it.id == "p-file" }); assertTrue(p.attachments.any { it.id == added.id })
            assertTrue(s.attachments.none { it.id == added.id })
            f.initialEntries.filterNot { it.id in setOf(P, S) }.forEach { assertEquals(it, cold.single { row -> row.id == it.id }) }
            val bytes = f.service.readAttachmentContent(added.id)
            try { assertContentEquals(newBytes, bytes) } finally { bytes.fill(0) }
            f.assertPayloads()
        }
    }

    @Test fun ownerBindingChangesOnlyPrimaryAndStaleScopeCannotUndoLaterBinding() = runBlocking<Unit> {
        PasswordContentOwnerFixture().use { f ->
            f.seed(); val state = f.open(this); val scope = f.scope()
            state.bindPasswordContentNote(scope, null)
            await { state.entries.single { it.id == P }.boundNoteId == null }
            assertEquals(S, state.selectedEntryId); assertEquals(f.s, state.entries.single { it.id == S })
            val before = f.snapshot(); state.bindPasswordContentNote(scope, "bound-p")
            delay(30); f.assertFiles(before); assertNull(f.coldEntries().single { it.id == P }.boundNoteId)
        }
    }

    @Test fun equalPrivateFlatValuesNeverProveSharedOwnershipAndRemainUnchangedAfterColdSave() = runBlocking<Unit> {
        PasswordContentOwnerFixture().use { f ->
            f.seed(samePrivateValues = true); val state = f.open(this); val scope = f.scope()
            assertEquals(f.p.notes, f.s.notes); assertEquals(f.p.boundNoteId, f.s.boundNoteId)
            assertEquals(f.p.website, f.s.website); assertEquals(f.p.addressLine, f.s.addressLine); assertEquals(f.p.creditCardNumber, f.s.creditCardNumber)
            val edit = assertNotNull(state.beginPasswordContentEdit(scope))
            val changed = PasswordEntryDraft.fromEntry(f.p).copy(notes = "OWNER ONLY CHANGED", boundNoteId = null,
                website = "https://owner-only.invalid.test", addressLine = "Owner only changed street", creditCardNumber = "5555555555554444")
            val groups = ProjectCredentialGroup.restoreForEditing(scope.projectEntries, scope.projectEntries.associate { it.id to it.customFields })
            val save = buildPasswordProjectSave(changed, groups, scope.projectEntries, PROJECT, P, preservePrivateRows = true)
            state.savePasswordProject(save.drafts, save.removedEntryIds, scope.projectEntries, contentEdit = edit)
            await { !state.editorSaveBusy && !state.isAddDialogOpen }
            assertNull(state.operationError); assertEquals(S, state.selectedEntryId)
            val cold = f.coldEntries(); val owner = cold.single { it.id == P }; val sibling = cold.single { it.id == S }
            assertEquals(changed.notes, owner.notes); assertEquals(changed.boundNoteId, owner.boundNoteId)
            assertEquals(changed.website, owner.website); assertEquals(changed.addressLine, owner.addressLine); assertEquals(changed.creditCardNumber, owner.creditCardNumber)
            assertEquals(f.s.notes, sibling.notes); assertEquals(f.s.boundNoteId, sibling.boundNoteId)
            assertEquals(f.s.website, sibling.website); assertEquals(f.s.addressLine, sibling.addressLine); assertEquals(f.s.creditCardNumber, sibling.creditCardNumber)
            assertEquals(f.s.websites, sibling.websites)
            assertEquals(f.s.customFields, sibling.customFields); assertEquals(f.s.attachments, sibling.attachments)
            f.assertPayloads()
        }
    }

    @Test fun revocationDuringSuspendedSaveValidationPreventsCommit() = runBlocking<Unit> {
        PasswordContentOwnerFixture().use { f ->
            f.seed(); val state = f.open(this); val scope = f.scope(); val before = f.snapshot()
            val edit = assertNotNull(state.beginPasswordContentEdit(scope))
            f.blobs.blocked = true
            val result = async { runCatching {
                f.service.savePasswordProject(scope.projectEntries.map { entry -> entry.copy(title = "Revoked editor save",
                    customFields = entry.customFields.map { field -> if (entry.id == P && field.title == EmbeddedWalletContent.fieldName(EmbeddedWalletContent.Kind.NOTE))
                        field.copy(value = field.value.replace("Primary embedded note", "Revised embedded note")) else field }) },
                    scope.projectEntries.map { it.id }.toSet(), 10, expectedEntries = scope.projectEntries,
                    expectedProjectMembers = scope.projectEntries, accessIsCurrent = { state.isPasswordContentEditCurrent(edit) })
            } }
            withTimeout(10_000) { f.blobs.entered.await() }
            state.isAddDialogOpen = false; f.blobs.release.complete(Unit)
            assertTrue(withTimeout(10_000) { result.await() }.isFailure)
            f.assertFiles(before); assertEquals(f.initialEntries, f.coldEntries())
        }
    }

    @Test fun memberJoiningWhilePickerIsOpenRejectsResultAgainstServiceEvenBeforeUiRefresh() = runBlocking<Unit> {
        PasswordContentOwnerFixture().use { f ->
            f.seed(); val state = f.open(this); val edit = assertNotNull(state.beginPasswordContentEdit(f.scope()))
            val bytes = "stale member picker bytes".encodeToByteArray()
            f.gateway.next = ExchangeFile("same-name.txt", bytes); f.gateway.blockOpen = true
            val result = async { state.preparePasswordContentAttachment(edit, "membership-editor") }
            withTimeout(10_000) { f.gateway.entered.await() }
            f.service.upsert(f.s.copy(id = "joined-during-picker"))
            val after = f.snapshot(); val expected = f.coldEntries()
            assertTrue(state.isPasswordContentEditCurrent(edit), "UI still has the original complete snapshot")
            f.gateway.release.complete(Unit)
            assertNull(withTimeout(10_000) { result.await() }); assertTrue(bytes.all { it == 0.toByte() })
            assertNotNull(state.operationError); f.assertFiles(after); assertEquals(expected, f.coldEntries())
        }
    }

    @Test fun unreadableCredentialMetadataKeepsExactSelectedRowAttachmentReadWithoutAuthorizingSharedWrites() = runBlocking<Unit> {
        PasswordContentOwnerFixture().use { f ->
            f.seed()
            assertIs<com.monicapass.kmp.vault.VaultOpenResult.Success>(f.service.unlock(MASTER))
            f.service.saveEntry(f.s.copy(customFields = f.s.customFields.map { field ->
                if (field.title == ProjectCredentialGroup.FIELD) field.copy(value = "{future:9}") else field
            }), 9)
            f.service.lock()
            val state = f.open(this); val detailScope = f.scope(); val before = f.snapshot(); val expected = f.coldEntries()
            assertFalse(detailScope.ownerResolved); assertEquals(S, detailScope.contentOwner.id)
            val access = state.createPasswordAttachmentDetailAccess(detailScope.contentOwner, detailScope)
            assertTrue(access.isCurrent)
            val bytes = assertNotNull(access.read("s-file"))
            try { assertContentEquals(f.payloads.getValue("s-file"), bytes) } finally { bytes.fill(0) }
            assertNull(access.read("p-file")); assertNull(state.beginPasswordContentEdit(detailScope))
            state.bindPasswordContentNote(detailScope, null)
            f.assertFiles(before); assertEquals(expected, f.coldEntries()); assertEquals(S, state.selectedEntryId)
        }
    }
}
