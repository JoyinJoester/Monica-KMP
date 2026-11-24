package com.monicapass.kmp.presentation

import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.send.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import org.junit.Test
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.nio.file.Files
import kotlin.test.*

class ProviderAccountSecurityStateTest {
    @Test fun lostPasswordResultRetainsColdBackupAndOnlySeparateMfaRecoveryReleasesItsGate() = runBlocking {
        fixture { f ->
            f.server.loseMutationResponse = true
            f.state.changeBitwardenAccountSecurity(OLD, BitwardenAccountSecurityAction.Password(NEW, NEW)); f.settle()
            assertEquals(ProviderProblem.UNCERTAIN, f.state.problem)
            val record = f.state.accountSecurityRecord!!
            val original = f.payloads.read(record.id)
            try {
                val restore = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
                try {
                    assertIs<VaultRestoreResult.Success>(restore.restoreEncryptedBackup(original, LOCAL))
                    val restored = restore.getProviderConnections()
                    assertTrue(restored.pendingBitwardenAccountSecurity.isEmpty())
                    assertEquals(null, restored.bitwarden.single().account.securityOperationId)
                    assertEquals(f.server.originalAccount.vaultKeyBase64, restored.bitwarden.single().account.vaultKeyBase64)
                    assertEquals("retained-secret", JvmBitwardenVaultService(f.server).restoreCached(restored.bitwarden.single().account, restored.bitwarden.single().snapshot).ciphers.single().values["password"])
                } finally { restore.close() }
                f.restart()
                val before = f.server.requests.size
                assertFailsWith<BitwardenVaultException> { f.backend.sync(f.state.bitwardenView!!.account) }
                assertEquals(before, f.server.requests.size)
                f.state.reauthenticateBitwarden(NEW); f.settle()
                assertTrue(f.state.writeFrozen); assertNotNull(f.state.accountSecurityRecord)
                f.server.requireMfa = true
                f.state.recoverBitwardenAccountSecurity(NEW); f.settle()
                assertNotNull(f.state.challenge); assertTrue(f.state.writeFrozen)
                f.state.submitTwoFactor("123456", 0); f.settle()
                assertNull(f.state.problem); assertFalse(f.state.writeFrozen)
                assertNull(f.state.accountSecurityRecord); assertNull(f.state.bitwardenView!!.account.securityOperationId)
                assertEquals(setOf("unrelated"), f.vault.getProviderConnections().pendingWrites)
                assertEquals(f.server.originalAccount.vaultKeyBase64, f.state.bitwardenView!!.account.vaultKeyBase64)
                assertEquals(1, f.server.mutations)
                assertContentEquals(original, f.payloads.read(record.id))
                assertTrue(f.state.accountSecurityExportAvailable)
            } finally { original.fill(0) }
            val stored = File(f.root, "vault.mkv").readBytes().decodeToString()
            assertFalse(stored.contains(OLD)); assertFalse(stored.contains(NEW)); assertFalse(stored.contains("alice@example.test"))
        }
    }
    @Test fun confirmedDeletionRetainsOriginalEncryptedCacheAndNoRemoteReadCanUseOldTokens() = runBlocking {
        fixture { f ->
            val snapshot = f.state.bitwardenView!!.snapshot
            f.state.changeBitwardenAccountSecurity(OLD, BitwardenAccountSecurityAction.Delete(f.server.originalAccount.email)); f.settle()
            assertNull(f.state.problem); assertTrue(f.state.bitwardenView!!.account.serverDeleted)
            assertEquals(snapshot, f.state.bitwardenView!!.snapshot)
            assertEquals("retained-secret", f.state.bitwardenView!!.ciphers.single().values["password"])
            assertFalse(f.state.accountSecurityRecoveryAvailable); assertTrue(f.state.accountSecurityExportAvailable)
            f.restart()
            val before = f.server.requests.size
            assertFailsWith<BitwardenVaultException> { f.backend.sync(f.server.originalAccount) }
            f.state.recoverBitwardenAccountSecurity(OLD); f.settle()
            assertEquals(before, f.server.requests.size); assertEquals(1, f.server.mutations)
            assertTrue(f.state.writeFrozen)
        }
    }
    @Test fun thirdServerEnvelopeRejectsRecoveryEvenWhenTheUserKeyIsUnchanged() = runBlocking {
        fixture { f ->
            f.server.loseMutationResponse = true
            f.state.changeBitwardenAccountSecurity(OLD, BitwardenAccountSecurityAction.Password(NEW, NEW)); f.settle()
            f.server.rewrapForThirdPassword()
            f.state.recoverBitwardenAccountSecurity(THIRD); f.settle()
            assertEquals(ProviderProblem.AUTHENTICATION, f.state.problem)
            assertTrue(f.state.writeFrozen); assertNotNull(f.state.accountSecurityRecord); assertEquals(1, f.server.mutations)
        }
    }
    private suspend fun fixture(block: suspend (Fixture) -> Unit) {
        val f = Fixture()
        try { f.start(); block(f) } finally { f.close() }
    }
    private class Fixture {
        val root = Files.createTempDirectory("monica-bw-account-state-").toFile()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val server = AccountFixtureServer()
        val payloads = JvmBackupPayloadStore(File(root, "payloads"))
        var vault = newVault()
        var backend = JvmBitwardenVaultService(server)
        var state = newState()
        private fun newVault() = SecureVaultService(JvmFileVaultStorage(File(root, "vault.mkv")), JvmVaultCrypto(defaultKdfIterations = 10_000))
        private fun newState() = ProviderWorkspaceState(vault, scope, UnavailableExchangeFileGateway, bitwarden = backend, backupPayloads = payloads)
        suspend fun start() {
            vault.create(LOCAL)
            vault.saveProviderConnections(ProviderConnections(bitwarden = listOf(SavedBitwardenConnection(server.originalAccount, server.snapshot())), pendingWrites = setOf("unrelated")), vault.sessionGeneration, expected = vault.getProviderConnections())
            state.hydrate(); state.show(); state.openBitwarden(state.connections.bitwarden.single()); settle()
            assertTrue(state.accountSecurityAvailable)
        }
        suspend fun restart() {
            state.lock(); vault.close(); vault = newVault()
            assertIs<VaultOpenResult.Success>(vault.unlock(LOCAL))
            backend = JvmBitwardenVaultService(server); state = newState()
            state.hydrate(); state.show(); state.openBitwarden(state.connections.bitwarden.single()); settle()
        }
        suspend fun settle() = withTimeout(15_000) { while (state.busy) delay(10) }
        fun close() {
            state.lock(); scope.cancel(); vault.close()
            val absolute = root.canonicalFile
            check(absolute == root.absoluteFile && absolute.parentFile == File(System.getProperty("java.io.tmpdir")).canonicalFile && absolute.name.startsWith("monica-bw-account-state-") && !Files.isSymbolicLink(root.toPath()))
            check(root.deleteRecursively())
        }
    }
    companion object {
        const val OLD = "remote-fixture-master"
        const val NEW = "New synthetic Horse! Zebra? 7289"
        const val THIRD = "Third synthetic Secret! Turtle? 982"
        const val LOCAL = "Local-account-recovery-synthetic!"
    }
}

