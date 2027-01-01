@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.ui.components.connectedRowShape
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

// Bundled single-path monochrome assets, tinted by the current theme.
@Composable
private fun ClientIcon(client: AgentClient) {
    val vector = remember(client) {
        val path = "/icons/ai/" + client.name.lowercase() + ".svg"
        val svg = checkNotNull(AgentClient::class.java.getResourceAsStream(path)).bufferedReader().use { it.readText() }
        val nodes = PathParser().parsePathString(svg.substringAfter(" d=\"").substringBefore('"')).toNodes()
        ImageVector.Builder(client.label, 24.dp, 24.dp, 24f, 24f).apply {
            addPath(nodes, pathFillType = PathFillType.EvenOdd, fill = SolidColor(Color.Black))
        }.build()
    }
    Icon(vector, null, Modifier.size(23.dp))
}

@Composable
internal fun AgentSetupPanel(agents: DesktopAgentConnections, setup: AgentClientSetup, copy: (McpClientFormat) -> Unit,
    connectedOnly: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val configs = remember { mutableStateMapOf<AgentClient, AgentConfig?>() }
    var selected by remember { mutableStateOf<AgentClient?>(null) }
    var removing by remember { mutableStateOf<AgentConfig?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<StringResource?>(null) }
    var tested by remember { mutableStateOf(false) }
    suspend fun scan(client: AgentClient) {
        configs[client] = try { setup.inspect(agents.file, client) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { null }
    }
    fun runAction(test: Boolean = false, block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        tested = false
        scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                error = if (test) Res.string.mdbx_connection_failed else Res.string.ai_manual
                selected?.let { scan(it) }
            }
            finally { busy = false }
        }
    }
    LaunchedEffect(setup) {
        AgentClient.entries.forEach { scan(it) }
        if (selected == null && !connectedOnly) selected = AgentClient.entries.firstOrNull { configs[it]?.detected == true } ?: AgentClient.CODEX
    }
    val clients = AgentClient.entries.filter { !connectedOnly || configs[it]?.profile != null }
    if (clients.isEmpty()) return
    Column(Modifier.fillMaxWidth().testTag("agent-quick-setup"), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        clients.forEachIndexed { index, client ->
            val config = configs[client]
            val profile = config?.profile
            val status = when {
                client !in configs -> null
                config == null -> Res.string.ai_manual
                config.repair -> Res.string.ai_repair
                profile == null -> if (config.detected) Res.string.ai_detected else Res.string.common_account_not_configured
                agents.pending?.profile == profile -> Res.string.ai_waiting
                agents.pairings.entries.any { it.fingerprint == profile && it.paused } -> Res.string.agent_paused
                agents.received(profile) -> Res.string.ai_received
                else -> Res.string.common_account_configured
            }
            Surface(onClick = {
                selected = client
                runAction { scan(client) }
            }, enabled = !busy && client in configs, modifier = Modifier.fillMaxWidth().testTag("agent-client-$client"),
                shape = connectedRowShape(index == 0, selected !in clients && index == clients.lastIndex, outer = 22.dp),
                color = if (selected == client) colors.primaryContainer else colors.surfaceContainerHigh) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ClientIcon(client)
                    Text(client.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    if (status != null) Text(stringResource(status), style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.widthIn(max = 190.dp), color = if (config == null || config.repair) colors.error else colors.onSurfaceVariant)
                    if (selected == client) Icon(MonicaIcons.Action.check, null, Modifier.size(18.dp))
                }
            }
        }
        val config = configs[selected]?.takeIf { it.client in clients }
        if (config != null) Surface(color = colors.surfaceContainerHigh, shape = connectedRowShape(false, true, outer = 22.dp)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(config.path.path, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (config.profile == null || config.repair) {
                        Button({ runAction { configs[config.client] = setup.change(agents.file, config, true) } },
                            enabled = !busy, shapes = ButtonDefaults.shapes(), modifier = Modifier.testTag("agent-connect")) {
                            Text(stringResource(if (config.repair) Res.string.ai_repair else Res.string.px_conn))
                        }
                    } else {
                        FilledTonalButton({ runAction(test = true) {
                            setup.test(agents.file)
                            tested = true
                        } }, enabled = !busy, modifier = Modifier.testTag("agent-test")) {
                            Text(stringResource(Res.string.webdav_test_connection))
                        }
                    }
                    if (config.profile != null || config.repair) TextButton({ removing = config },
                        enabled = !busy, modifier = Modifier.testTag("agent-disconnect")) {
                        Text(stringResource(Res.string.cloud_disconnect), color = colors.error)
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (tested) Text(stringResource(Res.string.ai_test_ok), Modifier.testTag("agent-test-ok"), color = colors.primary)
                error?.let { Text(stringResource(it), color = colors.error) }
                if (!connectedOnly && config.profile != null && !config.repair) {
                    Text(stringResource(Res.string.ai_restart), style = MaterialTheme.typography.labelLarge)
                    ExamplePrompt("monica_request_login_review", stringResource(Res.string.ai_example_login))
                    ExamplePrompt("monica_review_vault", stringResource(Res.string.ai_example_report))
                }
            }
        }
    }
    var copied by remember(selected) { mutableStateOf(false) }
    val format = when (selected) {
        AgentClient.CODEX -> McpClientFormat.CODEX
        AgentClient.VSCODE -> McpClientFormat.VSCODE
        else -> McpClientFormat.JSON
    }
    if (!connectedOnly) TextButton({ copy(format); copied = true }, enabled = selected != null,
        modifier = Modifier.testTag("agent-config")) {
        Icon(if (copied) MonicaIcons.Action.check else MonicaIcons.Action.copy, null, Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(if (copied) Res.string.copied_to_clipboard else Res.string.agent_copy) + " · " + format.label)
    }
    removing?.let { config ->
        AlertDialog(onDismissRequest = { removing = null }, title = { Text(config.client.label) },
            text = { Text(stringResource(Res.string.ai_remove)) },
            dismissButton = { TextButton({ removing = null }) { Text(stringResource(Res.string.cancel)) } },
            confirmButton = {
                TextButton({
                    removing = null
                    runAction {
                        suspend fun remove() { configs[config.client] = setup.change(agents.file, config, false) }
                        if (config.profile != null) agents.disconnect(config.profile, ::remove) else remove()
                    }
                }, Modifier.testTag("agent-confirm-disconnect")) { Text(stringResource(Res.string.cloud_disconnect), color = colors.error) }
            })
    }
}

@Composable
private fun ExamplePrompt(tool: String, prompt: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember(prompt) { mutableStateOf(false) }
    Surface({
        clipboard.setText(AnnotatedString("$tool · $prompt"))
        copied = true
    }, color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(prompt, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Icon(if (copied) MonicaIcons.Action.check else MonicaIcons.Action.copy,
                stringResource(if (copied) Res.string.copied_to_clipboard else Res.string.copy), Modifier.size(18.dp))
        }
    }
}
