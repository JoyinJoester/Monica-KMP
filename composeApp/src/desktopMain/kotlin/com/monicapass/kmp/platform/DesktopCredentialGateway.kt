package com.monicapass.kmp.platform

import kotlinx.serialization.json.*
import java.io.File
import java.nio.file.Files

/** The GUI handles public configuration only. The desktop access service holds the grant and proxy vault. */
internal object DesktopCredentialGateway {
    val grantName = Regex("[A-Za-z0-9_][A-Za-z0-9_-]{0,63}")
    private val pretty = Json { prettyPrint = true }

    fun executable(resources: String? = System.getProperty("compose.application.resources.dir")): File? {
        if (resources == null) return null
        val root = File(resources)
        if (!root.isAbsolute) return null
        val path = File(root, "client-access/" + if (desktopOperatingSystem() == DesktopOperatingSystem.WINDOWS) "monica-desktop-access.exe" else "monica-desktop-access")
        return path.takeIf { it.isFile && it.canExecute() && !Files.isSymbolicLink(it.toPath()) &&
            it.canonicalFile.parentFile.parentFile == root.canonicalFile }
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
}
