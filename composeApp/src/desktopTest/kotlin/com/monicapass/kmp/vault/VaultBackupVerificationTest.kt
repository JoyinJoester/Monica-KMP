package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.*
import kotlinx.coroutines.*
import org.junit.Test
import kotlin.test.*

class VaultBackupVerificationTest {
    @Test fun changedFileDuringBlobReadAndDamagedBlobBothRefuseExportAndClearReadBuffers() = runBlocking {
        for (replaceFile in listOf(false, true)) {
            val backing = MemoryAttachmentBlobStorage()
            val storage = MemoryVaultStorage()
            var intercept = false
            var readBuffer: ByteArray? = null
            val blobs = object : AttachmentBlobStorage by backing {
                override suspend fun read(attachmentId: String): ByteArray? = backing.read(attachmentId)?.also {
                    if (intercept) {
                        readBuffer = it
                        if (replaceFile) storage.bytes = storage.bytes!!.copyOf().also { bytes -> bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte() }
                        else it[it.lastIndex] = (it.last().toInt() xor 1).toByte()
                    }
                }
            }
            val vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000), blobs)
            try {
                vault.create("Synthetic-master-password")
                val blob = vault.putAttachmentContent("blob", "synthetic".encodeToByteArray())
                vault.upsert(VaultEntry("entry", "Fixture", "user", "secret", attachments = listOf(VaultAttachment("blob", VaultAttachment.SOURCE_LOCAL,
                    "fixture.txt", sizeBytes = blob.plaintextSize, sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath, createdAtEpochMillis = 1, updatedAtEpochMillis = 1))))
                val original = storage.bytes!!.copyOf()
                val originalBlob = backing.read("blob")!!
                intercept = true
                assertFails { vault.exportEncryptedBackup() }
                assertTrue(assertNotNull(readBuffer).all { it == 0.toByte() })
                assertContentEquals(originalBlob, backing.read("blob"))
                if (replaceFile) assertFalse(original.contentEquals(storage.bytes)) else assertContentEquals(original, storage.bytes)
            } finally { vault.close() }
        }
    }

    @Test fun exportRefusesAFileReplacedOutsideTheUnlockedSession() = runBlocking {
        val storage = MemoryVaultStorage()
        val first = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
        val otherStorage = MemoryVaultStorage()
        val second = SecureVaultService(otherStorage, JvmVaultCrypto(defaultKdfIterations = 10_000))
        try {
            first.create("First-synthetic-master"); second.create("Other-synthetic-master")
            val foreign = otherStorage.bytes!!.copyOf()
            storage.bytes = foreign.copyOf()
            assertFails { first.exportEncryptedBackup() }
            assertContentEquals(foreign, storage.bytes)
        } finally { first.close(); second.close() }
    }

    @Test fun lockDuringAttachmentReadRevokesExportWithoutChangingOriginal() = runBlocking {
        val backing = MemoryAttachmentBlobStorage()
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        var blockRead = false
        val blobs = object : AttachmentBlobStorage by backing {
            override suspend fun read(attachmentId: String): ByteArray? {
                if (blockRead) { entered.complete(Unit); withContext(NonCancellable) { release.await() } }
                return backing.read(attachmentId)
            }
        }
        val storage = MemoryVaultStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000), blobs)
        try {
            vault.create("Synthetic-master-password")
            val blob = vault.putAttachmentContent("blob", "synthetic".encodeToByteArray())
            vault.upsert(VaultEntry("entry", "Fixture", "user", "secret", attachments = listOf(VaultAttachment("blob", VaultAttachment.SOURCE_LOCAL,
                "fixture.txt", sizeBytes = blob.plaintextSize, sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath, createdAtEpochMillis = 1, updatedAtEpochMillis = 1))))
            val original = storage.bytes!!.copyOf()
            blockRead = true
            val result = async { runCatching { vault.exportEncryptedBackup() } }
            entered.await(); vault.invalidateSessionAccess(); release.complete(Unit)
            val exported = result.await()
            exported.getOrNull()?.fill(0)
            assertTrue(exported.isFailure, "Revoked session must not publish a backup")
            assertContentEquals(original, storage.bytes)
        } finally { release.complete(Unit); vault.close() }
    }

    @Test fun sessionVerificationAuthenticatesEveryBackupBlobAndNeverChangesTheActiveVault() = runBlocking {
        val storage = MemoryVaultStorage()
        val blobs = MemoryAttachmentBlobStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000), blobs)
        try {
            vault.create("Synthetic-backup-local-password!")
            val content = "Synthetic blob 中文".encodeToByteArray()
            val blob = vault.putAttachmentContent("attachment-1", content)
            val entry = VaultEntry("entry-1", "Fixture", "fixture", "secret", attachments = listOf(VaultAttachment("attachment-1", VaultAttachment.SOURCE_LOCAL,
                "fixture.txt", sizeBytes = blob.plaintextSize, sha256Hex = blob.sha256Hex, wrappedCek = blob.wrappedCek, localPath = blob.encryptedPath, createdAtEpochMillis = 1, updatedAtEpochMillis = 1)))
            vault.upsert(entry)
            val original = storage.bytes!!.copyOf()
            val backup = vault.exportEncryptedBackup()
            try {
                vault.verifyEncryptedBackupForCurrentSession(backup, vault.sessionGeneration)
                val bundle = VaultBackupBundleCodec.decode(backup)!!
                try {
                    val tamperedBlob = bundle.attachmentBlobs.getValue("attachment-1").copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
                    val tampered = VaultBackupBundleCodec.encode(bundle.copy(attachmentBlobs = mapOf("attachment-1" to tamperedBlob)))
                    try { assertFails { vault.verifyEncryptedBackupForCurrentSession(tampered, vault.sessionGeneration) } }
                    finally { tampered.fill(0); tamperedBlob.fill(0) }
                    val missing = VaultBackupBundleCodec.encode(bundle.copy(attachmentBlobs = emptyMap()))
                    try { assertFails { vault.verifyEncryptedBackupForCurrentSession(missing, vault.sessionGeneration) } } finally { missing.fill(0) }
                } finally { bundle.vaultBytes.fill(0); bundle.attachmentBlobs.values.forEach { it.fill(0) } }
                assertContentEquals(original, storage.bytes)
                assertEquals(entry, vault.getAll().single())
                val cold = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000), MemoryAttachmentBlobStorage())
                try {
                    assertIs<VaultRestoreResult.Success>(cold.restoreEncryptedBackup(backup, "Synthetic-backup-local-password!"))
                    assertContentEquals(content, cold.readAttachmentContent("attachment-1"))
                } finally { cold.close() }
            } finally { backup.fill(0); original.fill(0); content.fill(0) }
        } finally { vault.close() }
    }
    @Test fun differentVaultWrappingHeaderAndRevokedSessionCannotVerifyTheBackup() = runBlocking {
        val first = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        val second = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        try {
            first.create("First-synthetic-local-password!"); second.create("Second-synthetic-local-password!")
            val backup = first.exportEncryptedBackup()
            try {
                assertFails { second.verifyEncryptedBackupForCurrentSession(backup, second.sessionGeneration) }
                val generation = first.sessionGeneration
                first.lock()
                assertFails { first.verifyEncryptedBackupForCurrentSession(backup, generation) }
                assertTrue(second.isUnlocked)
            } finally { backup.fill(0) }
        } finally { first.close(); second.close() }
    }
}
