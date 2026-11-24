package com.monicapass.kmp.providers.backup

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.providers.JvmBackupPayloadStore
import com.monicapass.kmp.providers.providerSha256
import com.monicapass.kmp.providers.webdav.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import java.io.File
import java.nio.file.Files
import kotlin.test.*

class AutomaticBackupServiceTest {
    @Test fun verifiedUploadRestoresRecordsAttachmentsAndDoesNotReactivateAutomation() = fixture { f ->
        f.populate()
        f.service.configure(ACCOUNT, WebDavPath("backups"), 1, 2)
        val result = f.service.runDue()
        assertEquals(BackupStatus.COMPLETE, result.status)
        assertNull(result.pending); assertEquals(1, result.versions.size)
        assertEquals(1, f.dav.uploads.size)
        assertFalse(f.directory.resolve("vault.mkv").readBytes().decodeToString().contains("synthetic-dav-secret"))
        assertTrue(f.directory.resolve("pending").listFiles()!!.isEmpty())
        val restored = f.newVault("restored")
        try {
            assertEquals(VaultRestoreResult.Success, restored.restoreEncryptedBackup(f.dav.objects.values.single().bytes, MASTER))
            assertEquals("synthetic password", restored.getAll().single().password)
            assertContentEquals("attachment plaintext".encodeToByteArray(), restored.readAttachmentContent("attachment"))
            assertFalse(restored.getAutomaticBackupConfig().enabled)
        } finally { restored.close() }
    }

    @Test fun droppedResponseAndRestartReconcileTheOriginalUploadWithoutDuplicating() = fixture { f ->
        f.dav.storeUpload = true; f.dav.failReadAfterUpload = true
        f.service.configure(ACCOUNT, WebDavPath.Root, 1, 7)
        val first = f.service.runDue()
        assertEquals(BackupStatus.RETRY, first.status)
        val pending = assertNotNull(first.pending)
        val bytes = f.payloads.read(pending.id)
        f.vault.close()
        f.vault = f.newVault("vault")
        assertIs<VaultOpenResult.Success>(f.vault.unlock(MASTER))
        f.dav.failReadAfterUpload = false
        val recovered = f.service.runDue(force = true)
        assertEquals(BackupStatus.COMPLETE, recovered.status)
        assertEquals(1, f.dav.uploads.size)
        assertContentEquals(bytes, f.dav.objects[pending.path]!!.bytes)
        bytes.fill(0)
    }

    @Test fun retryUsesTheSameCiphertextAfterLocalRecordsChange() = fixture { f ->
        f.dav.storeUpload = false
        f.service.configure(ACCOUNT, WebDavPath.Root, 1, 7)
        val first = f.service.runDue()
        val original = f.dav.uploads.single().second.copyOf()
        val path = f.dav.uploads.single().first
        assertNotNull(first.pending)
        f.vault.saveEntry(VaultEntry("new", "Later local edit", "u", "later password"), 1)
        f.dav.storeUpload = true
        val second = f.service.runDue(force = true)
        assertEquals(BackupStatus.COMPLETE, second.status)
        assertEquals(listOf(path, path), f.dav.uploads.map { it.first })
        assertContentEquals(original, f.dav.uploads.last().second)
        assertEquals("later password", f.vault.getAll().single().password)
    }

    @Test fun retryDeadlineAndThreeAttemptsPreventAnInfiniteWriteLoop() = fixture { f ->
        f.dav.storeUpload = false
        f.service.configure(ACCOUNT, WebDavPath.Root, 1, 7)
        val first = f.service.runDue()
        assertEquals(BackupStatus.RETRY, first.status)
        f.service.runDue(); assertEquals(1, f.dav.uploads.size)
        f.clock = first.nextAttemptAt
        f.service.runDue()
        val third = f.service.runDue(force = true)
        assertEquals(BackupStatus.REVIEW, third.status)
        repeat(3) { f.service.runDue(force = true) }
        assertEquals(3, f.dav.uploads.size)
        assertNotNull(f.service.load().pending)
    }

