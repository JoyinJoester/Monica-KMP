package com.monicapass.kmp.nearby

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.vault.*
import com.monicapass.kmp.presentation.MdbxNearbyDatabase
import com.monicapass.kmp.providers.DesktopMdbxJournalAccess
import com.monicapass.kmp.providers.NativeMdbxWorkspaceSession
import com.monicapass.kmp.platform.SecureSecretStore
import java.nio.file.Files
import java.io.File
import java.util.UUID
import kotlin.test.*
import kotlinx.coroutines.*

class NearbyVaultTest {
    private fun service() = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000), MemoryAttachmentBlobStorage())
    private val device = NearbyPeer("a", "b", "Phone", "pair", "synthetic", "127.0.0.1")
    private val root = VaultFolderNode(UUID.randomUUID().toString(), "Parent")
    private val leaf = VaultFolderNode(UUID.randomUUID().toString(), "Child", root.id)
    private val note = VaultSecureItem("note", VaultSecureItemType.NOTE, "Note", note = VaultNoteData("body", listOf("Label")))

    @Test fun scopeAndDatabaseChangesAreIsolatedAndUnavailableNeverFallsBack() = runBlocking {
        val vault = service()
        try {
            vault.create("synthetic")
            val gen = vault.sessionGeneration
            vault.saveNearbyPeer(gen, null, device)
            vault.saveSecureItem(note, 10)
            val login = VaultEntry("id", "Site", "user", "synthetic", customFields = listOf(VaultCustomField("field", "Label", "value")))
            vault.upsert(login)
            assertTrue(vault.nearbySnapshot(gen).records.isEmpty())
            val incoming = NearbyReceived(emptyList(), 0, records = listOf(NearbyRecord(secure = note.copy(id = "nearby-other"))))
            assertEquals(1, vault.receiveNearby(gen, device, incoming).skipped)
            val full = device.copy(fullVault = true)
            vault.saveNearbyPeer(gen, device, full)
            val rows = vault.nearbySnapshot(gen).records
            assertEquals(2, rows.size)
            val confirmed = vault.confirmNearbyRecords(gen, full, rows)
            val selected = confirmed.selectDatabase("mdbx:test")
            vault.saveNearbyPeer(gen, confirmed, selected)
            assertTrue(vault.nearbySnapshot(gen).unavailable)
            assertFails { vault.receiveNearby(gen, selected, incoming) }
            assertTrue(selected.received.isEmpty())
            assertEquals(confirmed.received, selected.selectDatabase(null).received)
            assertEquals(listOf(note.id), vault.getSecureItems().map { it.id })
        } finally { vault.close() }
    }

    @Test fun renamingAParentKeepsChildIdentityAndMovesItsEntries() = runBlocking {
        val vault = service()
        try {
            vault.create("synthetic")
            val gen = vault.sessionGeneration
            val peer = device.copy(fullVault = true)
            vault.saveNearbyPeer(gen, null, peer)
            val login = VaultEntry("nearby-site", "Site", "user", "synthetic")
            val parent = NearbyRecord(folderId = "nearby-" + root.id, path = listOf(root))
            val nested = NearbyRecord(login = login, path = listOf(root, leaf))
            val first = vault.receiveNearby(gen, peer, NearbyReceived(emptyList(), 0, records = listOf(parent, nested)))
            val renamed = parent.copy(path = listOf(root.copy(title = "Renamed")))
            val next = vault.receiveNearby(gen, first.peer, NearbyReceived(emptyList(), 0, records = listOf(renamed)))
            vault.applyNearby(gen, next, setOf(parent.id), 100)
            assertEquals("Renamed/Child", vault.getAll().single().category)
            val categories = vault.getCategories()
            assertEquals(leaf.id, categories.single { it.name.endsWith("/Child") }.nearbyPath.last().id)
            vault.changeCategoryTree(categories, parent.id, "Local", gen)
            val path = vault.nearbySnapshot(gen).records.single { it.id == login.id }.path
            assertEquals(listOf(root.copy(title = "Local"), leaf), path)
        } finally { vault.close() }
    }

    @Test fun attachmentReviewReusesVerifiedContentAndReleasesOnlyUnreferencedFiles() = runBlocking<Unit> {
        val blobs = MemoryAttachmentBlobStorage()
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000), blobs)
        try {
            vault.create("synthetic")
            val gen = vault.sessionGeneration
            val peer = device.copy(fullVault = true)
            vault.saveNearbyPeer(gen, null, peer)
            val id = "nearby-mobile"
            suspend fun receive(title: String, body: String?): NearbyReview {
                val current = vault.nearbySnapshot(gen)
                val bytes = body.orEmpty().encodeToByteArray()
                val files = if (body == null) emptyList() else listOf(VaultAttachment("wire", VaultAttachment.SOURCE_LOCAL,
                    "demo.txt", "text/plain", bytes.size.toLong(), bytes.sha256Hex(), createdAtEpochMillis = 1, updatedAtEpochMillis = 1))
                val row = NearbyRecord(secure = note.copy(id = id, title = title, attachments = files))
                return vault.receiveNearby(gen, checkNotNull(current.peer), NearbyReceived(emptyList(), 0,
                    records = listOf(row), localAssets = current.availableAssets) { bytes.copyOf() })
            }
            assertEquals(1, receive("First", "same").added)
            val original = vault.getSecureItems().single().attachments.single().id
            val rename = receive("Renamed", "same")
            assertEquals(original, rename.changes.single().remote.files.single().id)
            vault.applyNearby(gen, rename, setOf(id), 10)
            val rejected = receive("Replaced", "different")
            val staged = rejected.changes.single().remote.files.single().id
            assertNotEquals(original, staged)
            vault.applyNearby(gen, rejected, emptySet(), 20)
            assertNull(blobs.read(staged))
            assertEquals("same", vault.readAttachmentContent(original).decodeToString())
            val replacement = receive("Next", "new")
            val installed = replacement.changes.single().remote.files.single().id
            vault.applyNearby(gen, replacement, setOf(id), 30)
            assertNull(blobs.read(original))
            assertEquals("new", vault.readAttachmentContent(installed).decodeToString())
            vault.applyNearby(gen, receive("Removed", null), setOf(id), 40)
            assertNull(blobs.read(installed))
            assertTrue(vault.getSecureItems().single().attachments.isEmpty())
        } finally { vault.close() }
    }

    @Test fun failedReceiptReleasesOnlyFilesOutsideTheCommittedSnapshot() = runBlocking<Unit> {
        val memory = MemoryVaultStorage()
        val storage = object : VaultStorage by memory {
            var failBefore = false
            var failAfter = false
            override suspend fun writeIfUnchanged(data: ByteArray, expected: ByteArray) {
                check(!failBefore)
                memory.writeIfUnchanged(data, expected)
                check(!failAfter)
            }
        }
        val files = MemoryAttachmentBlobStorage()
        val blobs = object : AttachmentBlobStorage by files {
            lateinit var staged: String
            override suspend fun create(attachmentId: String, data: ByteArray): String {
                staged = attachmentId
                return files.create(attachmentId, data)
            }
        }
        val vault = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs)
        try {
            vault.create("synthetic")
            val generation = vault.sessionGeneration
            val peer = device.copy(fullVault = true)
            vault.saveNearbyPeer(generation, null, peer)
            val bytes = "file content".encodeToByteArray()
            val file = VaultAttachment("wire", VaultAttachment.SOURCE_LOCAL, "demo.txt", "text/plain",
                bytes.size.toLong(), bytes.sha256Hex(), createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
            val row = NearbyRecord(secure = note.copy(id = "nearby-note", attachments = listOf(file)))
            val incoming = NearbyReceived(emptyList(), 0, records = listOf(row)) { bytes.copyOf() }
            storage.failBefore = true
            assertFailsWith<IllegalStateException> { vault.receiveNearby(generation, peer, incoming) }
            assertNull(blobs.read(blobs.staged))
            assertTrue(vault.getSecureItems().isEmpty())
            storage.failBefore = false
            storage.failAfter = true
            assertFailsWith<IllegalStateException> { vault.receiveNearby(generation, peer, incoming) }
            val saved = vault.getSecureItems().single().attachments.single()
            assertEquals(blobs.staged, saved.id)
            assertContentEquals(bytes, vault.readAttachmentContent(saved.id))
        } finally { vault.close() }
    }

    @Test fun removingTheLastAttachmentIsExplicitOnlyWithExpandedPermission() {
        val login = NearbyRecord(login = VaultEntry("example", "Site", "user", "synthetic"))
        val restricted = login.wire(null).getValue("data") as kotlinx.serialization.json.JsonObject
        val full = login.wire(null, true).getValue("data") as kotlinx.serialization.json.JsonObject
        assertFalse("assets" in restricted)
        assertEquals(kotlinx.serialization.json.JsonArray(emptyList()), full["assets"])
    }

    @Test fun interruptedBundleRequiresSameScopeContentAndCiphertext() {
        val peer = device.copy(pairId = UUID.randomUUID().toString())
        val cacheRoot = Files.createTempDirectory("nearby-cache-test-").toFile()
        val cache = NearbyCache(peer, cacheRoot)
        try {
            val file = cache.outgoing.resolve("changes.mdbxsync")
            file.writeText("fixture")
            fun digest(source: NearbyPeer, title: String) = NearbyFingerprint(source, NearbyMode.BOTH).apply {
                update(NearbyRecord(secure = note.copy(title = title)).wire(null))
            }.finish()
            val fingerprint = digest(peer, "first")
            val saved = NearbyCheckpoint(fingerprint, "revision", "key", System.currentTimeMillis(), cache.hashes())
            assertNotNull(cache.resume(saved, fingerprint))
            assertNull(cache.resume(saved, digest(peer, "edited")))
            assertNull(cache.resume(saved, digest(peer.copy(fullVault = true), "first")))
            assertNull(cache.resume(saved.copy(created = 0), fingerprint))
            file.appendText("changed")
            assertNull(cache.resume(saved, fingerprint))
        } finally {
            cache.revoke()
            Files.walk(cacheRoot.toPath()).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists)
            }
        }
    }

    @Test fun selectedMdbxWritesToTheReviewedNativeDatabaseOnly() = runBlocking<Unit> {
        val vault = service()
        vault.create("synthetic-local-master")
        val gen = vault.sessionGeneration
        val directory = Files.createTempDirectory("nearby-mdbx-")
        val secrets = object : SecureSecretStore {
            private val values = mutableMapOf<String, ByteArray>()
            override suspend fun put(alias: String, secret: ByteArray) { values[alias] = secret.copyOf() }
            override suspend fun get(alias: String) = values[alias]?.copyOf()
            override suspend fun contains(alias: String) = alias in values
            override suspend fun delete(alias: String) { values.remove(alias)?.fill(0) }
        }
        val session = NativeMdbxWorkspaceSession(directory.resolve("sync.mdbx"), DesktopMdbxJournalAccess(vault, directory, secrets))
        try {
            var revision = session.open("synthetic-database-password", null, true, false)
            val batches = mutableListOf<Int>()
            val database = MdbxNearbyDatabase("native", session, { revision }, { changes ->
                val result = session.writeBatch(revision, changes)
                batches += changes.size
                revision = result.revision
                result.operation?.let { session.acknowledgeOperation(it) }
            }, {})
            val peer = device.selectDatabase(database.identity)
            vault.saveNearbyPeer(gen, null, peer)
            val id = UUID.randomUUID().toString()
            val row = NearbyRecord(secure = note.copy(id = "nearby-" + id), path = listOf(root, leaf))
            val review = vault.receiveNearby(gen, peer, NearbyReceived(emptyList(), 0, records = listOf(row)), database)
            assertTrue(review.changes.single().addition)
            assertTrue(database.records().none { it.id == id })
            vault.applyNearby(gen, review, setOf(id), 20, database)
            assertEquals(listOf(3), batches) // Both parent folders and the entry share one recovery point.
            assertTrue(vault.getSecureItems().isEmpty())
            assertTrue(vault.getCategories().isEmpty())
            val written = database.records().single { it.id == id }
            assertEquals(note.note, written.secure?.note)
            assertEquals(row.path, written.path)
            val current = vault.nearbySnapshot(gen, database = database)
            assertTrue(current.records.none { it.id == id })
            val update = row.copy(secure = row.secure!!.copy(title = "Changed"))
            val change = vault.receiveNearby(gen, current.peer!!, NearbyReceived(emptyList(), 0, records = listOf(update)), database)
            vault.applyNearby(gen, change, setOf(id), 25, database)
            assertEquals("Changed", database.records().single { it.id == id }.title)
            val loginId = UUID.randomUUID().toString()
            val login = VaultEntry("nearby-" + loginId, "Login", "user", "synthetic", isFavorite = true,
                customFields = listOf(VaultCustomField("field", "Label", "value", true)),
                passwordHistory = listOf(VaultPasswordHistoryEntry("previous", "old", 100)))
            suspend fun applyLogin(value: VaultEntry): NearbyRecord {
                val target = vault.nearbySnapshot(gen, database = database).peer!!
                val input = NearbyRecord(login = value, path = listOf(root, leaf))
                val result = vault.receiveNearby(gen, target, NearbyReceived(emptyList(), 0, records = listOf(input)), database)
                assertEquals(1, result.changes.size)
                vault.applyNearby(gen, result, setOf(loginId), 30, database)
                return database.records().single { it.id == loginId }
            }
            val saved = checkNotNull(applyLogin(login).login)
            assertTrue(saved.isFavorite && saved.customFields.single().isProtected)
            assertEquals("old", saved.passwordHistory.single().password)
            assertTrue(applyLogin(login.copy(isDeleted = true, deletedAtEpochMillis = 25)).isDeleted)
            assertFalse(applyLogin(login).isDeleted)
            assertTrue(applyLogin(login.copy(isDeleted = true, deletedAtEpochMillis = 45)).isDeleted)
            val restored = applyLogin(login.copy(password = "updated remotely"))
            assertEquals(login.password, restored.login?.password)
            val pending = vault.nearbySnapshot(gen, database = database)
            assertEquals("updated remotely", pending.changes.single().remote.login?.password)
            vault.applyNearby(gen, NearbyReview(pending.peer!!, 0, 0, pending.changes), setOf(loginId), 50, database)
            assertEquals("updated remotely", database.records().single { it.id == loginId }.login?.password)

            // Receive enough records through the real helper to cross a native transaction boundary.
            val sync = DesktopNearbySync(File(checkNotNull(System.getProperty("monica.nearby.testExecutable"))), true)
            val code = CompletableDeferred<String>()
            lateinit var sender: NearbyPeer
            lateinit var receiver: NearbyPeer
            val empty = NearbySnapshot(null, emptyList())
            withTimeout(25000) {
                val host = async {
                    sync.transfer(NearbyMode.PAIR, empty, "", { code.complete(it) }, { sender = it.copy(fullVault = true) }, { fail() })
                }
                sync.transfer(NearbyMode.PAIR, empty, code.await(), { fail() }, { receiver = it.selectDatabase(database.identity) }, { fail() })
                host.await()
            }
            try {
                vault.saveNearbyPeer(gen, null, receiver)
                val notes = List(129) { index ->
                    val key = UUID.randomUUID().toString()
                    NearbyRecord(secure = note.copy(id = key, title = "Batch $index"), nativeId = key, path = row.path)
                }
                val snapshot = NearbySnapshot(sender, emptyList(), records = notes)
                lateinit var bulk: NearbyReview
                withTimeout(30000) {
                    val host = async { sync.transfer(NearbyMode.SEND, snapshot, "", { fail() }, { sender = it }, { fail() }) }
                    sync.transfer(NearbyMode.RECEIVE, vault.nearbySnapshot(gen, receiver.pairId, database), "", { fail() }, { fail() }) {
                        bulk = vault.receiveNearby(gen, receiver, it, database)
                    }
                    assertTrue(host.await())
                }
                assertEquals(129, bulk.changes.count { it.addition })
                val keys = notes.map { it.id }.toSet()
                vault.applyNearby(gen, bulk, keys, 60, database)
                assertEquals(listOf(128, 1), batches.takeLast(2))
                val installed = database.records().filter { it.id in keys }
                assertEquals(notes.associate { it.id to it.title }, installed.associate { it.id to it.title })
                assertTrue(vault.nearbySnapshot(gen, receiver.pairId, database).records.none { it.id in keys })
                assertTrue(vault.getSecureItems().isEmpty())
            } finally {
                sync.revoke(sender)
                sync.revoke(receiver)
            }
        } finally { session.closeAndWait(); vault.close() }
    }

    @Test fun twoHelpersExchangeNestedFoldersCustomFieldsOtpWalletAndEncryptedMultiChunkAssets() = runBlocking {
        val sync = DesktopNearbySync(File(checkNotNull(System.getProperty("monica.nearby.testExecutable"))), true)
        val code = CompletableDeferred<String>()
        lateinit var left: NearbyPeer
        lateinit var right: NearbyPeer
        val initial = NearbySnapshot(null, emptyList())
        val vault = service()
        try {
            vault.create("synthetic")
            val gen = vault.sessionGeneration
            withTimeout(25000) {
                val host = async { sync.transfer(NearbyMode.PAIR, initial, "", { code.complete(it) }, { left = it.copy(fullVault = true) }, { fail() }) }
                sync.transfer(NearbyMode.PAIR, initial, code.await(), { fail() }, { right = it.copy(fullVault = true) }, { fail() })
                host.await()
            }
            vault.saveNearbyPeer(gen, null, right)
            val bytes = ByteArray(600000) { (it % 191).toByte() }
            val file = VaultAttachment("photo", VaultAttachment.SOURCE_LOCAL, "example.png", "image/png", bytes.size.toLong(),
                bytes.sha256Hex(), createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
            val path = listOf(root, leaf)
            val rows = listOf(
                NearbyRecord(folderId = "root", path = listOf(root)), NearbyRecord(folderId = "child", path = path),
                NearbyRecord(secure = note.copy(attachments = listOf(file), imageReferences = listOf(file.id)), path = path),
                NearbyRecord(secure = VaultSecureItem("otp", VaultSecureItemType.AUTHENTICATOR, "OTP",
                    authenticator = VaultAuthenticatorData("JBSWY3DPEHPK3PXP", period = 45, digits = 8, algorithm = "SHA256"))),
                NearbyRecord(secure = VaultSecureItem("card", VaultSecureItemType.BANK_CARD, "Card",
                    bankCard = VaultBankCardData("0000", "Sample", "01", "2030"))),
                NearbyRecord(login = VaultEntry("site", "Site", "user", "synthetic", attachments = listOf(file),
                    customFields = listOf(VaultCustomField("a", "Field", "value", true))), path = path),
            )
            var reads = 0
            val sending = NearbySnapshot(left, emptyList(), records = rows, readAsset = { _, _ -> reads++; bytes.copyOf() })
            withTimeout(30000) {
                val host = async { sync.transfer(NearbyMode.SEND, sending, "", { fail() }, { left = it }, { fail() }) }
                sync.transfer(NearbyMode.RECEIVE, vault.nearbySnapshot(gen), "", { fail() }, { fail() }) {
                    val result = vault.receiveNearby(gen, right, it)
                    assertEquals(0, result.skipped)
                    assertEquals(rows.size, result.added)
                }
                assertTrue(host.await())
            }
            assertEquals(1, reads)
            val login = vault.getAll().single()
            assertEquals("Parent/Child", login.category)
            assertTrue(login.customFields.single().isProtected)
            assertContentEquals(bytes, vault.readAttachmentContent(login.attachments.single().id))
            val items = vault.getSecureItems()
            assertEquals(45, items.single { it.authenticator != null }.authenticator?.period)
            assertEquals("0000", items.single { it.bankCard != null }.bankCard?.cardNumber)
            val received = items.single { it.note != null }
            assertEquals(received.attachments.single().id, received.imageReferences.single())
            assertEquals(login.categoryId, received.categoryId)
            val unchanged = vault.nearbySnapshot(gen)
            assertTrue(unchanged.records.isEmpty())
            val paired = checkNotNull(unchanged.peer)
            assertEquals(rows.size, paired.wireVersions.size)
            assertEquals(setOf(bytes.sha256Hex()), unchanged.availableAssets.keys)
            assertEquals(unchanged.availableAssets, vault.nearbySnapshot(gen).availableAssets)
            assertTrue(paired.selectDatabase("mdbx:other").wireVersions.isEmpty())
            val nativeId = UUID.randomUUID().toString()
            val original = NearbyRecord(nativeId = nativeId, login = VaultEntry(nativeId, "Native", "user", "synthetic"))
            suspend fun exchangeNative(row: NearbyRecord): VaultEntry = withTimeout(25000) {
                val snapshot = NearbySnapshot(left, emptyList(), records = listOf(row))
                val host = async { sync.transfer(NearbyMode.SEND, snapshot, "", { fail() }, { left = it }, { fail() }) }
                lateinit var receivedLogin: VaultEntry
                sync.transfer(NearbyMode.RECEIVE, vault.nearbySnapshot(gen), "", { fail() }, { fail() }) {
                    receivedLogin = it.entries.single()
                }
                assertTrue(host.await())
                receivedLogin
            }
            assertFalse(exchangeNative(original).isDeleted)
            left = left.copy(nativeSent = setOf(nativeId), received = mapOf(nativeId to "confirmed"))
            val trashed = exchangeNative(NearbyRecord(nativeId = nativeId, trash = NearbyTrash("login", "Native")))
            assertTrue(trashed.isDeleted)
            assertEquals(original.login!!.password, trashed.password)
            assertFalse(exchangeNative(original).isDeleted)
            // A deleted MDBX row no longer exposes its content or bytes. The receiver
            // must have the attachment before a trash transition can be delivered.
            val withFile = original.copy(login = original.login!!.copy(attachments = listOf(file)))
            val sendingFile = NearbySnapshot(left, emptyList(), records = listOf(withFile), readAsset = { _, _ -> bytes.copyOf() })
            withTimeout(25000) {
                val host = async { sync.transfer(NearbyMode.BOTH, sendingFile, "", { fail() }, { left = it }, {}) }
                sync.transfer(NearbyMode.BOTH, unchanged, "", { fail() }, { fail() }) { incoming ->
                    assertEquals(bytes.sha256Hex(), incoming.entries.single().attachments.single().sha256Hex)
                    assertTrue(bytes.sha256Hex() in incoming.localAssets)
                }
                assertTrue(host.await())
            }
            left = left.copy(nativeSent = setOf(nativeId))
            val deletion = NearbyRecord(nativeId = nativeId, trash = NearbyTrash("login", "Native"))
            withTimeout(25000) {
                val host = async { sync.transfer(NearbyMode.BOTH, NearbySnapshot(left, emptyList(), records = listOf(deletion)),
                    "", { fail() }, { left = it }, {}) }
                sync.transfer(NearbyMode.BOTH, unchanged, "", { fail() }, { fail() }) { incoming ->
                    assertTrue(incoming.entries.single().isDeleted)
                    assertTrue(checkNotNull(incoming.entries.single().attachments.single().sha256Hex) in incoming.localAssets)
                }
                assertTrue(host.await())
            }
            sync.revoke(left)
            sync.revoke(right)
        } finally { vault.close() }
    }
}
