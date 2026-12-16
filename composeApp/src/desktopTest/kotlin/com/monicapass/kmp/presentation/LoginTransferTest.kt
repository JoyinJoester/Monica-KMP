package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.providers.backup.BackupPayloadStore
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import javax.swing.JPanel
import kotlin.test.*

internal class TransferRecovery : BackupPayloadStore {
    override val available = true
    private val bytes = mutableMapOf<String, ByteArray>()
    var corrupt = false
    override suspend fun create(id: String, encryptedBundle: ByteArray) { bytes[id] = encryptedBundle.copyOf() }
    override suspend fun read(id: String) = if (corrupt) byteArrayOf(1) else bytes.getValue(id).copyOf()
    override suspend fun remove(id: String) { bytes.remove(id) }
}

class LoginTransferTest {
    private val sample = VaultEntry("one", "Sample", "user", "synthetic-value", "https://example.invalid", "sample notes",
        customFields = listOf(VaultCustomField("field", "Private", "synthetic-field", true)))

    private val contents = byteArrayOf(0, 1, 2, -1, 17)
    private suspend fun KeePassSteamFixture.file(id: String, name: String): VaultAttachment {
        val blob = vault.putAttachmentContent(id, contents)
        return VaultAttachment(id, VaultAttachment.SOURCE_LOCAL, name, "application/x-test", blob.plaintextSize,
            blob.sha256Hex, blob.wrappedCek, blob.encryptedPath, downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED,
            createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
    }

    @Test fun nativeHistoryAndSharedBinariesRoundTripInOneWrite() = runBlocking {
        KeePassSteamFixture(recovery = TransferRecovery()).use { f ->
            val millis = System.currentTimeMillis() / 1000 * 1000 - 10001
            val history = listOf(VaultPasswordHistoryEntry("a", "synthetic-a", millis),
                VaultPasswordHistoryEntry("b", "synthetic-b", millis - 42))
            val files = listOf(f.file("first", "first.bin"), f.file("second", "second.bin"))
            f.vault.saveEntry(sample.copy(passwordHistory = history, attachments = files), 1)
            val review = f.review(true)
            assertTrue(review.canConfirm, review.toString())
            assertEquals(1, review.retained[TransferRole.ATTACHMENT])
            assertEquals(1, review.retained[TransferRole.PASSWORD_HISTORY])
            val t = f.state.loginTransfer
            t.confirm(review, false); f.settle()
            assertEquals(TransferResult(1, 1, 0, 0, false), t.sheet?.result, f.state.problem.toString())
            assertEquals(1, f.source.writes)
            val connection = f.state.connections.localKeePass.single()
            f.state.home(); f.state.openSavedKeePass(connection, "native-master"); f.settle(); f.select()
            val current = f.state.keepassDetail!!
            assertEquals(2, current.entry.historyCount)
            assertEquals(1, current.attachments.distinctBy { it.hash }.size)
            assertTrue(current.fields.none { it.name == TRANSFER_MILLIS })
            f.state.openLoginTransfer(); f.settle(); t.switchDirection(false); f.settle()
            t.review(setOf(current.entry.id), false, false); f.settle()
            val reverse = t.sheet!!.review!!
            assertTrue(reverse.losses.isEmpty(), reverse.toString())
            t.confirm(reverse, false); f.settle()
            assertEquals(1, t.sheet!!.result!!.verified)
            val restored = f.vault.getAll().single { !it.isDeleted }
            assertTrue(restored.passwordHistory.map { it.copy(id = "") } == history.map { it.copy(id = "") })
            assertEquals(2, restored.passwordHistory.distinctBy { it.id }.size)
            assertEquals(files.map { it.fileName }, restored.attachments.map { it.fileName })
            for (file in restored.attachments) {
                assertTrue(files.none { it.id == file.id || it.wrappedCek == file.wrappedCek })
                assertEquals("application/x-test", file.mimeType)
                assertNull(file.keepassBinaryRef)
                assertTrue(contents.contentEquals(f.vault.readAttachmentContent(file.id)))
            }
        }
    }

    @Test fun damagedBlobAbortsBeforeWriteAndAmbiguousNamesBlockMove() = runBlocking {
        KeePassSteamFixture(recovery = TransferRecovery()).use { f ->
            val file = f.file("unique", "same.bin")
            f.vault.saveEntry(sample.copy(attachments = listOf(file, f.file("other", "same.bin"))), 1)
            val rejected = f.review(true)
            assertFalse(rejected.canConfirm)
            assertEquals(1, rejected.losses[TransferRole.ATTACHMENT])
            f.vault.saveEntry(sample.copy(attachments = listOf(file)), 2)
            val review = f.review(true)
            assertTrue(review.canConfirm)
            f.blobs.write(file.id, byteArrayOf(1))
            f.state.loginTransfer.confirm(review, false); f.settle()
            assertEquals(TransferResult(0, 0, 0, 1, true), f.state.loginTransfer.sheet?.result)
            assertEquals(0, f.source.writes)
            assertFalse(f.vault.getAll().single().isDeleted)
        }
    }

    @Test fun interruptedImportClearsPlaintextAndRemovesOnlyItsNewBlob() = runBlocking {
        val storage = MemoryAttachmentBlobStorage()
        val created = mutableListOf<String>()
        val tracked = object : AttachmentBlobStorage by storage {
            override suspend fun create(attachmentId: String, data: ByteArray): String =
                storage.create(attachmentId, data).also { created += attachmentId }
        }
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10000), tracked)
        try {
            vault.create("synthetic-master")
            vault.putAttachmentContent("existing", contents)
            val source = VaultAttachment("first", VaultAttachment.SOURCE_MDBX, "first.bin", sizeBytes = contents.size.toLong(),
                sha256Hex = com.monicapass.kmp.providers.providerSha256(contents),
                createdAtEpochMillis = 0, updatedAtEpochMillis = 0)
            val row = sample.copy(attachments = listOf(source, source.copy(id = "second", fileName = "second.bin")))
            val buffer = contents.copyOf()
            val failure = assertFailsWith<IllegalStateException> {
                vault.installLogins(vault.importTarget(), listOf(row), 1, { _, file ->
                    if (file.id == "second") error("interrupted")
                    buffer
                }, {})
            }
            assertEquals("interrupted", failure.message)
            assertTrue(buffer.all { it == 0.toByte() })
            assertNull(storage.read(created.single()))
            assertTrue(vault.getAll().isEmpty())
            assertTrue(contents.contentEquals(vault.readAttachmentContent("existing")))
        } finally { vault.close() }
    }

    private fun KeePassSteamFixture.review(move: Boolean = false, both: Boolean = false): TransferReview {
        state.openLoginTransfer(); settle()
        val transfer = state.loginTransfer
        transfer.review(transfer.sheet!!.rows.mapTo(hashSetOf()) { it.id }, move, both); settle()
        return assertNotNull(transfer.sheet?.review, state.problem.toString())
    }

    @Test fun moveVerifiesEncryptedRecoveryAndReopenedKdbxThenAllowsSelectiveRestore() = runBlocking {
        val recovery = TransferRecovery()
        KeePassSteamFixture(recovery = recovery).use { f ->
            f.vault.saveEntry(sample.copy(isFavorite = true, email = "test@example.invalid", sortOrder = 3), 1)
            val plan = f.review(move = true)
            assertTrue(plan.canConfirm); assertFalse(plan.toString().contains("synthetic"))
            f.state.loginTransfer.confirm(plan, false); f.settle()
            assertEquals(TransferResult(1, 1, 0, 0, false), f.state.loginTransfer.sheet?.result)
            assertTrue(f.vault.getAll().single().isDeleted)
            val point = f.vault.getMaintenanceRecovery().single()
            val restore = f.vault.previewMaintenanceRecovery(point.id, recovery)
            f.vault.applyMaintenanceRecovery(restore, setOf("password:one"), recovery)
            assertFalse(f.vault.getAll().single().isDeleted)
            val saved = f.state.connections.localKeePass.single()
            f.state.home(); f.state.openSavedKeePass(saved, "native-master"); f.settle(); f.select()
            val detail = f.state.keepassDetail!!
            assertTrue(detail.fields.single { it.name == "Private" }.protected)
            assertEquals(sample.password, detail.localLogin().entry.password)
            assertEquals(3, detail.localLogin().entry.sortOrder)
            assertTrue(detail.localLogin().entry.isFavorite)
            assertEquals("test@example.invalid", detail.localLogin().entry.email)
            val conflict = f.review()
            assertEquals(1, conflict.skipped); assertFalse(conflict.canConfirm)
            val t = f.state.loginTransfer
            t.switchDirection(false); f.settle()
            t.review(setOf(detail.entry.id), false, true); f.settle()
            val reverse = t.sheet!!.review!!
            assertEquals(1, reverse.conflicts); assertTrue(reverse.canMove)
            t.confirm(reverse, true); f.settle()
            assertEquals(2, f.vault.getAll().size)
            assertEquals(2, f.vault.getAll().distinctBy { it.id }.size)
            assertEquals(1, f.source.writes)
        }
    }

    @Test fun partialWriteAndCorruptRecoveryKeepAllOriginals() = runBlocking {
        for (corrupt in listOf(true, false)) {
            val recovery = TransferRecovery().also { it.corrupt = corrupt }
            KeePassSteamFixture(recovery = recovery).use { f ->
                f.vault.saveEntry(sample, 1); f.vault.saveEntry(sample.copy(id = "two", title = "Second"), 2)
                val review = f.review(move = true)
                if (!corrupt) f.source.afterWrite = { f.source.failWrite = true }
                f.state.loginTransfer.confirm(review, false); f.settle()
                assertEquals(TransferResult(if (corrupt) 2 else 1, 0, 0, if (corrupt) 0 else 1, true), f.state.loginTransfer.sheet?.result)
                assertEquals(2, f.vault.getAll().count { !it.isDeleted })
            }
        }
    }

    @Test fun omissionsNeedAcknowledgementAndStaleReviewCannotWrite() = runBlocking {
        KeePassSteamFixture(recovery = TransferRecovery()).use { f ->
            f.vault.saveEntry(sample.copy(passwordHistory = listOf(VaultPasswordHistoryEntry("old", "synthetic-old", 0))), 1)
            f.vault.saveEntry(sample.copy(id = "two", title = " sample "), 2)
            val move = f.review(true)
            assertFalse(move.canConfirm); assertEquals(1, move.skipped)
            assertEquals(mapOf(TransferRole.PASSWORD_HISTORY to 1), move.losses)
            val t = f.state.loginTransfer
            t.confirm(move, true); f.settle(); assertEquals(0, f.source.writes)
            val copy = f.review(both = true)
            assertEquals(2, copy.writing); t.confirm(copy, false); f.settle(); assertEquals(0, f.source.writes)
            f.vault.saveEntry(sample.copy(title = "changed"), 3)
            t.confirm(copy, true); f.settle(); assertEquals(0, f.source.writes); assertTrue(t.sheet!!.result!!.failed)
            val stale = f.review()
            f.state.suspendForBackground(); t.confirm(stale, true); f.settle(); assertNull(t.sheet); assertEquals(0, f.source.writes)
        }
    }

    @Test fun mdbxReopensProtectedFieldsAndCopiesBackThroughExportPolicy() = runBlocking {
        val gateway = testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        KeePassSteamFixture(mdbxGateway = gateway, recovery = TransferRecovery()).use { f ->
            val file = f.file("original", "original.bin")
            f.vault.saveEntry(sample.copy(attachments = listOf(file)), 1)
            val db = f.state.mdbx
            suspend fun waitDb() { withTimeout(20000) { while (db.busy) delay(10) }; assertNull(db.problem) }
            val location = SavedMdbxConnection(f.root.resolve("logins.mdbx").toString(), "Work")
            db.connect(location, "synthetic-master", null, true, false) {}; waitDb()
            db.saveFolder("Logins") {}; waitDb(); db.select(db.folders.single()); waitDb()
            val t = db.loginTransfer
            db.openLoginTransfer(); waitDb(); t.review(setOf(sample.id), true, false); waitDb()
            assertTrue(t.sheet!!.review!!.canConfirm)
            assertEquals(1, t.sheet!!.review!!.retained[TransferRole.ATTACHMENT])
            t.confirm(t.sheet!!.review!!, false); waitDb()
            assertEquals(1, t.sheet!!.result!!.moved); assertTrue(db.pendingOperations.isEmpty())
            db.lock(); db.connect(location, "synthetic-master", null, false, false) {}; waitDb()
            db.select(db.folders.single()); waitDb(); db.openLoginTransfer(); waitDb(); t.switchDirection(false); waitDb()
            t.review(setOf(db.items.single().id), true, false); waitDb(); t.confirm(t.sheet!!.review!!, true); waitDb()
            assertEquals(TransferResult(1, 1, 0, 0, false), t.sheet?.result)
            assertTrue(db.items.isEmpty()); assertTrue(db.pendingOperations.isEmpty())
            val returned = f.vault.getAll().single { !it.isDeleted }
            val imported = returned.attachments.single()
            assertNotEquals(file.id, imported.id)
            assertEquals(file.mimeType, imported.mimeType)
            assertTrue(contents.contentEquals(f.vault.readAttachmentContent(imported.id)))
            assertEquals(sample.password, returned.password); assertTrue(returned.customFields.single().isProtected)
            assertEquals(sample.customFields.single().value, returned.customFields.single().value)
        }
    }

    @Test fun directNativeCopyReopensBothFilesWithoutStagingInMonica() = runBlocking {
        val gateway = testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        KeePassSteamFixture(mdbxGateway = gateway, recovery = TransferRecovery()).use { f ->
            val file = f.file("native", "report.bin")
            val history = VaultPasswordHistoryEntry("prev", "synthetic-old", System.currentTimeMillis() - 30000)
            f.vault.saveEntry(sample.copy(attachments = listOf(file), passwordHistory = listOf(history)), 1)
            val t = f.state.loginTransfer
            t.confirm(f.review(), false); f.settle()
            assertEquals(1, t.sheet?.result?.verified)
            t.dismiss()
            val baseline = f.vault.getAll()
            val db = f.state.mdbx
            suspend fun waitDb() { withTimeout(20000) { while (db.busy) delay(10) }; assertNull(db.problem) }
            val location = SavedMdbxConnection(f.root.resolve("direct.mdbx").toString(), "Work")
            db.connect(location, "synthetic-master", null, true, false) {}; waitDb()
            db.saveFolder("Logins") {}; waitDb(); db.select(db.folders.single()); waitDb()
            f.state.openMdbxLoginTransfer(); f.settle(); t.selectDirect(true); f.settle()
            val fromKeePass = t.sheet!!.rows.single().id
            assertTrue(t.sheet!!.canMove)
            t.review(setOf(fromKeePass), false, false); f.settle()
            val review = t.sheet!!.review!!
            assertEquals(1, review.retained[TransferRole.ATTACHMENT])
            assertEquals(1, review.retained[TransferRole.PASSWORD_HISTORY])
            assertTrue(review.losses.isEmpty())
            t.confirm(review, false); f.settle()
            assertEquals(TransferResult(1, 0, 0, 0, false), t.sheet?.result, f.state.problem.toString())
            assertTrue(db.pendingOperations.isEmpty()); assertEquals(1, f.source.writes)
            db.lock(); db.connect(location, "synthetic-master", null, false, false) {}; waitDb()
            db.select(db.folders.single()); waitDb()
            val id = db.items.single().id
            f.state.openLoginTransfer(); f.settle(); t.selectDirect(true); f.settle()
            t.review(setOf(id), false, false); f.settle()
            assertEquals(1, t.sheet!!.review!!.skipped)
            t.back(); t.review(setOf(id), false, true); f.settle()
            val reverse = t.sheet!!.review!!
            assertTrue(reverse.losses.isEmpty(), reverse.toString())
            t.confirm(reverse, false); f.settle()
            assertEquals(1, t.sheet?.result?.verified)
            assertEquals(baseline, f.vault.getAll()); assertTrue(f.vault.getMaintenanceRecovery().isEmpty())
            val saved = f.state.connections.localKeePass.single()
            f.state.home(); f.state.openSavedKeePass(saved, "native-master"); f.settle()
            val entries = f.state.keepassWorkspace!!.entries
            assertEquals(2, entries.size)
            val copied = entries.single { it.id != fromKeePass }
            f.state.selectKeePassEntry(copied.id); f.settle()
            val detail = f.state.keepassDetail!!
            assertEquals(1, detail.entry.historyCount)
            assertEquals(file.fileName, detail.attachments.single().name)
            assertEquals(com.monicapass.kmp.providers.providerSha256(contents), detail.attachments.single().hash)
            assertEquals(sample.password, detail.localLogin().entry.password)
            assertTrue(detail.fields.single { it.name == "Private" }.protected)
            f.state.openLoginTransfer(); f.settle(); t.selectDirect(true); f.settle()
            t.review(setOf(id), false, true); f.settle()
            val stale = t.sheet!!.review!!
            db.lock(); assertNull(t.sheet)
            t.confirm(stale, true); f.settle(); assertEquals(2, f.source.writes)
        }
    }

    @Test fun matchingRulesNeverBecomeBroaderAndBindingAndUnknownContentBlockMove() {
        val rules = PasswordUrlRules.Mode.entries.map { PasswordUrlRules.Rule("https://example.invalid/${it.name}", it) }
        val entry = sample.copy(customFields = sample.customFields + VaultCustomField("policy", PasswordUrlRules.FIELD, PasswordUrlRules.encode(rules)),
            boundNoteId = "note", passkeyBindings = "synthetic-binding", passwordGroupId = "group")
        val mapped = entry.mapLogin(LoginFormat.KEEPASS)
        assertTrue(mapped.losses.containsAll(setOf(TransferRole.URL, TransferRole.PASSKEY_BINDING, TransferRole.LINK_REFS, TransferRole.BOUND_RELATIONS)))
        assertEquals("", mapped.entry.keepassFields().single { it.name == "URL" }.value)
        val draft = entry.mapLogin(LoginFormat.BITWARDEN).entry.bitwardenDraft(null)
        assertEquals(rules.map { it.mode.match }, draft.uris!!.map { it.match })
        val cipher = BitwardenVaultCipher("cipher", 1, draft.name, draft.notes, null, false, 0, draft.values,
            draft.customFields!!, draft.uris!!, emptyList(), "r")
        assertEquals(rules, PasswordUrlRules.read(cipher.localLogin().entry.customFields))
        assertFails { cipher.copy(reprompt = 1).localLogin() }
        assertFails { cipher.copy(nativePasskeyCount = 1).localLogin() }
    }

    internal class TransferServer : BitwardenVaultService by UnavailableBitwardenVaultService {
        val account = BitwardenVaultAccount("account", "https://example.invalid", "https://example.invalid/identity",
            "https://example.invalid/api", "test@example.invalid", "device", "synthetic", vaultKeyBase64 = "key")
        val snapshot = BitwardenVaultSnapshot(account.accountId, account.vaultUrl, account.email, "synthetic", 1)
        override val available = true
        var view = BitwardenVaultView(account, snapshot, emptyList(), emptyList())
        var writes = 0
        var uncertain = false
        private val files = mutableMapOf<String, ByteArray>()
        override suspend fun uploadAttachmentDurably(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String,
            fileName: String, bytes: ByteArray, journal: BitwardenAttachmentJournal): BitwardenVaultView {
            val row = view.ciphers.single { it.id == cipherId && it.revisionDate == expectedRevisionDate }
            val id = "file-${files.size}"
            val intent = BitwardenAttachmentIntent(id, "binding", cipherId, expectedRevisionDate, "hash", "key", "name", 65, "hash")
            journal.prepare(intent, ByteArray(65))
            files[id] = bytes.copyOf()
            val after = row.copy(attachments = row.attachments + BitwardenVaultAttachment(id, fileName, 65), revisionDate = "added-$id")
            view = view.copy(ciphers = view.ciphers.map { if (it == row) after else it })
            journal.save(intent.copy(phase = BitwardenAttachmentPhase.VERIFIED, attachmentId = id))
            return view
        }
        override suspend fun downloadAttachmentBounded(account: BitwardenVaultAccount, cipherId: String, attachmentId: String, maxPlaintextBytes: Int) =
            files.getValue(attachmentId).copyOf().also { require(it.size <= maxPlaintextBytes) }
        override suspend fun trashCipher(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String): BitwardenVaultView {
            val row = view.ciphers.single { it.id == cipherId && it.revisionDate == expectedRevisionDate }
            view = view.copy(ciphers = view.ciphers.map { if (it == row) row.copy(deletedDate = "deleted") else it })
            return view
        }
        override suspend fun beginLogin(vaultUrl: String, email: String, password: String, captchaResponse: String?) = BitwardenVaultLoginResult.Ready(view)
        var onSync: suspend () -> Unit = {}
        override suspend fun sync(account: BitwardenVaultAccount): BitwardenVaultView {
            onSync()
            return view
        }
        override suspend fun saveCipher(account: BitwardenVaultAccount, draft: BitwardenVaultCipherDraft, expectedRevisionDate: String?): BitwardenVaultView {
            assertNull(draft.id); assertNull(expectedRevisionDate); writes++
            if (uncertain) throw BitwardenVaultException(BitwardenVaultError.UNKNOWN_WRITE_RESULT)
            val row = BitwardenVaultCipher("row-$writes", 1, draft.name, draft.notes, draft.folderId, draft.favorite, 0,
                draft.values, draft.customFields!!, draft.uris!!, emptyList(), "rev-$writes", passwordHistory = draft.passwordHistory.orEmpty())
            view = view.copy(ciphers = view.ciphers + row, snapshot = snapshot.copy(syncedAtEpochMillis = writes + 1L))
            return view
        }
    }

    @Test fun directBitwardenCopyChecksPermissionsAndDoesNotBroadenUriRules() = runBlocking {
        val backend = TransferServer()
        val account = backend.account
        val gateway = testMdbxGateway(DesktopExchangeFileGateway(JPanel()))
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10000))
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway, bitwarden = backend, mdbxGateway = gateway)
        val db = state.mdbx
        val t = state.loginTransfer
        suspend fun settle() { withTimeout(20000) { while (state.busy || db.busy) delay(10) } }
        val location = SavedMdbxConnection(java.nio.file.Files.createTempDirectory("direct-transfer-").resolve("test.mdbx").toString(), "Work")
        try {
            val draft = sample.bitwardenDraft(null).copy(uris = listOf(BitwardenVaultUri(sample.website, PasswordUrlRules.Mode.NEVER.match)))
            backend.saveCipher(account, draft, null)
            vault.create("local-synthetic"); state.hydrate(); state.show()
            state.loginBitwarden(account.vaultUrl, account.email, "synthetic"); settle()
            db.connect(location, "synthetic-master", null, true, false) {}; settle()
            db.saveFolder("Logins") {}; settle(); db.select(db.folders.single()); settle()
            suspend fun review(): TransferReview {
                state.openMdbxLoginTransfer(); settle(); t.selectDirect(true); settle()
                t.review(setOf("row-1"), false, false); settle()
                return assertNotNull(t.sheet?.review, state.problem.toString())
            }
            val first = review()
            assertEquals(1, first.losses[TransferRole.URL]); assertFalse(first.canMove)
            val initial = backend.view
            backend.view = initial.copy(ciphers = listOf(initial.ciphers.single().copy(reprompt = 1)))
            t.confirm(first, true); settle()
            assertTrue(t.sheet!!.result!!.failed); assertTrue(db.items.isEmpty())
            backend.view = initial
            t.confirm(review(), true); settle()
            assertEquals(1, t.sheet?.result?.verified)
            state.openLoginTransfer(); settle(); t.selectDirect(true); settle()
            t.review(setOf(db.items.single().id), false, true); settle()
            val back = t.sheet!!.review!!
            assertEquals(1, back.conflicts); assertFalse(back.canMove)
            backend.view = initial.copy(account = account.copy(requiresReauthentication = true))
            t.confirm(back, true); settle()
            assertTrue(t.sheet!!.result!!.failed); assertEquals(1, backend.writes)
            backend.view = initial
            state.openLoginTransfer(); settle(); t.selectDirect(true); settle()
            t.review(setOf(db.items.single().id), false, true); settle()
            t.confirm(t.sheet!!.review!!, true); settle()
            assertEquals(1, t.sheet?.result?.verified)
            assertEquals(2, backend.writes); assertTrue(backend.view.ciphers.last().uris.isEmpty())
            assertEquals(initial.ciphers.single(), backend.view.ciphers.first())
            assertTrue(vault.getAll().isEmpty()); assertFalse(state.writeFrozen)
        } finally { state.lock(); vault.close() }
    }

    @Test fun bitwardenChecksFreshPermissionsAndNeverOverwritesOrRetriesUnknownWrites() = runBlocking {
        val backend = TransferServer()
        val account = backend.account
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10000))
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway, bitwarden = backend)
        val t = state.loginTransfer
        suspend fun settle() { withTimeout(10000) { while (state.busy) delay(5) } }
        try {
            vault.create("local-synthetic"); vault.saveEntry(sample, 1); state.hydrate(); state.show()
            state.loginBitwarden(account.vaultUrl, account.email, "synthetic"); settle()
            state.openLoginTransfer(); settle(); assertFalse(t.sheet!!.canMove)
            t.review(setOf(sample.id), false, false); settle(); t.confirm(t.sheet!!.review!!, false); settle()
            assertEquals(1, t.sheet!!.result!!.verified); assertEquals(1, backend.writes)
            assertEquals(1, backend.view.ciphers.single().customFields.single().type)
            state.openLoginTransfer(); settle(); t.switchDirection(false); settle()
            t.review(setOf("row-1"), false, true); settle()
            val original = backend.view
            backend.view = original.copy(ciphers = listOf(original.ciphers.single().copy(reprompt = 1)))
            t.confirm(t.sheet!!.review!!, true); settle()
            assertTrue(t.sheet!!.result!!.failed); assertEquals(1, vault.getAll().size)
            backend.view = original
            state.openLoginTransfer(); settle(); t.switchDirection(false); settle()
            t.review(setOf("row-1"), false, true); settle(); t.confirm(t.sheet!!.review!!, true); settle()
            assertEquals(2, vault.getAll().size); assertEquals(1, backend.writes)
            state.openLoginTransfer(); settle(); t.review(setOf(sample.id), false, true); settle()
            backend.uncertain = true
            val review = t.sheet!!.review!!
            t.confirm(review, false); settle(); t.confirm(review, false); settle()
            assertEquals(2, backend.writes); assertTrue(state.writeFrozen); assertTrue(t.sheet!!.result!!.failed)
            assertTrue(vault.getAll().none { it.isDeleted })
        } finally { state.lock(); vault.close() }
    }

    @Test fun bitwardenAndRetainedKeePassMoveWithHistoryAndVerifiedRecovery() = runBlocking {
        val server = TransferServer()
        val recovery = TransferRecovery()
        KeePassSteamFixture(recovery = recovery, bitwarden = server).use { f ->
            val history = VaultPasswordHistoryEntry("h", "synthetic-old", System.currentTimeMillis() - 10000)
            val file = f.file("fixture", "asset.bin").copy(mimeType = "application/octet-stream")
            f.vault.saveEntry(sample.copy(website = "", attachments = listOf(file), passwordHistory = listOf(history)), 1)
            val state = f.state
            val t = state.loginTransfer
            t.confirm(f.review(), false); f.settle(); t.dismiss()
            state.loginBitwarden(server.account.vaultUrl, server.account.email, "synthetic"); f.settle()
            fun plan(out: Boolean): TransferReview {
                state.openLoginTransfer(); f.settle()
                assertEquals(1, t.sheet!!.peers.size)
                t.selectPeer(0); f.settle()
                if (!out) { t.switchDirection(false); f.settle() }
                t.review(setOf(t.sheet!!.rows.single().id), true, true); f.settle()
                return assertNotNull(t.sheet?.review, state.problem.toString()).also { assertTrue(it.canConfirm, it.toString()) }
            }
            t.confirm(plan(true), false); f.settle()
            assertEquals(TransferResult(1, 1, 0, 0, false), t.sheet?.result, state.problem.toString())
            assertEquals(history.password, server.view.ciphers.single().passwordHistory!!.single().password)
            assertEquals(1, server.view.ciphers.single().attachments.size)
            recovery.corrupt = true
            t.confirm(plan(false), false); f.settle()
            assertEquals(TransferResult(1, 0, 0, 0, true), t.sheet?.result)
            assertNull(server.view.ciphers.single().deletedDate)
            recovery.corrupt = false
            t.confirm(plan(false), false); f.settle()
            assertEquals(TransferResult(1, 1, 0, 0, false), t.sheet?.result, state.problem.toString())
            assertNotNull(server.view.ciphers.single().deletedDate)
            val point = f.vault.getMaintenanceRecovery().single()
            val review = f.vault.previewMaintenanceRecovery(point.id, recovery)
            f.vault.applyMaintenanceRecovery(review, setOf(review.rows.single().key), recovery)
            val restored = f.vault.getAll().single { it.id != sample.id }
            assertEquals(history.password, restored.passwordHistory.single().password)
            assertContentEquals(contents, f.vault.readAttachmentContent(restored.attachments.single().id))
        }
    }

    @Test fun changedLocalDestinationAfterRecoveryKeepsBitwardenOriginal() = runBlocking {
        val server = TransferServer()
        server.saveCipher(server.account, sample.copy(website = "").bitwardenDraft(null), null)
        KeePassSteamFixture(recovery = TransferRecovery(), bitwarden = server).use { f ->
            val state = f.state
            state.loginBitwarden(server.account.vaultUrl, server.account.email, "synthetic"); f.settle()
            val t = state.loginTransfer
            state.openLoginTransfer(); f.settle(); t.switchDirection(false); f.settle()
            t.review(setOf("row-1"), true, false); f.settle()
            server.onSync = {
                if (f.vault.getMaintenanceRecovery().isNotEmpty()) {
                    server.onSync = {}
                    f.vault.saveEntry(f.vault.getAll().single().copy(notes = "changed during sync"), 2)
                }
            }
            t.confirm(t.sheet!!.review!!, false); f.settle()
            assertEquals("changed during sync", f.vault.getAll().single().notes)
            assertEquals(TransferResult(1, 0, 0, 0, true), t.sheet?.result)
            assertNull(server.view.ciphers.single().deletedDate)
        }
    }

    @Test fun localToBitwardenMovesOnlyAfterRemoteReadbackAndLocalRecovery() = runBlocking {
        val server = TransferServer()
        KeePassSteamFixture(recovery = TransferRecovery(), bitwarden = server).use { f ->
            f.vault.saveEntry(sample, 1)
            f.state.loginBitwarden(server.account.vaultUrl, server.account.email, "synthetic"); f.settle()
            val t = f.state.loginTransfer
            t.confirm(f.review(true), false); f.settle()
            assertEquals(TransferResult(1, 1, 0, 0, false), t.sheet?.result, f.state.problem.toString())
            assertTrue(f.vault.getAll().single().isDeleted)
            assertEquals(1, f.vault.getMaintenanceRecovery().size)
        }
    }
}
