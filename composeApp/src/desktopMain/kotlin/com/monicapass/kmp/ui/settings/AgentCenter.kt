package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.platform.DesktopAgentConnections.Action
import com.monicapass.kmp.platform.DesktopAgentConnections.Decision
import java.io.File
import kotlinx.coroutines.delay
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun AgentRequestHost(bridge: DesktopLoginBridge) {
    val agents = bridge.agents
    val prompt = agents.pending ?: return
    key(prompt) {
        val selected = remember { mutableStateListOf<DesktopLoginLibrary>() }
        var environment by remember { mutableStateOf<AgentEnvironment?>(null) }
        var minutes by remember { mutableIntStateOf(5) }
        var prefix by remember { mutableStateOf("") }
        var limited by remember { mutableStateOf(false) }
        val environments = if (prompt.namesOnly) agents.environments() else emptyList()
        val allowed = if (prompt.namesOnly) environment != null && environment in environments
            else selected.isNotEmpty() && selected.all { it.current() } && (!limited || isValidTitlePrefix(prefix))
        fun decline() { prompt.decline() }
        AlertDialog(
            onDismissRequest = ::decline,
            title = { Text(stringResource(Res.string.agent_request, prompt.client.toString().take(8))) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.agent_identity_hint), style = MaterialTheme.typography.bodySmall)
                    Text(stringResource(if (prompt.namesOnly) Res.string.agent_share_names else Res.string.desktop_ai_scope))
                    if (prompt.namesOnly) {
                        if (environments.isEmpty()) Text(stringResource(Res.string.agent_empty))
                        environments.forEach { env ->
                            FilterChip(environment == env, { environment = env }, label = { Text(env.name) }, border = null)
                        }
                        environment?.let { Text(it.keys.joinToString("\n"), style = MaterialTheme.typography.bodySmall) }
                    } else {
                        AgentRuleSummary(bridge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            prompt.sources.forEach { source ->
                                FilterChip(source in selected, { if (!selected.remove(source)) selected.add(source) }, enabled = source.current(),
                                    label = { Text(source.displayName()) }, border = null,
                                    modifier = Modifier.testTag("agent-source-${source.kind}"))
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(1 to Res.string.auto_lock_1_minute, 5 to Res.string.auto_lock_5_minutes,
                                10 to Res.string.auto_lock_10_minutes).forEach { (duration, label) ->
                                FilterChip(minutes == duration, { minutes = duration }, label = { Text(stringResource(label)) }, border = null)
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(!limited, { limited = false }, label = { Text(stringResource(Res.string.ai_all_titles)) }, border = null)
                            FilterChip(limited, { limited = true }, label = { Text(stringResource(Res.string.ai_prefix_only)) },
                                border = null, modifier = Modifier.testTag("agent-limit"))
                        }
                        if (limited) TextField(prefix, { prefix = it }, singleLine = true,
                            label = { Text(stringResource(Res.string.ai_prefix_label)) }, modifier = Modifier.fillMaxWidth().testTag("agent-prefix"),
                            isError = prefix.isNotEmpty() && !isValidTitlePrefix(prefix))
                    }
                }
            },
            dismissButton = { TextButton(::decline, Modifier.testTag("agent-deny")) { Text(stringResource(Res.string.ca_deny)) } },
            confirmButton = {
                Button({
                    if (agents.pending === prompt && allowed) prompt.answer.complete(
                        if (prompt.namesOnly) Decision.Names(checkNotNull(environment))
                        else Decision.Login(selected.toList(), minutes, prefix.takeIf { limited })
                    )
                }, enabled = allowed, modifier = Modifier.testTag("agent-approve")) {
                    Text(stringResource(if (prompt.namesOnly) Res.string.ca_allow_once else Res.string.desktop_source_read))
                }
            },
        )
    }
}

