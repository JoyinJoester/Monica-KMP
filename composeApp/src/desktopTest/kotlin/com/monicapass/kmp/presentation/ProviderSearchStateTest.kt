package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import java.nio.file.Files
import kotlin.test.*

class ProviderSearchStateTest {
    @Test fun fiveThousandEncryptedEntriesColdReopenSearchAndCancellationPreserveFile() = runBlocking {
        val directory = Files.createTempDirectory("monica-search-large-")
        val path = directory.resolve("vault.mkv")
        val vault = SecureVaultService(JvmFileVaultStorage(path.toFile()), JvmVaultCrypto(), workerContext = Dispatchers.IO.limitedParallelism(1))
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway)
        try {
            vault.create("Synthetic-large-search-master")
            vault.importPortableData(com.monicapass.kmp.exchange.PortableVaultData(exportedAtEpochMillis = 1,
                entries = (0 until 5000).map { VaultEntry("entry-$it", "Synthetic item $it", "user-$it", "secret-$it") }),
                com.monicapass.kmp.exchange.PortableImportMode.MERGE, 1)
            vault.lock()
            val before = Files.readAllBytes(path)
            val coldStart = System.nanoTime()
            assertIs<VaultOpenResult.Success>(vault.unlock("Synthetic-large-search-master"))
            val opened = System.nanoTime()
            state.hydrate(); state.searchConnectedVaults(); settle(state)
            val searched = System.nanoTime()
            assertEquals(5000, state.searchResults.size)
            assertEquals(1, state.searchResults.count { it.title == "Synthetic item 4999" })
            println("KMP_SEARCH_5000 coldUnlockMs=${(opened - coldStart) / 1_000_000} searchMs=${(searched - opened) / 1_000_000}")
            state.searchConnectedVaults(); state.clearSearch(); yield()
            assertFalse(state.searchVisible); assertTrue(state.searchResults.isEmpty())
            assertContentEquals(before, Files.readAllBytes(path))
        } finally { state.lock(); vault.close(); directory.toFile().deleteRecursively() }
    }

    private suspend fun settle(state: ProviderWorkspaceState) = withTimeout(15_000) {
        while (state.busy || state.searchBusy) delay(5)
    }

    @Test fun quickSearchDropsOldRowsAndRevokesSelectionOnFocusLoss() = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(), workerContext = Dispatchers.IO)
        vault.create("synthetic-master")
        vault.upsert(VaultEntry("id", "Example", "user", "secret"))
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway)
        try {
            state.hydrate()
            state.searchConnectedVaults(quick = true); settle(state)
            val previous = state.searchResults.single()
            state.revokeQuickSearch()
            assertFalse(state.quickSearchVisible)
            assertTrue(state.searchResults.isEmpty())
            state.searchConnectedVaults(quick = true); settle(state)
            assertEquals(previous, state.searchResults.single())
            state.openSearchResult(previous, { fail() }, { fail() })
            assertTrue(state.quickSearchVisible)
            state.openSearchResult(state.searchResults.single(), { fail() }, { fail() })
            state.revokeQuickSearch()
            settle(state)
            assertFalse(state.searchVisible)
            state.searchConnectedVaults(quick = true); settle(state)
            var selected: String? = null
            state.openSearchResult(state.searchResults.single(), { selected = it }, {}); settle(state)
            assertEquals("id", selected)
            assertFalse(state.quickSearchVisible)
        } finally { state.lock(); vault.close() }
    }

    @Test fun localSelectionRevalidatesEditsAndBackgroundRevokesResults() = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(), workerContext = Dispatchers.IO)
        vault.create("synthetic-master")
        val entry = VaultEntry("local", "Local result", "user", "secret")
        vault.upsert(entry)
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway)
        try {
            state.hydrate(); state.searchConnectedVaults(); settle(state)
            val old = state.searchResults.single()
            vault.upsert(entry.copy(password = "changed"))
            var selected: String? = null
            state.openSearchResult(old, { selected = it }, {}); settle(state)
            assertNull(selected); assertEquals(ProviderProblem.CONFLICT, state.problem)
            state.searchConnectedVaults(); settle(state)
            state.openSearchResult(state.searchResults.single(), { selected = it }, {}); settle(state)
            assertEquals(entry.id, selected); assertTrue(state.searchResults.isEmpty())
            state.searchConnectedVaults(); settle(state)
            state.suspendForBackground()
            assertTrue(state.searchResults.isEmpty()); assertFalse(state.searchVisible)
            state.searchConnectedVaults(); assertFalse(state.searchBusy)
        } finally { state.lock(); vault.close() }
    }

    @Test fun unlockedNativeSearchOpensDetailAndRejectsExternallyReplacedFile() = runBlocking {
        val directory = Files.createTempDirectory("monica-search-native-")
        val location = directory.resolve("synthetic.kdbx").toString()
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(), workerContext = Dispatchers.IO)
        vault.create("synthetic-master")
        val gateway = object : LocalKeePassGateway {
            override val available = true
            override fun source(location: String) = JvmLocalKeePassSource(location)
            override suspend fun choose(create: Boolean) = LocalKeePassSelection("Synthetic", location, source(location))
        }
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway, gateway)
        try {
            state.hydrate(); state.show()
            state.chooseKeePass(true, "Synthetic", "native-password"); settle(state)
            state.saveKeePass(null, state.keepassWorkspace!!.rootGroupId,
                NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Native result", false), NativeKeePassField("Password", "native-secret", true))))
            settle(state); state.searchConnectedVaults(); settle(state)
            val source = state.loginSources().single()
            val native = source.summaries().single()
            assertEquals("Native result", native.title)
            assertEquals("native-secret", source.resolve(native.id)?.password)
            val result = state.searchResults.single()
            assertEquals(ProviderSearchKind.KEEPASS, result.kind)
            state.openSearchResult(result, { fail("Not local") }, {}); settle(state)
            assertEquals("Native result", state.keepassDetail!!.entry.title)
            state.clearDetail(); state.searchConnectedVaults(); settle(state)
            val stale = state.searchResults.single()
            val bytes = Files.readAllBytes(directory.resolve("synthetic.kdbx"))
            Files.write(directory.resolve("synthetic.kdbx"), bytes.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() })
            assertFailsWith<KeePassProviderException> { source.resolve(native.id) }
            state.openSearchResult(stale, { fail("Not local") }, {}); settle(state)
            assertNull(state.keepassDetail); assertEquals(ProviderProblem.CONFLICT, state.problem)
            state.home(); state.searchConnectedVaults(); settle(state)
            assertTrue(state.searchResults.isEmpty()); assertEquals(ProviderSearchIssue.LOCKED, state.searchSources.single().issue)
        } finally { state.lock(); vault.close(); directory.toFile().deleteRecursively() }
    }

    @Test fun clonedBitwardenSourcesRemainDistinctAndLateInspectionCannotPublishAfterLock() = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(), workerContext = Dispatchers.IO)
        vault.create("synthetic-master")
        fun saved(host: String): SavedBitwardenConnection {
            val account = BitwardenVaultAccount("same-account", "https://$host", "https://$host/identity", "https://$host/api", "user@test", "device", "token", vaultKeyBase64 = "key")
            return SavedBitwardenConnection(account, BitwardenVaultSnapshot(account.accountId, account.vaultUrl, account.email, "synthetic ciphertext", 1))
        }
        val first = saved("first.test"); val second = saved("second.test")
        vault.saveProviderConnections(ProviderConnections(bitwarden = listOf(first, second)), vault.sessionGeneration, expected = vault.getProviderConnections())
        var gate: CompletableDeferred<Unit>? = null
        var entered: CompletableDeferred<Unit>? = null
        val backend = object : BitwardenVaultService by UnavailableBitwardenVaultService {
            override val available = true
            override suspend fun inspectCached(account: BitwardenVaultAccount, snapshot: BitwardenVaultSnapshot): BitwardenVaultView {
                entered?.complete(Unit); gate?.let { withContext(NonCancellable) { it.await() } }
                return BitwardenVaultView(account, snapshot, listOf(
                    BitwardenVaultCipher("same-id", 1, "Result", "", null, false, 0, mapOf("username" to "user", "password" to "secret"), emptyList(), emptyList(), emptyList(), "revision"),
                    BitwardenVaultCipher("protected", 1, "", "", null, false, 1, emptyMap(), emptyList(), emptyList(), emptyList(), "revision", readOnlyReason = BitwardenVaultReadOnlyReason.PASSWORD_REQUIRED)
                ), emptyList())
            }
            override suspend fun restoreCached(account: BitwardenVaultAccount, snapshot: BitwardenVaultSnapshot) = inspectCached(account, snapshot)
        }
        val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway, bitwarden = backend)
        try {
            state.hydrate(); state.searchConnectedVaults(quick = true); settle(state)
            assertFalse(state.visible)
            assertEquals(2, state.searchResults.map { it.identity }.toSet().size)
            assertEquals(2, state.searchSources.count { it.issue == ProviderSearchIssue.PROTECTED })
            val chosen = state.searchResults.single { it.sourceId == second.account.providerIdentity() }
            state.openSearchResult(chosen, { fail("Not local") }, {}); settle(state)
            assertTrue(state.visible)
            assertFalse(state.quickSearchVisible)
            assertEquals(second.account.vaultUrl, state.bitwardenView!!.account.vaultUrl)
            assertEquals("same-id", state.bitwardenDetailId)
            state.clearDetail()
            state.openBitwarden(first); settle(state)
            val firstLease = state.loginSources().single()
            assertEquals(first.account.providerIdentity(), firstLease.id)
            val rows = state.uiLoginSources()
            assertEquals(2, rows.map { it.name }.distinct().size)
            assertTrue(rows.all { it.passwordSummaries().single().id == "same-id" })
            val previous = rows.single { it.id == second.account.providerIdentity() }
            assertNull(previous.resolve("same-id"))
            assertEquals(listOf(firstLease.sourceKey), state.clientCredentialSources().map { it.id })
            state.openNativeLogin(previous, "same-id", fromPasswordList = true); settle(state)
            assertEquals(second.account.vaultUrl, state.bitwardenView?.account?.vaultUrl)
            assertEquals("same-id", state.bitwardenDetailId)
            assertFalse(firstLease.current()); assertFalse(previous.current())
            state.home()
            assertTrue(state.loginSources().isEmpty())
            assertEquals(2, state.uiLoginSources().size)
            val other = state.itemCatalogs().single { it.key == firstLease.sourceKey }
            other.open(other.rows(NativeItemPage.VAULT_V2).single())
            assertEquals(first.account.vaultUrl, state.bitwardenView?.account?.vaultUrl)
            assertFalse(firstLease.current())
            state.clearDetail()
            val stale = state.uiLoginSources().single { it.sourceKey == previous.sourceKey }
            val current = vault.getProviderConnections()
            vault.saveProviderConnections(current.copy(bitwarden = listOf(first, second.copy(
                snapshot = second.snapshot.copy(syncedAtEpochMillis = 2)))), vault.sessionGeneration, expected = current)
            state.openNativeLogin(stale, "same-id", fromPasswordList = true); settle(state)
            assertEquals(ProviderProblem.CONFLICT, state.problem)
            assertNull(state.bitwardenDetailId); assertFalse(stale.current())
            assertEquals(first.account.vaultUrl, state.bitwardenView?.account?.vaultUrl)
            state.hydrate()
            gate = CompletableDeferred(); entered = CompletableDeferred()
            state.searchConnectedVaults(); entered!!.await(); state.lock(); gate!!.complete(Unit)
            delay(50)
            assertTrue(state.searchResults.isEmpty()); assertNull(state.bitwardenView); assertFalse(state.searchVisible)
            state.hydrate()
            assertTrue(state.uiLoginSources().isEmpty()); assertTrue(state.sourceTiles().none { it.open })
        } finally { gate?.complete(Unit); state.lock(); vault.close() }
    }
}
