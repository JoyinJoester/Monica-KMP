package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.AgentOperation
import com.monicapass.kmp.domain.AgentReadPolicy
import com.monicapass.kmp.platform.DesktopAgentConnections
import com.monicapass.kmp.platform.DesktopAgentConnections.Action
import com.monicapass.kmp.platform.DesktopAgentConnections.Event
import com.monicapass.kmp.platform.DesktopLoginBridge
import com.monicapass.kmp.platform.agentSite
import com.monicapass.kmp.ui.TrackDesktopModal
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal fun Action.label() = when (this) {
    Action.SEARCH -> Res.string.search
    Action.OPEN -> Res.string.providers_open
    Action.REVIEW -> Res.string.agent_review_open
    Action.ONCE -> Res.string.ca_allow_once
    Action.GRANT -> Res.string.permission_status_granted
    Action.NAMES -> Res.string.agent_keys
    Action.REVOKE -> Res.string.desktop_source_revoke
    Action.PAUSE -> Res.string.agent_pause
    Action.RESUME -> Res.string.agent_resume
}

@Composable
internal fun AgentPolicyControls(bridge: DesktopLoginBridge) {
    val app = bridge.state()?.takeIf { it.isUnlocked } ?: return
    key(app, app.desktopSessionVersion) {
        var editing by remember { mutableStateOf(false) }
        var history by remember { mutableStateOf(false) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({ editing = true }, Modifier.testTag("agent-policy")) {
                Icon(MonicaIcons.Field.security, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.agent_policy))
            }
            OutlinedButton({ history = true }, Modifier.testTag("agent-audit")) {
                Icon(MonicaIcons.Action.history, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.agent_audit))
            }
        }
        if (bridge.agents.audit.failed) Text(stringResource(Res.string.agent_audit_failed), color = MaterialTheme.colorScheme.error)
        if (editing) PolicyEditor(bridge, remember { app.agentReadPolicy }) { editing = false }
        if (history) AuditViewer(bridge.agents) { history = false }
    }
}

@Composable
private fun OperationChips(selected: Set<AgentOperation>, site: Boolean, enabled: Boolean, change: (Set<AgentOperation>) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Action.entries.forEach { action ->
            val op = action.operation ?: return@forEach
            if (site && op == AgentOperation.NAMES) return@forEach
            ExpressiveFilterChip(
                selected = op in selected,
                enabled = enabled && (op != AgentOperation.OPEN || AgentOperation.SEARCH in selected),
                onClick = {
                    val next = if (op in selected) selected - op else selected + op
                    change(if (AgentOperation.SEARCH in next) next else next - AgentOperation.OPEN)
                },
                label = { Text(stringResource(action.label())) },
                modifier = Modifier.testTag(if (site) "site-$op" else "global-$op"),
            )
        }
    }
}

@Composable
private fun PolicyEditor(bridge: DesktopLoginBridge, initial: AgentReadPolicy, dismiss: () -> Unit) {
    TrackDesktopModal()
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf(initial) }
    var input by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val saving = bridge.updatingRules
    val site = agentSite(input)
    val valid = site != null && site !in draft.sites && draft.sites.size < 128
    AlertDialog(
        modifier = Modifier.testTag("agent-policy-dialog"),
        shape = DesktopExpressive.dialog,
        onDismissRequest = { if (!saving) dismiss() },
        title = { Text(stringResource(Res.string.agent_policy)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(Res.string.agent_wait), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(25, 60, 120).forEach { seconds ->
                        ExpressiveFilterChip(draft.approvalSeconds == seconds, { draft = draft.copy(approvalSeconds = seconds) },
                            label = { Text(stringResource(Res.string.settings_security_duration_seconds, seconds)) },
                            enabled = !saving, modifier = Modifier.testTag("agent-wait-$seconds"))
                    }
                }
                Text(stringResource(Res.string.agent_policy_help), style = MaterialTheme.typography.bodySmall)
                OperationChips(draft.operations, false, !saving) { draft = draft.copy(operations = it) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.agent_sites), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Switch(draft.restrictSites, { draft = draft.copy(restrictSites = it) }, Modifier.testTag("agent-restrict"), enabled = !saving)
                }
                if (draft.restrictSites) {
                    Text(stringResource(Res.string.agent_sites_help), style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(input, { input = it }, Modifier.weight(1f).testTag("agent-host"),
                            label = { Text(stringResource(Res.string.website)) }, singleLine = true,
                            enabled = !saving, isError = input.isNotBlank() && !valid, shape = DesktopExpressive.field)
                        FilledTonalButton({
                            draft = draft.copy(sites = draft.sites + (checkNotNull(site) to setOf(AgentOperation.SEARCH)))
                            input = ""
                        }, Modifier.testTag("agent-host-add"), enabled = valid && !saving) { Text(stringResource(Res.string.add)) }
                    }
                    draft.sites.forEach { (host, operations) -> key(host) {
                        Surface(shape = DesktopExpressive.pane, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(host, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                    TextButton({ draft = draft.copy(sites = draft.sites - host) },
                                        Modifier.testTag("agent-host-remove"), enabled = !saving) { Text(stringResource(Res.string.remove)) }
                                }
                                OperationChips(operations, true, !saving) { draft = draft.copy(sites = draft.sites + (host to it)) }
                            }
                        }
                    } }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.agent_keep_history), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    Switch(draft.keepHistory, { draft = draft.copy(keepHistory = it) }, Modifier.testTag("agent-keep"), enabled = !saving)
                }
                if (error) Text(stringResource(Res.string.desktop_access_retry), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(dismiss, enabled = !saving) { Text(stringResource(Res.string.cancel)) } },
        confirmButton = {
            Button({
                scope.launch {
                    try {
                        bridge.saveRules(initial, draft)
                        dismiss()
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { error = true }
                }
            }, Modifier.testTag("agent-policy-save"), enabled = draft != initial && !saving && (!draft.restrictSites || input.isBlank())) {
                Text(stringResource(Res.string.save))
            }
        },
    )
}

