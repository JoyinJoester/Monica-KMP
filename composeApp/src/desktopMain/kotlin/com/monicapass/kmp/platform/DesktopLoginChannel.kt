package com.monicapass.kmp.platform

import androidx.compose.runtime.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.domain.AgentReadPolicy
import com.sun.jna.Platform
import com.sun.jna.platform.win32.Crypt32Util
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.io.*
import java.net.*
import java.nio.file.*
import java.nio.file.attribute.PosixFilePermissions
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread

/** The packaged Compose runtime does not install kotlinx-coroutines-swing's Main dispatcher. */
internal object DesktopCliUiDispatcher : CoroutineDispatcher() {
    override fun isDispatchNeeded(context: kotlin.coroutines.CoroutineContext) = !java.awt.EventQueue.isDispatchThread()
    override fun dispatch(context: kotlin.coroutines.CoroutineContext, block: Runnable) = java.awt.EventQueue.invokeLater(block)
}

internal val LocalLoginBridge = staticCompositionLocalOf<DesktopLoginBridge?> { null }
internal class DesktopLoginBridge(val directory: File, val state: () -> VaultAppState?, val raise: () -> Unit,
    preferences: DesktopWorkspacePreferences? = null, val setup: AgentClientSetup? = null) : AutoCloseable {
    val agents = DesktopAgentConnections(this, preferences)
    var grant by mutableStateOf<DesktopLoginGrant?>(null)
        private set
    fun choices() = state()?.let { DesktopLoginSources.available(it,raise) }.orEmpty()
    var updatingRules by mutableStateOf(false)
        private set
    fun readChoices() = if (updatingRules) emptyList() else choices().filter {
        state()?.agentReadPolicy?.permitsSource(it.sourceId) == true
    }
    fun scoped(sources: List<DesktopLoginLibrary>, review: Boolean = false): DesktopLoginLibrary {
        val app = checkNotNull(state())
        val policy = app.agentReadPolicy
        check(!updatingRules && app.isUnlocked && sources.all { it.current() })
        return DesktopLoginLibrary.scoped(sources, policy, review) {
            val current = app.agentReadPolicy
            !updatingRules && state() === app && app.isUnlocked &&
                (current === policy || current.copy(pairingScope = policy.pairingScope) == policy)
        }
    }
    suspend fun saveRules(expected: AgentReadPolicy, next: AgentReadPolicy) {
        val app = checkNotNull(state())
        check(!updatingRules && !agents.pairings.updating && app.isUnlocked && app.agentReadPolicy == expected)
        updatingRules = true
        try {
            agents.cancelPending()
            agents.revokeReads()
            if (grant?.manage == false) revokeManual()
            if (expected.pairingScope != null) agents.pairings.update { emptyList() }
            app.saveAgentReadPolicy(expected, next.copy(pairingScope = null))
            agents.pairings.reset()
        } finally { updatingRules = false }
    }
    fun enable(source: DesktopLoginLibrary, manage: Boolean, minutes: Int = if (manage) 10 else 5, titlePrefix: String? = null) {
        enable(listOf(source), manage, minutes, titlePrefix)
    }
    fun enable(sources: List<DesktopLoginLibrary>, manage: Boolean, minutes: Int, titlePrefix: String?) {
        require(minutes == 10 || (!manage && minutes in listOf(1, 5)))
        if (titlePrefix != null) require(!manage && isValidTitlePrefix(titlePrefix))
        if (!manage) check(state()?.agentReadPolicy?.allows(com.monicapass.kmp.domain.AgentOperation.SEARCH) == true)
        val target = if (manage) sources.single() else scoped(sources)
        check(target.current())
        revokeManual()
        grant = DesktopLoginGrant(directory, target, manage, lifetimeNanos = minutes * 60_000_000_000L,
            titlePrefix = titlePrefix, approvedSources = sources).also { it.start() }
    }
    fun revokeManual() { grant?.close(); grant = null }
    override fun close() { revokeManual(); agents.close() }
}

/** Binary frames on IPv4 loopback. Each direction authenticates both fresh nonces and its payload.
 * The client authenticates the server before sending even a search term. The optional request endpoint has no intrinsic vault permissions. */
