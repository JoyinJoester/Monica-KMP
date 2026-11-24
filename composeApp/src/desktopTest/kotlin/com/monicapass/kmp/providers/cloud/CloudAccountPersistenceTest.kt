package com.monicapass.kmp.providers.cloud

import com.monicapass.kmp.providers.ProviderConnections
import com.monicapass.kmp.providers.SavedKeePassConnection
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.MemoryVaultStorage
import com.monicapass.kmp.vault.SecureVaultService
import com.monicapass.kmp.vault.VaultOpenResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Test
import kotlin.test.*

class CloudAccountPersistenceTest {
    private fun account(id: String = "stable-id", provider: CloudProvider = CloudProvider.ONEDRIVE) = SavedCloudAccount(provider,
        "synthetic-desktop-client", id, "synthetic@example.invalid", "Synthetic", CloudOAuthTokens(
            "synthetic-access-token", "synthetic-refresh-token", 5000, setOf("User.Read", "Files.ReadWrite")))

    @Test fun oldSnapshotDefaultsAndDiagnosticsNeverExposeCloudCredentials() {
        assertTrue(Json.decodeFromString<ProviderConnections>("{}").cloudAccounts.isEmpty())
        val value = account()
        val restored = Json.decodeFromString<ProviderConnections>(Json.encodeToString(ProviderConnections(cloudAccounts = listOf(value))))
        assertEquals(value, restored.cloudAccounts.single())
        assertFalse(value.toString().contains("stable-id")); assertFalse(value.toString().contains("synthetic"))
        assertFalse(value.tokens.toString().contains("synthetic")); assertFalse(restored.toString().contains("synthetic"))
        assertNotEquals(value.identity, value.copy(provider = CloudProvider.GOOGLE_DRIVE).identity)
        assertNotEquals(value.identity, value.copy(clientId = "another-desktop").identity)
        assertEquals(value.identity, value.copy(email = "new@example.invalid", displayName = "New").identity)
    }

