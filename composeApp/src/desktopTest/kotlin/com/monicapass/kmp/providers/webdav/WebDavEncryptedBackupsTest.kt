package com.monicapass.kmp.providers.webdav

import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.vault.AttachmentBlobStorage
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.MemoryVaultStorage
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.vault.VaultBackupBundle
import com.monicapass.kmp.vault.VaultBackupBundleCodec
import com.monicapass.kmp.vault.VaultRestoreResult
import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class WebDavEncryptedBackupsTest {
    @Test fun actualEncryptedVaultAndAttachmentRoundTripRestoresWithOriginalPassword() = runBlocking {
        LoopbackDav().use { dav ->
            val source = service()
            val restored = service()
            try {
                source.create("synthetic-master-password")
                val attachmentPlaintext = "synthetic private attachment".encodeToByteArray()
                val blob = source.putAttachmentContent("attachment-1", attachmentPlaintext)
                source.saveEntry(VaultEntry("entry-1", "Synthetic entry", "synthetic-user", "synthetic-secret",
                    attachments = listOf(VaultAttachment("attachment-1", VaultAttachment.SOURCE_LOCAL, "example.txt",
                        sizeBytes = blob.plaintextSize, sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek,
                        localPath = blob.encryptedPath, downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED,
                        createdAtEpochMillis = 1, updatedAtEpochMillis = 1))), changedAtEpochMillis = 1)
                val backup = source.exportEncryptedBackup()
                val original = backup.copyOf()
                val backups = WebDavEncryptedBackups(dav.client(), WebDavPath("backups"))
                assertIs<WebDavWriteResult.Written>(backups.upload("synthetic.mkv-backup", backup))
                assertContentEquals(original, backup)
                val sent = dav.requests.single { it.method == "PUT" }
                assertContentEquals(original, sent.body)
                assertFalse(sent.body.decodeToString().contains("synthetic-secret"))
                assertFalse(sent.body.decodeToString().contains("synthetic private attachment"))
                assertIs<WebDavWriteResult.Conflict>(backups.upload("synthetic.mkv-backup", backup))
                val selection = WebDavEntry(WebDavPath("backups/synthetic.mkv-backup"), "display name", false)
                val downloaded = backups.download(selection)
                assertContentEquals(original, downloaded.bytes)
                assertIs<VaultRestoreResult.InvalidCredentials>(restored.restoreEncryptedBackup(downloaded.bytes, "wrong-password"))
                assertIs<VaultRestoreResult.Success>(restored.restoreEncryptedBackup(downloaded.bytes, "synthetic-master-password"))
                assertEquals("synthetic-secret", restored.getAll().single().password)
                assertContentEquals(attachmentPlaintext, restored.readAttachmentContent("attachment-1"))
            } finally { source.close(); restored.close() }
        }
    }

    @Test fun plaintextRenamedFilesAndInvalidInnerContainersNeverUpload() = runBlocking {
        LoopbackDav().use { dav ->
            val backups = WebDavEncryptedBackups(dav.client(), WebDavPath("backups"))
            val source = service()
            try {
                source.create("synthetic-password")
                val valid = source.exportEncryptedBackup()
                val bundle = checkNotNull(VaultBackupBundleCodec.decode(valid))
                val fakeVault = VaultBackupBundleCodec.encode(VaultBackupBundle("plain vault password".encodeToByteArray(), emptyMap()))
                val fakeAttachment = VaultBackupBundleCodec.encode(VaultBackupBundle(bundle.vaultBytes,
                    mapOf("attachment-1" to "plain attachment password".encodeToByteArray())))
                listOf("plaintext password".encodeToByteArray(), valid.copyOf(valid.size - 1), fakeVault, fakeAttachment).forEach { bytes ->
                    assertFailsWith<IllegalArgumentException> { backups.upload("backup.mkv-backup", bytes) }
                }
                assertFailsWith<IllegalArgumentException> { backups.upload("../backup.mkv-backup", valid) }
                assertFailsWith<IllegalArgumentException> { backups.upload("backup.txt", valid) }
                assertEquals(0, dav.requests.size)
            } finally { source.close() }
        }
    }

    @Test fun listingUsesActualFileNameAndDownloadCannotEscapeSelectedDirectory() = runBlocking {
        LoopbackDav().use { dav ->
            dav.responder = { request ->
                if (request.method == "PROPFIND") DavReply(207, """<d:multistatus xmlns:d="DAV:">
                    <d:response><d:href>/dav/backups/real.mkv-backup</d:href><d:propstat><d:prop><d:displayname>Shown.txt</d:displayname><d:resourcetype/></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
                    <d:response><d:href>/dav/backups/plain.txt</d:href><d:propstat><d:prop><d:displayname>Fake.mkv-backup</d:displayname><d:resourcetype/></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
                    <d:response><d:href>/dav/backups/folder.mkv-backup/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>
                    </d:multistatus>""".encodeToByteArray()) else null
            }
            val backups = WebDavEncryptedBackups(dav.client(), WebDavPath("backups"))
            assertEquals(listOf(WebDavPath("backups/real.mkv-backup")), backups.list().map { it.path })
            listOf(WebDavEntry(WebDavPath("outside/real.mkv-backup"), "real.mkv-backup", false),
                WebDavEntry(WebDavPath("backups/plain.txt"), "fake.mkv-backup", false),
                WebDavEntry(WebDavPath("backups/folder.mkv-backup"), "folder.mkv-backup", true)).forEach { selection ->
                assertFailsWith<IllegalArgumentException> { backups.download(selection) }
            }
            assertTrue(dav.requests.all { it.method == "PROPFIND" })
        }
    }

    private fun service() = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000), SyntheticBlobs())
    private class SyntheticBlobs : AttachmentBlobStorage {
        private val values = mutableMapOf<String, ByteArray>()
        override suspend fun read(attachmentId: String): ByteArray? = values[attachmentId]?.copyOf()
        override suspend fun write(attachmentId: String, data: ByteArray): String {
            values[attachmentId] = data.copyOf()
            return "$attachmentId.mab"
        }
        override suspend fun delete(attachmentId: String) { values.remove(attachmentId)?.fill(0) }
    }
}