@Composable
private fun AuditViewer(agents: DesktopAgentConnections, dismiss: () -> Unit) {
    TrackDesktopModal()
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf(emptyList<Event>()) }
    var failed by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var action by remember { mutableStateOf<Action?>(null) }
    var success by remember { mutableStateOf<Boolean?>(null) }
    var client by remember { mutableStateOf("") }
    LaunchedEffect(agents.audit.version) {
        try {
            saved = agents.audit.history()
            failed = false
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    val events = agents.recent + saved.filterNot { it in agents.recent }
    val visible = events.filter { (action == null || it.action == action) && (success == null || it.success == success) &&
        it.client.contains(client.trim(), ignoreCase = true) }
    AlertDialog(
        modifier = Modifier.testTag("agent-audit-dialog"),
        shape = DesktopExpressive.dialog,
        onDismissRequest = dismiss,
        title = { Text(stringResource(Res.string.agent_audit) + " · " + visible.size) },
        text = {
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    OutlinedTextField(client, { client = it }, Modifier.fillMaxWidth().testTag("audit-client"),
                        singleLine = true, label = { Text(stringResource(Res.string.agent_client_id)) }, shape = DesktopExpressive.field)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        events.map { it.action }.distinct().forEach { option ->
                            ExpressiveFilterChip(action == option, { action = option.takeUnless { it == action } },
                                label = { Text(stringResource(option.label())) }, modifier = Modifier.testTag("audit-$option"))
                        }
                    }
                    HorizontalDivider()
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(null to Res.string.filter_all, true to Res.string.agent_success, false to Res.string.agent_unsuccessful).forEach { (value, label) ->
                            ExpressiveFilterChip(success == value, { success = value }, label = { Text(stringResource(label)) },
                                modifier = Modifier.testTag("audit-result-$value"))
                        }
                    }
                    if (failed) Text(stringResource(Res.string.agent_audit_failed), color = MaterialTheme.colorScheme.error)
                    if (visible.isEmpty()) Text(stringResource(Res.string.no_results))
                }
                items(visible) { event ->
                    Row(Modifier.fillMaxWidth().testTag("audit-entry"), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(event.action.label()), style = MaterialTheme.typography.titleSmall)
                            Text(event.time.replace('T', ' ') + "  ·  " + event.client, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(stringResource(when {
                            event.success -> Res.string.agent_success
                            event.declined -> Res.string.agent_declined
                            else -> Res.string.sync_status_failed_badge
                        }), color = if (event.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        dismissButton = {
            TextButton({ confirm = true }, Modifier.testTag("audit-clear"), enabled = events.isNotEmpty()) { Text(stringResource(Res.string.clear)) }
        },
        confirmButton = { TextButton(dismiss, Modifier.testTag("audit-close")) { Text(stringResource(Res.string.close)) } },
    )
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text(stringResource(Res.string.agent_clear_history)) },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(Res.string.cancel)) } },
        confirmButton = {
            TextButton({
                confirm = false
                scope.launch {
                    try { agents.clearHistory(); saved = emptyList() }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { failed = true }
                }
            }, Modifier.testTag("audit-confirm")) { Text(stringResource(Res.string.clear)) }
        })
}