    @Test fun cloudAccountColdReopensOnlyInsideEncryptedVaultAndRemovalPreservesOtherProviders(): Unit = runBlocking {
        val storage = MemoryVaultStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(), workerContext = Dispatchers.IO)
        try {
            vault.create("synthetic-master")
            val value = account(); val native = SavedKeePassConnection("native", "Synthetic native", "synthetic.kdbx")
            vault.saveProviderConnections(ProviderConnections(localKeePass = listOf(native)), vault.sessionGeneration, expected = vault.getProviderConnections())
            vault.saveCloudAccount(value, null, vault.sessionGeneration)
            val encrypted = storage.read()!!.decodeToString()
            for (secret in listOf(value.tokens.accessToken, value.tokens.refreshToken!!, value.email, value.accountId, value.clientId)) assertFalse(encrypted.contains(secret))
            val portable = Json.encodeToString(vault.exportPortableData(1))
            assertFalse(portable.contains(value.tokens.accessToken)); assertFalse(portable.contains(value.tokens.refreshToken!!))
            vault.lock(); assertIs<VaultOpenResult.Success>(vault.unlock("synthetic-master"))
            assertEquals(value, vault.getProviderConnections().cloudAccounts.single())
            vault.removeCloudAccount(value, vault.sessionGeneration)
            assertTrue(vault.getProviderConnections().cloudAccounts.isEmpty())
            assertEquals(listOf(native), vault.getProviderConnections().localKeePass)
            vault.lock(); assertIs<VaultOpenResult.Success>(vault.unlock("synthetic-master"))
            assertTrue(vault.getProviderConnections().cloudAccounts.isEmpty())
        } finally { vault.close() }
    }

    @Test fun staleRefreshCannotOverwriteRotatedTokensOrResurrectDisconnectedAccount(): Unit = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(), workerContext = Dispatchers.IO)
        try {
            vault.create("synthetic-master"); val first = account()
            vault.saveCloudAccount(first, null, vault.sessionGeneration)
            val rotated = first.copy(tokens = first.tokens.copy(accessToken = "rotated-access", refreshToken = "rotated-refresh"))
            vault.saveCloudAccount(rotated, first, vault.sessionGeneration)
            assertFailsWith<IllegalStateException> { vault.saveCloudAccount(first, first, vault.sessionGeneration) }
            assertFailsWith<IllegalStateException> { vault.removeCloudAccount(first, vault.sessionGeneration) }
            assertEquals(rotated, vault.getProviderConnections().cloudAccounts.single())
            vault.removeCloudAccount(rotated, vault.sessionGeneration)
            assertFailsWith<IllegalStateException> { vault.saveCloudAccount(first, rotated, vault.sessionGeneration) }
            assertTrue(vault.getProviderConnections().cloudAccounts.isEmpty())
        } finally { vault.close() }
    }

    @Test fun lateAuthorizationAndDisconnectCannotCrossLockAndReopenGeneration(): Unit = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(), workerContext = Dispatchers.IO)
        try {
            vault.create("synthetic-master"); val value = account()
            val oldGeneration = vault.sessionGeneration
            vault.saveCloudAccount(value, null, oldGeneration)
            vault.lock(); assertIs<VaultOpenResult.Success>(vault.unlock("synthetic-master"))
            assertNotEquals(oldGeneration, vault.sessionGeneration)
            assertFailsWith<IllegalStateException> { vault.saveCloudAccount(value.copy(tokens = value.tokens.copy(accessToken = "late-access")), value, oldGeneration) }
            assertFailsWith<IllegalStateException> { vault.removeCloudAccount(value, oldGeneration) }
            assertFailsWith<IllegalStateException> { vault.saveCloudAccount(account("late-account"), null, oldGeneration) }
            assertEquals(listOf(value), vault.getProviderConnections().cloudAccounts)
        } finally { vault.close() }
    }

    @Test fun cloudPatchPreservesConcurrentOtherAccountAndNativeConnectionUpdates(): Unit = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(), workerContext = Dispatchers.IO)
        try {
            vault.create("synthetic-master"); val first = account(); val second = account("second-id", CloudProvider.GOOGLE_DRIVE)
            vault.saveCloudAccount(first, null, vault.sessionGeneration)
            vault.saveCloudAccount(second, null, vault.sessionGeneration)
            val native = SavedKeePassConnection("native", "Native", "synthetic.kdbx")
            vault.saveProviderConnections(vault.getProviderConnections().copy(localKeePass = listOf(native)), vault.sessionGeneration, expected = vault.getProviderConnections())
            val rotated = first.copy(tokens = first.tokens.copy(accessToken = "next-access"))
            vault.saveCloudAccount(rotated, first, vault.sessionGeneration)
            val saved = vault.getProviderConnections()
            assertEquals(setOf(second, rotated), saved.cloudAccounts.toSet()); assertEquals(listOf(native), saved.localKeePass)
            assertFailsWith<IllegalStateException> { vault.saveCloudAccount(rotated, null, vault.sessionGeneration) }
            assertFailsWith<IllegalStateException> { vault.saveCloudAccount(first.copy(accountId = "different-id"), first, vault.sessionGeneration) }
        } finally { vault.close() }
    }

    @Test fun staleWholeProviderPageCannotEraseRotateOrResurrectCloudCredentials(): Unit = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(), workerContext = Dispatchers.IO)
        try {
            vault.create("synthetic-master")
            // Matches ProviderWorkspaceState.persist: its page may still own the older whole snapshot.
            val cachedBeforeSignIn = vault.getProviderConnections()
            val first = account(); vault.saveCloudAccount(first, null, vault.sessionGeneration)
            val cachedBeforeRefresh = vault.getProviderConnections()
            val rotated = first.copy(tokens = first.tokens.copy(accessToken = "rotated-access", refreshToken = "rotated-refresh"))
            vault.saveCloudAccount(rotated, first, vault.sessionGeneration)
            val native = SavedKeePassConnection("native", "Native", "synthetic.kdbx")
            vault.saveProviderConnections(cachedBeforeSignIn.copy(localKeePass = listOf(native)), vault.sessionGeneration, expected = vault.getProviderConnections())
            assertEquals(listOf(rotated), vault.getProviderConnections().cloudAccounts)
            vault.saveProviderConnections(cachedBeforeRefresh.copy(localKeePass = listOf(native)), vault.sessionGeneration, expected = vault.getProviderConnections())
            assertEquals(listOf(rotated), vault.getProviderConnections().cloudAccounts)
            vault.removeCloudAccount(rotated, vault.sessionGeneration)
            vault.saveProviderConnections(cachedBeforeRefresh, vault.sessionGeneration, expected = vault.getProviderConnections())
            assertTrue(vault.getProviderConnections().cloudAccounts.isEmpty())
        } finally { vault.close() }
    }

    @Test fun credentialHeaderInjectionAndUnboundedSecretsAreRejected() {
        assertFailsWith<IllegalArgumentException> { account().tokens.copy(accessToken = "secret\r\nAuthorization: another") }
        assertFailsWith<IllegalArgumentException> { account().tokens.copy(refreshToken = "x".repeat(32_769)) }
        assertFailsWith<IllegalArgumentException> { account().tokens.copy(expiresAtEpochSeconds = 0) }
    }
}
