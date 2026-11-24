package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.ExchangeSaveRequest
import com.monicapass.kmp.vault.*
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.*
import org.junit.Test
import kotlin.test.*

class SavedAttachmentDetailAccessTest {
    @Test fun coldReadAndExportUseSavedOwnerAndKeepVaultAndBlobsUnchanged() = runBlocking<Unit> {
        Fixture().use { f ->
            f.seed(); val before = f.snapshot()
            val cold = f.newService()
            try {
                assertIs<VaultOpenResult.Success>(cold.unlock(MASTER))
                var exported: ByteArray? = null; var returned: ByteArray? = null
                val access = f.access(cold) { request ->
                    assertEquals("proof.txt", request.suggestedName); assertEquals("text/plain", request.mimeType)
                    exported = request.bytes.copyOf(); returned = request.bytes
                }
                val bytes = assertNotNull(access.read(f.file.id))
                try { assertContentEquals(PAYLOAD, bytes) } finally { bytes.fill(0) }
                access.export(f.file.id)
                assertContentEquals(PAYLOAD, exported); assertTrue(assertNotNull(returned).all { it == 0.toByte() })
                assertNull(access.read("unrelated-file")); access.close(); assertNull(access.read(f.file.id))
            } finally { cold.close() }
            f.assertSnapshot(before)
        }
    }

    @Test fun serviceRejectsUnrelatedOwnerStaleRevisionAndChangedAttachmentDigest() = runBlocking<Unit> {
        Fixture().use { f ->
            f.seed()
            val session = f.vault.sessionGeneration
            assertFailsWith<IllegalArgumentException> {
                f.vault.readPasswordDetailAttachment(f.parent.copy(id = "other-owner"), f.file.id, session)
            }
            f.vault.saveEntry(f.parent.copy(title = "Updated"), 3)
            assertFailsWith<IllegalArgumentException> { f.vault.readPasswordDetailAttachment(f.parent, f.file.id, session) }
            val latest = f.vault.getAll().single()
            val wrong = latest.copy(attachments = listOf(f.file.copy(sha256Hex = "0".repeat(64))))
            f.vault.saveEntry(wrong, 4)
            val saved = f.vault.getAll().single(); val before = f.snapshot()
            assertFailsWith<IllegalArgumentException> { f.vault.readPasswordDetailAttachment(saved, f.file.id, session) }
            f.assertSnapshot(before)
        }
    }

    @Test fun standaloneNoteUsesExactSavedRevisionAndCannotReadAnotherOwnersFile() = runBlocking<Unit> {
        Fixture().use { f ->
            f.seed()
            val note = VaultSecureItem("note", VaultSecureItemType.NOTE, "Note", note = VaultNoteData("Body"), attachments = listOf(f.file))
            f.vault.saveSecureItem(note, 5)
            val expected = f.vault.getSecureItems().single(); val session = f.vault.sessionGeneration
            val bytes = f.vault.readSecureItemDetailAttachment(expected, f.file.id, session)
            try { assertContentEquals(PAYLOAD, bytes) } finally { bytes.fill(0) }
            assertFailsWith<IllegalStateException> { f.vault.readSecureItemDetailAttachment(expected, "other-file", session) }
            f.vault.saveSecureItem(expected.copy(notes = "Changed"), 6)
            assertFailsWith<IllegalArgumentException> { f.vault.readSecureItemDetailAttachment(expected, f.file.id, session) }
        }
    }

