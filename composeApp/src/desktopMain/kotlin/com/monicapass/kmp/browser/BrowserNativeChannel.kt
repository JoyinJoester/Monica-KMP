package com.monicapass.kmp.browser

import com.monicapass.kmp.platform.SecureSecretStore
import com.monicapass.kmp.platform.desktopSecureSecretStore
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*

internal object BrowserNativeProtocol {
    const val DESCRIPTOR_ALIAS = "monica-browser-native-v2/session"
    val json = Json { ignoreUnknownKeys = false; encodeDefaults = true; explicitNulls = false }
    fun objectFrom(bytes: ByteArray): JsonObject = json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)) as? JsonObject
        ?: throw IllegalArgumentException("Expected a native message object")
    fun string(value: JsonObject, key: String): String = (value[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
        ?: throw IllegalArgumentException("Expected a native string")
    fun version(value: JsonObject) = (value["version"] as? JsonPrimitive)?.let { !it.isString && it.intOrNull == 2 } == true

    fun requestId(request: JsonObject): String {
        require(request.keys == setOf("version", "id", "operation", "options") && version(request))
        return string(request, "id").also { require(it.matches(Regex("[A-Za-z0-9_-]{16,128}"))) }
    }
}

internal fun browserResult(id: String, payload: JsonObject? = null, error: String = "cancelled") = buildJsonObject {
    put("type", "result"); put("id", id); put("ok", payload != null)
    if (payload == null) put("error", error) else put("result", payload)
}

/** The locked tray only acknowledges cancellation. No vault or confirmation UI is constructed. */
internal fun lockedBrowserReply(message: JsonObject): JsonObject? {
    return when (BrowserNativeProtocol.string(message, "type")) {
        "request" -> {
            require(message.keys == setOf("type", "context", "request"))
            browserResult(BrowserNativeProtocol.requestId(message.getValue("request").jsonObject))
        }
        "cancel", "observe" -> null
        else -> error("Unknown native operation")
    }
}

@Serializable
internal class BrowserNativeDescriptor(val version: Int = 2, val port: Int, val token: String, val expiresAtMillis: Long) {
    override fun toString() = "BrowserNativeDescriptor(<protected>)"
}

/** One allowlisted extension/native connection in the current desktop user account.
 * The browser native-host launch contract and protected token form the peer boundary;
 * an arbitrary same-user native process is not independently attested by this channel. */
internal class BrowserNativePeer internal constructor(
    val id: String,
    val extensionOrigin: String,
    private val socket: Socket,
    private val onClosed: (BrowserNativePeer) -> Unit,
) : AutoCloseable {
    private val live = AtomicBoolean(true)
    private class Delivery(val bytes: ByteArray, val current: () -> Boolean, val completed: () -> Unit)
    private val outgoing = ArrayBlockingQueue<Delivery>(8)
    fun isCurrent() = live.get()
    /** Never block an engine's guarded publication callback on socket I/O. */
    fun send(message: JsonObject, current: () -> Boolean = { true }, completed: () -> Unit = {}): Boolean {
        val bytes = message.toString().encodeToByteArray()
        if (!live.get() || bytes.size !in 1..BrowserNativeFrames.MAX_BYTES || !outgoing.offer(Delivery(bytes, current, completed))) {
            bytes.fill(0); close(); return false
        }
        // Close may race offer: its writer will stop and drain every owned buffer.
        if (!live.get()) { drain(); return false }
        return true
    }
    internal fun writeLoop() {
        try {
            while (live.get()) {
                val delivery = outgoing.poll(250, TimeUnit.MILLISECONDS) ?: continue
                try { if (live.get() && delivery.current()) BrowserNativeFrames.write(socket.getOutputStream(), delivery.bytes) }
                finally { delivery.bytes.fill(0); delivery.completed() }
            }
        } catch (_: Exception) { close() }
        finally { close(); drain() }
    }
    override fun close() {
        if (!live.getAndSet(false)) return
        runCatching { socket.close() }
        drain()
        runCatching { onClosed(this) }
    }
    private fun drain() { while (true) { val delivery = outgoing.poll() ?: break; delivery.bytes.fill(0); runCatching(delivery.completed) } }
    override fun toString() = "BrowserNativePeer($id)"
}

/** Separate v2 framed channel. It never exposes the old credentials HTTP route. */
internal class BrowserNativeChannel(
    private val allowedOrigins: Set<String>,
    private val onMessage: (BrowserNativePeer, JsonObject) -> Unit,
    private val onDisconnected: (BrowserNativePeer) -> Unit,
    private val secrets: SecureSecretStore = desktopSecureSecretStore(),
    private val nowMillis: () -> Long = System::currentTimeMillis,
) : AutoCloseable {
    private val origins = allowedOrigins.toSet().also { require(it.isNotEmpty() && it.all { origin -> origin.matches(Regex("chrome-extension://[a-p]{32}/")) }) }
    private val started = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private val tokenBytes = ByteArray(32).also(SecureRandom()::nextBytes)
    private val token = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes)
    private val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
    private val sockets = ConcurrentHashMap.newKeySet<Socket>()
    private val peers = ConcurrentHashMap<String, BrowserNativePeer>()
    private val slots = Semaphore(4)
    private val workers = Executors.newFixedThreadPool(9) { runnable -> Thread(runnable, "monica-browser-native").apply { isDaemon = true } }
    private val refresh = Executors.newSingleThreadScheduledExecutor { runnable -> Thread(runnable, "monica-browser-descriptor").apply { isDaemon = true } }
    val port get() = server.localPort

    suspend fun start() {
        check(!closed.get() && started.compareAndSet(false, true)) { "Browser channel already started or closed" }
        try {
            publishDescriptor()
            workers.execute(::acceptLoop)
            refresh.scheduleWithFixedDelay({
                if (!closed.get()) runCatching { runBlocking { publishDescriptor() } }.onFailure { close() }
            }, 5, 5, TimeUnit.MINUTES)
        } catch (failure: Exception) { close(); throw failure }
    }
    private suspend fun publishDescriptor() {
        descriptorMutex.withLock {
            if (closed.get()) return@withLock
            val bytes = BrowserNativeProtocol.json.encodeToString(BrowserNativeDescriptor(port = port, token = token,
                expiresAtMillis = nowMillis() + 30 * 60_000)).encodeToByteArray()
            try { secrets.put(BrowserNativeProtocol.DESCRIPTOR_ALIAS, bytes) } finally { bytes.fill(0) }
        }
    }
    private fun acceptLoop() {
        try {
            while (!closed.get()) {
                val socket = server.accept()
                if (!slots.tryAcquire()) { socket.close(); continue }
                sockets.add(socket)
                workers.execute { readPeer(socket) }
            }
        } catch (_: Exception) { if (!closed.get()) close() }
    }
    private fun readPeer(socket: Socket) {
        var peer: BrowserNativePeer? = null
        try {
            socket.soTimeout = 3_000
            socket.tcpNoDelay = true
            val helloBytes = BrowserNativeFrames.read(socket.getInputStream(), 4096) ?: return
            val origin = try {
                val hello = BrowserNativeProtocol.objectFrom(helloBytes)
                require(hello.keys == setOf("version", "origin", "token") && BrowserNativeProtocol.version(hello))
                val origin = BrowserNativeProtocol.string(hello, "origin")
                val supplied = BrowserNativeProtocol.string(hello, "token").toByteArray(Charsets.US_ASCII)
                val expected = token.toByteArray(Charsets.US_ASCII)
                try { require(origin in origins && MessageDigest.isEqual(expected, supplied)) { "Native peer denied" } }
                finally { supplied.fill(0); expected.fill(0) }
                origin
            } finally { helloBytes.fill(0) }
            if (closed.get()) return
            peer = BrowserNativePeer(UUID.randomUUID().toString(), origin, socket) { disconnected ->
                peers.remove(disconnected.id); onDisconnected(disconnected)
            }
            peers[peer.id] = peer
            val owned = peer
            workers.execute(owned::writeLoop)
            if (!owned.send(buildJsonObject { put("type", "ready"); put("version", 2) })) return
            socket.soTimeout = 30_000
            while (!closed.get() && owned.isCurrent()) {
                val bytes = BrowserNativeFrames.read(socket.getInputStream()) ?: break
                try {
                    val message = BrowserNativeProtocol.objectFrom(bytes)
                    if (BrowserNativeProtocol.string(message, "type") == "ping") {
                        require(message.keys == setOf("type"))
                        if (!owned.send(buildJsonObject { put("type", "pong") })) break
                    } else onMessage(owned, message)
                } finally { bytes.fill(0) }
            }
        } catch (_: Exception) { /* Close the exact peer; never log native payloads or secret-bearing exceptions. */ }
        finally { peer?.close(); runCatching { socket.close() }; sockets.remove(socket); slots.release() }
    }
    /** Synchronous session revocation also applies to connections waiting for authentication. */
    fun disconnectAll() { peers.values.toList().forEach(BrowserNativePeer::close); sockets.toList().forEach { runCatching { it.close() } } }
    override fun close() {
        if (!closed.getAndSet(true)) {
            runCatching { server.close() }; disconnectAll(); refresh.shutdown(); tokenBytes.fill(0)
            // A replacement channel must not have its descriptor removed by a late close.
            runCatching { runBlocking { descriptorMutex.withLock { secrets.withSecret(BrowserNativeProtocol.DESCRIPTOR_ALIAS) { bytes ->
                if (bytes != null) {
                    val descriptor = runCatching { BrowserNativeProtocol.json.decodeFromString<BrowserNativeDescriptor>(bytes.decodeToString()) }.getOrNull()
                    if (descriptor?.token == token) secrets.delete(BrowserNativeProtocol.DESCRIPTOR_ALIAS)
                }
            } } } }
            workers.shutdown(); refresh.shutdownNow()
        }
    }
    private companion object { val descriptorMutex = Mutex() }
}
