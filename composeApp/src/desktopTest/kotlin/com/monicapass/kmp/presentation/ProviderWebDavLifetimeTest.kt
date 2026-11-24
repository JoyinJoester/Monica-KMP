package com.monicapass.kmp.presentation

import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.providers.webdav.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Test
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class ProviderWebDavLifetimeTest {
    @Test fun failedConnectionReleasesOnlyItsNewClient() = runTest {
        val client = Client { throw WebDavException(WebDavErrorKind.NETWORK, "Synthetic failure") }
        fixture(client) { state, vault ->
            state.connectWebDav("Synthetic", ACCOUNT); advanceUntilIdle()
            assertEquals(1, client.closes)
            assertEquals(ProviderProblem.FAILED, state.problem)
            assertTrue(vault.getProviderConnections().webDav.isEmpty())
        }
    }
    @Test fun successfulClientRemainsUsableUntilHomeAndRepeatedLockDoesNotRetainIt() = runTest {
        val client = Client { emptyList() }
        fixture(client) { state, _ ->
            state.connectWebDav("Synthetic", ACCOUNT); advanceUntilIdle()
            assertEquals(0, client.closes)
            assertEquals(ProviderPage.WEBDAV, state.page)
            state.home(); state.lock(); state.lock()
            assertEquals(1, client.closes)
        }
    }
    @Test fun lateConnectionAfterLockIsClosedAndCannotPersistOrReopenWorkspace() = runTest {
        val started = CompletableDeferred<Unit>(); val release = CompletableDeferred<Unit>()
        val client = Client { withContext(NonCancellable) { started.complete(Unit); release.await(); emptyList() } }
        fixture(client) { state, vault ->
            state.connectWebDav("Synthetic", ACCOUNT); runCurrent()
            assertTrue(started.isCompleted)
            state.lock(); release.complete(Unit); advanceUntilIdle()
            assertEquals(1, client.closes)
            assertTrue(vault.getProviderConnections().webDav.isEmpty())
            assertEquals(ProviderPage.CONNECTIONS, state.page)
        }
    }
    private suspend fun TestScope.fixture(client: Client, block: suspend (ProviderWorkspaceState, SecureVaultService) -> Unit) {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        try {
            vault.create("Synthetic lifetime master")
            val state = ProviderWorkspaceState(vault, this, UnavailableExchangeFileGateway, webDavFactory = { client })
            state.hydrate(); block(state, vault); state.lock()
        } finally { vault.close() }
    }
    private class Client(private val listing: suspend () -> List<WebDavEntry>) : WebDavClient {
        var closes = 0
        override fun close() { closes++ }
        override suspend fun list(directory: WebDavPath) = listing()
        override suspend fun read(file: WebDavPath, maxBytes: Int): WebDavRead = error("Unexpected read")
        override suspend fun createDirectory(directory: WebDavPath) = Unit
        override suspend fun create(file: WebDavPath, bytes: ByteArray): WebDavWriteResult = error("Unexpected create")
        override suspend fun replace(file: WebDavPath, bytes: ByteArray, expected: WebDavRevision): WebDavWriteResult = error("Unexpected replace")
        override suspend fun remove(file: WebDavPath, expected: WebDavRevision): WebDavWriteResult = error("Unexpected remove")
        override suspend fun move(source: WebDavPath, destination: WebDavPath, expected: WebDavRevision): WebDavWriteResult = error("Unexpected move")
    }
    companion object { val ACCOUNT = WebDavAccount("https://synthetic.invalid", "u", "p") }
}