internal class AccountFixtureServer : BitwardenHttpTransport {
    private val ciphers = AttachmentFixtureServer().apply { protect() }
    init { ciphers.remote = JsonObject(ciphers.remote + ("reprompt" to JsonPrimitive(0))) }
    val originalAccount = ciphers.account
    var verification = originalAccount.passwordVerification!!
    private var password = ProviderAccountSecurityStateTest.OLD
    private var stamp = "original-stamp"
    var loseMutationResponse = false
    var requireMfa = false
    var mutations = 0
    val requests = mutableListOf<String>()
    private fun response(value: JsonObject, status: Int = 200) = BitwardenHttpResponse(status, body = value.toString().encodeToByteArray())
    private fun profile() = buildJsonObject {
        put("id", originalAccount.accountId); put("email", originalAccount.email); put("key", verification.keyEnvelope)
        put("securityStamp", stamp); put("organizations", JsonArray(emptyList())); put("masterPasswordHint", JsonNull)
    }
    private fun sync() = buildJsonObject {
        put("profile", profile()); put("ciphers", JsonArray(listOf(ciphers.remote))); put("folders", JsonArray(emptyList()))
    }
    fun snapshot() = BitwardenVaultSnapshot(originalAccount.accountId, originalAccount.vaultUrl, originalAccount.email, sync().toString(), 1)
    fun rewrapForThirdPassword() {
        password = ProviderAccountSecurityStateTest.THIRD
        val master = JvmBitwardenCrypto.deriveMasterKeyPbkdf2(password, originalAccount.email, verification.iterations)
        val stretched = JvmBitwardenCrypto.stretchMasterKey(master)
        val user = JvmBitwardenCrypto.decodeKey(originalAccount.vaultKeyBase64)
        val raw = user.encKey + user.macKey
        try { verification = verification.copy(keyEnvelope = JvmBitwardenCrypto.encrypt(raw, stretched)); stamp = "third-stamp" }
        finally { master.fill(0); stretched.clear(); user.clear(); raw.fill(0) }
    }
    override suspend fun execute(request: BitwardenHttpRequest): BitwardenHttpResponse {
        val path = URI(request.url).path
        requests += "${request.method} $path"
        return when {
            path.endsWith("/accounts/prelogin") -> response(buildJsonObject { put("kdf", verification.kdf); put("kdfIterations", verification.iterations); put("kdfMemory", verification.memoryMb); put("kdfParallelism", verification.parallelism) })
            path.endsWith("/connect/token") -> {
                val body = request.body!!.decodeToString().split('&').associate { pair -> val parts = pair.split('=', limit = 2); URLDecoder.decode(parts[0], "UTF-8") to URLDecoder.decode(parts.getOrElse(1) { "" }, "UTF-8") }
                val master = JvmBitwardenCrypto.deriveMasterKeyPbkdf2(password, originalAccount.email, verification.iterations)
                val expected = try { JvmBitwardenCrypto.deriveMasterPasswordHash(master, password) } finally { master.fill(0) }
                when {
                    body["password"] != expected -> response(buildJsonObject { put("error", "invalid_grant") }, 400)
                    requireMfa && body["twoFactorToken"] != "123456" -> response(buildJsonObject { put("error", "invalid_grant"); put("twoFactorProviders", JsonArray(listOf(JsonPrimitive(0)))) }, 400)
                    else -> response(buildJsonObject { put("access_token", "fresh-token"); put("refresh_token", "fresh-refresh"); put("expires_in", 3600); put("Key", verification.keyEnvelope) })
                }
            }
            path.endsWith("/accounts/profile") -> response(profile())
            path.endsWith("/accounts/password") || path.endsWith("/accounts/kdf") -> {
                mutations++
                val body = Json.parseToJsonElement(request.body!!.decodeToString()).jsonObject
                val kdf = body["authenticationData"]!!.jsonObject["kdf"]!!.jsonObject
                verification = BitwardenPasswordVerification(kdf["kdfType"]!!.jsonPrimitive.int, kdf["iterations"]!!.jsonPrimitive.int,
                    kdf["memory"]!!.jsonPrimitive.intOrNull ?: 64, kdf["parallelism"]!!.jsonPrimitive.intOrNull ?: 4, body["key"]!!.jsonPrimitive.content)
                password = ProviderAccountSecurityStateTest.NEW; stamp = "changed-stamp"
                if (loseMutationResponse) throw java.io.IOException("Synthetic lost account response")
                BitwardenHttpResponse(200)
            }
            request.method == "DELETE" && path.endsWith("/accounts") -> { mutations++; BitwardenHttpResponse(200) }
            path.endsWith("/sync") -> response(sync())
            else -> ciphers.execute(request)
        }
    }
}
