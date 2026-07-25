package com.monicapass.kmp.vault

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertIs
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.domain.VaultBankCardData

class SecureAttachmentContentTest {
    @Test
    fun attachmentContentIsEncryptedAndSurvivesServiceReconstruction() {
        runBlocking {
            val vaultStorage = MemoryVaultStorage()
            val blobs = RecordingBlobStorage()
            val crypto = JvmVaultCrypto(defaultKdfIterations = 10_000)
            val first = SecureVaultService(vaultStorage, crypto, blobs)
            first.create("master-password")
            val plaintext = "private attachment contents".encodeToByteArray()

            val metadata = first.putAttachmentContent("attachment-1", plaintext)
            assertFalse(blobs.value!!.decodeToString().contains("private attachment contents"))
            assertFalse(metadata.wrappedCek.isBlank())
            first.lock()

            val second = SecureVaultService(vaultStorage, crypto, blobs)
            second.unlock("master-password")
            assertContentEquals(plaintext, second.readAttachmentContent("attachment-1"))
            second.deleteAttachmentContent("attachment-1")
            assertNull(blobs.value)
        }
    }

    @Test
    fun lockedOrTamperedAttachmentCannotBeRead() {
        runBlocking {
            val blobs = RecordingBlobStorage()
            val service = SecureVaultService(
                MemoryVaultStorage(),
                JvmVaultCrypto(defaultKdfIterations = 10_000),
                blobs,
            )
            service.create("master-password")
            service.putAttachmentContent("attachment-1", "secret".encodeToByteArray())
            blobs.value!![blobs.value!!.lastIndex] = (blobs.value!!.last().toInt() xor 1).toByte()
            assertFailsWith<VaultAuthenticationException> {
                service.readAttachmentContent("attachment-1")
            }
            service.lock()
            assertFailsWith<VaultLockedException> {
                service.readAttachmentContent("attachment-1")
            }
        }
    }

    @Test
    fun encryptedBackupIncludesAndRestoresAttachmentBlobs() {
        runBlocking {
            val sourceVault = MemoryVaultStorage()
            val sourceBlobs = KeyedBlobStorage()
            val crypto = JvmVaultCrypto(defaultKdfIterations = 10_000)
            val source = SecureVaultService(sourceVault, crypto, sourceBlobs)
            source.create("master-password")
            val plaintext = "backup attachment secret".encodeToByteArray()
            val blob = source.putAttachmentContent("attachment-1", plaintext)
            source.saveEntry(
                VaultEntry(
                    id = "entry",
                    title = "Entry",
                    username = "user",
                    password = "password-value",
                    attachments = listOf(
                        VaultAttachment(
                            id = "attachment-1",
                            source = VaultAttachment.SOURCE_LOCAL,
                            fileName = "secret.txt",
                            sizeBytes = blob.plaintextSize,
                            sha256Hex = blob.sha256Hex,
                            wrappedCek = blob.wrappedCek,
                            localPath = blob.encryptedPath,
                            downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED,
                            createdAtEpochMillis = 1,
                            updatedAtEpochMillis = 1,
                        ),
                    ),
                ),
                changedAtEpochMillis = 1,
            )

            val backup = source.exportEncryptedBackup()
            assertFalse(backup.decodeToString().contains("backup attachment secret"))

            val restoredBlobs = KeyedBlobStorage()
            val restored = SecureVaultService(MemoryVaultStorage(), crypto, restoredBlobs)
            assertIs<VaultRestoreResult.Success>(restored.restoreEncryptedBackup(backup, "master-password"))
            assertContentEquals(plaintext, restored.readAttachmentContent("attachment-1"))
        }
    }

    @Test
    fun encryptedBackupIncludesWalletImageAndPermanentDeleteCleansBlob() {
        runBlocking {
            val sourceBlobs = KeyedBlobStorage()
            val crypto = JvmVaultCrypto(defaultKdfIterations = 10_000)
            val source = SecureVaultService(MemoryVaultStorage(), crypto, sourceBlobs)
            source.create("master-password")
            val imageBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 1, 2, 3, 4)
            val blob = source.putAttachmentContent("wallet-image-1", imageBytes)
            val attachment = VaultAttachment(
                id = "wallet-image-1",
                source = VaultAttachment.SOURCE_LOCAL,
                fileName = "card-front.png",
                mimeType = "image/png",
                sizeBytes = blob.plaintextSize,
                sha256Hex = blob.sha256Hex,
                wrappedCek = blob.wrappedCek,
                localPath = blob.encryptedPath,
                downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED,
                createdAtEpochMillis = 1,
                updatedAtEpochMillis = 1,
            )
            source.saveSecureItem(
                VaultSecureItem(
                    id = "wallet-item",
                    itemType = VaultSecureItemType.BANK_CARD,
                    title = "Primary card",
                    bankCard = VaultBankCardData("", "4111111111111111", "12", "2030"),
                    attachments = listOf(attachment),
                ),
                changedAtEpochMillis = 1,
            )

            val backup = source.exportEncryptedBackup()
            assertFalse(backup.decodeToString().contains("PNG"))

            val restoredBlobs = KeyedBlobStorage()
            val restored = SecureVaultService(MemoryVaultStorage(), crypto, restoredBlobs)
            assertIs<VaultRestoreResult.Success>(restored.restoreEncryptedBackup(backup, "master-password"))
            val restoredItem = restored.getSecureItems().single()
            assertContentEquals(listOf("card-front.png"), restoredItem.attachments.map { it.fileName })
            assertContentEquals(imageBytes, restored.readAttachmentContent("wallet-image-1"))

            restored.permanentlyDeleteSecureItem("wallet-item")
            assertNull(restoredBlobs.read("wallet-image-1"))
        }
    }

    private class RecordingBlobStorage : AttachmentBlobStorage {
        var value: ByteArray? = null

        override suspend fun write(attachmentId: String, data: ByteArray): String {
            value = data.copyOf()
            return "$attachmentId.mab"
        }

        override suspend fun read(attachmentId: String): ByteArray? = value?.copyOf()

        override suspend fun delete(attachmentId: String) {
            value?.fill(0)
            value = null
        }
    }

    private class KeyedBlobStorage : AttachmentBlobStorage {
        private val values = mutableMapOf<String, ByteArray>()

        override suspend fun write(attachmentId: String, data: ByteArray): String {
            values[attachmentId] = data.copyOf()
            return "$attachmentId.mab"
        }

        override suspend fun read(attachmentId: String): ByteArray? = values[attachmentId]?.copyOf()

        override suspend fun delete(attachmentId: String) {
            values.remove(attachmentId)?.fill(0)
        }
    }
}
