package com.monicapass.kmp.platform

import kotlinx.serialization.json.*
import java.io.File
import java.nio.file.Files
import kotlin.test.*

class DesktopCredentialGatewayTest {
    @Test fun previewCopiesOnlyTheBoundPublicEntry() {
        val dir = Files.createTempDirectory("gateway configuration ").toFile()
        val binary = File(dir, "monica-desktop-access.exe")
        val client = File(dir, "reader.client.json")
        val server = buildJsonObject {
            put("command", binary.absolutePath)
            putJsonArray("args") { add("mcp"); add("--client"); add(client.absolutePath); add("--repository-only") }
        }
        fun response(name: String, value: JsonObject) = buildJsonObject {
            put("ok", true); put("command", "settings")
            putJsonObject("data") {
                put("privateDiagnostic", "should-not-be-copied")
                putJsonObject("mcp") { putJsonObject("mcpServers") { put(name, value) } }
            }
        }.toString()
        val preview = DesktopCredentialGateway.publicEntry(binary, "reader", response("reader", server))
        assertEquals(server, Json.parseToJsonElement(preview).jsonObject["mcpServers"]!!.jsonObject["reader"])
        assertFalse(preview.contains("should-not-be-copied"))
        assertFails { DesktopCredentialGateway.publicEntry(binary, "reader", response("writer", server)) }
        assertFails { DesktopCredentialGateway.publicEntry(binary, "reader", response("reader", JsonObject(server + ("env" to JsonObject(emptyMap()))))) }
        assertFails { DesktopCredentialGateway.publicEntry(binary, "reader", response("reader", JsonObject(server + ("args" to JsonArray(server.getValue("args").jsonArray.dropLast(1)))))) }
        assertFails { DesktopCredentialGateway.publicEntry(File(dir, "other.exe"), "reader", response("reader", server)) }
    }

    @Test fun missingPackageNeverResolvesAConsoleFromPathOrTheWorkingDirectory() {
        assertNull(DesktopCredentialGateway.executable(null))
        assertNull(DesktopCredentialGateway.executable("."))
        assertNull(DesktopCredentialGateway.executable(Files.createTempDirectory("gateway-absent").toString()))
        assertFalse(DesktopCredentialGateway.grantName.matches("--install"))
        assertFalse(DesktopCredentialGateway.grantName.matches("a/b"))
    }
}
