package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.ExchangeFile
import com.monicapass.kmp.exchange.ExchangeSaveRequest
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import java.io.File
import java.nio.file.Files
import kotlin.test.*

/** Real encrypted files exercise cancellation at picker and storage boundaries. */
class EmbeddedWalletDraftSessionTest {
    @Test fun cancelRemovesOnlyChildFilesAndKeepsCopiedSourceAndSameOwnerSibling() = runBlocking<Unit> {
        Fixture().use { f ->
            f.create()
            val sourceFile = f.attachment("source", "source.bin", byteArrayOf(1, 2, 3))
            f.vault.saveSecureItem(VaultSecureItem("source", VaultSecureItemType.BANK_CARD, "Source",
                bankCard = VaultBankCardData("4111", "Holder", "12", "2030"), attachments = listOf(sourceFile)), 2)
            val source = f.vault.getSecureItems().single()
            val copied = f.vault.prepareLocalEmbeddedWalletCopy(source, OWNER, f.vault.sessionGeneration, 3)
            val sibling = f.attachment(OWNER, "sibling.bin", byteArrayOf(7, 8, 9))
            val before = f.files()
            val vaultBytes = f.vaultFile.readBytes()
            val selected = byteArrayOf(42, 0, -1)
            val session = f.session { ExchangeFile("new.bin", selected) }
            val added = assertNotNull(session.pick(false))
            assertTrue(selected.all { it == 0.toByte() })
            assertNotNull(f.blobs.read(added.id))
            session.cancel()
            f.awaitFiles(before.keys)
            f.assertFiles(before)
            assertContentEquals(byteArrayOf(7, 8, 9), f.vault.readPasswordDraftAttachment(OWNER, sibling.id))
            assertContentEquals(byteArrayOf(1, 2, 3), f.vault.readPasswordDraftAttachment(OWNER, copied.attachments.single().id))
            assertContentEquals(byteArrayOf(1, 2, 3), f.vault.readAttachmentContent(sourceFile.id))
            assertContentEquals(vaultBytes, f.vaultFile.readBytes())
        }
    }

    @Test fun deferredPickerAfterCancelOrLockDoesNotWriteAndClearsSelectedBytes() = runBlocking<Unit> {
        for (lock in listOf(false, true)) Fixture().use { f ->
            f.create()
            val before = f.files()
            val vaultBytes = f.vaultFile.readBytes()
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val selected = byteArrayOf(3, 1, 4, 1, 5)
            val session = f.session { entered.complete(Unit); release.await(); ExchangeFile("late.bin", selected) }
            val result = async(Dispatchers.Default) { session.pick(false) }
            withTimeout(10_000) { entered.await() }
            assertTrue(session.busy)
            if (lock) f.vault.invalidateSessionAccess() else session.cancel()
            release.complete(Unit)
            assertNull(withTimeout(10_000) { result.await() })
            assertFalse(session.busy)
            assertFalse(session.isCurrent)
            assertFalse(session.failed)
            assertTrue(selected.all { it == 0.toByte() })
            f.assertFiles(before)
            assertContentEquals(vaultBytes, f.vaultFile.readBytes())
        }
    }

    @Test fun cancellationDuringNonCancellableWriteRetiresLateBlobWithoutDeletingSibling() = runBlocking<Unit> {
        Fixture().use { f ->
            f.create()
            val sibling = f.attachment(OWNER, "sibling.bin", byteArrayOf(9, 8, 7))
            val before = f.files()
            val selected = byteArrayOf(6, 5, 4)
            f.blobs.blockWrite = true
            val session = f.session { ExchangeFile("pending.bin", selected) }
            val result = async(Dispatchers.Default) { session.pick(false) }
            withTimeout(10_000) { f.blobs.entered.await() }
            session.cancel()
            result.cancel()
            f.blobs.release.complete(Unit)
            withTimeout(10_000) { result.join() }
            assertTrue(result.isCancelled)
            f.awaitFiles(before.keys)
            f.assertFiles(before)
            assertTrue(selected.all { it == 0.toByte() })
            assertContentEquals(byteArrayOf(9, 8, 7), f.vault.readPasswordDraftAttachment(OWNER, sibling.id))
        }
    }

    @Test fun writeAfterReplaceFailureThrowsFromServiceButSessionReportsFailureAndCleansFiles() = runBlocking<Unit> {
        Fixture().use { f ->
            f.create()
            val before = f.files()
            val vaultBytes = f.vaultFile.readBytes()
            f.blobs.failAfterWrite = true
            assertFailsWith<IllegalStateException> { f.attachment(OWNER, "direct.bin", byteArrayOf(1, 9)) }
            f.assertFiles(before)
            val selected = byteArrayOf(2, 8)
            val session = f.session { ExchangeFile("session.bin", selected) }
            assertNull(session.pick(false))
            assertTrue(session.failed)
            assertTrue(session.isCurrent)
            assertFalse(session.busy)
            assertTrue(selected.all { it == 0.toByte() })
            f.assertFiles(before)
            assertContentEquals(vaultBytes, f.vaultFile.readBytes())
        }
    }

