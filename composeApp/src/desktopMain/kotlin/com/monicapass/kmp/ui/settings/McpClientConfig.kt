package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.platform.DesktopCredentialGateway
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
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
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        McpClientFormat.entries.forEach { format ->
            ExpressiveFilterChip(
                selected = selected == format,
                onClick = { choose(format) },
                selectionRole = Role.RadioButton,
                label = { Text(format.label) },
            )
        }
    }
}
