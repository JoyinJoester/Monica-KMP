package com.monicapass.kmp.platform

import androidx.compose.runtime.*
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardOpenOption
import com.monicapass.kmp.domain.AgentOperation
import java.time.LocalDateTime
import kotlinx.serialization.Serializable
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
    private val pausedClients = mutableStateListOf<UUID>()
    val paused: List<UUID> get() = pausedClients
    private val events = mutableStateListOf<Event>()
    val recent: List<Event> get() = events
    suspend fun clearHistory() {
        events.clear()
        audit.clear()
    }

    enum class Action(val operation: AgentOperation? = null) {
        SEARCH(AgentOperation.SEARCH), OPEN(AgentOperation.OPEN), REVIEW(AgentOperation.REVIEW), NAMES(AgentOperation.NAMES),
        REVOKE, ONCE, GRANT, PAUSE, RESUME
    }
    @Serializable
    data class Event(val time: String, val client: String, val action: Action, val success: Boolean, val declined: Boolean = false,
        val eventId: String = UUID.randomUUID().toString())
    class Prompt(
        val client: UUID, val sources: List<DesktopLoginLibrary>, val action: Action,
        val query: String, val reason: String?, val offset: Int,
    ) {
        val namesOnly get() = action == Action.NAMES
        val answer = CompletableDeferred<Decision?>()
        fun decline() { answer.completeExceptionally(Declined()) }
    }
    class ReviewPage(val titles: List<String>, val next: Int?, val select: (Int) -> Decision.Review)
    sealed interface Decision {
        class Login(val sources: List<DesktopLoginLibrary>, val minutes: Int, val prefix: String?, val allowOpen: Boolean = false) : Decision {
            constructor(source: DesktopLoginLibrary, minutes: Int, prefix: String?) : this(listOf(source), minutes, prefix)
        }
        class Names(val environment: AgentEnvironment) : Decision
        class Review(val prompt: Prompt, val source: DesktopLoginLibrary, val open: suspend () -> Unit) : Decision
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
            return try {
                if (scope.allowOpen) request(input) else searchTitles(input, request)
            } finally {
                if (remaining == 0 && leases[client] === this) leases.remove(client)
            }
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
    fun cancelPending() {
        val prompt = pending ?: return
        pending = null
        prompt.answer.complete(null)
    }
    fun revokeReads() {
        pending?.takeUnless { it.namesOnly }?.let { pending = null; it.answer.complete(null) }
        active.forEach(::revoke)
    }
    fun revoke(lease: Lease) = endLease(lease, pause = false)
    fun pause(lease: Lease) = endLease(lease, pause = true)

    private fun endLease(lease: Lease, pause: Boolean) {
        if (leases[lease.client] !== lease) return
        leases.remove(lease.client)
        if (pause) pausedClients.add(lease.client)
        pending?.takeIf { it.client == lease.client }?.let {
            pending = null
            it.answer.complete(null)
        }
        record(lease.client, if (pause) Action.PAUSE else Action.REVOKE, true)
    }

    fun resume(client: UUID) {
        if (pausedClients.remove(client)) record(client, Action.RESUME, true)
    }
    private class Declined : SecurityException()
    val audit = AgentAudit(bridge.directory)
    private fun record(client: UUID, action: Action, success: Boolean, declined: Boolean = false) {
        val event = Event(LocalDateTime.now().withNano(0).toString(), client.toString().take(8), action, success, declined)
        events.add(0, event)
        if (bridge.state()?.agentReadPolicy?.keepHistory == true) audit.append(event)
        if (events.size > 8) events.removeAt(events.lastIndex)
    }
    // Handles stay inside the dialog. Reuse the same policy, revision and single-use checks as catalogOpen.
    suspend fun reviewPage(prompt: Prompt, source: DesktopLoginLibrary, offset: Int): ReviewPage {
        require(prompt.action == Action.REVIEW && source in prompt.sources && pending === prompt)
        val server = checkNotNull(endpoint)
        val request = bridge.scoped(listOf(source), review = true).newSession(false, null) {
            endpoint === server && server.live() && pending === prompt
        }
        val result = request(buildJsonObject {
            put("op", "catalogSearch"); put("query", prompt.query); put("offset", offset)
        })
        val items = result.getValue("items").jsonArray
        return ReviewPage(items.map { it.jsonObject.getValue("title").jsonPrimitive.content },
            result["nextOffset"]?.jsonPrimitive?.int) { index ->
            val handle = items[index].jsonObject.getValue("handle")
            Decision.Review(prompt, source) {
                request(buildJsonObject { put("op", "catalogOpen"); put("handle", handle) })
            }
        }
    }

    private suspend fun ask(client: UUID, action: Action, input: JsonObject, reason: String?): Decision {
        val sources = if (action == Action.NAMES) bridge.choices() else bridge.readChoices()
        val prompt = Prompt(client, sources, action, input["query"]?.jsonPrimitive?.content.orEmpty(), reason,
            input["offset"]?.jsonPrimitive?.int ?: 0)
        check(prompt.sources.isNotEmpty() && pending == null)
        pending = prompt
        try {
            bridge.raise()
            val answer = withTimeoutOrNull(25_000) { prompt.answer.await() } ?: throw SecurityException()
            check(pending === prompt && prompt.sources.first().sameSession() && !bridge.updatingRules)
            when (answer) {
                is Decision.Login -> require(action == Action.SEARCH && answer.sources.isNotEmpty() &&
                    answer.sources.all { it in prompt.sources && it.current() } &&
                    (!answer.allowOpen || bridge.state()?.agentReadPolicy?.allows(AgentOperation.OPEN) == true) &&
                    answer.minutes in listOf(0, 1, 5, 10) && (answer.prefix == null || isValidTitlePrefix(answer.prefix)))
                is Decision.Names -> require(action == Action.NAMES && answer.environment in environments())
                is Decision.Review -> {
                    require(action == Action.REVIEW && answer.prompt === prompt && answer.source in sources && answer.source.current())
                    answer.open()
                }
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
        val raw = envelope.getValue("request").jsonObject
        val reason = raw["reason"]?.let { displayText(it, 160).also { text -> require(text.isNotBlank()) } }
        val input = JsonObject(raw - "reason")
        val action = when (input["op"]) {
            JsonPrimitive("catalogSearch") -> {
                require(input.keys == setOf("op", "query", "offset"))
                displayText(input.getValue("query"), 128)
                val offset = input.getValue("offset").jsonPrimitive
                require(!offset.isString && offset.int in 0..100000)
                Action.SEARCH
            }
            JsonPrimitive("reviewLogin") -> {
                require(reason != null && input.keys == setOf("op", "query"))
                require(displayText(input.getValue("query"), 128).isNotBlank())
                Action.REVIEW
            }
            JsonPrimitive("catalogOpen") -> { require(reason == null); Action.OPEN }
            JsonPrimitive("environmentKeys") -> { require(input.size == 1); Action.NAMES }
            else -> throw SecurityException()
        }
        prune()
        val server = checkNotNull(endpoint)
        var declined = false
        var success = false
        try {
            val policy = checkNotNull(bridge.state()).agentReadPolicy
            if (client in pausedClients || bridge.updatingRules || !policy.allows(checkNotNull(action.operation))) {
                throw Declined()
            }
            val result = when (action) {
                Action.NAMES -> {
                    val env = (ask(client, action, input, reason) as Decision.Names).environment
                    buildJsonObject { put("environment", env.name); putJsonArray("keys") { env.keys.forEach { add(it) } } }
                }
                Action.REVIEW -> {
                    ask(client, action, input, reason)
                    buildJsonObject { put("status", "opened") }
                }
                Action.SEARCH -> leases[client]?.call(input) ?: approveSearch(client, input, reason, server)
                Action.OPEN -> (leases[client] ?: throw SecurityException()).call(input)
                else -> throw SecurityException()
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

    private suspend fun approveSearch(client: UUID, input: JsonObject, reason: String?, server: DesktopLoginGrant): JsonObject {
        val scope = ask(client, Action.SEARCH, input, reason) as Decision.Login
        check(endpoint === server && server.live())
        if (scope.minutes == 0) {
            record(client, Action.ONCE, true)
            val search = bridge.scoped(scope.sources).newSession(false, scope.prefix) { endpoint === server && server.live() }
            return searchTitles(input, search)
        }
        if (leases.size + pausedClients.size >= 16) throw SecurityException()
        val lease = Lease(client, scope)
        leases[client] = lease
        record(client, Action.GRANT, true)
        return lease.call(input)
    }

    private suspend fun searchTitles(input: JsonObject, request: suspend (JsonObject) -> JsonObject): JsonObject {
        if (input["op"] != JsonPrimitive("catalogSearch")) throw SecurityException()
        val result = request(JsonObject(input + ("op" to JsonPrimitive("search"))))
        return JsonObject(result - "source")
    }

    private fun displayText(value: JsonElement, limit: Int): String {
        val text = value.jsonPrimitive
        require(text.isString && text.content.length <= limit && text.content.none {
            it.isISOControl() || it in '\u2028'..'\u202E' || it in '\u2066'..'\u2069'
        })
        return text.content
    }
    override fun close() {
        pending?.answer?.complete(null)
        pending = null
        leases.clear()
        pausedClients.clear()
        events.clear()
        endpoint?.close()
        endpoint = null
        runCatching { owner?.close() }
        owner = null
    }
}
