package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.AgentOperation
import com.monicapass.kmp.domain.AgentReadPolicy
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.platform.DesktopAgentConnections
import com.monicapass.kmp.platform.DesktopAgentConnections.Action
import com.monicapass.kmp.platform.DesktopAgentConnections.Event
import com.monicapass.kmp.platform.DesktopLoginBridge
import com.monicapass.kmp.platform.agentSite
import com.monicapass.kmp.ui.TrackDesktopModal
import com.monicapass.kmp.ui.components.ConnectedChoiceGroup
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.components.MonicaMorphingMedallion
import com.monicapass.kmp.ui.components.connectedRowShape
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopSectionHeader
import com.monicapass.kmp.ui.desktop.desktopFilledTextFieldColors
import com.monicapass.kmp.ui.icons.EntryIconContent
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
    Action.ORGANIZE -> Res.string.workflow_organize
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
private fun OperationChoices(
    selected: Set<AgentOperation>, site: Boolean, enabled: Boolean, change: (Set<AgentOperation>) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val actions = Action.entries.filter { it.operation != null && (!site || it.operation != AgentOperation.NAMES) }.distinctBy { it.operation }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale
        val columns = when {
            maxWidth < 355.dp * scale -> 1
            !site && maxWidth >= 530.dp * scale -> 3
            else -> 2
        }
        val rows = actions.chunked(columns)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            rows.forEachIndexed { rowIndex, row ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEachIndexed { index, action -> key(action) {
                        val op = checkNotNull(action.operation)
                        val checked = op in selected
                        val available = enabled && (op != AgentOperation.OPEN || AgentOperation.SEARCH in selected)
                        val accent = if (site) colors.tertiary else colors.primary
                        val weight = if (columns == 3 && op == AgentOperation.REVIEW) 2f else 1f
                        val outer = 20.dp
                        val inner = 5.dp
                        val shape = RoundedCornerShape(
                            topStart = if (index == 0 && rowIndex == 0) outer else inner,
                            topEnd = if (index == row.lastIndex && rowIndex == 0) outer else inner,
                            bottomStart = if (index == 0 && rowIndex == rows.lastIndex) outer else inner,
                            bottomEnd = if (index == row.lastIndex && rowIndex == rows.lastIndex) outer else inner,
                        )
                        Surface(
                            modifier = Modifier.weight(weight).fillMaxHeight(), shape = shape,
                            color = when {
                                site -> colors.surfaceContainerLowest
                                checked -> colors.primaryContainer
                                else -> colors.surfaceContainerHigh
                            },
                        ) {
                            Row(Modifier.fillMaxWidth().heightIn(min = if (site) 38.dp else 46.dp)
                                .testTag(if (site) "site-$op" else "global-$op")
                                .toggleable(checked, enabled = available, role = Role.Checkbox) { value ->
                                    val next = if (value) selected + op else selected - op
                                    change(if (AgentOperation.SEARCH in next) next else next - AgentOperation.OPEN)
                                }.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                Checkbox(checked, null, enabled = available, modifier = Modifier.size(20.dp),
                                    colors = CheckboxDefaults.colors(checkedColor = accent,
                                        checkmarkColor = if (site) colors.onTertiary else colors.onPrimary))
                                Text(stringResource(action.label()), style = MaterialTheme.typography.labelLarge,
                                    color = if (available) LocalContentColor.current else colors.onSurface.copy(alpha = .38f))
                            }
                        }
                    } }
                }
            }
        }
    }
}

@Composable
private fun PolicySwitch(
    tag: String, label: String, checked: Boolean, enabled: Boolean, icon: ImageVector,
    emphasis: Boolean = false, change: (Boolean) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().testTag(tag).toggleable(checked, enabled, Role.Switch, onValueChange = change)
        .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, null, Modifier.size(22.dp), tint = if (emphasis) colors.tertiary else colors.secondary)
        Text(label, Modifier.weight(1f), style = if (emphasis) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium)
        Switch(checked, null, enabled = enabled, colors = SwitchDefaults.colors(
            checkedTrackColor = if (emphasis) colors.tertiary else colors.secondary,
            checkedThumbColor = if (emphasis) colors.onTertiary else colors.onSecondary,
        ))
    }
}

@Composable
private fun ApprovalTimeout(seconds: Int, saving: Boolean, change: (Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val timeouts = listOf(25, 60, 120)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 540.dp * LocalDensity.current.fontScale
        @Composable fun timeoutLabel() {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Timer, null, Modifier.size(20.dp), tint = colors.secondary)
                Text(stringResource(Res.string.agent_wait), style = MaterialTheme.typography.titleSmall)
            }
        }
        @Composable fun timeoutChoices() {
            ConnectedChoiceGroup(
                labels = timeouts.map { stringResource(Res.string.settings_security_duration_seconds, it) },
                selectedIndex = timeouts.indexOf(seconds), compact = true,
                enabled = { !saving }, itemModifier = { Modifier.testTag("agent-wait-" + timeouts[it]) },
            ) { change(timeouts[it]) }
        }
        if (wide) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(Modifier.weight(1f)) { timeoutLabel() }
            Box(Modifier.weight(2f)) { timeoutChoices() }
        } else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            timeoutLabel()
            timeoutChoices()
        }
    }
}

