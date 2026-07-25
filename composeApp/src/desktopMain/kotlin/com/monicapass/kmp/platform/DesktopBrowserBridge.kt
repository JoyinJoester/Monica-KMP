package com.monicapass.kmp.platform

import com.monicapass.kmp.vault.SecureVaultService
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.ExecutorService
import java.util.concurrent.ThreadFactory

class DesktopBrowserBridge(
    private val vault: SecureVaultService,
    allowedOrigins: Set<String> = NativeMessagingOrigins.ALLOWED,
    private val bindPort: Int = 0,
    private val descriptorStore: SecureSecretStore = WindowsDpapiSecretStore(),
    private val nowEpochMillis: () -> Long = System::currentTimeMillis,
) : AutoCloseable {
    private val token = newSessionToken()
    private val origins = allowedOrigins.map(String::trim).filter(String::isNotBlank).toSet()
    private val gate = BrowserRequestGate(token, origins)
    private val executor: ExecutorService = Executors.newFixedThreadPool(2, DaemonThreadFactory)
    private val server = HttpServer.create(
        InetSocketAddress(InetAddress.getByName("127.0.0.1"), bindPort),
        0,
    )

    init {
        check(server.address.address.isLoopbackAddress) { "Browser bridge must bind to loopback" }
        server.createContext("/v1/status", ::handleStatus)
        server.createContext("/v1/credentials", ::handleCredentials)
        server.executor = executor
    }

    val port: Int get() = server.address.port
    val sessionToken: String get() = token

    fun start() {
        server.start()
        runCatching {
            val descriptor = DesktopBridgeDescriptor(
                port = port,
                token = token,
                expiresAtEpochMillis = nowEpochMillis() + DESCRIPTOR_LIFETIME_MILLIS,
            )
            val encoded = NativeMessagingJson.instance.encodeToString(
                DesktopBridgeDescriptor.serializer(),
                descriptor,
            ).encodeToByteArray()
            try {
                runBlocking { descriptorStore.put(DESCRIPTOR_ALIAS, encoded) }
            } finally {
                encoded.fill(0)
            }
        }.onFailure { failure ->
            // Keep the UI usable, but make a broken browser pairing observable to Windows diagnostics/log capture.
            System.err.println("Monica desktop bridge descriptor publish failed: ${failure::class.qualifiedName}: ${failure.message}")
        }
    }

    override fun close() {
        runCatching { runBlocking { descriptorStore.delete(DESCRIPTOR_ALIAS) } }
        server.stop(0)
        executor.shutdownNow()
    }

    private fun handleStatus(exchange: HttpExchange) {
        if (exchange.requestMethod != "GET") {
            respond(exchange, 405, "method_not_allowed")
            return
        }
        when (gate.authorize(exchange.requestHeaders.getFirst("Authorization"), origin(exchange), vault.isUnlocked)) {
            BrowserAuthorization.AUTHORIZED -> respond(exchange, 200, "{\"unlocked\":true}")
            BrowserAuthorization.INVALID_TOKEN -> respond(exchange, 401, "unauthorized")
            BrowserAuthorization.ORIGIN_NOT_ALLOWED -> respond(exchange, 403, "origin_not_allowed")
            BrowserAuthorization.VAULT_LOCKED -> respond(exchange, 423, "vault_locked")
        }
    }

    private fun handleCredentials(exchange: HttpExchange) {
        if (exchange.requestMethod != "GET") {
            respond(exchange, 405, "method_not_allowed")
            return
        }
        when (gate.authorize(exchange.requestHeaders.getFirst("Authorization"), origin(exchange), vault.isUnlocked)) {
            BrowserAuthorization.INVALID_TOKEN -> respond(exchange, 401, "unauthorized")
            BrowserAuthorization.ORIGIN_NOT_ALLOWED -> respond(exchange, 403, "origin_not_allowed")
            BrowserAuthorization.VAULT_LOCKED -> respond(exchange, 423, "vault_locked")
            BrowserAuthorization.AUTHORIZED -> {
                val targetUrl = query(exchange.requestURI, "url")
                if (targetUrl.isNullOrBlank() || targetUrl.length > MAX_URL_LENGTH) {
                    respond(exchange, 400, "invalid_url")
                    return
                }
                val candidates = runBlocking {
                    findBrowserCredentialCandidates(vault.getAll(), targetUrl)
                }
                respond(exchange, 200, Json.encodeToString(BrowserCredentialResponse(candidates)))
            }
        }
    }

    private fun respond(exchange: HttpExchange, status: Int, body: String) {
        val bytes = body.encodeToByteArray()
        exchange.responseHeaders.set("Content-Type", "application/json; charset=utf-8")
        exchange.responseHeaders.set("Cache-Control", "no-store")
        origin(exchange)?.takeIf(origins::contains)?.let {
            exchange.responseHeaders.set("Access-Control-Allow-Origin", it)
        }
        try {
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        } finally {
            exchange.close()
        }
    }

    private fun origin(exchange: HttpExchange): String? = exchange.requestHeaders.getFirst("Origin")?.trim()

    private fun query(uri: URI, key: String): String? = uri.rawQuery
        ?.split('&')
        ?.asSequence()
        ?.mapNotNull { part ->
            val separator = part.indexOf('=')
            if (separator < 0) null else part.substring(0, separator) to part.substring(separator + 1)
        }
        ?.firstOrNull { it.first == key }
        ?.second
        ?.let { URLDecoder.decode(it, StandardCharsets.UTF_8) }

    private companion object {
        const val MAX_URL_LENGTH = 2_048
        const val DESCRIPTOR_ALIAS = "monica.browser.bridge.v1"
        const val DESCRIPTOR_LIFETIME_MILLIS = 24L * 60 * 60 * 1_000

        fun newSessionToken(): String = ByteArray(32).also(SecureRandom()::nextBytes).let {
            Base64.getUrlEncoder().withoutPadding().encodeToString(it)
        }
    }

    @Serializable
    private data class BrowserCredentialResponse(
        val credentials: List<BrowserCredentialCandidate>,
    )

    private object DaemonThreadFactory : ThreadFactory {
        override fun newThread(runnable: Runnable): Thread = Thread(runnable, "monica-browser-bridge").apply {
            isDaemon = true
        }
    }
}
