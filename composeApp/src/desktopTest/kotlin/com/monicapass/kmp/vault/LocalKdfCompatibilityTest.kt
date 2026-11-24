package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.VaultEntry
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class LocalKdfCompatibilityTest {
    @Test fun newVaultUsesTheAndroid600kDefault() = runTest {
        val storage = Storage()
        SecureVaultService(storage, JvmVaultCrypto()).use { service ->
            assertIs<VaultCreateResult.Success>(service.create(PASSWORD))
            assertEquals(600_000, VaultFileCodec.decode(storage.bytes!!).iterations)
        }
    }

    @Test fun originalPasswordUpgrades100kWithIdenticalDataKeyAndSnapshot() = runTest {
        val storage = legacy()
        val before = VaultFileCodec.decode(storage.bytes!!)
        val oldKey = unwrap(before)
        SecureVaultService(storage, JvmVaultCrypto()).use { service ->
            assertIs<VaultOpenResult.Success>(service.unlock(PASSWORD))
            val after = VaultFileCodec.decode(storage.bytes!!)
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
            override fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): ByteArray =
                delegate.deriveKey(password, salt, iterations).also { if (iterations == 600_000) afterUpgradeDerive() }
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
            val crypto = JvmVaultCrypto()
            val chars = "Synthetic-New-Password!".toCharArray()
            val key = try { crypto.deriveKey(chars, after.salt, after.iterations) } finally { chars.fill('\u0000') }
            try { assertContentEquals(mdk, crypto.decrypt(key, after.wrappedKey,
                "MONICA-KMP|VAULT-KEY|1|PBKDF2-HMAC-SHA256|800000".encodeToByteArray())) } finally { key.fill(0) }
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
        }
    }

    private fun unwrap(file: VaultFile): ByteArray {
        val crypto = JvmVaultCrypto()
        val chars = PASSWORD.toCharArray()
        val key = try { crypto.deriveKey(chars, file.salt, file.iterations) } finally { chars.fill('\u0000') }
        return try { crypto.decrypt(key, file.wrappedKey,
            "MONICA-KMP|VAULT-KEY|1|PBKDF2-HMAC-SHA256|${file.iterations}".encodeToByteArray()) }
        finally { key.fill(0) }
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
