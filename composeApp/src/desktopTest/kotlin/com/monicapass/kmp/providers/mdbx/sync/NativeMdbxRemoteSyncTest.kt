package com.monicapass.kmp.providers.mdbx.sync

import com.monicapass.kmp.mdbx.*
import com.monicapass.kmp.platform.SecureSecretStore
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.mdbx.MdbxSyncException
import com.monicapass.kmp.providers.mdbx.MdbxSyncStatus
import com.monicapass.kmp.providers.webdav.*
import com.monicapass.kmp.vault.*
import java.nio.file.Files
import java.nio.file.StandardOpenOption
import java.util.UUID
import kotlinx.coroutines.runBlocking
import kotlin.test.*
import uniffi.mdbx_ffi.MdbxAttachmentBatchCommand
import uniffi.mdbx_ffi.MdbxTigaMode
import uniffi.mdbx_ffi.MdbxTigaScope
import uniffi.mdbx_ffi.MdbxTigaScopeType
import uniffi.mdbx_ffi.MdbxWriteCommand
import uniffi.mdbx_ffi.createVaultWithTigaMode

class NativeMdbxRemoteSyncTest {
    private val password = "fixture-mdbx-synced"
    private val account = SavedWebDavConnection("unit", "Unit", WebDavAccount("https://synthetic.invalid/dav", "test", "synthetic"))
    private val route = "vaults/source.mdbx"
    private fun id() = UUID.randomUUID().toString()
    private fun store() = object : SecureSecretStore {
        val data = mutableMapOf<String, ByteArray>()
        override suspend fun get(alias: String) = data[alias]?.copyOf()
        override suspend fun put(alias: String, secret: ByteArray) { data[alias] = secret.copyOf() }
        override suspend fun contains(alias: String) = alias in data
        override suspend fun delete(alias: String) { data.remove(alias)?.fill(0) }
    }
    private suspend fun NativeMdbxSession.accept(receipt: NativeMdbxWriteReceipt) {
        acknowledgeOperation(checkNotNull(receipt.operationId), checkNotNull(receipt.proof), receipt.commitId)
    }

    @Test fun nativeResumeDistinguishesMissingStagingFromInvalidChunk() = runBlocking<Unit> {
        val root = Files.createTempDirectory("mdbx-native-blob-resume")
        val local = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        local.create(password)
        val access = NativeMdbxJournalAccess(local, root.resolve("install"), store())
        val session = NativeMdbxSession(root.resolve("vault.mdbx"), access.deviceId(), journalFactory = access.journalFactory())
        try {
            session.create(password)
            val origin = session.currentSourceIdentity()
            val (vaultId, deviceId) = session.withSyncCiphertext(origin) { it.identifiers() }
            val engine = NativeMdbx2SyncEngine(session, origin, vaultId, deviceId)
            val bytes = ByteArray(128) { it.toByte() }
            val blob = providerSha256(bytes)
            engine.withBlobTransfer { transfer ->
                transfer.acquireBlobLease(blob, deviceId, System.currentTimeMillis() / 1000, 60)
                try {
                    assertFailsWith<MissingBlobStaging> {
                        transfer.writeBlobChunk(blob, 128uL, 64uL, bytes.copyOfRange(64, 128), true)
                    }
                    assertFailsWith<uniffi.mdbx_ffi.MdbxFfiException.Storage> {
                        transfer.writeBlobChunk(blob, 128uL, 64uL, bytes, true)
                    }
                } finally { transfer.abortBlobTransfer(blob, deviceId) }
            }
        } finally { session.close(); local.close() }
    }

    @Test fun interruptedBaseResumesExactBytesThenSecondNativeDeviceReceivesSegmentAndExternalAttachment() = syncRoundTrip(null)

    @Test fun multiReplicasExchangeEditsThenStayIdleAfterDisclosureAudit() = syncRoundTrip(ByteArray(32) { 42 })

    @Test fun skyReplicasExchangeEditsThenStayIdle() = syncRoundTrip(null, sky = true)

