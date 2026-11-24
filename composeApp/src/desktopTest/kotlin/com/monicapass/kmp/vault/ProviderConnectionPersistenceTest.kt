package com.monicapass.kmp.vault

import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.presentation.ProviderWorkspaceState
import com.monicapass.kmp.presentation.ProviderProblem
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.webdav.WebDavAccount
import kotlinx.coroutines.*
import org.junit.Test
import java.nio.file.Files
import kotlin.test.*

class ProviderConnectionPersistenceTest {
    @Test fun stalePageCannotForgetConnectionWithNewUnresolvedWriteAndDiskRetainsBoth() = runBlocking {
        val file = Files.createTempFile("monica-connection-owned-", ".mkv").toFile()
        file.delete() // create() requires a new vault file.
        val vault = SecureVaultService(JvmFileVaultStorage(file), JvmVaultCrypto(defaultKdfIterations = 10_000), workerContext = Dispatchers.IO)
        val page = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway)
        val saved = SavedKeePassConnection("owned", "Synthetic", "synthetic.kdbx")
        val key = "keepass:${saved.id}"
        try {
            assertEquals(VaultCreateResult.Success, vault.create("synthetic-master"))
            vault.saveProviderConnections(ProviderConnections(localKeePass = listOf(saved)), vault.sessionGeneration, expected = vault.getProviderConnections())
            page.hydrate()
            val current = vault.getProviderConnections()
            vault.saveProviderConnections(current.copy(pendingWrites = setOf(key)), vault.sessionGeneration, expected = vault.getProviderConnections())
            page.forget(key)
            withTimeout(5_000) { while (page.busy) delay(10) }
            assertEquals(listOf(saved), vault.getProviderConnections().localKeePass)
            assertTrue(key in vault.getProviderConnections().pendingWrites)
            assertTrue(key in page.connections.pendingWrites)
            assertEquals(ProviderProblem.UNCERTAIN, page.problem)
            page.lock(); vault.close()
            val reopened = SecureVaultService(JvmFileVaultStorage(file), JvmVaultCrypto(defaultKdfIterations = 10_000), workerContext = Dispatchers.IO)
            try {
                assertEquals(VaultOpenResult.Success, reopened.unlock("synthetic-master"))
                assertEquals(listOf(saved), reopened.getProviderConnections().localKeePass)
                assertTrue(key in reopened.getProviderConnections().pendingWrites)
            } finally { reopened.close() }
        } finally { page.lock(); vault.close(); file.delete() }
    }

    @Test fun unrelatedCachedUpdatePreservesNewPendingWriteAndRecoveryIntent() = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000), workerContext = Dispatchers.IO)
        try {
            vault.create("synthetic-master")
            val initial = vault.getProviderConnections()
            val dav = SavedWebDavConnection("owned", "Synthetic", WebDavAccount("https://synthetic.invalid", "user", "password"))
            vault.saveProviderConnections(initial.copy(webDav = listOf(dav)), vault.sessionGeneration, expected = initial)
            val cached = vault.getProviderConnections()
            val intent = PendingWebDavWrite("replace", "synthetic.kdbx", recoveryPath = "synthetic.recovery")
            vault.saveProviderConnections(cached.copy(pendingWrites = setOf("webdav:owned"), pendingWebDavWrites = mapOf("webdav:owned" to intent)), vault.sessionGeneration, expected = vault.getProviderConnections())
            val added = SavedKeePassConnection("other", "Other", "other.kdbx")
            vault.saveProviderConnections(cached.copy(localKeePass = listOf(added)), vault.sessionGeneration, expected = cached)
            val current = vault.getProviderConnections()
            assertEquals(listOf(added), current.localKeePass)
            assertEquals(setOf("webdav:owned"), current.pendingWrites)
            assertEquals(mapOf("webdav:owned" to intent), current.pendingWebDavWrites)
        } finally { vault.close() }
    }

    private fun fixture(test: suspend (SecureVaultService) -> Unit): Unit = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000), workerContext = Dispatchers.IO)
        try { vault.create("synthetic-master"); test(vault) } finally { vault.close() }
    }

    @Test fun staleCompletionCannotEraseNewerRecoveryIntent() = fixture { vault ->
        val baseline = vault.getProviderConnections()
        val first = PendingWebDavWrite("replace", "synthetic.kdbx", newSha256 = "old")
        val staged = vault.saveProviderConnections(baseline.copy(pendingWebDavWrites = mapOf("fixture" to first)), vault.sessionGeneration, expected = baseline)
        val newer = first.copy(newSha256 = "new")
        val latest = vault.saveProviderConnections(staged.copy(pendingWebDavWrites = mapOf("fixture" to newer)), vault.sessionGeneration, expected = staged)
        assertFailsWith<ProviderConnectionConflictException> {
            vault.saveProviderConnections(staged.copy(pendingWebDavWrites = emptyMap()), vault.sessionGeneration, expected = staged)
        }
        assertEquals(latest, vault.getProviderConnections())
    }

    @Test fun staleCachedAccountCannotOverwriteRefreshedBitwardenTokensOrSnapshot() = fixture { vault ->
        val account = com.monicapass.kmp.providers.bitwarden.BitwardenVaultAccount("account", "https://synthetic.invalid", "https://synthetic.invalid/identity", "https://synthetic.invalid/api", "user@example.invalid", "device", "old-access", vaultKeyBase64 = "synthetic-key")
        val saved = SavedBitwardenConnection(account, com.monicapass.kmp.providers.bitwarden.BitwardenVaultSnapshot(account.accountId, account.vaultUrl, account.email, "{}", 1))
        val empty = vault.getProviderConnections()
        val cached = vault.saveProviderConnections(empty.copy(bitwarden = listOf(saved)), vault.sessionGeneration, expected = empty)
        val rotated = saved.copy(account = account.copy(accessToken = "new-access"), snapshot = saved.snapshot.copy(syncedAtEpochMillis = 2))
        val latest = vault.saveProviderConnections(cached.copy(bitwarden = listOf(rotated)), vault.sessionGeneration, expected = cached)
        assertFailsWith<ProviderConnectionConflictException> {
            vault.saveProviderConnections(cached.copy(bitwarden = listOf(saved.copy(snapshot = saved.snapshot.copy(syncedAtEpochMillis = 3)))), vault.sessionGeneration, expected = cached)
        }
        assertEquals(latest, vault.getProviderConnections())
    }

    @Test fun forgetChecksRecoveryMapEvenWithoutGenericMarkerAndGenericRemovalCannotBypassIt() = fixture { vault ->
        val saved = SavedWebDavConnection("owned", "Synthetic", WebDavAccount("https://synthetic.invalid", "user", "password"))
        val empty = vault.getProviderConnections()
        val cached = vault.saveProviderConnections(empty.copy(webDav = listOf(saved)), vault.sessionGeneration, expected = empty)
        val latest = vault.saveProviderConnections(cached.copy(pendingWebDavWrites = mapOf("webdav:owned" to PendingWebDavWrite("replace", "synthetic.kdbx"))), vault.sessionGeneration, expected = cached)
        assertFailsWith<ProviderConnectionPendingWriteException> { vault.forgetProviderConnection("webdav:owned", cached, vault.sessionGeneration) }
        assertFailsWith<ProviderConnectionPendingWriteException> {
            vault.saveProviderConnections(cached.copy(webDav = emptyList()), vault.sessionGeneration, expected = cached)
        }
        assertEquals(latest, vault.getProviderConnections())
    }

    @Test fun forgetRejectsReplacedTargetButKeepsUnrelatedConnectionAndJournal() = fixture { vault ->
        val saved = SavedKeePassConnection("owned", "Synthetic", "synthetic.kdbx")
        val empty = vault.getProviderConnections()
        val cached = vault.saveProviderConnections(empty.copy(localKeePass = listOf(saved)), vault.sessionGeneration, expected = empty)
        val replaced = vault.saveProviderConnections(cached.copy(localKeePass = listOf(saved.copy(location = "replacement.kdbx"))), vault.sessionGeneration, expected = cached)
        assertFailsWith<ProviderConnectionConflictException> { vault.forgetProviderConnection("keepass:owned", cached, vault.sessionGeneration) }
        val other = SavedKeePassConnection("other", "Other", "other.kdbx")
        val latest = vault.saveProviderConnections(replaced.copy(localKeePass = replaced.localKeePass + other, pendingWrites = setOf("keepass:other")), vault.sessionGeneration, expected = replaced)
        val result = vault.forgetProviderConnection("keepass:owned", replaced, vault.sessionGeneration)
        assertEquals(listOf(other), result.localKeePass); assertEquals(latest.pendingWrites, result.pendingWrites)
        assertEquals(result, vault.getProviderConnections())
    }

    @Test fun oldGenerationCannotSaveOrForgetAndStalePageCannotCrossRelogin() = fixture { vault ->
        val saved = SavedKeePassConnection("owned", "Synthetic", "synthetic.kdbx")
        val empty = vault.getProviderConnections()
        val cached = vault.saveProviderConnections(empty.copy(localKeePass = listOf(saved)), vault.sessionGeneration, expected = empty)
        val generation = vault.sessionGeneration
        coroutineScope {
            val page = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway)
            page.hydrate(); vault.lock(); assertEquals(VaultOpenResult.Success, vault.unlock("synthetic-master"))
            assertFailsWith<IllegalStateException> { vault.forgetProviderConnection("keepass:owned", cached, generation) }
            assertFailsWith<IllegalStateException> { vault.saveProviderConnections(cached.copy(localKeePass = emptyList()), generation, expected = cached) }
            page.forget("keepass:owned")
            withTimeout(5_000) { while (page.busy) delay(10) }
            assertEquals(cached, vault.getProviderConnections()); page.lock()
        }
    }

    @Test fun forgottenConnectionCannotAcquirePendingWriteFromStalePage() = fixture { vault ->
        val saved = SavedKeePassConnection("owned", "Synthetic", "synthetic.kdbx")
        val empty = vault.getProviderConnections()
        val cached = vault.saveProviderConnections(empty.copy(localKeePass = listOf(saved)), vault.sessionGeneration, expected = empty)
        val latest = vault.forgetProviderConnection("keepass:owned", cached, vault.sessionGeneration)
        assertFailsWith<ProviderConnectionConflictException> {
            vault.saveProviderConnections(cached.copy(pendingWrites = setOf("keepass:owned")), vault.sessionGeneration, expected = cached)
        }
        assertEquals(latest, vault.getProviderConnections())
    }
}
