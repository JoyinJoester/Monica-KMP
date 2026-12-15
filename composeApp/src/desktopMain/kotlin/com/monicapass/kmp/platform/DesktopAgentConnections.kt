package com.monicapass.kmp.platform

import androidx.compose.runtime.*
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import java.time.LocalTime
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.*

/** UI dispatcher only. An unlocked endpoint accepts requests but has no independent vault access. */
internal class DesktopAgentConnections(
    private val bridge: DesktopLoginBridge,
    private val preferences: DesktopWorkspacePreferences?,
) : AutoCloseable {
    val file = File(bridge.directory, "mcp-on-demand.json")
    private var owner: FileChannel? = null
    private var endpoint by mutableStateOf<DesktopLoginGrant?>(null)
    val enabled get() = endpoint != null
    var failed by mutableStateOf(false)
        private set
    var pending by mutableStateOf<Prompt?>(null)
        private set
    private val leases = mutableStateMapOf<UUID, Lease>()
    val active get() = leases.values.toList()
    private val events = mutableStateListOf<Event>()
    val recent: List<Event> get() = events

    enum class Action { SEARCH, OPEN, NAMES, REVOKE }
    data class Event(val time: LocalTime, val client: String, val action: Action, val success: Boolean, val declined: Boolean = false)
    class Prompt(val client: UUID, val sources: List<DesktopLoginLibrary>, val namesOnly: Boolean) {
        val answer = CompletableDeferred<Decision?>()
        fun decline() { answer.completeExceptionally(Declined()) }
    }
    sealed interface Decision {
        class Login(val sources: List<DesktopLoginLibrary>, val minutes: Int, val prefix: String?) : Decision {
            constructor(source: DesktopLoginLibrary, minutes: Int, prefix: String?) : this(listOf(source), minutes, prefix)
        }
        class Names(val environment: AgentEnvironment) : Decision
    }
    inner class Lease(val client: UUID, val scope: Decision.Login) {
        private val until = System.nanoTime() + scope.minutes * 60_000_000_000L
        val seconds get() = ((until - System.nanoTime()).coerceAtLeast(0) + 999_999_999L) / 1_000_000_000L
        var remaining by mutableIntStateOf(128)
            private set
        private val library = bridge.scoped(scope.sources)
        fun live() = leases[client] === this && seconds > 0 && library.current() && endpoint?.live() == true
        private val request = library.newSession(false, scope.prefix, ::live)
        suspend fun call(input: JsonObject): JsonObject {
            check(live() && remaining > 0)
            remaining--
            return try { request(input) } finally { if (remaining == 0 && leases[client] === this) leases.remove(client) }
        }
    }

    fun restore() { if (preferences?.agentRequestsEnabled() == true) setEnabled(true) }
    fun setEnabled(value: Boolean) {
        failed = false
        if (!value) {
            close()
            preferences?.rememberAgentRequests(false)
            return
        }
        if (enabled) return
        try {
            val app = checkNotNull(bridge.state())
            check(app.isUnlocked)
            val generation = app.desktopSessionVersion
            fun current() = bridge.state() === app && app.isUnlocked && app.desktopSessionVersion == generation
            DesktopCliInstallation.safe(file)
            Files.createDirectories(bridge.directory.toPath())
            val lock = File(bridge.directory, "mcp-on-demand.lock")
            DesktopCliInstallation.safe(lock)
            val channel = FileChannel.open(lock.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)
            owner = channel
            checkNotNull(channel.tryLock())
            // Only the exclusive owner may replace the descriptor left after an unclean exit.
            Files.deleteIfExists(file.toPath())
            val source = DesktopLoginLibrary("request", "MCP", ::current, ::current, { emptyList() },
                { _, _ -> error("No records") }, { _, _, _, _ -> error("No writes") })
            val server = DesktopLoginGrant(bridge.directory, source, false, lifetimeNanos = Long.MAX_VALUE / 4,
                maxRequests = Int.MAX_VALUE, fileName = file.name, handler = { input ->
                    check(current() && owner === channel)
                    dispatch(input)
                })
            server.start()
            endpoint = server
            preferences?.rememberAgentRequests(true)
        } catch (_: Exception) {
            close()
            failed = true
        }
    }

    fun prune() {
        if (endpoint?.live() == false) { close(); failed = true; return }
        active.filterNot { it.live() }.forEach { leases.remove(it.client) }
        pending?.let { if (it.sources.none { source -> source.sameSession() }) it.answer.complete(null) }
    }
    fun revokeReads() {
        pending?.takeUnless { it.namesOnly }?.let { pending = null; it.answer.complete(null) }
        active.forEach(::revoke)
    }
    fun revoke(lease: Lease) {
        if (leases[lease.client] !== lease) return
        leases.remove(lease.client)
        if (pending?.client == lease.client) pending?.answer?.complete(null)
        record(lease.client, Action.REVOKE, true)
    }
    private class Declined : SecurityException()
    private fun record(client: UUID, action: Action, success: Boolean, declined: Boolean = false) {
        events.add(0, Event(LocalTime.now().withNano(0), client.toString().take(8), action, success, declined))
        if (events.size > 8) events.removeAt(events.lastIndex)
    }
    private suspend fun ask(client: UUID, names: Boolean): Decision {
        val prompt = Prompt(client, if (names) bridge.choices() else bridge.readChoices(), names)
        check(prompt.sources.isNotEmpty() && pending == null)
        pending = prompt
        try {
            bridge.raise()
            val answer = withTimeoutOrNull(25_000) { prompt.answer.await() } ?: throw SecurityException()
            check(pending === prompt && prompt.sources.first().sameSession())
            when (answer) {
                is Decision.Login -> require(!names && answer.sources.isNotEmpty() &&
                    answer.sources.all { it in prompt.sources && it.current() } &&
                    answer.minutes in listOf(1, 5, 10) && (answer.prefix == null || isValidTitlePrefix(answer.prefix)))
                is Decision.Names -> require(names && answer.environment in environments())
            }
            return answer
        } finally {
            if (pending === prompt) pending = null
            prompt.answer.cancel()
        }
    }
    fun environments() = bridge.state()?.takeIf { it.isUnlocked }?.secureItems.orEmpty().mapNotNull(AgentEnvironment::from)

    private suspend fun dispatch(envelope: JsonObject): JsonObject {
        require(envelope.keys == setOf("op", "client", "request") && envelope["op"] == JsonPrimitive("interactive"))
        val client = UUID.fromString(envelope.getValue("client").jsonPrimitive.content)
        val input = envelope.getValue("request").jsonObject
        val action = when (input["op"]) {
            JsonPrimitive("catalogSearch") -> {
                require(input.keys == setOf("op", "query", "offset"))
                val query = input.getValue("query").jsonPrimitive
                val offset = input.getValue("offset").jsonPrimitive
                require(query.isString && query.content.length <= 128 && query.content.none(Char::isISOControl))
                require(!offset.isString && offset.int in 0..100000)
                Action.SEARCH
            }
            JsonPrimitive("catalogOpen") -> Action.OPEN
            JsonPrimitive("environmentKeys") -> { require(input.size == 1); Action.NAMES }
            else -> throw SecurityException()
        }
        prune()
        val server = checkNotNull(endpoint)
        var declined = false
        var success = false
        try {
            val result = if (action == Action.NAMES) {
                val env = (ask(client, true) as Decision.Names).environment
                buildJsonObject { put("environment", env.name); putJsonArray("keys") { env.keys.forEach { add(it) } } }
            } else {
                val lease = leases[client] ?: run {
                    if (action != Action.SEARCH || leases.size >= 16) throw SecurityException()
                    val scope = ask(client, false) as Decision.Login
                    Lease(client, scope).also { leases[client] = it }
                }
                lease.call(input)
            }
            check(endpoint === server && server.live())
            success = true
            return result
        } catch (error: Declined) {
            declined = true
            throw error
        } finally {
            if (endpoint === server) record(client, action, success, declined)
        }
    }
    override fun close() {
        pending?.answer?.complete(null)
        pending = null
        leases.clear()
        events.clear()
        endpoint?.close()
        endpoint = null
        runCatching { owner?.close() }
        owner = null
    }
}
