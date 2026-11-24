package com.monicapass.kmp.providers.cloud

import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** One attempt owns one IPv4 loopback socket. No listener survives success/cancel/timeout. */
internal class DesktopOAuthCallback(private val timeoutMillis: Long) : AutoCloseable {
    private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
    val redirectUri: URI = URI("http://127.0.0.1:${server.localPort}/oauth/callback")
    val state: String = randomUrlSecret()
    val verifier: String = randomUrlSecret(64)
    val challenge: String = Base64.getUrlEncoder().withoutPadding().encodeToString(
        MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    init { require(timeoutMillis in 1..300_000); server.soTimeout = 250 }

    suspend fun awaitCode(): String = withContext(Dispatchers.IO) {
        val deadline = System.nanoTime() + timeoutMillis * 1_000_000
        try {
            while (true) {
                currentCoroutineContext().ensureActive()
                if (System.nanoTime() >= deadline) throw CloudAuthException(CloudAuthFailure.TIMEOUT)
                server.soTimeout = minOf(250L, ((deadline - System.nanoTime()) / 1_000_000).coerceAtLeast(1)).toInt()
                val socket = try { server.accept() } catch (_: SocketTimeoutException) { continue }
                val accepted = socket.use {
                    it.soTimeout = minOf(1000L, ((deadline - System.nanoTime()) / 1_000_000).coerceAtLeast(1)).toInt()
                    val parameters = try { request(it) } catch (_: Exception) { null }
                    currentCoroutineContext().ensureActive()
                    if (System.nanoTime() >= deadline) throw CloudAuthException(CloudAuthFailure.TIMEOUT)
                    if (parameters == null || !sameState(parameters["state"].orEmpty())) {
                        reply(it, 400)
                        return@use null
                    }
                    val code = parameters["code"]
                    val error = parameters["error"]
                    if ((code == null) == (error == null) || code != null && (code.isBlank() || code.length > 4096 || code.any { c -> c <= ' ' || c == '\u007f' })) {
                        reply(it, 400)
                        return@use null
                    }
                    reply(it, 204)
                    if (error != null) throw CloudAuthException(CloudAuthFailure.DENIED)
                    code!!
                }
                if (accepted != null) return@withContext accepted
            }
            @Suppress("UNREACHABLE_CODE") error("unreachable")
        } finally { close() }
    }

    private fun request(socket: Socket): Map<String, String>? {
        val input = socket.getInputStream()
        val bytes = ByteArrayOutputStream()
        var matched = 0
        val end = byteArrayOf(13, 10, 13, 10)
        while (matched < 4) {
            val next = input.read()
            if (next < 0 || bytes.size() >= 16_384 || next > 127) return null
            bytes.write(next)
            matched = if (next == end[matched].toInt()) matched + 1 else if (next == 13) 1 else 0
        }
        val lines = bytes.toString(Charsets.US_ASCII.name()).split("\r\n")
        val first = lines.first().split(' ')
        if (first.size != 3 || first[0] != "GET" || first[2] !in setOf("HTTP/1.0", "HTTP/1.1")) return null
        if (lines.size > 34) return null
        val headers = lines.drop(1).filter(String::isNotEmpty).map {
            val colon = it.indexOf(':')
            if (colon <= 0) return null
            it.substring(0, colon).lowercase() to it.substring(colon + 1).trim()
        }
        if (headers.count { it.first == "host" } != 1 || headers.single { it.first == "host" }.second != redirectUri.rawAuthority) return null
        if (headers.any { it.first == "content-length" && it.second != "0" || it.first == "transfer-encoding" }) return null
        val target = URI(first[1])
        if (target.isAbsolute || target.rawAuthority != null || target.rawPath != redirectUri.rawPath || target.rawFragment != null) return null
        val query = target.rawQuery ?: return null
        val fields = query.split('&')
        if (fields.size > 16) return null
        val parameters = linkedMapOf<String, String>()
        for (field in fields) {
            val parts = field.split('=', limit = 2)
            if (parts.size != 2) return null
            val name = URLDecoder.decode(parts[0], Charsets.UTF_8.name())
            val value = URLDecoder.decode(parts[1], Charsets.UTF_8.name())
            if (name.isBlank() || parameters.containsKey(name)) return null
            parameters[name] = value
        }
        return parameters
    }

    private fun sameState(value: String): Boolean = value.length == state.length && MessageDigest.isEqual(
        state.toByteArray(Charsets.US_ASCII), value.toByteArray(Charsets.UTF_8))

    private fun reply(socket: Socket, status: Int) {
        // No code/token, provider HTML or error details are reflected into the browser.
        runCatching { socket.getOutputStream().write(("HTTP/1.1 $status ${if (status == 204) "No Content" else "Bad Request"}\r\n" +
            "Content-Length: 0\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nConnection: close\r\n\r\n").toByteArray(Charsets.US_ASCII)) }
    }

    override fun close() { runCatching { server.close() } }
    override fun toString() = "DesktopOAuthCallback(<redacted>)"
}

internal fun randomUrlSecret(bytes: Int = 32): String {
    val value = ByteArray(bytes).also { SecureRandom().nextBytes(it) }
    return try { Base64.getUrlEncoder().withoutPadding().encodeToString(value) } finally { value.fill(0) }
}