@Composable
private fun SitePermissions(
    host: String, operations: Set<AgentOperation>, saving: Boolean,
    remove: () -> Unit, change: (Set<AgentOperation>) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = DesktopExpressive.pane, color = colors.surfaceContainerLowest) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 3.dp, vertical = 3.dp)) {
            Row(Modifier.padding(start = 10.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                EntryIconContent(VaultEntry.ICON_TYPE_NONE, null, website = host,
                    defaultIcon = MonicaIcons.Field.website, size = 20.dp)
                Text(host, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                IconButton(remove,
                    Modifier.testTag("agent-host-remove"), enabled = !saving) {
                    Icon(MonicaIcons.Action.delete, stringResource(Res.string.remove) + " · " + host,
                        Modifier.size(19.dp), tint = colors.error)
                }
            }
            HorizontalDivider(color = colors.outlineVariant.copy(alpha = .45f), modifier = Modifier.padding(horizontal = 12.dp))
            OperationChoices(operations, site = true, enabled = !saving, change = change)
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
    val duplicate = site != null && site in draft.sites
    val valid = site != null && !duplicate && draft.sites.size < 128
    val colors = MaterialTheme.colorScheme
    AgentDialog(
        tag = "agent-policy-dialog", width = 656.dp,
        onDismissRequest = { if (!saving) dismiss() },
        title = {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                MonicaMorphingMedallion(
                    icon = MonicaIcons.Settings.tune, active = draft != initial,
                    idlePolygon = MaterialShapes.Cookie9Sided, activePolygon = MaterialShapes.Sunny,
                    containerColor = colors.primary, contentColor = colors.onPrimary,
                    size = 52.dp, iconSize = 26.dp, rotationDegrees = 0f,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(stringResource(Res.string.agent_policy), style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold)
                    Text(stringResource(Res.string.agent_policy_help), style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                }
            }
        },
        text = {
            ApprovalTimeout(draft.approvalSeconds, saving) { draft = draft.copy(approvalSeconds = it) }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(MonicaIcons.Settings.permissions, null, Modifier.size(20.dp), tint = colors.primary)
                    Text(stringResource(Res.string.actions), style = MaterialTheme.typography.titleSmall)
                }
                OperationChoices(draft.operations, site = false, enabled = !saving) { draft = draft.copy(operations = it) }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Surface(shape = connectedRowShape(true, false),
                    color = if (draft.restrictSites) colors.tertiaryContainer else colors.surfaceContainerHigh) {
                    Column {
                        PolicySwitch("agent-restrict", stringResource(Res.string.agent_sites), draft.restrictSites,
                            !saving, MonicaIcons.Field.website, emphasis = true) { draft = draft.copy(restrictSites = it) }
                        if (draft.restrictSites) {
                            Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Text(stringResource(Res.string.agent_sites_help), Modifier.padding(horizontal = 3.dp),
                                    style = MaterialTheme.typography.bodySmall)
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextField(input, { input = it }, Modifier.weight(1f).testTag("agent-host"),
                                        label = { Text(stringResource(if (duplicate) Res.string.duplicate_short else Res.string.website)) },
                                        singleLine = true,
                                        trailingIcon = if (input.isNotBlank() && !valid) {
                                            { Icon(MonicaIcons.Field.warning, null, Modifier.size(20.dp)) }
                                        } else null,
                                        enabled = !saving, isError = input.isNotBlank() && !valid, shape = DesktopExpressive.field,
                                        colors = desktopFilledTextFieldColors(colors.surfaceContainerLowest))
                                    Button({
                                        draft = draft.copy(sites = draft.sites + (checkNotNull(site) to setOf(AgentOperation.SEARCH)))
                                        input = ""
                                    }, modifier = Modifier.testTag("agent-host-add"), enabled = valid && !saving,
                                        colors = ButtonDefaults.buttonColors(containerColor = colors.tertiary, contentColor = colors.onTertiary),
                                        contentPadding = PaddingValues(horizontal = 16.dp), shapes = ButtonDefaults.shapes()) {
                                        Icon(MonicaIcons.Action.add, null, Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(Res.string.add))
                                    }
                                }
                                draft.sites.forEach { (host, operations) ->
                                    key(host) {
                                        SitePermissions(host, operations, saving,
                                            remove = { draft = draft.copy(sites = draft.sites - host) },
                                            change = { draft = draft.copy(sites = draft.sites + (host to it)) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Surface(shape = connectedRowShape(false, true), color = colors.surfaceContainerHigh) {
                    PolicySwitch("agent-keep", stringResource(Res.string.agent_keep_history), draft.keepHistory,
                        !saving, MonicaIcons.Action.history) { draft = draft.copy(keepHistory = it) }
                }
            }
            if (error) Text(stringResource(Res.string.desktop_access_retry), color = colors.error)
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
            }, modifier = Modifier.testTag("agent-policy-save").heightIn(min = 46.dp), shapes = ButtonDefaults.shapes(),
                enabled = draft != initial && !saving && (!draft.restrictSites || input.isBlank())) {
                Icon(MonicaIcons.Action.check, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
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
