package com.monicapass.kmp.providers.cloud

import java.net.Socket
import java.net.URI
import java.security.MessageDigest
import java.util.Base64
import kotlinx.coroutines.*
import org.junit.Test
import kotlin.test.*

class DesktopOAuthCallbackTest {
    @Test fun pkceS256MatchesVerifierAndEveryAttemptHasIndependentState() {
        DesktopOAuthCallback(1000).use { first -> DesktopOAuthCallback(1000).use { second ->
            assertEquals("127.0.0.1", first.redirectUri.host)
            assertEquals("/oauth/callback", first.redirectUri.path)
            assertNotEquals(first.state, second.state); assertNotEquals(first.verifier, second.verifier)
            assertEquals(43, first.state.length); assertTrue(first.verifier.length in 43..128)
            assertEquals(Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(first.verifier.toByteArray())), first.challenge)
            assertFalse(first.toString().contains(first.state)); assertFalse(first.toString().contains(first.verifier))
        } }
    }

    @Test fun invalidStateHostPathMethodDuplicateAndAmbiguousParametersDoNotConsumeTheAttempt(): Unit = runBlocking {
        val callback = DesktopOAuthCallback(10_000)
        val result = async(Dispatchers.IO) { callback.awaitCode() }
        try {
            val uri = callback.redirectUri; val valid = "?state=${callback.state}&code=synthetic-code"
            assertEquals(400, sendCallback(uri, "?state=wrong&code=wrong"))
            assertEquals(400, sendCallback(uri, valid, host = "localhost:${uri.port}"))
            assertEquals(400, sendCallback(uri, valid, path = "/wrong"))
            assertEquals(400, sendCallback(uri, valid, method = "POST"))
            assertEquals(400, sendCallback(uri, valid + "&code=second"))
            assertEquals(400, sendCallback(uri, valid + "&state=${callback.state}"))
            assertEquals(400, sendCallback(uri, valid + "&error=access_denied"))
            assertEquals(400, sendCallback(uri, "?state=${callback.state}&code="))
            assertEquals(400, sendCallback(uri, "?state=${callback.state}&code=bad%0d%0aCode"))
            assertFalse(result.isCompleted)
            assertEquals(204, sendCallback(uri, valid))
            assertEquals("synthetic-code", result.await())
            assertFailsWith<java.net.ConnectException> { Socket(uri.host, uri.port).close() }
        } finally { callback.close(); result.cancelAndJoin() }
    }

    @Test fun timeoutClosesSocketAndRejectsLateCode(): Unit = runBlocking {
        val callback = DesktopOAuthCallback(60)
        val port = callback.redirectUri.port
        assertEquals(CloudAuthFailure.TIMEOUT, assertFailsWith<CloudAuthException> { callback.awaitCode() }.failure)
        assertFailsWith<java.net.ConnectException> { Socket("127.0.0.1", port).close() }
    }

    @Test fun cancellationClosesOwnedSocketAndDenialDoesNotReturnCode(): Unit = runBlocking {
        val callback = DesktopOAuthCallback(5000)
        val entered = CompletableDeferred<Unit>()
        val result = async(Dispatchers.IO) { entered.complete(Unit); callback.awaitCode() }
        entered.await(); delay(20); result.cancelAndJoin()
        assertFailsWith<java.net.ConnectException> { Socket(callback.redirectUri.host, callback.redirectUri.port).close() }
        val denied = DesktopOAuthCallback(5000)
        val denial = async(Dispatchers.IO) { runCatching { denied.awaitCode() } }
        assertEquals(204, sendCallback(denied.redirectUri, "?state=${denied.state}&error=access_denied&error_description=synthetic-secret"))
        val error = denial.await().exceptionOrNull() as CloudAuthException
        assertEquals(CloudAuthFailure.DENIED, error.failure); assertFalse(error.toString().contains("synthetic-secret"))
    }

    @Test fun oversizedAndPartialHeadersAreBoundedAndValidCallbackStillWorks(): Unit = runBlocking {
        val callback = DesktopOAuthCallback(5000)
        val result = async(Dispatchers.IO) { callback.awaitCode() }
        try {
            withContext(Dispatchers.IO) {
                Socket(callback.redirectUri.host, callback.redirectUri.port).use { socket ->
                    socket.soTimeout = 2000
                    socket.getOutputStream().write("GET /oauth/callback?${"x".repeat(17000)} HTTP/1.1\r\nHost: ${callback.redirectUri.rawAuthority}\r\n\r\n".toByteArray())
                    assertTrue(socket.getInputStream().bufferedReader().readLine().contains("400"))
                }
                Socket(callback.redirectUri.host, callback.redirectUri.port).use { socket ->
                    socket.soTimeout = 2000
                    socket.getOutputStream().write("GET /oauth/callback HTTP/1.1\r\n".toByteArray())
                    assertTrue(socket.getInputStream().bufferedReader().readLine().contains("400"))
                }
            }
            assertEquals(204, sendCallback(callback.redirectUri, "?state=${callback.state}&code=synthetic"))
            assertEquals("synthetic", result.await())
        } finally { callback.close(); result.cancelAndJoin() }
    }
}

internal suspend fun sendCallback(uri: URI, query: String, host: String = uri.rawAuthority,
    path: String = uri.path, method: String = "GET"): Int = withContext(Dispatchers.IO) {
    Socket(uri.host, uri.port).use { socket ->
        socket.soTimeout = 5000
        socket.getOutputStream().write("$method $path$query HTTP/1.1\r\nHost: $host\r\n\r\n".toByteArray())
        val text = socket.getInputStream().bufferedReader().readText()
        assertFalse(text.contains("synthetic-code")); assertFalse(text.contains("access_denied"))
        assertTrue(text.contains("Cache-Control: no-store"))
        text.substringBefore("\r\n").split(' ')[1].toInt()
    }
}
