package com.monicapass.kmp.platform

import kotlinx.serialization.json.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** The GUI handles public configuration only. The console owns the grant and the vault. */
internal object DesktopCredentialGateway {
    val grantName = Regex("[A-Za-z0-9_][A-Za-z0-9_-]{0,63}")
    private val pretty = Json { prettyPrint = true }

    fun executable(resources: String? = System.getProperty("compose.application.resources.dir")): File? {
        if (resources == null) return null
        val root = File(resources)
        if (!root.isAbsolute) return null
        val path = File(root, "credential-gateway/" + if (desktopOperatingSystem() == DesktopOperatingSystem.WINDOWS) "monica-pass.exe" else "monica-pass")
        return path.takeIf { it.isFile && it.canExecute() && !Files.isSymbolicLink(it.toPath()) &&
            it.canonicalFile.parentFile.parentFile == root.canonicalFile }
    }

    fun preview(binary: File, grant: String): String {
        require(grantName.matches(grant))
        val process = ProcessBuilder(binary.absolutePath, "--json", "mcp-config", grant, "--preview-repository")
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        try {
            process.outputStream.close()
            val read = FutureTask { process.inputStream.readNBytes(32_769) }
            thread(isDaemon = true, name = "monica-gateway-preview") { read.run() }
            check(process.waitFor(8, TimeUnit.SECONDS) && process.exitValue() == 0)
            val bytes = read.get(1, TimeUnit.SECONDS)
            require(bytes.size <= 32_768)
            return publicEntry(binary, grant, StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString())
        } finally {
            if (process.isAlive) process.destroyForcibly()
            process.inputStream.close()
        }
    }

    // Reconstruct the public shape instead of copying arbitrary stdout to the clipboard.
    fun publicEntry(binary: File, grant: String, output: String): String {
        require(grantName.matches(grant))
        val result = Json.parseToJsonElement(output).jsonObject
        require(result["ok"] == JsonPrimitive(true) && result["command"] == JsonPrimitive("settings"))
        val servers = result.getValue("data").jsonObject.getValue("mcp").jsonObject.getValue("mcpServers").jsonObject
        require(servers.keys == setOf(grant))
        val server = servers.getValue(grant).jsonObject
        require(server.keys == setOf("command", "args"))
        val cmd = server.getValue("command").jsonPrimitive
        require(cmd.isString && File(cmd.content).isAbsolute && File(cmd.content).canonicalFile == binary.canonicalFile)
        val args = server.getValue("args").jsonArray.map { it.jsonPrimitive.also { p -> require(p.isString) }.content }
        require(args.size == 4 && args[0] == "mcp" && args[1] == "--client" && args[3] == "--repository-only")
        require(File(args[2]).isAbsolute && args[2].none { it.code < 32 })
        return pretty.encodeToString(JsonObject.serializer(), buildJsonObject {
            putJsonObject("mcpServers") { putJsonObject(grant) {
                put("command", binary.absolutePath)
                putJsonArray("args") { args.forEach { add(it) } }
            } }
        })
    }

    fun launchTerminal(binary: File) {
        val command = when (desktopOperatingSystem()) {
            DesktopOperatingSystem.WINDOWS -> listOf(File(System.getenv("SystemRoot"), "System32/conhost.exe").absolutePath, binary.absolutePath, "tui")
            DesktopOperatingSystem.MACOS -> listOf("/usr/bin/open", "-a", "Terminal", binary.absolutePath)
            DesktopOperatingSystem.LINUX -> listOf("/usr/bin/x-terminal-emulator", "/usr/bin/gnome-terminal", "/usr/bin/xterm")
                .first { File(it).canExecute() }.let { listOf(it, if (it.endsWith("gnome-terminal")) "--" else "-e", binary.absolutePath, "tui") }
            else -> error("unsupported host")
        }
        // Do not pass a shell command or any user strings to the terminal.
        ProcessBuilder(command).directory(File(System.getProperty("user.home")))
            .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    }
}
