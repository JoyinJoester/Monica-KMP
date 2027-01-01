package com.monicapass.kmp.ui.settings

import androidx.compose.runtime.Composable
import com.monicapass.kmp.platform.DesktopCredentialGateway
import com.monicapass.kmp.ui.components.ConnectedChoiceGroup
import java.io.File
import kotlinx.serialization.json.*

internal enum class McpClientFormat(val label: String) {
    JSON("Claude Code / Cursor"), CODEX("Codex"), VSCODE("VS Code");

    fun render(name: String, program: File, args: List<String>, profile: java.util.UUID? = null): String {
        require(DesktopCredentialGateway.grantName.matches(name) && program.isAbsolute)
        val command = JsonPrimitive(program.absolutePath)
        val arguments = JsonArray(args.map(::JsonPrimitive))
        if (this == CODEX) {
            val env = profile?.let { "\nenv = { MONICA_MCP_PROFILE = \"$it\" }" }.orEmpty()
            return "[mcp_servers.$name]\ncommand = $command\nargs = $arguments$env".replace("\u007f", "\\u007f")
        }
        return buildJsonObject {
            putJsonObject(if (this@McpClientFormat == VSCODE) "servers" else "mcpServers") {
                putJsonObject(name) {
                    if (this@McpClientFormat == VSCODE) put("type", "stdio")
                    put("command", command)
                    put("args", arguments)
                    if (profile != null) putJsonObject("env") { put("MONICA_MCP_PROFILE", profile.toString()) }
                }
            }
        }.toString()
    }
}

@Composable
internal fun McpClientPicker(selected: McpClientFormat, choose: (McpClientFormat) -> Unit) {
    ConnectedChoiceGroup(McpClientFormat.entries.map { it.label }, selected.ordinal) {
        choose(McpClientFormat.entries[it])
    }
}
