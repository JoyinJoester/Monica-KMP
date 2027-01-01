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
    val pairings = AgentPairings(bridge)
    val browser = BrowserHandoff()
    var organization by mutableStateOf<OrganizationPreview?>(null)
        private set
    fun dismissOrganization() { organization = null }
    private fun revokeActions(client: UUID? = null, profile: String? = null) {
        fun matches(request: Prompt) = request.client == client || profile != null && request.profile == profile
        if (organization?.let { matches(it.prompt) } == true) dismissOrganization()
        browser.revoke(client, profile)
    }
    val file = File(bridge.directory, "mcp-on-demand.json")
    private var owner: FileChannel? = null
    private var endpoint by mutableStateOf<DesktopLoginGrant?>(null)
    val enabled get() = endpoint != null
    var failed by mutableStateOf(false)
        private set
    var pending by mutableStateOf<Prompt?>(null)
        private set
    private val leases = mutableStateMapOf<UUID, Lease>()
    val active get() = leases.values.filter { it.pair == null }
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
        REPORT(AgentOperation.REPORT), ORGANIZE(AgentOperation.REPORT),
        REVOKE, ONCE, GRANT, PAUSE, RESUME
    }
    @Serializable
    data class Event(val time: String, val client: String, val action: Action, val success: Boolean, val declined: Boolean = false,
        val eventId: String = UUID.randomUUID().toString())
    class Prompt(
        val client: UUID, val sources: List<DesktopLoginLibrary>, val action: Action,
        val query: String, val reason: String?, val offset: Int,
        val profile: String?, val timeoutSeconds: Int, val requiredKeys: List<String>, val allWords: Boolean,
        val proposal: OrganizationRequest? = null,
    ) {
        private val deadline = System.nanoTime() + timeoutSeconds * 1_000_000_000L
        val secondsLeft get() = ((deadline - System.nanoTime()).coerceAtLeast(0) + 999_999_999L) / 1_000_000_000L
        val namesOnly get() = action == Action.NAMES
        val answer = CompletableDeferred<Decision?>()
        fun decline() { answer.completeExceptionally(Declined()) }
    }
    class ReviewPage(val items: List<LocalCandidate>, val next: Int?, val select: (Int) -> Decision.Review)
    sealed interface Decision {
        class Login(val sources: List<DesktopLoginLibrary>, val minutes: Int, val prefix: String?, val allowOpen: Boolean = false) : Decision {
            constructor(source: DesktopLoginLibrary, minutes: Int, prefix: String?) : this(listOf(source), minutes, prefix)
        }
        class Organize(val preview: OrganizationPreview) : Decision
        class Report(val prompt: Prompt, val source: DesktopLoginLibrary, val preview: AgentReport) : Decision
        class Names(val environment: AgentEnvironment) : Decision
        class Review(val prompt: Prompt, val source: DesktopLoginLibrary, val browser: BrowserSelection?,
            val open: suspend () -> Unit) : Decision
    }
    inner class Lease(val client: UUID, val scope: Decision.Login, val pair: AgentPairing? = null, val profile: String? = pair?.fingerprint) {
        private val until = System.nanoTime() + scope.minutes.coerceAtLeast(0) * 60_000_000_000L
        val seconds get() = ((until - System.nanoTime()).coerceAtLeast(0) + 999_999_999L) / 1_000_000_000L
        var remaining by mutableIntStateOf(128)
            private set
        private val library = bridge.scoped(scope.sources)
        fun live() = leases[client] === this && library.current() && endpoint?.live() == true &&
            if (pair == null) seconds > 0 else !pair.paused && pair in pairings.entries && !pairings.failed && !pairings.updating
        private val request = library.newSession(false, scope.prefix, ::live)
        suspend fun call(input: JsonObject): JsonObject {
            check(live() && remaining > 0)
            if (pair == null) remaining--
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
        browser.prune()
        organization?.let { if (!it.submitted && !it.current()) dismissOrganization() }
        if (endpoint?.live() == false) { close(); failed = true; return }
        leases.values.filterNot { it.live() }.forEach { leases.remove(it.client) }
        pending?.let { if (it.sources.none { source -> source.sameSession() }) it.answer.complete(null) }
    }
    fun cancelPending() {
        dismissOrganization()
        browser.clear()
        val prompt = pending ?: return
        pending = null
        prompt.answer.complete(null)
    }
    fun revokeReads() {
        dismissOrganization()
        browser.clear()
        pending?.takeUnless { it.namesOnly }?.let { pending = null; it.answer.complete(null) }
        leases.values.toList().forEach(::revoke)
    }
    fun revoke(lease: Lease) = endLease(lease, pause = false)
    fun pause(lease: Lease) = endLease(lease, pause = true)

    private fun endLease(lease: Lease, pause: Boolean) {
        if (leases[lease.client] !== lease) return
        revokeActions(lease.client, lease.profile)
        leases.remove(lease.client)
        if (pause) pausedClients.add(lease.client)
        pending?.takeIf { it.client == lease.client }?.let {
            pending = null
            it.answer.complete(null)
        }
        record(lease.pair?.fingerprint?.take(8) ?: lease.client.toString().take(8), if (pause) Action.PAUSE else Action.REVOKE, true)
    }

    fun resume(client: UUID) {
        if (pausedClients.remove(client)) record(client, Action.RESUME, true)
    }
    suspend fun changePair(pair: AgentPairing, pause: Boolean?) {
        revokeActions(profile = pair.fingerprint)
        leases.values.filter { it.pair == pair }.forEach { leases.remove(it.client) }
        if (pending?.profile == pair.fingerprint) cancelPending()
        pairings.update { rows ->
            check(pair in rows)
            if (pause == null) rows - pair else rows.map { if (it == pair) it.copy(paused = pause) else it }
        }
        val action = when (pause) { null -> Action.REVOKE; true -> Action.PAUSE; false -> Action.RESUME }
        record(pair.fingerprint.take(8), action, true)
    }

    suspend fun revokeAll() {
        cancelPending()
        revokeReads()
        if (bridge.state()?.agentReadPolicy?.pairingScope != null) pairings.update { emptyList() }
    }

    private class Declined : SecurityException()
    val audit = AgentAudit(bridge.directory)
    private fun record(client: UUID, action: Action, success: Boolean, declined: Boolean = false) {
        record(client.toString().take(8), action, success, declined)
    }
    private fun record(shortId: String, action: Action, success: Boolean, declined: Boolean = false) {
        val event = Event(LocalDateTime.now().withNano(0).toString(), shortId, action, success, declined)
        events.add(0, event)
        if (bridge.state()?.agentReadPolicy?.keepHistory == true) audit.append(event)
        if (events.size > 8) events.removeAt(events.lastIndex)
    }
    suspend fun reviewPage(prompt: Prompt, source: DesktopLoginLibrary, offset: Int,
        query: String = prompt.query, field: PrivateField = PrivateField.TITLE): ReviewPage {
        require(prompt.action == Action.REVIEW && source in prompt.sources && pending === prompt && offset in 0..100000)
        val server = checkNotNull(endpoint)
        val policy = checkNotNull(bridge.state()).agentReadPolicy
        fun allowed() = pending === prompt && endpoint === server && server.live() &&
            bridge.state()?.agentReadPolicy == policy && !bridge.updatingRules
        val items = source.privateCandidates(query, offset, policy, field, ::allowed)
        check(allowed() && source.current())
        return ReviewPage(items.take(25), if (items.size > 25 && offset < 100000) offset + 25 else null) { index ->
            Decision.Review(prompt, source, items[index].browser, items[index].open)
        }
    }

    fun forBrowser(choice: Decision.Review): Decision.Review {
        val selection = checkNotNull(choice.browser)
        val server = checkNotNull(endpoint)
        val app = checkNotNull(bridge.state())
        val validSources = app.providers.browserLoginValidity()
        val policy = app.agentReadPolicy
        fun current() = endpoint === server && server.live() && validSources() && bridge.state() === app &&
            !bridge.updatingRules && app.agentReadPolicy == policy && choice.source.current()
        return Decision.Review(choice.prompt, choice.source, selection) {
            check(current())
            selection.validate()
            check(pending === choice.prompt && current())
            browser.offer(selection, choice.prompt.client, choice.prompt.profile, ::current)
        }
    }

    suspend fun report(prompt: Prompt, source: DesktopLoginLibrary): AgentReport {
        require(prompt.action == Action.REPORT && source in prompt.sources)
        val server = checkNotNull(endpoint)
        val app = checkNotNull(bridge.state())
        val policy = app.agentReadPolicy
        fun validate() = check(pending === prompt && endpoint === server && server.live() &&
            bridge.state() === app && app.isUnlocked && source.current() && !bridge.updatingRules &&
            app.agentReadPolicy == policy && policy.allows(AgentOperation.REPORT) && policy.permitsSource(source.sourceId))
        validate()
        val catalog = checkNotNull(source.reportCatalog).invoke()
        validate()
        val rows = catalog.rows.filter { catalog.matches(it, source.sourceId, policy, AgentOperation.REPORT) }
        val entries = if (source.kind == "local") app.entries else null
        val risks = source.passwordRisks?.invoke(rows.mapTo(hashSetOf()) { it.id })
        return analyzeAgentReport(rows, entries, source.kind == "kdbx", System.currentTimeMillis(), risks).also { validate() }
    }

    suspend fun previewOrganization(prompt: Prompt, source: DesktopLoginLibrary): OrganizationPreview {
        check(prompt === pending && prompt.action == Action.ORGANIZE && source in prompt.sources)
        val app = checkNotNull(bridge.state())
        val ws = checkNotNull(app.providers.keepassWorkspace)
        val policy = app.agentReadPolicy
        val server = checkNotNull(endpoint)
        val start = System.nanoTime()
        fun current() = endpoint === server && server.live() && bridge.state() === app && app.isUnlocked &&
            app.agentReadPolicy == policy && !bridge.updatingRules && source.sameSession() &&
            ws === app.providers.keepassWorkspace && System.nanoTime() - start < 300_000_000_000L
        val catalog = checkNotNull(source.reportCatalog).invoke()
        check(pending === prompt && source.current())
        return organizationPreview(source, prompt, catalog, ws, policy, ::current)
    }

    suspend fun moveSelected(preview: OrganizationPreview, ids: Set<String>, target: String) {
        check(organization === preview && preview.current() && preview.source.current())
        val app = checkNotNull(bridge.state())
        check(!app.desktopWorkspace.hasUnsavedChanges && ids.isNotEmpty() && target in preview.targets)
        check(preview.rows.count { it.id in ids } == ids.size)
        check(!preview.submitted)
        preview.submitted = true
        app.providers.moveDesktopLogins(preview.revision, ids, target) {
            organization === preview && preview.current() && !app.desktopWorkspace.hasUnsavedChanges
        }
    }

    private val seen = mutableStateListOf<String>()
    private val disconnecting = mutableSetOf<String>()
    fun received(profile: String) = profile in seen

    suspend fun disconnect(profile: String, remove: suspend () -> Unit) {
        check(disconnecting.add(profile))
        revokeActions(profile = profile)
        try {
            if (pending?.profile == profile) cancelPending()
            leases.values.filter { it.profile == profile }.forEach(::revoke)
            pairings.load()
            pairings.entries.singleOrNull { it.fingerprint == profile }?.let { changePair(it, null) }
            check(enabled && bridge.state()?.isUnlocked == true)
            remove()
            seen.remove(profile)
        } finally {
            disconnecting.remove(profile)
        }
    }

    private fun approvalSeconds() = bridge.state()?.agentReadPolicy?.approvalSeconds?.takeIf { it in listOf(25, 60, 120) } ?: 25

    private suspend fun ask(client: UUID, action: Action, input: JsonObject, reason: String?,
        profile: String?, requiredKeys: List<String> = emptyList()): Decision {
        val sources = when (action) {
            Action.NAMES -> bridge.choices()
            Action.ORGANIZE -> bridge.readChoices().filter { it.kind == "kdbx" }
            else -> bridge.readChoices()
        }
        val proposal = if (action == Action.ORGANIZE) OrganizationRequest(
            checkNotNull(agentSite(displayText(input.getValue("site"), 253))), displayText(input.getValue("group"), 128)) else null
        val prompt = Prompt(client, sources, action, input["query"]?.jsonPrimitive?.content.orEmpty(), reason,
            input["offset"]?.jsonPrimitive?.int ?: 0, profile,
            approvalSeconds(),
            requiredKeys, input["allWords"] == JsonPrimitive(true), proposal)
        check(prompt.sources.isNotEmpty() && pending == null && organization == null)
        pending = prompt
        try {
            bridge.raise()
            val answer = withTimeoutOrNull(prompt.timeoutSeconds * 1000L) {
                prompt.answer.await() ?: throw SecurityException()
            } ?: throw AgentRequestFailure("timeout")
            check(pending === prompt && prompt.sources.first().sameSession() && !bridge.updatingRules)
            when (answer) {
                is Decision.Login -> require(action == Action.SEARCH && answer.sources.isNotEmpty() &&
                    answer.sources.all { it in prompt.sources && it.current() } &&
                    (!answer.allowOpen || bridge.state()?.agentReadPolicy?.allows(AgentOperation.OPEN) == true) &&
                    (answer.minutes in listOf(0, 1, 5, 10) || answer.minutes == UNTIL_REVOKED && profile != null) && (answer.prefix == null || isValidTitlePrefix(answer.prefix)))
                is Decision.Organize -> {
                    val preview = answer.preview
                    check(action == Action.ORGANIZE && preview.request === prompt.proposal && preview.source in sources &&
                        preview.current() && preview.source.current())
                    organization = preview
                }
                is Decision.Report -> {
                    require(action == Action.REPORT && answer.prompt === prompt)
                    check(report(prompt, answer.source).groups == answer.preview.groups)
                }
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
        require(envelope.keys - "profile" == setOf("op", "client", "request") && envelope["op"] == JsonPrimitive("interactive"))
        val client = UUID.fromString(envelope.getValue("client").jsonPrimitive.content)
        val profile = envelope["profile"]?.let { profileFingerprint(UUID.fromString(displayText(it, 36))) }
        val raw = envelope.getValue("request").jsonObject
        val reason = raw["reason"]?.let { displayText(it, 160).also { text -> require(text.isNotBlank()) } }
        val input = JsonObject(raw - "reason")
        prune()
        val server = checkNotNull(endpoint)
        if (profile != null) pairings.load()
        check(endpoint === server && server.live() && !bridge.updatingRules)
        if (profile != null) {
            check(profile !in disconnecting)
            if (profile !in seen) {
                if (seen.size == 32) seen.removeAt(0)
                seen.add(profile)
            }
        }
        val pair = pairings.entries.singleOrNull { it.fingerprint == profile }
        val lease = leases[client]?.takeIf { it.profile == profile && it.pair == pair }
        val paused = client in pausedClients || pair?.paused == true
        if (raw.size == 1 && input["op"] == JsonPrimitive("accessStatus")) {
            return buildJsonObject {
                put("version", 2)
                put("supportsPersistentAccess", profile != null)
                put("approvalSeconds", approvalSeconds())
                put("access", when {
                    paused -> "paused"
                    pair != null -> "until_revoked"
                    lease != null -> "timed"
                    else -> "approval_required"
                })
                if (!paused && (pair != null || lease != null)) {
                    put("allowOpen", pair?.allowOpen ?: checkNotNull(lease).scope.allowOpen)
                    if (pair == null && lease != null) {
                        put("seconds", lease.seconds)
                        put("remaining", lease.remaining)
                    }
                }
            }
        }
        if (raw.size == 1 && input["op"] == JsonPrimitive("endTask")) {
            if (lease != null && pair == null) revoke(lease)
            return buildJsonObject { put("released", lease != null && pair == null) }
        }
        var requiredKeys = emptyList<String>()
        val action = when (input["op"]) {
            JsonPrimitive("catalogSearch") -> {
                require(input.keys - "allWords" == setOf("op", "query", "offset"))
                input["allWords"]?.let { require(it == JsonPrimitive(true) || it == JsonPrimitive(false)) }
                displayText(input.getValue("query"), 128)
                val offset = input.getValue("offset").jsonPrimitive
                require(!offset.isString && offset.int in 0..100000)
                Action.SEARCH
            }
            JsonPrimitive("suggestOrganization") -> {
                require(reason != null && input.keys == setOf("op", "site", "group"))
                require(agentSite(displayText(input.getValue("site"), 253)) != null)
                require(displayText(input.getValue("group"), 128).isNotBlank())
                Action.ORGANIZE
            }
            JsonPrimitive("reviewVault") -> {
                require(reason != null && input.keys == setOf("op"))
                Action.REPORT
            }
            JsonPrimitive("reviewLogin") -> {
                require(reason != null && input.keys == setOf("op", "query"))
                require(displayText(input.getValue("query"), 128).isNotBlank())
                Action.REVIEW
            }
            JsonPrimitive("catalogOpen") -> { require(reason == null); Action.OPEN }
            JsonPrimitive("environmentKeys") -> {
                require(input.keys - "requiredKeys" == setOf("op"))
                input["requiredKeys"]?.let { keys ->
                    require(reason != null && keys is JsonArray)
                    requiredKeys = AgentEnvironment.requiredKeys(keys.map { displayText(it, 64) })
                }
                Action.NAMES
            }
            else -> throw SecurityException()
        }
        var declined = false
        var success = false
        try {
            val policy = checkNotNull(bridge.state()).agentReadPolicy
            if (paused) throw AgentRequestFailure("paused")
            if (!policy.allows(checkNotNull(action.operation))) throw SecurityException()
            val result = when (action) {
                Action.NAMES -> {
                    val env = (ask(client, action, input, reason, profile, requiredKeys) as Decision.Names).environment
                    buildJsonObject {
                        if (requiredKeys.isEmpty()) {
                            put("environment", env.name)
                            putJsonArray("keys") { env.keys.forEach { add(it) } }
                        } else {
                            putJsonArray("listed") { requiredKeys.filter { it in env.keys }.forEach { add(it) } }
                            putJsonArray("missing") { requiredKeys.filterNot { it in env.keys }.forEach { add(it) } }
                        }
                    }
                }
                Action.REPORT -> {
                    val answer = ask(client, action, input, reason, profile) as Decision.Report
                    answer.preview.counts()
                }
                Action.REVIEW, Action.ORGANIZE -> {
                    ask(client, action, input, reason, profile)
                    buildJsonObject { put("status", "opened") }
                }
                Action.SEARCH -> when {
                    lease != null -> lease.call(input)
                    pair != null -> resumePair(client, pair).call(input)
                    else -> approveSearch(client, input, reason, server, profile)
                }
                Action.OPEN -> (lease ?: throw AgentRequestFailure("expired")).call(input)
                else -> throw SecurityException()
            }
            check(endpoint === server && server.live())
            success = true
            return result
        } catch (error: Declined) {
            declined = true
            throw AgentRequestFailure("declined")
        } finally {
            if (endpoint === server) record((pair ?: pairings.entries.singleOrNull { it.fingerprint == profile })?.fingerprint?.take(8)
                ?: client.toString().take(8), action, success, declined)
        }
    }

    private fun resumePair(client: UUID, pair: AgentPairing): Lease {
        check(!pair.paused && pair in pairings.entries && !pairings.failed)
        val available = bridge.readChoices()
        val sources = pair.sources.keys.map { id ->
            available.singleOrNull { it.sourceId == id && it.current() } ?: throw AgentRequestFailure("unavailable")
        }
        val scope = Decision.Login(sources, UNTIL_REVOKED, pair.prefix, pair.allowOpen)
        // Reconnecting discards the old process's open handles. Never share a session between processes.
        leases.values.filter { it.pair == pair }.forEach { leases.remove(it.client) }
        return Lease(client, scope, pair).also { leases[client] = it }
    }

    private suspend fun approveSearch(client: UUID, input: JsonObject, reason: String?, server: DesktopLoginGrant,
        profile: String?): JsonObject {
        val scope = ask(client, Action.SEARCH, input, reason, profile) as Decision.Login
        check(endpoint === server && server.live())
        if (scope.minutes == 0) {
            record(client, Action.ONCE, true)
            val search = bridge.scoped(scope.sources).newSession(false, scope.prefix) { endpoint === server && server.live() }
            return searchTitles(input, search)
        }
        if (scope.minutes == UNTIL_REVOKED) {
            val pair = AgentPairing(checkNotNull(profile), scope.sources.associate { it.sourceId to it.name },
                scope.prefix, scope.allowOpen)
            pairings.update {
                check(!bridge.updatingRules && endpoint === server && server.live() && scope.sources.all { source -> source.current() })
                it + pair
            }
            check(endpoint === server && server.live() && scope.sources.all { it.current() })
            record(pair.fingerprint.take(8), Action.GRANT, true)
            return resumePair(client, pair).call(input)
        }
        if (active.size + pausedClients.size >= 16) throw SecurityException()
        val lease = Lease(client, scope, profile = profile)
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
        browser.clear()
        dismissOrganization()
        pending?.answer?.complete(null)
        pending = null
        leases.clear()
        pairings.reset()
        pausedClients.clear()
        seen.clear()
        events.clear()
        endpoint?.close()
        endpoint = null
        runCatching { owner?.close() }
        owner = null
    }
}
