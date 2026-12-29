package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultEntry
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VaultRestoreFileSafetyTest {
    @Test
    fun reviewedRestoreCannotOverwriteANewerCommitFromAnotherSession() = runTest {
        withTestDirectory { root ->
            val active = populatedVault(root, "active-password", listOf("old"))
            val backup = active.service.exportEncryptedBackup()
            val target = active.service.importTarget(forRestore = true)
            val other = newService(active.storage, active.blobs)
            try {
                assertIs<VaultOpenResult.Success>(other.unlock("active-password"))
                other.saveEntry(VaultEntry("new", "Other session", "user", "value"), 2L)
            } finally { other.close() }
            val newer = active.file.readBytes()
            assertIs<VaultRestoreResult.StorageFailure>(
                active.service.restoreEncryptedBackup(backup, "active-password", target = target),
            )
            assertContentEquals(newer, active.file.readBytes())
            active.service.lock()
            assertIs<VaultOpenResult.Success>(active.service.unlock("active-password"))
            assertEquals(setOf("entry", "new"), active.service.getAll().map { it.id }.toSet())
        }
    }

    @Test
    fun conflictingCiphertextRejectsAllWritesBeforeAnEarlierMissingAttachmentIsCreated() = runTest {
        withTestDirectory { root ->
            val source = populatedVault(File(root, "source"), "source-password", listOf("new-first", "shared"))
            val active = populatedVault(File(root, "active"), "active-password", listOf("shared"))
            val originalVault = active.file.readBytes()
            val originalBlob = assertNotNull(active.blobs.read("shared"))

            val result = active.service.restoreEncryptedBackup(source.service.exportEncryptedBackup(), "source-password")

            assertIs<VaultRestoreResult.StorageFailure>(result)
            assertTrue(result.message.contains("different encrypted content"))
            assertContentEquals(originalVault, active.file.readBytes())
            assertContentEquals(originalBlob, active.blobs.read("shared"))
            assertNull(active.blobs.read("new-first"))
            assertOriginalVaultReadable(active, "active-password", "shared")
        }
    }

    @Test
    fun vaultWriteFailurePreservesOriginalFilesAndOnlyLeavesNewOrphanCiphertext() = runTest {
        withTestDirectory { root ->
            val source = populatedVault(File(root, "source"), "source-password", listOf("new-a", "new-b"))
            val active = populatedVault(File(root, "active"), "active-password", listOf("old"))
            val originalVault = active.file.readBytes()
            val originalBlob = assertNotNull(active.blobs.read("old"))
            val failingStorage = object : InterceptingVaultStorage(active.storage) {
                override suspend fun intercept(commit: suspend () -> Unit): Unit = throw IOException("Injected vault commit failure")
            }
            val restoring = newService(failingStorage, active.blobs)
            assertIs<VaultOpenResult.Success>(restoring.unlock("active-password"))

            assertIs<VaultRestoreResult.StorageFailure>(
                restoring.restoreEncryptedBackup(source.service.exportEncryptedBackup(), "source-password"),
            )

            assertContentEquals(originalVault, active.file.readBytes())
            assertContentEquals(originalBlob, active.blobs.read("old"))
            assertNotNull(active.blobs.read("new-a"))
            assertNotNull(active.blobs.read("new-b"))
            assertOriginalVaultReadable(active, "active-password", "old")
        }
    }

    @Test
    fun backupRestoresIntoAnEmptyDirectoryAndSurvivesAColdService() = runTest {
        withTestDirectory { root ->
            val source = populatedVault(File(root, "source"), "source-password", listOf("one", "two"))
            val target = Fixture(File(root, "target"))

            assertIs<VaultRestoreResult.Success>(
                target.service.restoreEncryptedBackup(source.service.exportEncryptedBackup(), "source-password"),
            )
            target.service.lock()
            val reopened = newService(target.storage, target.blobs)
            assertIs<VaultOpenResult.Success>(reopened.unlock("source-password"))
            assertEquals(listOf("one", "two"), reopened.getAll().single().attachments.map { it.id })
            assertContentEquals(contents("one"), reopened.readAttachmentContent("one"))
            assertContentEquals(contents("two"), reopened.readAttachmentContent("two"))
        }
    }

    @Test
    fun identicalExistingCiphertextIsReusedForBundleAndLegacyBareVault() = runTest {
        withTestDirectory { root ->
            val active = populatedVault(File(root, "active"), "active-password", listOf("same"))
            val backup = active.service.exportEncryptedBackup()
            val bareVault = active.file.readBytes()
            val originalBlob = assertNotNull(active.blobs.read("same"))
            val readOnlyBlobs = object : AttachmentBlobStorage by active.blobs {
                override suspend fun write(attachmentId: String, data: ByteArray): String =
                    error("Identical attachment must not be rewritten")
            }
            val restoring = newService(active.storage, readOnlyBlobs)

            assertIs<VaultRestoreResult.Success>(restoring.restoreEncryptedBackup(backup, "active-password"))
            assertIs<VaultRestoreResult.Success>(restoring.restoreEncryptedBackup(bareVault, "active-password"))
            assertContentEquals(originalBlob, active.blobs.read("same"))
            assertContentEquals(contents("same"), restoring.readAttachmentContent("same"))
        }
    }

    @Test
    fun legacyBareVaultWithMissingAttachmentsCannotReplaceTheOriginal() = runTest {
        withTestDirectory { root ->
            val source = populatedVault(File(root, "source"), "source-password", listOf("missing"))
            val active = populatedVault(File(root, "active"), "active-password", listOf("old"))
            val originalVault = active.file.readBytes()
            val originalBlob = assertNotNull(active.blobs.read("old"))

            assertIs<VaultRestoreResult.Corrupted>(
                active.service.restoreEncryptedBackup(source.file.readBytes(), "source-password"),
            )

            assertContentEquals(originalVault, active.file.readBytes())
            assertContentEquals(originalBlob, active.blobs.read("old"))
            assertOriginalVaultReadable(active, "active-password", "old")
        }
    }

    @Test
    fun anUnauthenticAttachmentIsRejectedBeforeAnyFileIsWritten() = runTest {
        withTestDirectory { root ->
            val source = populatedVault(File(root, "source"), "source-password", listOf("new-first", "tampered"))
            val bundle = assertNotNull(VaultBackupBundleCodec.decode(source.service.exportEncryptedBackup()))
            bundle.attachmentBlobs.getValue("tampered").let { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
            val active = populatedVault(File(root, "active"), "active-password", listOf("old"))
            val originalVault = active.file.readBytes()

            assertIs<VaultRestoreResult.Corrupted>(
                active.service.restoreEncryptedBackup(VaultBackupBundleCodec.encode(bundle), "source-password"),
            )

            assertContentEquals(originalVault, active.file.readBytes())
            assertNull(active.blobs.read("new-first"))
            assertNull(active.blobs.read("tampered"))
            assertOriginalVaultReadable(active, "active-password", "old")
        }
    }

    @Test
    fun cancellationAfterANewBlobWritePreservesOldFilesAndClearsTheCandidateKey() = runTest {
        withTestDirectory { root ->
            val source = populatedVault(File(root, "source"), "source-password", listOf("new-a", "new-b"))
            val backup = source.service.exportEncryptedBackup()
            val active = populatedVault(File(root, "active"), "active-password", listOf("old"))
            val originalVault = active.file.readBytes()
            val originalBlob = assertNotNull(active.blobs.read("old"))
            val firstWrite = CompletableDeferred<Unit>()
            val gatedBlobs = object : AttachmentBlobStorage by active.blobs {
                override suspend fun write(attachmentId: String, data: ByteArray): String {
                    active.blobs.write(attachmentId, data)
                    firstWrite.complete(Unit)
                    awaitCancellation()
                }
            }
            val candidateKey = AtomicReference<ByteArray?>()
            val delegate = crypto()
            val trackedCrypto = object : VaultCrypto by delegate {
                override fun decrypt(key: ByteArray, payload: EncryptedPayload, authenticatedData: ByteArray): ByteArray =
                    delegate.decrypt(key, payload, authenticatedData).also {
                        if (authenticatedData.decodeToString().startsWith("MONICA-KMP|VAULT-KEY|")) candidateKey.set(it)
                    }
            }
            val restoring = SecureVaultService(active.storage, trackedCrypto, gatedBlobs, Dispatchers.IO.limitedParallelism(1))
            assertIs<VaultOpenResult.Success>(restoring.unlock("active-password"))
            val job = launch { restoring.restoreEncryptedBackup(backup, "source-password") }
            firstWrite.await()
            job.cancelAndJoin()

            assertTrue(job.isCancelled)
            assertTrue(assertNotNull(candidateKey.get()).all { it == 0.toByte() })
            assertContentEquals(originalVault, active.file.readBytes())
            assertContentEquals(originalBlob, active.blobs.read("old"))
            assertNotNull(active.blobs.read("new-a"))
            assertNull(active.blobs.read("new-b"))
            assertContentEquals(contents("old"), restoring.readAttachmentContent("old"))
            assertOriginalVaultReadable(active, "active-password", "old")
        }
    }

    private class Fixture(directory: File) {
        val file = File(directory, "vault.mkv")
        val storage = JvmFileVaultStorage(file)
        val blobs = JvmFileAttachmentBlobStorage(File(directory, "attachments"))
        val service = newService(storage, blobs)
    }

    private suspend fun populatedVault(directory: File, password: String, ids: List<String>): Fixture {
        val fixture = Fixture(directory)
        assertIs<VaultCreateResult.Success>(fixture.service.create(password))
        val attachments = ids.map { id ->
            val blob = fixture.service.putAttachmentContent(id, contents(id))
            VaultAttachment(
                id = id,
                source = VaultAttachment.SOURCE_LOCAL,
                fileName = "$id.txt",
                sizeBytes = blob.plaintextSize,
                sha256Hex = blob.sha256Hex,
                wrappedCek = blob.wrappedCek,
                localPath = blob.encryptedPath,
                downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED,
                createdAtEpochMillis = 1,
                updatedAtEpochMillis = 1,
            )
        }
        fixture.service.saveEntry(VaultEntry("entry", "Synthetic", "user", "secret", attachments = attachments), 1L)
        return fixture
    }

    private suspend fun assertOriginalVaultReadable(fixture: Fixture, password: String, attachmentId: String) {
        val reopened = newService(fixture.storage, fixture.blobs)
        assertIs<VaultOpenResult.Success>(reopened.unlock(password))
        assertEquals("entry", reopened.getAll().single().id)
        assertContentEquals(contents(attachmentId), reopened.readAttachmentContent(attachmentId))
        reopened.close()
    }

    private suspend fun withTestDirectory(block: suspend (File) -> Unit) {
        val directory = Files.createTempDirectory("monica-kmp-restore-safety-").toFile()
        try {
            block(directory)
        } finally {
            directory.deleteRecursively()
        }
    }

    private companion object {
        fun contents(id: String) = "Synthetic attachment $id".encodeToByteArray()
        fun crypto() = JvmVaultCrypto(defaultKdfIterations = 10_000)
        fun newService(storage: VaultStorage, blobs: AttachmentBlobStorage) =
            SecureVaultService(storage, crypto(), blobs, Dispatchers.IO.limitedParallelism(1))
    }
}