@Composable
internal fun AgentCenter(bridge: DesktopLoginBridge, binary: File) {
    val agents = bridge.agents
    val clipboard = LocalClipboardManager.current
    var format by remember { mutableStateOf(McpClientFormat.JSON) }
    var copied by remember(format, agents.enabled) { mutableStateOf(false) }
    var temporary by remember { mutableStateOf(bridge.grant?.manage == false) }
    SettingsSectionCard(stringResource(Res.string.desktop_ai_connections)) {
        AgentRuleSettings(bridge)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(stringResource(Res.string.agent_on_demand), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(Res.string.agent_setup), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(agents.enabled, agents::setEnabled, Modifier.testTag("agent-switch"))
        }
        if (agents.failed) Text(stringResource(Res.string.desktop_access_retry), color = MaterialTheme.colorScheme.error)
        if (agents.enabled) {
            McpClientPicker(format) { format = it }
            FilledTonalButton({
                val args = listOf("desktop", "--client", agents.file.absolutePath, "mcp")
                clipboard.setText(AnnotatedString(format.render("monica-desktop", binary, args)))
                copied = true
            }, Modifier.testTag("agent-config")) {
                Text(stringResource(if (copied) Res.string.copied_to_clipboard else Res.string.agent_copy))
            }
            agents.active.forEach { lease -> key(lease) {
                var seconds by remember { mutableLongStateOf(lease.seconds) }
                LaunchedEffect(lease) { while (lease.live()) { seconds = lease.seconds; delay(1000) } }
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            val names = lease.scope.sources.map { it.displayName() }
                            Text("${names.joinToString(" · ")} · ${lease.client.toString().take(8)}", style = MaterialTheme.typography.titleSmall)
                            Text(lease.scope.prefix?.let { stringResource(Res.string.ai_active_prefix, it) }
                                ?: stringResource(Res.string.ai_all_titles))
                            Text("${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')} · " +
                                stringResource(Res.string.ai_requests_left, lease.remaining), style = MaterialTheme.typography.labelMedium)
                        }
                        TextButton({ agents.revoke(lease) }, Modifier.testTag("agent-revoke")) { Text(stringResource(Res.string.desktop_source_revoke)) }
                    }
                }
            } }
            if (agents.recent.isNotEmpty()) {
                Text(stringResource(Res.string.agent_recent), style = MaterialTheme.typography.titleSmall)
                agents.recent.forEach { event ->
                    val operation = stringResource(when (event.action) {
                        Action.SEARCH -> Res.string.search
                        Action.OPEN -> Res.string.providers_open
                        Action.NAMES -> Res.string.agent_keys
                        Action.REVOKE -> Res.string.desktop_source_revoke
                    })
                    val result = when {
                        event.declined -> " · " + stringResource(Res.string.agent_declined)
                        event.success -> ""
                        else -> " · " + stringResource(Res.string.kmp_ui_operation_failed)
                    }
                    Text("${event.time} · ${event.client} · $operation$result", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        FilterChip(temporary, { temporary = !temporary }, border = null, label = { Text(stringResource(Res.string.agent_manual)) })
        if (temporary) {
            Text(stringResource(Res.string.desktop_ai_scope), style = MaterialTheme.typography.bodySmall)
            DesktopSourceSettings(binary)
        }
    }
    EnvironmentSettings(bridge)
}

@Composable
private fun EnvironmentSettings(bridge: DesktopLoginBridge) {
    val state = bridge.state()?.takeIf { it.isUnlocked } ?: return
    val environments = bridge.agents.environments()
    var editing by remember { mutableStateOf(false) }
    var previous by remember { mutableStateOf<AgentEnvironment?>(null) }
    var name by remember { mutableStateOf("") }
    var keys by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    fun edit(env: AgentEnvironment?) {
        previous = env
        name = env?.name.orEmpty()
        keys = env?.keys.orEmpty().joinToString("\n")
        error = false
        editing = true
    }
    SettingsSectionCard(stringResource(Res.string.agent_environments), stringResource(Res.string.agent_env_help)) {
        if (!editing) {
            environments.forEach { env ->
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Text(env.name, style = MaterialTheme.typography.titleSmall)
                        Text(env.keys.joinToString(", "), style = MaterialTheme.typography.bodySmall)
                        FlowRow {
                            TextButton({ edit(env) }, Modifier.testTag("env-edit")) { Text(stringResource(Res.string.edit)) }
                            TextButton({ clipboard.setText(AnnotatedString(env.keys.joinToString("\n") { "$it=" })) }) {
                                Text(stringResource(Res.string.copy) + " .env.example")
                            }
                        }
                    }
                }
            }
            FilledTonalButton({ edit(null) }, Modifier.testTag("env-add")) { Text(stringResource(Res.string.add)) }
        } else {
            val validName = AgentEnvironment.validName(name) && environments.none {
                it.item.id != previous?.item?.id && it.name.equals(name.trim(), ignoreCase = true)
            }
            val validKeys = AgentEnvironment.parse(keys) != null
            TextField(name, { name = it }, label = { Text(stringResource(Res.string.name)) }, enabled = !saving,
                singleLine = true, isError = name.isNotEmpty() && !validName, modifier = Modifier.fillMaxWidth().testTag("env-name"))
            TextField(keys, { keys = it }, label = { Text(stringResource(Res.string.agent_keys)) }, enabled = !saving,
                minLines = 3, maxLines = 6, isError = keys.isNotEmpty() && !validKeys, modifier = Modifier.fillMaxWidth().testTag("env-keys"))
            if (error) Text(stringResource(Res.string.kmp_ui_operation_failed), color = MaterialTheme.colorScheme.error)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({
                    val current = bridge.agents.environments()
                    if (!state.isUnlocked || previous != null && previous !in current || current.any {
                            it.item.id != previous?.item?.id && it.name.equals(name.trim(), ignoreCase = true)
                        }) error = true
                    else {
                        saving = true
                        state.saveSecureItem(AgentEnvironment.build(previous, name, keys), false, false) { ok ->
                            saving = false
                            error = !ok
                            if (ok) editing = false
                        }
                    }
                }, enabled = validName && validKeys && !saving, modifier = Modifier.testTag("env-save")) { Text(stringResource(Res.string.save)) }
                TextButton({ editing = false }, enabled = !saving) { Text(stringResource(Res.string.cancel)) }
            }
        }
    }
}