    private fun syncRoundTrip(key: ByteArray?, sky: Boolean = false) = runBlocking<Unit> {
        val root = Files.createTempDirectory("mdbx-real-sync")
        val local = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        assertIs<VaultCreateResult.Success>(local.create(password))
        // Exercise Windows paths beyond MAX_PATH during export, restart and read-back.
        val installation = if (sky) root.resolve("install-" + "a".repeat(125)) else root.resolve("install-a")
        val a = NativeMdbxJournalAccess(local, installation, store())
        val b = NativeMdbxJournalAccess(local, root.resolve("install-b"), store())
        val src = root.resolve("a.mdbx"); val dst = root.resolve("b.mdbx")
        val sender = NativeMdbxSession(src, a.deviceId(), journalFactory = a.journalFactory())
        val receiver = NativeMdbxSession(dst, b.deviceId(), journalFactory = b.journalFactory())
        val dav = object : DirectoryDav() {
            var interrupt = true
            override suspend fun create(file: WebDavPath, bytes: ByteArray): WebDavWriteResult {
                val result = super.create(file, bytes)
                if (file.value == route && interrupt) { interrupt = false; throw WebDavException(WebDavErrorKind.NETWORK, "Lost response") }
                return result
            }
        }
        val payload = """{"future":9007199254740993,"password_plain":"synthetic-only"}"""
        val attachment = ByteArray(2 * 1024 * 1024) { ((it * 97) % 251).toByte() }
        try {
            val rev = if (sky) {
                MdbxNativeRuntime.ensureLoaded()
                createVaultWithTigaMode(src.toString(), password, a.deviceId(), MdbxTigaMode.SKY).use {
                    assertEquals(MdbxTigaMode.SKY, it.resolveTigaPolicy(MdbxTigaScope(MdbxTigaScopeType.VAULT, null)).profile)
                }
                sender.open(password)
            } else sender.create(password, key)
            assertFailsWith<WebDavException> { nativeRemoteSync(sender, a, account, route) { dav } }
            val original = checkNotNull(dav.objects[WebDavPath(route)]).copyOf()
            val uploads = dav.creates
            assertEquals(MdbxSyncStatus.VERIFIED, nativeRemoteSync(sender, a, account, route, reviewOnly = true) { dav }.status)
            assertEquals(uploads, dav.creates)
            val folder = id(); val entry = id()
            val receipt = sender.write(rev, listOf(MdbxWriteCommand.CreateProject(folder, "Sync folder"),
                MdbxWriteCommand.CreateEntry(entry, folder, "login", "First", payload)),
                listOf(MdbxAttachmentBatchCommand.Create(id(), folder, entry, "proof.bin", null, attachment)))
            assertFails { nativeRemoteSync(sender, a, account, route) { dav } }
            sender.accept(receipt)
            val sent = nativeRemoteSync(sender, a, account, route) { dav }
            assertTrue(sent.sent > 0 && sent.blobs > 0, sent.toString())
            assertContentEquals(original, dav.objects[WebDavPath(route)])
            Files.write(dst, original, StandardOpenOption.CREATE_NEW)
            val digest = providerSha256(original)
            assertFails { receiver.open(password, key, downloadedDigest = "0".repeat(64)) }
            receiver.open(password, key, downloadedDigest = digest)
            nativeRemoteSync(receiver, b, account, route, digest, registrationOnly = true) { dav }
            val received = nativeRemoteSync(receiver, b, account, route) { dav }
            assertTrue(received.received > 0 && received.blobs > 0, received.toString())
            assertEquals(0, received.conflicts); assertEquals(0, received.blocked)
            val revision = receiver.collections().revision; val data = receiver.reveal(entry, revision)
            assertEquals("First", data.item.title); assertEquals(payload, data.payload)
            assertContentEquals(attachment, receiver.attachment(revision, data.attachments.single()))
            receiver.accept(receiver.write(revision, listOf(MdbxWriteCommand.CreateProject(id(), "Return trip"),
                MdbxWriteCommand.UpdateEntry(entry, folder, "login", "Edited by B", data.payload))))
            assertTrue(nativeRemoteSync(receiver, b, account, route) { dav }.sent > 0)
            assertTrue(nativeRemoteSync(sender, a, account, route) { dav }.received > 0)
            assertTrue(sender.collections().items.any { it.title == "Return trip" })
            val atA = sender.collections().revision
            val changed = sender.reveal(entry, atA)
            assertEquals("Edited by B", changed.item.title)
            assertEquals(payload, changed.payload)
            sender.accept(sender.write(atA, listOf(MdbxWriteCommand.UpdateEntry(entry, folder, "login", "Edited by A", changed.payload))))
            assertTrue(nativeRemoteSync(sender, a, account, route) { dav }.sent > 0)
            assertTrue(nativeRemoteSync(receiver, b, account, route) { dav }.received > 0)
            val atB = receiver.collections().revision
            val final = receiver.reveal(entry, atB)
            assertEquals(entry, final.item.id)
            assertEquals("Edited by A", final.item.title)
            assertEquals(payload, final.payload)
            assertContentEquals(attachment, receiver.attachment(atB, final.attachments.single()))
            // Let both replicas publish any audit records from the intentional reveals above.
            nativeRemoteSync(receiver, b, account, route) { dav }
            nativeRemoteSync(sender, a, account, route) { dav }
            val writes = dav.creates
            repeat(7) {
                for (report in listOf(nativeRemoteSync(sender, a, account, route) { dav },
                    nativeRemoteSync(receiver, b, account, route) { dav })) {
                    assertEquals(0, report.sent + report.blobs + report.blocked + report.conflicts, report.toString())
                }
                assertEquals(writes, dav.creates)
            }
            assertContentEquals(original, dav.objects[WebDavPath(route)])
            assertEquals(0, dav.replaces)
        } finally { receiver.close(); sender.close(); local.close(); attachment.fill(0) }
    }

