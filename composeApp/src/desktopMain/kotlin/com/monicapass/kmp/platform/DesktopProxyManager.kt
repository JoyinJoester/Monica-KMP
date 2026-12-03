package com.monicapass.kmp.platform

import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*
import java.io.File
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal enum class ProxyStore { ISSUES, MODELS }
internal data class ProxyGrant(val name: String, val connection: String, val scope: String, val expires: Long,
    val spent: Boolean, val used: Int, val limit: Int)
internal data class ProxyStatus(val initialized: Boolean = false, val running: Boolean = false,
    val grants: List<ProxyGrant> = emptyList(), val connections: List<String> = emptyList())
internal data class ProxyEntry(val id: String, val title: String)
internal val LocalProxyManager = staticCompositionLocalOf<DesktopProxyManager?> { null }

/** KMP controls only its own packaged helper and its own configuration; Rust owns all credentials and leases. */
internal class DesktopProxyManager(val binary: File, private val directory: File, private val unlocked: () -> Boolean) {
    private val mutex = Mutex()
    private var epoch = 0L
    private var broker: Process? = null
    private var brokerStore: ProxyStore? = null
    private var brokerGrant: String? = null
    @Synchronized fun servingGrant(store: ProxyStore) = brokerGrant.takeIf { running(store) }
    @Synchronized fun ticket() = epoch
    @Synchronized fun running(store: ProxyStore) = brokerStore == store && broker?.isAlive == true
    @Synchronized fun anyRunning() = broker?.isAlive == true
    @Synchronized fun invalidate() {
        epoch++
        broker?.destroyForcibly()
        broker = null
        brokerStore = null
        brokerGrant = null
    }
    @Synchronized private fun checkSession(ticket: Long) = check(epoch == ticket && unlocked())
    private fun config(store: ProxyStore) = File(File(directory, store.name.lowercase()), "config.json")
    private fun name(value: String) = value.also { require(DesktopCredentialGateway.grantName.matches(it)) }

    @Synchronized private fun spawn(ticket: Long, store: ProxyStore, args: List<String>, secret: Boolean, serving: Boolean): Process {
        checkSession(ticket)
        val config = config(store)
        if (serving) check(!anyRunning())
        val cmd = listOf(binary.absolutePath, "--config", config.absolutePath, "--json") +
            (if (secret) listOf("--secrets-stdin") else emptyList()) + args
        return ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start().also {
            if (serving) { broker = it; brokerStore = store }
        }
    }
    // A bounded IO reader prevents a filled stdout pipe from blocking the process timeout.
    private fun execute(ticket: Long, store: ProxyStore, args: List<String>, password: String? = null,
        token: String? = null, serving: Boolean = false): JsonObject {
        val input = if (password == null) byteArrayOf() else buildJsonObject {
            put("password", password); if (token != null) put("token", token)
        }.toString().encodeToByteArray()
        var child: Process? = null
        var keep = false
        try {
            require(input.size <= 16_384)
            val p = spawn(ticket, store, args, password != null, serving)
            child = p
            val reader = FutureTask {
                p.inputStream.use { stream ->
                    val buffer = if (serving) {
                        val line = java.io.ByteArrayOutputStream()
                        while (line.size() <= 8192) { val b = stream.read(); if (b < 0 || b == 10) break; line.write(b) }
                        check(line.size() <= 8192); line.toByteArray()
                    } else stream.readNBytes(524289)
                    try { check(buffer.size <= 524288); Json.parseToJsonElement(buffer.decodeToString()).jsonObject }
                    finally { buffer.fill(0) }
                }
            }
            thread(isDaemon = true, name = "monica-proxy-response") { reader.run() }
            p.outputStream.apply {
                if (password != null) { write(input); write(10); flush() }
                if (!serving) close()
            }
            val result = reader.get(45, TimeUnit.SECONDS)
            check(result["ok"] == JsonPrimitive(true))
            if (!serving) check(p.waitFor(5, TimeUnit.SECONDS) && p.exitValue() == 0)
            else check(p.isAlive && result["event"] == JsonPrimitive("ready") && result["command"] == JsonPrimitive("serve"))
            checkSession(ticket)
            keep = serving
            return result
        } finally {
            input.fill(0)
            if (!keep) child?.let(::discardChild)
        }
    }

    private fun discardChild(process: Process) {
        if (process.isAlive) process.destroyForcibly()
        // Process termination is asynchronous, including on Windows. A failed
        // start must finish retiring its child before reporting it as stopped.
        try { process.waitFor(5, TimeUnit.SECONDS) }
        catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        synchronized(this) {
            if (broker === process && !process.isAlive) {
                broker = null
                brokerStore = null
                brokerGrant = null
            }
        }
    }

    private suspend fun <T> operation(ticket: Long, action: () -> T): T = mutex.withLock {
        runInterruptible(Dispatchers.IO) { checkSession(ticket); action() }
    }

