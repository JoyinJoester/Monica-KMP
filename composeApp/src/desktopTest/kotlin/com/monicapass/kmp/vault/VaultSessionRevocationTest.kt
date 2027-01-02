package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.VaultEntry
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VaultSessionRevocationTest {
    @Test
    fun deferredCleanupCannotEraseANewerUnlockedSession() = runTest {
        val service = SecureVaultService(SessionStorage(), testCrypto())
        service.create("synthetic-password")
        service.saveEntry(VaultEntry("one", "Synthetic", "user", "secret"), 1L)
        service.invalidateSessionAccess()
        assertIs<VaultOpenResult.Success>(service.unlock("synthetic-password"))

        service.clearRevokedSession()

        assertTrue(service.isUnlocked)
        assertEquals("one", service.getAll().single().id)
    }

    @Test
    fun immediateRevocationHidesRecordsBeforeTheSuspendingLockRuns() = runTest {
        val service = SecureVaultService(SessionStorage(), testCrypto())
        service.create("synthetic-password")
        service.saveEntry(VaultEntry("one", "Synthetic", "user", "secret"), 1L)
        val request = assertNotNull(service.readAutofillSnapshot())

        service.invalidateSessionAccess()

        assertFalse(service.isUnlocked)
        assertTrue(service.getAll().isEmpty())
        assertNull(service.readAutofillSnapshot())
        var published = false
        assertFalse(service.publishIfSessionCurrent(request.generation) { published = true })
        assertFalse(published)
        service.lock()
    }

    @Test
    fun lockThenUnlockCannotReviveAnOldFillOrSaveRequest() = runTest {
        val storage = SessionStorage()
        val service = SecureVaultService(storage, testCrypto())
        service.create("synthetic-password")
        val entry = VaultEntry("one", "Synthetic", "user", "original")
        service.saveEntry(entry, 1L)
        val oldRequest = assertNotNull(service.readAutofillSnapshot())
        service.lock()
        assertIs<VaultOpenResult.Success>(service.unlock("synthetic-password"))
        val ciphertext = storage.bytes!!.copyOf()

        assertFalse(service.publishIfSessionCurrent(oldRequest.generation) { error("Stale fill published") })
        val failure = runCatching {
            service.saveEntry(entry.copy(password = "stale"), 2L, expectedSessionGeneration = oldRequest.generation)
        }.exceptionOrNull()
        assertIs<VaultLockedException>(failure)
        assertContentEquals(ciphertext, storage.bytes)
        assertEquals("original", service.getAll().single().password)
        val currentRequest = assertNotNull(service.readAutofillSnapshot())
        var published = false
        assertTrue(service.publishIfSessionCurrent(currentRequest.generation) { published = true })
        assertTrue(published)
    }

    @Test
    fun lockDuringKeyDerivationRejectsLateUnlockAndPreservesTheFile() = runTest {
        val storage = SessionStorage()
        val crypto = DerivationHookCrypto()
        val service = SecureVaultService(storage, crypto)
        service.create("synthetic-password")
        service.lock()
        val ciphertext = storage.bytes!!.copyOf()
        crypto.afterDerive = service::invalidateSessionAccess

        assertIs<VaultOpenResult.StorageFailure>(service.unlock("synthetic-password"))

        assertFalse(service.isUnlocked)
        assertNull(service.readAutofillSnapshot())
        assertContentEquals(ciphertext, storage.bytes)
        crypto.afterDerive = {}
        assertIs<VaultOpenResult.Success>(service.unlock("synthetic-password"))
    }

    @Test
    fun lockDuringCreationDoesNotWriteOrPublishTheCandidateVault() = runTest {
        val storage = SessionStorage()
        val crypto = DerivationHookCrypto()
        val service = SecureVaultService(storage, crypto)
        crypto.afterDerive = service::invalidateSessionAccess

        assertIs<VaultCreateResult.StorageFailure>(service.create("synthetic-password"))

        assertFalse(service.isUnlocked)
        assertNull(storage.bytes)
    }

    @Test
    fun lockDuringRestoreDoesNotReplaceTheExistingVault() = runTest {
        val source = SecureVaultService(SessionStorage(), testCrypto())
        source.create("backup-password")
        source.saveEntry(VaultEntry("backup", "Backup", "user", "secret"), 1L)
        val backup = source.exportEncryptedBackup()
        val storage = SessionStorage()
        val crypto = DerivationHookCrypto()
        val destination = SecureVaultService(storage, crypto)
        destination.create("existing-password")
        val original = storage.bytes!!.copyOf()
        crypto.afterDerive = destination::invalidateSessionAccess

        assertIs<VaultRestoreResult.StorageFailure>(destination.restoreEncryptedBackup(backup, "backup-password"))

        assertFalse(destination.isUnlocked)
        assertContentEquals(original, storage.bytes)
    }

    private class SessionStorage : VaultStorage {
        var bytes: ByteArray? = null
        override suspend fun exists(): Boolean = bytes != null
        override suspend fun read(): ByteArray? = bytes?.copyOf()
        override suspend fun write(data: ByteArray) { bytes = data.copyOf() }
    }

    private class DerivationHookCrypto(
        private val delegate: VaultCrypto = testCrypto(),
    ) : VaultCrypto by delegate {
        var afterDerive: () -> Unit = {}
        override fun deriveLocalKey(password: CharArray, salt: ByteArray): ByteArray =
            delegate.deriveLocalKey(password, salt).also { afterDerive() }
        override fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): ByteArray =
            delegate.deriveKey(password, salt, iterations).also { afterDerive() }
    }

    companion object {
        private fun testCrypto(): VaultCrypto = JvmVaultCrypto(defaultKdfIterations = 10_000)
    }
}