    @Test fun closeCancellationAndOwnerReplacementDiscardLatePlaintext() = runBlocking<Unit> {
        for (action in listOf("close", "cancel", "replace")) {
            val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
            val bytes = PAYLOAD.copyOf(); var current = true; var exported = false
            val attachment = VaultAttachment("id", VaultAttachment.SOURCE_LOCAL, "proof.txt", "text/plain", bytes.size.toLong(),
                createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
            val access = SavedAttachmentDetailAccess(listOf(attachment), { current }, {
                entered.complete(Unit); release.await(); bytes
            }, { exported = true })
            val job = launch { access.export("id") }
            withTimeout(10_000) { entered.await() }
            when (action) { "close" -> access.close(); "cancel" -> job.cancel(); else -> current = false }
            release.complete(Unit); withTimeout(10_000) { job.join() }
            assertFalse(exported); assertTrue(bytes.all { it == 0.toByte() }, action)
        }
    }

    @Test fun lockDuringRealBlobReadRejectsSessionAndRetainsEncryptedFiles() = runBlocking<Unit> {
        Fixture().use { f ->
            f.seed(); val before = f.snapshot(); var exported = false
            val access = f.access { exported = true }
            f.blobs.block = true
            val result = async { runCatching { access.export(f.file.id) } }
            withTimeout(10_000) { f.blobs.entered.await() }
            val old = f.vault.sessionGeneration
            f.vault.invalidateSessionAccess(); f.blobs.release.complete(Unit)
            assertTrue(withTimeout(10_000) { result.await() }.isFailure); assertFalse(exported)
            f.vault.clearRevokedSession(previousGeneration = old)
            assertIs<VaultOpenResult.Success>(f.vault.unlock(MASTER))
            assertFalse(access.isCurrent); assertNull(access.read(f.file.id)); f.assertSnapshot(before)
        }
    }

    private class Fixture : AutoCloseable {
        val directory = Files.createTempDirectory("monica-saved-detail-").toFile()
        val storage = JvmFileVaultStorage(File(directory, "vault.mkv"))
        val blobs = BlockingStorage(JvmFileAttachmentBlobStorage(File(directory, "attachments")))
        val vault = newService()
        lateinit var file: VaultAttachment
        lateinit var parent: VaultEntry
        fun newService() = SecureVaultService(storage, JvmVaultCrypto(10_000), blobs, workerContext = Dispatchers.IO.limitedParallelism(1))
        suspend fun seed() {
            assertIs<VaultCreateResult.Success>(vault.create(MASTER))
            val blob = vault.putAttachmentContent("proof", PAYLOAD)
            file = VaultAttachment("proof", VaultAttachment.SOURCE_LOCAL, "../folder/proof.txt", "text/plain", blob.plaintextSize,
                sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)
            vault.upsert(VaultEntry("parent", "Parent", "user", "password", attachments = listOf(file)))
            parent = vault.getAll().single()
        }
        fun access(service: SecureVaultService = vault, save: suspend (ExchangeSaveRequest) -> Unit = {}): SavedAttachmentDetailAccess {
            val session = service.sessionGeneration
            return SavedAttachmentDetailAccess(parent.attachments, { service.sessionGeneration == session },
                { service.readPasswordDetailAttachment(parent, it, session) }, save)
        }
        fun snapshot() = directory.walkTopDown().filter(File::isFile).associate { it.relativeTo(directory).path to it.readBytes() }
        fun assertSnapshot(expected: Map<String, ByteArray>) {
            val actual = snapshot(); assertEquals(expected.keys, actual.keys)
            expected.forEach { (name, bytes) -> assertContentEquals(bytes, actual.getValue(name), name) }
        }
        override fun close() {
            blobs.release.complete(Unit); vault.close()
            check(directory.name.startsWith("monica-saved-detail-")); directory.deleteRecursively()
        }
    }
    private class BlockingStorage(private val delegate: AttachmentBlobStorage) : AttachmentBlobStorage by delegate {
        var block = false
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        override suspend fun read(attachmentId: String): ByteArray? {
            if (block) { entered.complete(Unit); release.await() }
            return delegate.read(attachmentId)
        }
    }
    private companion object {
        const val MASTER = "Saved-Detail-Synthetic-Master-2026!"
        val PAYLOAD = "Synthetic saved attachment bytes".encodeToByteArray()
    }
}