    private fun readStatus(ticket: Long, store: ProxyStore): ProxyStatus {
        if (!config(store).exists()) return ProxyStatus()
        val data = execute(ticket, store, listOf("status")).getValue("data").jsonObject
        val grants = data.getValue("grants").jsonArray.map { value ->
            val g = value.jsonObject
            ProxyGrant(name(g.getValue("name").jsonPrimitive.content), g.getValue("connection").jsonPrimitive.content,
                g.getValue("repositories").jsonArray.joinToString { it.jsonPrimitive.content },
                g.getValue("expires_at_unix").jsonPrimitive.long, g.getValue("refresh_required").jsonPrimitive.boolean,
                g.getValue("calls_used").jsonPrimitive.int, g.getValue("max_calls").jsonPrimitive.int)
        }
        val providers = if (store == ProxyStore.MODELS) setOf("api-key") else setOf("github", "gitlab")
        return ProxyStatus(true, data["broker_running"] == JsonPrimitive(true) && data["lock_requested"] != JsonPrimitive(true),
            grants, data.getValue("connections").jsonArray.map { it.jsonObject }
                .filter { it["provider"]?.jsonPrimitive?.content in providers }
                .map { name(it.getValue("name").jsonPrimitive.content) })
    }

    suspend fun status(ticket: Long, store: ProxyStore) = operation(ticket) { readStatus(ticket, store) }

    private fun activeGrant(ticket: Long, store: ProxyStore, grant: String): ProxyStatus {
        val current = readStatus(ticket, store)
        require(current.grants.any { it.name == name(grant) && !it.spent && it.expires > System.currentTimeMillis() / 1000 })
        return current
    }

    suspend fun addIssues(ticket: Long, client: String, provider: String, repo: String, password: String, token: String) = operation(ticket) {
        require(provider in setOf("github","gitlab") && validRepo(repo, provider) && token.isNotBlank() && password.isNotBlank())
        check(!running(ProxyStore.ISSUES))
        execute(ticket, ProxyStore.ISSUES, listOf("add",name(client),"--provider",provider,"--repo",repo),password,token); Unit
    }
    suspend fun issue(ticket: Long, store: ProxyStore, client: String, connection: String, repo: String, password: String) = operation(ticket) {
        check(!running(store))
        val model = store == ProxyStore.MODELS
        if (!model) require(validRepo(repo,"gitlab"))
        execute(ticket, store, listOf("grant",name(client),"--connection",name(connection),"--repo",if (model) "*" else repo),password); Unit
    }
    suspend fun modelEntries(ticket: Long, file: File?, password: String) = operation(ticket) {
        check(!running(ProxyStore.MODELS))
        if (file != null) {
            val current = readStatus(ticket, ProxyStore.MODELS)
            check(!current.running && current.grants.isEmpty() && current.connections.isEmpty())
            require(file.isAbsolute && file.isFile && file.extension.equals("mdbx",true))
            execute(ticket, ProxyStore.MODELS, listOf("open",file.absolutePath), password)
        }
        execute(ticket, ProxyStore.MODELS, listOf("library"),password).getValue("data").jsonObject.getValue("entries").jsonArray.mapNotNull {
            val e = it.jsonObject
            if (e["kind"]?.jsonPrimitive?.content !in setOf("api-token","login")) null
            else ProxyEntry(e.getValue("id").jsonPrimitive.content, e.getValue("title").jsonPrimitive.content)
        }
    }
    suspend fun bind(ticket: Long, connection: String, entry: ProxyEntry, protocol: String, password: String) = operation(ticket) {
        check(!running(ProxyStore.MODELS))
        require(protocol in setOf("openai","anthropic"))
        val id = java.util.UUID.fromString(entry.id).toString()
        execute(ticket, ProxyStore.MODELS, listOf("bind",name(connection),"--entry",id,"--protocol",protocol),password); Unit
    }
    suspend fun start(ticket: Long, store: ProxyStore, grant: String, password: String) = operation(ticket) {
        name(grant)
        // Both stores use the default loopback port. Never silently evict the other KMP proxy.
        check(!anyRunning() && !activeGrant(ticket, store, grant).running)
        val args = listOf("serve","--grant",grant)
        execute(ticket, store, args, password, serving = true)
        synchronized(this) { checkSession(ticket); brokerGrant = grant }
        Unit
    }
    suspend fun stop(ticket: Long, store: ProxyStore) = operation(ticket) {
        if (running(store)) execute(ticket,store,listOf("lock"))
        Unit
    }
    suspend fun revoke(ticket: Long, store: ProxyStore, grant: String) = operation(ticket) {
        execute(ticket,store,listOf("revoke",name(grant)))
        if (servingGrant(store) == grant) execute(ticket,store,listOf("lock"))
        Unit
    }
    suspend fun preview(ticket: Long, grant: String) = operation(ticket) {
        val result = execute(ticket,ProxyStore.ISSUES,listOf("mcp-config",name(grant),"--preview-repository"))
        DesktopCredentialGateway.publicEntry(binary,grant,result.toString())
    }
    suspend fun export(ticket: Long, grant: String, file: File) = operation(ticket) {
        require(file.isAbsolute && !file.exists())
        activeGrant(ticket, ProxyStore.MODELS, grant)
        execute(ticket,ProxyStore.MODELS,listOf("proxy-config",name(grant),"--output",file.absolutePath)); Unit
    }
    companion object {
        fun validRepo(repo: String, provider: String): Boolean {
            val parts = repo.split('/')
            return repo.length <= 256 && parts.size in 2..(if (provider == "github") 2 else 12) &&
                parts.all { it != "." && it != ".." && it.matches(Regex("[A-Za-z0-9_][A-Za-z0-9_.-]{0,99}")) }
        }
    }
}
