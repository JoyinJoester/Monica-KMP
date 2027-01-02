package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.VaultEntry
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class LocalKdfCompatibilityTest {
    @Test fun newVaultUsesLocalArgonAndKeepsPortableAndroidCost() = runTest {
        val storage = Storage()
        SecureVaultService(storage, JvmVaultCrypto()).use { service ->
            assertIs<VaultCreateResult.Success>(service.create(PASSWORD))
            val file = VaultFileCodec.decode(storage.bytes!!)
            assertNotNull(file.sealedPortableWrap)
            assertEquals(600_000, file.iterations)
            assertEquals(3, storage.bytes!![11].toInt())
            for (encoded in listOf(service.exportEncryptedBackup(), service.exportSyncVersion())) {
                val bytes = VaultBackupBundleCodec.decode(encoded)!!.vaultBytes
                assertEquals(1, bytes[11].toInt())
                val exported = VaultFileCodec.decode(bytes)
                assertNull(exported.sealedPortableWrap)
                assertEquals(600_000, exported.iterations)
                assertContentEquals(unwrap(file), unwrap(exported))
                assertFalse(storage.bytes!!.toHexString().contains(exported.wrappedKey.ciphertext.toHexString()))
            }
        }
    }

    @Test fun originalPasswordUpgrades100kWithIdenticalDataKeyAndSnapshot() = runTest {
        val storage = legacy()
        val before = VaultFileCodec.decode(storage.bytes!!)
        val oldKey = unwrap(before)
        SecureVaultService(storage, JvmVaultCrypto()).use { service ->
            assertIs<VaultOpenResult.Success>(service.unlock(PASSWORD))
            val after = VaultFileCodec.decode(storage.bytes!!)
            assertNotNull(after.sealedPortableWrap)
            assertEquals(600_000, after.iterations)
            assertContentEquals(oldKey, unwrap(after))
            assertContentEquals(before.encryptedSnapshot.nonce, after.encryptedSnapshot.nonce)
            assertContentEquals(before.encryptedSnapshot.ciphertext, after.encryptedSnapshot.ciphertext)
            assertEquals("original", service.getAll().single().password)
            val accepted = storage.bytes!!.copyOf()
            service.lock()
            assertIs<VaultOpenResult.Success>(service.unlock(PASSWORD))
            assertContentEquals(accepted, storage.bytes)
        }
        oldKey.fill(0)
    }

    @Test fun wrongPasswordAndCorruptionDoNotRewriteTheLegacyFile() = runTest {
        val storage = legacy()
        val original = storage.bytes!!.copyOf()
        SecureVaultService(storage, JvmVaultCrypto()).use { service ->
            assertIs<VaultOpenResult.InvalidCredentials>(service.unlock("wrong"))
            assertContentEquals(original, storage.bytes)
            storage.bytes = original.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
            val corrupt = storage.bytes!!.copyOf()
            assertIs<VaultOpenResult.Corrupted>(service.unlock(PASSWORD))
            assertContentEquals(corrupt, storage.bytes)
            assertFalse(service.isUnlocked)
        }
    }

    @Test fun lockDuringUpgradeDerivationRevokesWriteAndPublication() = runTest {
        val storage = legacy()
        val original = storage.bytes!!.copyOf()
        var afterUpgradeDerive: () -> Unit = {}
        val delegate = JvmVaultCrypto()
        val crypto = object : VaultCrypto by delegate {
            override fun deriveLocalKey(password: CharArray, salt: ByteArray): ByteArray =
                delegate.deriveLocalKey(password, salt).also { afterUpgradeDerive() }
        }
        SecureVaultService(storage, crypto).use { service ->
            afterUpgradeDerive = service::invalidateSessionAccess
            assertIs<VaultOpenResult.StorageFailure>(service.unlock(PASSWORD))
            assertFalse(service.isUnlocked)
            assertContentEquals(original, storage.bytes)
        }
    }

    @Test fun failedUpgradeRemainsLockedAndRetainsOriginalOrObservedCommit() = runTest {
        for (commitFirst in listOf(false, true)) {
            val storage = legacy()
            val original = storage.bytes!!.copyOf()
            storage.failWrite = true
            storage.commitFirst = commitFirst
            SecureVaultService(storage, JvmVaultCrypto()).use { service ->
                assertIs<VaultOpenResult.StorageFailure>(service.unlock(PASSWORD))
                assertFalse(service.isUnlocked)
                if (!commitFirst) assertContentEquals(original, storage.bytes)
                else assertEquals(600_000, VaultFileCodec.decode(storage.bytes!!).iterations)
                storage.failWrite = false
                assertIs<VaultOpenResult.Success>(service.unlock(PASSWORD))
                assertEquals("original", service.getAll().single().password)
            }
        }
    }

    private suspend fun <T> SecureVaultService.use(block: suspend (SecureVaultService) -> T): T =
        try { block(this) } finally { close() }

    @Test fun strongerExistingCostIsPreservedOnUnlockAndPasswordChange() = runTest {
        val storage = Storage()
        SecureVaultService(storage, JvmVaultCrypto(800_000)).use { service ->
            assertIs<VaultCreateResult.Success>(service.create(PASSWORD))
            service.upsert(VaultEntry("one", "Synthetic", "user", "original"))
        }
        val before = VaultFileCodec.decode(storage.bytes!!)
        val original = storage.bytes!!.copyOf()
        val mdk = unwrap(before)
        SecureVaultService(storage, JvmVaultCrypto()).use { service ->
            assertIs<VaultOpenResult.Success>(service.unlock(PASSWORD))
            assertContentEquals(original, storage.bytes)
            service.changeMasterPassword(PASSWORD, "Synthetic-New-Password!")
            val after = VaultFileCodec.decode(storage.bytes!!)
            assertEquals(800_000, after.iterations)
            assertContentEquals(mdk, unwrap(after, "Synthetic-New-Password!"))
            val exported = VaultFileCodec.decode(VaultBackupBundleCodec.decode(service.exportEncryptedBackup())!!.vaultBytes)
            assertEquals(800_000, exported.iterations)
            assertContentEquals(mdk, unwrap(exported, "Synthetic-New-Password!"))
            assertContentEquals(before.encryptedSnapshot.ciphertext, after.encryptedSnapshot.ciphertext)
            service.lock()
            assertIs<VaultOpenResult.Success>(service.unlock("Synthetic-New-Password!"))
            assertEquals("original", service.getAll().single().password)
        }
        mdk.fill(0)
    }

    private suspend fun legacy(): Storage = Storage().also { storage ->
        SecureVaultService(storage, JvmVaultCrypto(100_000)).use { service ->
            assertIs<VaultCreateResult.Success>(service.create(PASSWORD))
            service.upsert(VaultEntry("one", "Synthetic", "user", "original"))
            storage.write(VaultBackupBundleCodec.decode(service.exportEncryptedBackup())!!.vaultBytes)
        }
    }

    private fun unwrap(file: VaultFile, password: String = PASSWORD): ByteArray {
        val crypto = JvmVaultCrypto()
        val chars = password.toCharArray()
        if (file.sealedPortableWrap != null) {
            val key = try { crypto.deriveLocalKey(chars, file.salt) } finally { chars.fill(Char.MIN_VALUE) }
            return try { VaultKeyProtection(crypto).unwrap(file, key) } finally { key.fill(0) }
        }
        val key = try { crypto.deriveKey(chars, file.salt, file.iterations) } finally { chars.fill(Char.MIN_VALUE) }
        val aad = "MONICA-KMP|VAULT-KEY|1|PBKDF2-HMAC-SHA256|${file.iterations}".encodeToByteArray()
        return try { crypto.decrypt(key, file.wrappedKey, aad) } finally { key.fill(0) }
    }

    @Test fun localDerivationMatchesIndependentUtf8Argon2idAndHkdfVector() {
        // Generated with node:crypto argon2Sync and hkdfSync (v1.3, 32768 KiB, t=3, p=1).
        val key = JvmVaultCrypto().deriveLocalKey(PASSWORD.toCharArray(), ByteArray(16) { it.toByte() })
        assertEquals("8652e946971a9ba9b32d5a57f9b17948790c889c5a3d7d6c34abce471e0eb530", key.toHexString())
    }

    @Test fun rejectsUnsupportedParametersAndAlteredPortableEnvelopeWithoutRewrite() = runTest {
        val storage = Storage()
        SecureVaultService(storage, JvmVaultCrypto(10_000)).use { service ->
            assertIs<VaultCreateResult.Success>(service.create(PASSWORD))
            service.lock()
            val original = storage.bytes!!
            for (offset in listOf(11, 15, 16, 23, 27)) {
                val malformed = original.copyOf().also { it[offset] = 127 }
                storage.write(malformed)
                assertIs<VaultOpenResult.Corrupted>(service.unlock(PASSWORD))
                assertContentEquals(malformed, storage.bytes)
            }
            val file = VaultFileCodec.decode(original)
            file.sealedPortableWrap!!.ciphertext[0]++
            val changed = VaultFileCodec.encode(file)
            storage.write(changed)
            assertIs<VaultOpenResult.InvalidCredentials>(service.unlock(PASSWORD))
            assertContentEquals(changed, storage.bytes)
            assertFalse(service.isUnlocked)
        }
    }

    @Test fun recoveryKeyRequiresCurrentPasswordAndReplacesQuestionsOnlyAfterConfirmation() = runTest {
        val storage = Storage()
        SecureVaultService(storage, JvmVaultCrypto(10_000)).use { service ->
            service.create(PASSWORD)
            val questions = com.monicapass.kmp.domain.VaultRecoveryQuestions(1, 2)
            service.setRecoveryQuestions(questions, "alpha", "beta")
            val old = service.exportEncryptedBackup()
            assertEquals(2, VaultBackupBundleCodec.decode(old)!!.vaultBytes[11].toInt())
            val pending = service.generateRecoveryKey()
            val original = storage.bytes!!.copyOf()
            assertFalse(service.activateRecoveryKey(pending, "bad", PASSWORD))
            assertFalse(service.activateRecoveryKey(pending, pending.code, "wrong"))
            assertContentEquals(original, storage.bytes)
            assertEquals(questions, service.getRecoveryQuestions())
            service.lock()
            assertIs<VaultOpenResult.Success>(service.unlock(PASSWORD))
            assertFalse(service.activateRecoveryKey(pending, pending.code, PASSWORD))
            val active = service.generateRecoveryKey()
            assertTrue(service.activateRecoveryKey(active, active.code.lowercase().replace("-", ""), PASSWORD))
            assertEquals(RecoveryMetadata(hasKey = true), service.recoveryMetadata())
            val rollback = service.localRecoveryBackup()
            val local = VaultFileCodec.decode(VaultBackupBundleCodec.decode(rollback)!!.vaultBytes)
            assertNotNull(local.sealedPortableWrap)
            assertNotNull(local.keyRecovery)
            service.verifyEncryptedBackupForCurrentSession(rollback, service.sessionGeneration)
            val backup = service.exportEncryptedBackup()
            assertEquals(1, VaultBackupBundleCodec.decode(backup)!!.vaultBytes[11].toInt())
            service.verifyEncryptedBackupForCurrentSession(backup, service.sessionGeneration)
            assertFails { service.verifyEncryptedBackupForCurrentSession(old, service.sessionGeneration) }
            service.changeMasterPassword(PASSWORD, "updated")
            service.lock()
            assertFalse(service.verifyRecoveryAnswers("alpha", "beta"))
            assertFalse(service.recoverMasterPassword(pending.code, null, "new"))
            assertTrue(service.verifyRecoveryAnswers(active.code, null))
            assertTrue(service.recoverMasterPassword(active.code, null, "new"))
            assertFalse(service.isUnlocked)
            assertIs<VaultOpenResult.InvalidCredentials>(service.unlock("updated"))
            assertIs<VaultOpenResult.Success>(service.unlock("new"))
            val replacement = service.generateRecoveryKey()
            assertTrue(service.activateRecoveryKey(replacement, replacement.code, "new"))
            service.lock()
            assertFalse(service.verifyRecoveryAnswers(active.code, null))
            assertTrue(service.verifyRecoveryAnswers(replacement.code, null))
        }
    }

    private class Storage : VaultStorage {
        var bytes: ByteArray? = null
        var failWrite = false
        var commitFirst = false
        override suspend fun exists() = bytes != null
        override suspend fun read() = bytes?.copyOf()
        override suspend fun write(data: ByteArray) {
            if (!failWrite || commitFirst) bytes = data.copyOf()
            if (failWrite) error("Synthetic write failure")
        }
    }
    private companion object { const val PASSWORD = "Synthetic-原密码-é-🔒" }
}