    @Test fun exportUsesOriginalBytesThenClearsBufferAndFinishRetainsOnlyAcceptedFiles() = runBlocking<Unit> {
        Fixture().use { f ->
            f.create()
            val payloads = ArrayDeque(listOf(byteArrayOf(0, -1, 23, 4), byteArrayOf(5, 6, 7)))
            var exported: ExchangeSaveRequest? = null
            var observed: ByteArray? = null
            val session = f.session(save = { request -> exported = request; observed = request.bytes.copyOf() }) {
                ExchangeFile("payload.bin", payloads.removeFirst())
            }
            val kept = assertNotNull(session.pick(false))
            val keptFiles = f.files()
            val removed = assertNotNull(session.pick(false))
            session.export(kept.copy(fileName = "../folder/\u0001safe.bin"))
            assertEquals("safe.bin", assertNotNull(exported).suggestedName)
            assertContentEquals(byteArrayOf(0, -1, 23, 4), observed)
            assertTrue(exported!!.bytes.all { it == 0.toByte() })
            session.finish(setOf(kept.id))
            f.awaitFiles(keptFiles.keys)
            f.assertFiles(keptFiles)
            assertNull(f.blobs.read(removed.id))
            assertContentEquals(byteArrayOf(0, -1, 23, 4), f.vault.readPasswordDraftAttachment(OWNER, kept.id))
            assertNull(session.read(kept.id))
            assertTrue(f.vault.getAll().isEmpty())
            assertTrue(f.vault.getSecureItems().isEmpty())
        }
    }

    private class Fixture : AutoCloseable {
        val directory = Files.createTempDirectory("monica-embedded-session-test-").toFile()
        val vaultFile = File(directory, "vault.mkv")
        val blobDirectory = File(directory, "attachments")
        val blobs = ControlledStorage(JvmFileAttachmentBlobStorage(blobDirectory))
        val vault = SecureVaultService(JvmFileVaultStorage(vaultFile), JvmVaultCrypto(10_000), blobs,
            workerContext = Dispatchers.IO.limitedParallelism(1))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        suspend fun create() { assertIs<VaultCreateResult.Success>(vault.create("Embedded-Session-Synthetic-Master!")) }
        suspend fun attachment(owner: String, name: String, bytes: ByteArray) =
            vault.createLocalWalletDraftAttachment(owner, vault.sessionGeneration, bytes, name, "application/octet-stream", null, 1)
        fun session(save: (suspend (ExchangeSaveRequest) -> Unit)? = null,
            picker: suspend (Boolean) -> ExchangeFile?) = EmbeddedWalletDraftSession(OWNER, vault.sessionGeneration, 0,
            vault, scope, { true }, { 10 }, picker, { null }, { vault.readPasswordDraftAttachment(OWNER, it) }, save)
        fun files() = blobDirectory.listFiles().orEmpty().filter(File::isFile).associate { it.name to it.readBytes() }
        // Opening a blob while asynchronous cleanup deletes it can deny deletion on Windows.
        // Poll directory entries only, then assert the complete retained bytes after cleanup.
        fun fileNames() = blobDirectory.listFiles().orEmpty().filter(File::isFile).mapTo(mutableSetOf()) { it.name }
        suspend fun awaitFiles(names: Set<String>) = withTimeout(10_000) { while (fileNames() != names) delay(10) }
        fun assertFiles(expected: Map<String, ByteArray>) {
            val actual = files()
            assertEquals(expected.keys, actual.keys)
            expected.forEach { (name, bytes) -> assertContentEquals(bytes, actual.getValue(name), name) }
        }
        override fun close() {
            scope.cancel(); vault.close()
            check(directory.name.startsWith("monica-embedded-session-test-")); directory.deleteRecursively()
        }
    }

    private class ControlledStorage(val delegate: AttachmentBlobStorage) : AttachmentBlobStorage {
        @Volatile var blockWrite = false
        @Volatile var failAfterWrite = false
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        override suspend fun write(attachmentId: String, data: ByteArray): String {
            if (blockWrite) { entered.complete(Unit); release.await() }
            val path = delegate.write(attachmentId, data)
            if (failAfterWrite) error("Synthetic failure after atomic replacement")
            return path
        }
        override suspend fun read(attachmentId: String) = delegate.read(attachmentId)
        override suspend fun delete(attachmentId: String) = delegate.delete(attachmentId)
    }

    private companion object { const val OWNER = "parent-editor-owner" }
}