    @Test fun divergentEditsRemainVisibleAndReplacedBaseStopsPublication() = runBlocking<Unit> {
        val root = Files.createTempDirectory("mdbx-offline-edits")
        val local = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        local.create(password)
        val a = NativeMdbxJournalAccess(local, root.resolve("install-a"), store())
        val b = NativeMdbxJournalAccess(local, root.resolve("install-b"), store())
        val path = root.resolve("b.mdbx")
        val sender = NativeMdbxSession(root.resolve("a.mdbx"), a.deviceId(), journalFactory = a.journalFactory())
        var receiver = NativeMdbxSession(path, b.deviceId(), journalFactory = b.journalFactory())
        val dav = DirectoryDav()
        val folder = id()
        val entry = id()
        try {
            val start = sender.create(password)
            sender.accept(sender.write(start, listOf(MdbxWriteCommand.CreateProject(folder, "Work"),
                MdbxWriteCommand.CreateEntry(entry, folder, "login", "Original", "{}"))))
            nativeRemoteSync(sender, a, account, route) { dav }
            val base = dav.objects.getValue(WebDavPath(route))
            val digest = providerSha256(base)
            Files.write(path, base, StandardOpenOption.CREATE_NEW)
            receiver.open(password, downloadedDigest = digest)
            nativeRemoteSync(receiver, b, account, route, digest, registrationOnly = true) { dav }
            suspend fun edit(device: NativeMdbxSession, label: String) {
                device.accept(device.write(device.collections().revision, listOf(
                    MdbxWriteCommand.UpdateEntry(entry, folder, "login", label, """{"field":"$label"}"""))))
            }
            edit(sender, "Offline A")
            edit(receiver, "Offline B")
            val before = dav.creates
            dav.objects[WebDavPath(route)] = ByteArray(base.size)
            for (review in listOf(true, false)) {
                val failure = assertFailsWith<MdbxSyncException> {
                    nativeRemoteSync(sender, a, account, route, reviewOnly = review) { dav }
                }
                assertEquals(MdbxSyncStatus.CONFLICT, failure.status)
            }
            dav.objects[WebDavPath(route)] = base
            assertEquals(MdbxSyncStatus.LOCAL_SAVED, nativeRemoteSync(sender, a, account, route, reviewOnly = true) { dav }.status)
            assertEquals(before, dav.creates)
            assertTrue(nativeRemoteSync(sender, a, account, route) { dav }.sent > 0)
            val tip = dav.objects.keys.single { it.name.endsWith(".mdbxsync") }
            val segment = dav.objects.getValue(tip)
            dav.objects[tip] = segment.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
            for (review in listOf(true, false)) {
                val failure = assertFailsWith<MdbxSyncException> {
                    nativeRemoteSync(sender, a, account, route, reviewOnly = review) { dav }
                }
                assertEquals(MdbxSyncStatus.CONFLICT, failure.status)
            }
            dav.objects[tip] = segment
            val result = nativeRemoteSync(receiver, b, account, route) { dav }
            assertTrue(result.conflicts > 0, result.toString())
            assertEquals(MdbxSyncStatus.CONFLICT, result.status)
            val writes = dav.creates
            receiver.close()
            receiver = NativeMdbxSession(path, b.deviceId(), journalFactory = b.journalFactory())
            receiver.open(password)
            assertEquals(MdbxSyncStatus.CONFLICT, nativeRemoteSync(receiver, b, account, route, reviewOnly = true) { dav }.status)
            assertEquals(writes, dav.creates)
            assertEquals(0, dav.replaces)
            assertEquals(digest, providerSha256(dav.objects.getValue(WebDavPath(route))))
        } finally { receiver.close(); sender.close(); local.close() }
    }

    @Test fun lockedSourceMismatchedPhysicalSourceAndGlitterDoNotExposeCiphertextScope() = runBlocking<Unit> {
        val root = Files.createTempDirectory("mdbx-sync-gates")
        val local = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        local.create(password)
        val install = NativeMdbxJournalAccess(local, root.resolve("install"), store())
        val session = NativeMdbxSession(root.resolve("gated.mdbx"), install.deviceId(), journalFactory = install.journalFactory())
        val other = NativeMdbxSession(root.resolve("glitter.mdbx"), install.deviceId(), journalFactory = install.journalFactory())
        try {
            session.create(password); val source = session.currentSourceIdentity()
            assertFails { session.withSyncCiphertext("other") { it.identifiers() } }
            val expired = session.withSyncCiphertext(source) { it }; assertFails { expired.identifiers() }
            session.lock(); assertFails { session.withSyncCiphertext(source) { it.identifiers() } }
            other.create(password, ByteArray(32) { 42 }, glitter = true)
            val ex = assertFailsWith<NativeMdbxException> { other.withSyncCiphertext(other.currentSourceIdentity()) { it.identifiers() } }
            assertEquals(NativeMdbxFailure.POLICY, ex.reason)
        } finally { other.close(); session.close(); local.close() }
    }
}