    @Test fun changedRemoteContentsFreezeTheOriginalOperationAndCannotBeOverwritten() = fixture { f ->
        f.dav.storeUpload = false
        f.service.configure(ACCOUNT, WebDavPath.Root, 1, 7)
        val pending = assertNotNull(f.service.runDue().pending)
        val alien = "other client bytes".encodeToByteArray()
        f.dav.objects[pending.path] = ObjectBytes(alien, "\"alien\"")
        assertEquals(BackupStatus.CONFLICT, f.service.runDue(force = true).status)
        assertFailsWith<IllegalStateException> { f.service.configure(ACCOUNT.copy(endpoint = "https://different.invalid"), WebDavPath.Root, 2, 1) }
        f.service.disable()
        assertNotNull(f.service.load().pending)
        f.service.runDue(force = true)
        assertEquals(1, f.dav.uploads.size)
        assertContentEquals(alien, f.dav.objects[pending.path]!!.bytes)
    }

    @Test fun retentionDeletesOnlyVerifiedOwnVersionsAndPreservesUnrelatedFiles() = fixture { f ->
        f.service.configure(ACCOUNT, WebDavPath("backups"), 1, 1)
        val first = f.service.runDue().versions.single()
        f.dav.objects["backups/other-user.mkv-backup"] = ObjectBytes(byteArrayOf(42), "\"other\"")
        f.clock += 3_600_000
        val second = f.service.runDue()
        assertEquals(1, second.versions.size)
        assertEquals(listOf(first.path), f.dav.removals)
        assertTrue("backups/other-user.mkv-backup" in f.dav.objects)
    }

    @Test fun changedOrWeakRevisionOldVersionsAreKept() = fixture { f ->
        f.service.configure(ACCOUNT, WebDavPath.Root, 1, 1)
        val first = f.service.runDue().versions.single()
        val original = f.dav.objects[first.path]!!
        f.dav.objects[first.path] = original.copy(etag = "W/\"changed\"")
        f.clock += 3_600_000
        assertEquals(BackupStatus.RETENTION, f.service.runDue().status)
        assertTrue(f.dav.removals.isEmpty())
        assertContentEquals(original.bytes, f.dav.objects[first.path]!!.bytes)
    }

    @Test fun changingIntervalAndRetentionInTheSameFolderKeepsTheVerifiedVersionHistory() = fixture { f ->
        f.service.configure(ACCOUNT, WebDavPath.Root, 1, 7)
        val old = f.service.runDue()
        f.service.configure(ACCOUNT, WebDavPath.Root, 2, 1)
        val updated = f.service.load()
        assertEquals(old.owner, updated.owner)
        assertEquals(old.versions, updated.versions)
        assertEquals(2, updated.intervalHours)
        assertEquals(1, f.service.runDue(force = true).versions.size)
        assertEquals(listOf(old.versions.single().path), f.dav.removals)
    }

    @Test fun revokedSessionCannotIssuePutOrPublishAResult() = fixture { f ->
        f.service.configure(ACCOUNT, WebDavPath.Root, 1, 1)
        f.dav.beforeRead = { f.vault.invalidateSessionAccess() }
        assertFailsWith<CancellationException> { f.service.runDue() }
        assertTrue(f.dav.uploads.isEmpty())
        f.vault.close()
        f.vault = f.newVault("vault")
        assertIs<VaultOpenResult.Success>(f.vault.unlock(MASTER))
        assertNotNull(f.service.load().pending)
    }

    @Test fun corruptedPendingPayloadAndAuthenticationFailurePreserveIntent() = fixture { f ->
        f.dav.storeUpload = false
        f.service.configure(ACCOUNT, WebDavPath.Root, 1, 1)
        val pending = assertNotNull(f.service.runDue().pending)
        f.directory.resolve("pending/${pending.id}.pending").writeBytes(byteArrayOf(8))
        assertEquals(BackupStatus.REVIEW, f.service.runDue(force = true).status)
        assertEquals(1, f.dav.uploads.size)
        f.dav.beforeRead = { throw WebDavException(WebDavErrorKind.AUTH_REQUIRED, "Synthetic") }
        assertEquals(BackupStatus.AUTHENTICATION, f.service.runDue(force = true).status)
        assertNotNull(f.service.load().pending)
    }

    @Test fun localCreateNeverReplacesAnExistingPayloadOrAcceptsTraversal() = fixture { f ->
        val id = "12345678-1234-1234-1234-123456789abc"
        f.payloads.create(id, byteArrayOf(1, 2))
        assertFailsWith<java.nio.file.FileAlreadyExistsException> { f.payloads.create(id, byteArrayOf(3)) }
        assertContentEquals(byteArrayOf(1, 2), f.payloads.read(id))
        assertFailsWith<IllegalArgumentException> { f.payloads.remove("../vault.mkv") }
        assertTrue(f.directory.resolve("vault.mkv").isFile)
    }