internal class DesktopLoginGrant(private val directory: File, val source: DesktopLoginLibrary, val manage: Boolean,
    private val nanoTime: () -> Long = System::nanoTime,
    private val lifetimeNanos: Long = 600_000_000_000L,
    maxRequests: Int = 128, fileName: String? = null, val titlePrefix: String? = null,
    val approvedSources: List<DesktopLoginLibrary> = listOf(source),
    handler: (suspend (JsonObject) -> JsonObject)? = null) : AutoCloseable {
    private val deadline = nanoTime() + lifetimeNanos
    private val closed = AtomicBoolean(false)
    private val request = handler ?: source.newSession(manage, titlePrefix, ::live)
    private var created = false
    private val random = SecureRandom()
    private val key = ByteArray(32).also(random::nextBytes)
    private val server = ServerSocket(0,4,InetAddress.getByName("127.0.0.1"))
    @Volatile private var peer: Socket? = null
    @Volatile private var remaining = maxRequests
    fun remainingRequests(): Int = if (live()) remaining else 0
    val file = File(directory, fileName ?: ("desktop-session-" + UUID.randomUUID() + ".json"))
    fun live() = !closed.get() && nanoTime() - deadline < 0
    fun remainingSeconds(): Long = if (closed.get()) 0 else
        ((deadline - nanoTime()).coerceAtLeast(0) + 999_999_999L) / 1_000_000_000L
    fun start() {
        try {
            Files.createDirectories(directory.toPath())
            val wire = buildJsonObject {
                put("version",1); put("port",server.localPort); put("key",key.joinToString("") { "%02x".format(it) })
            }.toString().encodeToByteArray()
            try {
                if (Platform.isWindows()) {
                    val sealed = Crypt32Util.cryptProtectData(wire)
                    try { Files.write(file.toPath(),sealed,StandardOpenOption.CREATE_NEW); created = true } finally { sealed.fill(0) }
                } else {
                    Files.createFile(file.toPath(),PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")))
                    created = true
                    Files.write(file.toPath(),wire,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)
                }
            } finally { wire.fill(0) }
            server.soTimeout = 1000
            thread(isDaemon = true, name = "monica-desktop-cli") {
                try {
                    while (live() && remaining > 0) {
                        val s = try { server.accept() } catch (_: SocketTimeoutException) { continue }
                        s.use {
                            peer = s
                            try { if (live()) handle(s) } catch (_: Exception) { /* No payload or exception logging. */ }
                            finally { peer = null }
                        }
                    }
                } catch (_: IOException) { /* revoked */ } finally { close() }
            }
        } catch (failure: Exception) { close(); throw failure }
    }
    private fun sign(label: String, nonces: ByteArray, bytes: ByteArray = byteArrayOf()) =
        Mac.getInstance("HmacSHA256").run {
            init(SecretKeySpec(key,"HmacSHA256")); update(label.encodeToByteArray()); update(nonces); doFinal(bytes)
        }
    private fun handle(socket: Socket) {
        socket.soTimeout = 3000
        val input = DataInputStream(socket.getInputStream()); val output = DataOutputStream(socket.getOutputStream())
        val n = ByteArray(64); input.readFully(n,0,32)
        ByteArray(32).also { random.nextBytes(it); it.copyInto(n,32) }
        output.write(n,32,32); output.write(sign("server",n)); output.flush()
        val bytes = ByteArray(input.readInt().also { require(it in 1..4096) }); input.readFully(bytes)
        val proof = ByteArray(32); input.readFully(proof)
        require(MessageDigest.isEqual(proof,sign("request",n,bytes)) && live())
        remaining--
        val response = try {
            val req = Json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)).jsonObject
            val value = runBlocking(DesktopCliUiDispatcher) {
                withTimeout(if (req["op"] == JsonPrimitive("interactive")) 130_000L else 30_000L) { request(req) }
            }
            buildJsonObject { put("ok",true); put("data",value) }
        } catch (e: Exception) {
            buildJsonObject { put("ok",false); put("error",when (e) { is AgentRequestFailure -> e.code; is DesktopWriteUnconfirmed -> "unconfirmed"; is SecurityException -> "denied"; is IllegalArgumentException -> "invalid"; else -> "stale" }) }
        }
        val payload = response.toString().encodeToByteArray()
        check(live() && payload.size <= 65536)
        try { output.writeInt(payload.size); output.write(payload); output.write(sign("reply",n,payload)); output.flush() } finally { payload.fill(0) }
    }
    override fun close() {
        if (closed.compareAndSet(false,true)) {
            runCatching { server.close() }; runCatching { peer?.close() }; key.fill(0)
            if (created) runCatching { Files.deleteIfExists(file.toPath()) }
        }
    }
}
