package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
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
import com.monicapass.kmp.ui.components.MonicaMorphingMedallion
import com.monicapass.kmp.ui.components.ConnectedChoiceGroup
import com.monicapass.kmp.ui.components.monicaContentSizeMotion
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopSectionHeader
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
    Action.REPORT -> Res.string.ai_health_report
    Action.REVOKE -> Res.string.desktop_source_revoke
    Action.PAUSE -> Res.string.agent_pause
    Action.RESUME -> Res.string.agent_resume
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AgentPolicyControls(bridge: DesktopLoginBridge) {
    val app = bridge.state()?.takeIf { it.isUnlocked } ?: return
    key(app, app.desktopSessionVersion) {
        var rules by remember { mutableStateOf(false) }
        var editing by remember { mutableStateOf(false) }
        var history by remember { mutableStateOf(false) }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = maxWidth >= 680.dp * LocalDensity.current.fontScale
            @Composable
            fun tiles(scope: Modifier, policy: Modifier) {
                AgentRuleTile(bridge, scope, rules) { rules = true }
                AgentActionTile(stringResource(Res.string.agent_policy), MonicaIcons.Field.security,
                    "agent-policy", editing, { editing = true }, policy)
                AgentActionTile(stringResource(Res.string.agent_audit), MonicaIcons.Action.history,
                    "agent-audit", history, { history = true }, policy)
            }
            if (wide) {
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    tiles(Modifier.weight(1.22f).fillMaxHeight(), Modifier.weight(1f).fillMaxHeight())
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    tiles(Modifier.fillMaxWidth(), Modifier.fillMaxWidth())
                }
            }
        }
        if (bridge.agents.audit.failed) Text(stringResource(Res.string.agent_audit_failed), color = MaterialTheme.colorScheme.error)
        val agents = bridge.agents
        if (agents.enabled && agents.recent.isNotEmpty()) {
            val preview = agents.recent.take(3)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                DesktopSectionHeader(
                    title = stringResource(Res.string.agent_recent),
                    icon = MonicaIcons.Action.history,
                    trailing = {
                        TextButton({ history = true }, Modifier.testTag("agent-all-activity")) {
                            Text(stringResource(Res.string.filter_all))
                            Spacer(Modifier.width(6.dp))
                            Icon(MonicaIcons.Navigation.forward, null, Modifier.size(16.dp))
                        }
                    },
                )
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val inline = maxWidth >= 520.dp * LocalDensity.current.fontScale
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        preview.forEachIndexed { index, event ->
                            AgentActivityRow(event, index, preview.size, showDate = false,
                                modifier = Modifier.testTag("agent-recent-entry"), inline = inline)
                        }
                    }
                }
            }
        }
        if (rules) AgentRuleEditor(bridge, app.agentReadPolicy) { rules = false }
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        onDismissRequest = { if (!saving) dismiss() },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val colors = MaterialTheme.colorScheme
                MonicaMorphingMedallion(
                    icon = if (draft.restrictSites) MonicaIcons.Field.website else MonicaIcons.Field.security,
                    active = draft.restrictSites,
                    idlePolygon = MaterialShapes.Cookie7Sided,
                    activePolygon = MaterialShapes.Clover4Leaf,
                    containerColor = if (draft.restrictSites) colors.primary else colors.primaryContainer,
                    contentColor = if (draft.restrictSites) colors.onPrimary else colors.onPrimaryContainer,
                    size = 44.dp,
                )
                Text(stringResource(Res.string.agent_policy))
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).monicaContentSizeMotion(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(stringResource(Res.string.agent_wait), style = MaterialTheme.typography.titleSmall)
                val timeouts = listOf(25, 60, 120)
                ConnectedChoiceGroup(
                    labels = timeouts.map { stringResource(Res.string.settings_security_duration_seconds, it) },
                    selectedIndex = timeouts.indexOf(draft.approvalSeconds),
                    enabled = { !saving },
                    itemModifier = { Modifier.testTag("agent-wait-" + timeouts[it]) },
                ) { draft = draft.copy(approvalSeconds = timeouts[it]) }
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
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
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
                    val results = listOf(null, true, false)
                    ConnectedChoiceGroup(
                        labels = listOf(stringResource(Res.string.filter_all), stringResource(Res.string.agent_success),
                            stringResource(Res.string.agent_unsuccessful)),
                        selectedIndex = results.indexOf(success),
                        itemModifier = { Modifier.testTag("audit-result-" + results[it]) },
                    ) { success = results[it] }
                    if (failed) Text(stringResource(Res.string.agent_audit_failed), color = MaterialTheme.colorScheme.error)
                    if (visible.isEmpty()) Text(stringResource(Res.string.no_results))
                }
                itemsIndexed(visible) { index, event ->
                    AgentActivityRow(event, index, visible.size, showDate = true, modifier = Modifier.testTag("audit-entry"))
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