    @Test fun restoreCannotDiscardAKnownPendingUploadOrReplaceTheCurrentVault() = fixture { f ->
        f.dav.storeUpload = false
        f.service.configure(ACCOUNT, WebDavPath.Root, 1, 1)
        val pending = assertNotNull(f.service.runDue().pending)
        val backup = f.vault.exportEncryptedBackup(omitAutomaticBackupState = true)
        val original = f.directory.resolve("vault.mkv").readBytes()
        assertIs<VaultRestoreResult.StorageFailure>(f.vault.restoreEncryptedBackup(backup, MASTER))
        assertContentEquals(original, f.directory.resolve("vault.mkv").readBytes())
        assertEquals(pending, f.service.load().pending)
    }

    private fun fixture(block: suspend (Fixture) -> Unit) = runBlocking {
        val root = Files.createTempDirectory("monica-auto-backup-").toFile()
        val f = Fixture(root)
        try { f.vault.create(MASTER); block(f) }
        finally { f.vault.close(); check(root.name.startsWith("monica-auto-backup-")); root.deleteRecursively() }
    }

    private class Fixture(val directory: File) {
        var clock = 1_000_000L
        var vault = newVault("vault")
        val dav = FakeDav()
        val payloads = JvmBackupPayloadStore(File(directory, "pending"))
        val service get() = AutomaticBackupService(vault, payloads, { clock }) { dav }
        fun newVault(name: String) = SecureVaultService(JvmFileVaultStorage(File(directory, "$name.mkv")), JvmVaultCrypto(10_000),
            JvmFileAttachmentBlobStorage(File(directory, "$name-attachments")))
        suspend fun populate() {
            val blob = vault.putAttachmentContent("attachment", "attachment plaintext".encodeToByteArray())
            vault.saveEntry(VaultEntry("entry", "Synthetic", "username", "synthetic password", attachments = listOf(
                VaultAttachment("attachment", VaultAttachment.SOURCE_LOCAL, "example.txt", sizeBytes = blob.plaintextSize,
                    sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath,
                    downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED, createdAtEpochMillis = 1, updatedAtEpochMillis = 1))), 1)
        }
    }
    private data class ObjectBytes(val bytes: ByteArray, val etag: String?)
    private class FakeDav : WebDavClient {
        val objects = linkedMapOf<String, ObjectBytes>()
        val uploads = mutableListOf<Pair<String, ByteArray>>()
        val removals = mutableListOf<String>()
        var storeUpload = true
        var failReadAfterUpload = false
        var beforeRead: suspend () -> Unit = {}
        override suspend fun read(file: WebDavPath, maxBytes: Int): WebDavRead {
            beforeRead()
            if (failReadAfterUpload && uploads.isNotEmpty()) throw WebDavException(WebDavErrorKind.NETWORK, "Synthetic dropped response")
            val value = objects[file.value] ?: throw WebDavException(WebDavErrorKind.NOT_FOUND, "Synthetic missing")
            return WebDavRead(value.bytes.copyOf(), WebDavRevision(value.etag, providerSha256(value.bytes), value.bytes.size.toLong()))
        }
        override suspend fun create(file: WebDavPath, bytes: ByteArray): WebDavWriteResult {
            uploads += file.value to bytes.copyOf()
            if (file.value in objects) return WebDavWriteResult.Conflict
            if (storeUpload) objects[file.value] = ObjectBytes(bytes.copyOf(), "\"${uploads.size}\"")
            return WebDavWriteResult.Uncertain(WebDavErrorKind.NETWORK)
        }
        override suspend fun remove(file: WebDavPath, expected: WebDavRevision): WebDavWriteResult {
            val value = objects[file.value]!!
            if (value.etag != expected.etag) return WebDavWriteResult.Conflict
            removals += file.value; objects.remove(file.value)
            return WebDavWriteResult.Written(expected)
        }
        override suspend fun list(directory: WebDavPath) = emptyList<WebDavEntry>()
        override suspend fun createDirectory(directory: WebDavPath) = Unit
        override suspend fun replace(file: WebDavPath, bytes: ByteArray, expected: WebDavRevision): WebDavWriteResult = error("Unexpected replace")
        override suspend fun move(source: WebDavPath, destination: WebDavPath, expected: WebDavRevision): WebDavWriteResult = error("Unexpected move")
    }
    companion object {
        const val MASTER = "Synthetic backup master"
        val ACCOUNT = WebDavAccount("https://synthetic.invalid/dav", "synthetic-user", "synthetic-dav-secret")
    }
}
