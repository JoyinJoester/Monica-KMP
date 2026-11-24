package com.monicapass.kmp.providers.cloud

import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import kotlin.test.*

class DesktopCloudTokenAccessTest {
    private fun account(expiry: Long = 5000) = SavedCloudAccount(CloudProvider.ONEDRIVE, "synthetic-client", "stable", "synthetic@example.invalid", "Synthetic",
        CloudOAuthTokens("synthetic-access", "synthetic-refresh", expiry, setOf("User.Read", "Files.ReadWrite")))
    private fun fixture(action: suspend CoroutineScope.(SecureVaultService, MemoryVaultStorage) -> Unit): Unit = runBlocking {
        val storage = MemoryVaultStorage()
        val vault = SecureVaultService(storage, JvmVaultCrypto(), workerContext = Dispatchers.IO)
        try { vault.create("synthetic-master"); action(vault, storage) } finally { vault.close() }
    }

    @Test fun freshRequestUsesCurrentEncryptedAccountAndDisconnectRevokesExistingGrant() = fixture { vault, _ ->
        val account = account()
        vault.saveCloudAccount(account, null, vault.sessionGeneration)
        var refreshed = 0
        val access = DesktopCloudTokenAccess(vault, account.identity, { refreshed++; it }, { 1000 })
        val grant = access.acquire()
        assertEquals(account, grant.account); assertEquals(0, refreshed)
        assertFalse(grant.toString().contains("synthetic")); assertFalse(access.toString().contains("stable"))
        vault.removeCloudAccount(account, vault.sessionGeneration)
        assertEquals(CloudFileFailure.IDENTITY, assertFailsWith<CloudFileException> { grant.validate() }.failure)
        assertEquals(CloudFileFailure.IDENTITY, assertFailsWith<CloudFileException> { access.acquire() }.failure)
    }

    @Test fun expiredTokenRefreshesOnceAcrossConcurrentRequestsAndColdReopensEncrypted() = fixture { vault, storage ->
        val old = account(1010)
        val rotated = old.copy(tokens = old.tokens.copy(accessToken = "rotated-access", refreshToken = "rotated-refresh", expiresAtEpochSeconds = 6000))
        vault.saveCloudAccount(old, null, vault.sessionGeneration)
        var refreshed = 0
        val access = DesktopCloudTokenAccess(vault, old.identity, { refreshed++; delay(50); rotated }, { 1000 })
        val grants = List(5) { async { access.acquire() } }.awaitAll()
        assertEquals(1, refreshed); assertTrue(grants.all { it.account == rotated })
        assertFalse(storage.read()!!.decodeToString().contains("rotated-refresh"))
        vault.lock(); assertIs<VaultOpenResult.Success>(vault.unlock("synthetic-master"))
        assertEquals(rotated, vault.getProviderConnections().cloudAccounts.single())
        assertFailsWith<CancellationException> { access.acquire() }
        assertFailsWith<CancellationException> { grants.first().validate() }
    }

    @Test fun delayedRefreshCannotSaveAfterLockOrReconnectWithNewGeneration() = fixture { vault, _ ->
        val old = account(1010)
        vault.saveCloudAccount(old, null, vault.sessionGeneration)
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val access = DesktopCloudTokenAccess(vault, old.identity, { entered.complete(Unit); release.await(); it.copy(tokens = it.tokens.copy(accessToken = "late", expiresAtEpochSeconds = 6000)) }, { 1000 })
        val pending = async { access.acquire() }
        entered.await(); vault.lock(); assertIs<VaultOpenResult.Success>(vault.unlock("synthetic-master")); release.complete(Unit)
        assertFailsWith<CancellationException> { pending.await() }
        assertEquals(old, vault.getProviderConnections().cloudAccounts.single())
    }

    @Test fun independentRefreshOwnerCannotOverwriteNewerRotationOrResurrectRemovedAccount() = fixture { vault, _ ->
        val old = account(1010)
        vault.saveCloudAccount(old, null, vault.sessionGeneration)
        val entered = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val stale = DesktopCloudTokenAccess(vault, old.identity, { entered.complete(Unit); release.await(); it.copy(tokens = it.tokens.copy(accessToken = "late", expiresAtEpochSeconds = 6000)) }, { 1000 })
        // Catch inside the child: a rejected CAS must not cancel the fixture scope.
        val pending = async { runCatching { stale.acquire() } }
        entered.await()
        val fresh = old.copy(tokens = old.tokens.copy(accessToken = "fresh", expiresAtEpochSeconds = 6000))
        vault.saveCloudAccount(fresh, old, vault.sessionGeneration); release.complete(Unit)
        assertTrue(pending.await().isFailure); assertEquals(fresh, vault.getProviderConnections().cloudAccounts.single())
        val grant = DesktopCloudTokenAccess(vault, old.identity, { error("fresh") }, { 1000 }).acquire()
        vault.removeCloudAccount(fresh, vault.sessionGeneration)
        assertFailsWith<CloudFileException> { grant.validate() }
        assertTrue(vault.getProviderConnections().cloudAccounts.isEmpty())
    }

    @Test fun anotherProfileOrStillExpiredRefreshNeverReplacesSavedAccount() = fixture { vault, _ ->
        val old = account(1010)
        vault.saveCloudAccount(old, null, vault.sessionGeneration)
        for (result in listOf(old.copy(accountId = "another", tokens = old.tokens.copy(expiresAtEpochSeconds = 6000)), old)) {
            val access = DesktopCloudTokenAccess(vault, old.identity, { result }, { 1000 })
            assertEquals(CloudFileFailure.IDENTITY, assertFailsWith<CloudFileException> { access.acquire() }.failure)
            assertEquals(old, vault.getProviderConnections().cloudAccounts.single())
        }
    }
}
