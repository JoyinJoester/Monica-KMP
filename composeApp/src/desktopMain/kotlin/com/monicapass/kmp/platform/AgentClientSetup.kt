package com.monicapass.kmp.platform

import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

internal enum class AgentClient(val label: String) {
    CODEX("Codex"), CURSOR("Cursor"), VSCODE("VS Code");
}

internal class AgentConfig(
    val client: AgentClient, val path: File, val detected: Boolean, val profile: String?,
    val revision: String, val repair: Boolean,
)

/** Only the bundled helper parses client files. No commands from those files are executed. */
internal class AgentClientSetup(private val binary: File, private val environment: Map<String, String> = emptyMap()) {
    private val mutex = Mutex()
    private val profiles = java.util.concurrent.ConcurrentHashMap<AgentClient, String>()
    fun matchingClient(profile: String) = profiles.entries.singleOrNull { it.value == profile }?.key

    private suspend fun <T> execute(args: List<String>, exchange: (Process) -> T): T = runInterruptible(Dispatchers.IO) {
        val builder = ProcessBuilder(listOf(binary.absolutePath) + args).redirectError(ProcessBuilder.Redirect.DISCARD)
        builder.environment().putAll(environment)
        builder.environment().remove("MONICA_MCP_PROFILE")
        val process = builder.start()
        try {
            CompletableFuture.supplyAsync { exchange(process) }.get(10, TimeUnit.SECONDS)
        } finally {
            if (process.isAlive) process.destroyForcibly()
            process.inputStream.close()
            process.outputStream.close()
        }
    }

    suspend fun inspect(file: File, client: AgentClient) = configure(file, client, "inspect", null)

    suspend fun change(file: File, previous: AgentConfig, connect: Boolean) = mutex.withLock {
        configure(file, previous.client, if (connect) "connect" else "disconnect", previous.revision)
    }

    private suspend fun configure(file: File, client: AgentClient, action: String, revision: String?): AgentConfig {
        val args = buildList {
            addAll(listOf("--json", "desktop-setup", "--target", client.name.lowercase(), "--descriptor", file.absolutePath, "--action", action))
            if (revision != null) addAll(listOf("--expected", revision))
        }
        val config = execute(args) { process ->
            val result = Json.parseToJsonElement(process.inputStream.readNBytes(65536).decodeToString()).jsonObject
            check(process.waitFor() == 0 && result["ok"] == JsonPrimitive(true))
            val data = result.getValue("data").jsonObject
            val path = File(data.getValue("path").jsonPrimitive.content)
            AgentConfig(client, path, path.parentFile.isDirectory, data.getValue("profile").jsonPrimitive.contentOrNull,
                data.getValue("revision").jsonPrimitive.content, data.getValue("repair").jsonPrimitive.boolean)
        }
        if (config.profile == null) profiles.remove(client) else profiles[client] = config.profile
        return config
    }

    // An unprofiled status round trip tests the endpoint without borrowing client permissions.
    suspend fun test(file: File) = execute(listOf("desktop", "--client", file.absolutePath, "mcp")) { process ->
        val writer = process.outputStream.bufferedWriter()
        val reader = process.inputStream.bufferedReader()
        fun send(line: String) {
            writer.write(line)
            writer.newLine()
            writer.flush()
        }
        fun result() = Json.parseToJsonElement(checkNotNull(reader.readLine())).jsonObject.getValue("result").jsonObject
        send("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25","capabilities":{},"clientInfo":{"name":"Monica","version":"1"}}}""")
        result()
        send("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")
        send("""{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"monica_access_status","arguments":{}}}""")
        check(result().getValue("structuredContent").jsonObject["version"] == JsonPrimitive(2))
    }
}
