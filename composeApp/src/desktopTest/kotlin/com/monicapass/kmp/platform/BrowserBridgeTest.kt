package com.monicapass.kmp.platform

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.MemoryVaultStorage
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.runBlocking
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BrowserBridgeTest {
    @Test
    fun requestGateRequiresTokenAllowedOriginAndUnlockedVault() {
        val gate = BrowserRequestGate("session-token", setOf("chrome-extension://trusted"))

        assertEquals(BrowserAuthorization.INVALID_TOKEN, gate.authorize(null, null, true))
        assertEquals(
            BrowserAuthorization.ORIGIN_NOT_ALLOWED,
            gate.authorize("Bearer session-token", "https://example.com", true),
        )
        assertEquals(
            BrowserAuthorization.VAULT_LOCKED,
            gate.authorize("Bearer session-token", "chrome-extension://trusted", false),
        )
        assertEquals(
            BrowserAuthorization.AUTHORIZED,
            gate.authorize("Bearer session-token", "chrome-extension://trusted", true),
        )
    }

    @Test fun hostOnlyCandidatesRespectImportedUrlRules() {
        fun candidates(mode: Int, url: String): Int {
            val json = """{"items":[{"type":1,"name":"sample","login":{"uris":[{"uri":"https://example.test/login","match":$mode}]}}]}"""
            val rows = com.monicapass.kmp.exchange.BitwardenJsonCodec.decode(json.encodeToByteArray(), 1, 1).data.entries
            return findBrowserCredentialCandidates(rows, url).size
        }
        assertEquals(1, candidates(1, "https://example.test"))
        assertEquals(0, candidates(1, "https://www.example.test"))
        for (mode in 2..5) assertEquals(0, candidates(mode, "https://example.test/other"))
    }

    @Test
    fun credentialMatchingUsesDomainBoundaries() {
        val entries = listOf(
            VaultEntry("1", "Example", "user", "secret", "https://example.com/login"),
            VaultEntry("2", "Unrelated", "other", "other-secret", "https://evil-example.com"),
        )

        assertEquals(
            listOf("1"),
            findBrowserCredentialCandidates(entries, "https://accounts.example.com/sign-in").map { it.id },
        )
        assertTrue(findBrowserCredentialCandidates(entries, "https://example.com.attacker.test").isEmpty())
        assertTrue(findBrowserCredentialCandidates(entries, "not a url").isEmpty())
    }

    @Test
    fun localBridgeRejectsLockedAndInvalidSessionsThenReturnsMatchedCredentials() = runBlocking {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        vault.create("master-password")
        vault.upsert(VaultEntry("1", "Example", "user", "secret", "https://example.com"))
        vault.lock()
        val bridge = DesktopBrowserBridge(vault)
        bridge.start()
        try {
            val client = HttpClient.newHttpClient()
            assertEquals(401, client.send(request(bridge, "wrong-token"), HttpResponse.BodyHandlers.ofString()).statusCode())
            assertEquals(423, client.send(request(bridge, bridge.sessionToken), HttpResponse.BodyHandlers.ofString()).statusCode())

            vault.unlock("master-password")
            val response = client.send(request(bridge, bridge.sessionToken), HttpResponse.BodyHandlers.ofString())
            assertEquals(200, response.statusCode())
            assertTrue(response.body().contains("Example"))
            assertTrue(response.body().contains("secret"))
        } finally {
            bridge.close()
            vault.close()
        }
    }

    private fun request(bridge: DesktopBrowserBridge, token: String): HttpRequest {
        val target = URLEncoder.encode("https://accounts.example.com/login", StandardCharsets.UTF_8)
        return HttpRequest.newBuilder(URI("http://127.0.0.1:${bridge.port}/v1/credentials?url=$target"))
            .header("Authorization", "Bearer $token")
            .GET()
            .build()
    }
}
