package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.domain.AgentLocation
import com.monicapass.kmp.domain.AgentLocation.Kind
import com.monicapass.kmp.domain.AgentReadPolicy
import com.monicapass.kmp.platform.AgentCatalog
import com.monicapass.kmp.platform.DesktopLoginBridge
import com.monicapass.kmp.ui.components.DesktopToolbarSearch
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun AgentRuleSummary(bridge: DesktopLoginBridge) {
    val policy = bridge.state()?.agentReadPolicy ?: return
    val inclusion = if (policy.allowOnly) stringResource(Res.string.agent_rules_allow) + " · " + policy.allow.size
        else stringResource(Res.string.ai_all_titles)
    Text("$inclusion   /   " + stringResource(Res.string.agent_rules_deny) + " · " + policy.deny.size,
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun AgentRuleSettings(bridge: DesktopLoginBridge) {
    val app = bridge.state()?.takeIf { it.isUnlocked } ?: return
    var open by remember(app, app.desktopSessionVersion) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(Res.string.agent_rules_scope), style = MaterialTheme.typography.titleSmall)
            AgentRuleSummary(bridge)
        }
        FilledTonalButton({ open = true }, Modifier.testTag("agent-rules")) {
            Icon(MonicaIcons.Settings.tune, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(Res.string.edit))
        }
    }
    if (open) AgentRuleEditor(bridge, app.agentReadPolicy) { open = false }
}

private class Choice(val location: AgentLocation, val name: String, val path: String)

@Composable
private fun AgentRuleEditor(bridge: DesktopLoginBridge, initial: AgentReadPolicy, dismiss: () -> Unit) {
    val sources = remember { bridge.choices() }
    val names = sources.associate { it.sourceId to it.displayName() }
    val unavailable = stringResource(Res.string.permission_status_unavailable)
    var data by remember { mutableStateOf<Map<String, AgentCatalog>?>(null) }
    var error by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(initial) }
    var block by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var selectedOnly by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val saving = bridge.updatingRules
    val selected = if (block) draft.deny else draft.allow
    LaunchedEffect(Unit) {
        try {
            data = sources.associate { it.sourceId to checkNotNull(it.catalog).invoke() }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = true }
    }
    val current = sources.all { it.current() }
    val choices = remember(data, names) {
        buildList<Choice> {
            for ((source, catalog) in data.orEmpty()) {
                val vault = names.getValue(source)
                add(Choice(AgentLocation(source), vault, ""))
                catalog.folderNames.forEach { (id, name) ->
                    add(Choice(AgentLocation(source, Kind.FOLDER, id), name, vault))
                }
                catalog.rows.forEach { item ->
                    if (catalog.path(item.folderId) != null) {
                        val folder = item.folderId?.let(catalog.folderNames::get)
                        add(Choice(AgentLocation(source, Kind.ITEM, item.id), item.title,
                            listOfNotNull(vault, folder).joinToString(" / ")))
                    }
                }
            }
            val known = mapTo(hashSetOf<AgentLocation>()) { it.location }
            for (missing in (initial.allow + initial.deny) - known) {
                add(Choice(missing, unavailable, names[missing.source].orEmpty()))
            }
        }
    }
    val count = remember(draft, data) {
        data.orEmpty().entries.sumOf { (key, catalog) -> catalog.rows.count { catalog.matches(it, key, draft) } }
    }
    val visible = remember(choices, query, selectedOnly, selected) {
        choices.filter { (!selectedOnly || it.location in selected) &&
            (it.name.contains(query, true) || it.path.contains(query, true)) }
    }
    fun toggle(location: AgentLocation) {
        val next = if (location in selected) selected - location else selected + location
        draft = if (block) draft.copy(deny = next) else draft.copy(allow = next, allowOnly = true)
    }
    Dialog(onDismissRequest = { if (!saving) dismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val colors = MaterialTheme.colorScheme
        Surface(Modifier.padding(16.dp).widthIn(max = 600.dp).fillMaxWidth().heightIn(max = 660.dp)
            .testTag("agent-rule-editor"), shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainerLow) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.agent_rules_scope), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(Res.string.agent_rules_help), style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
                Row(Modifier.fillMaxWidth().toggleable(draft.allowOnly, enabled = !saving, role = Role.Switch,
                    onValueChange = { draft = draft.copy(allowOnly = it) }).testTag("agent-only"),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.agent_rules_only), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                    Switch(draft.allowOnly, null)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!block, { block = false }, enabled = !saving, border = null,
                        modifier = Modifier.testTag("agent-allow-list"),
                        label = { Text(stringResource(Res.string.agent_rules_allow) + " · " + draft.allow.size) })
                    FilterChip(block, { block = true }, enabled = !saving, border = null,
                        modifier = Modifier.testTag("agent-deny-list"),
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = colors.errorContainer,
                            selectedLabelColor = colors.onErrorContainer),
                        label = { Text(stringResource(Res.string.agent_rules_deny) + " · " + draft.deny.size) })
                    FilterChip(selectedOnly, { selectedOnly = !selectedOnly }, enabled = !saving, border = null,
                        modifier = Modifier.testTag("agent-selected-only"),
                        label = { Text(stringResource(Res.string.local_settings_selected)) },
                        leadingIcon = { if (selectedOnly) Icon(MonicaIcons.Action.check, null, Modifier.size(16.dp)) })
                }
                DesktopToolbarSearch(query, { query = it }, stringResource(Res.string.search), wide = false,
                    modifier = Modifier.fillMaxWidth(), registerShortcut = false, searchTag = "agent-rule-search",
                    clearTag = "agent-rule-clear", backEnabled = query.isNotEmpty())
                LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth().heightIn(min = 136.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (visible.isEmpty()) item {
                        Text(stringResource(if (data == null && !error) Res.string.loading else Res.string.no_results),
                            Modifier.padding(12.dp), color = colors.onSurfaceVariant)
                    }
                    items(visible, key = { it.location }) { choice ->
                        val checked = choice.location in selected
                        val (icon, type) = when (choice.location.kind) {
                            Kind.VAULT -> MonicaIcons.Settings.storage to Res.string.ca_source
                            Kind.FOLDER -> MonicaIcons.Action.folder to Res.string.providers_folder
                            Kind.ITEM -> MonicaIcons.Navigation.passwords to Res.string.providers_type_login
                        }
                        Surface(shape = MaterialTheme.shapes.medium, color = when {
                            !checked -> colors.surfaceContainerLowest
                            block -> colors.errorContainer
                            else -> colors.secondaryContainer
                        }) {
                            Row(Modifier.fillMaxWidth().toggleable(checked, enabled = !saving && current,
                                role = Role.Checkbox, onValueChange = { toggle(choice.location) })
                                .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Icon(icon, stringResource(type), Modifier.size(20.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(choice.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (choice.path.isNotEmpty()) Text(choice.path, style = MaterialTheme.typography.bodySmall,
                                        color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                Checkbox(checked, null, colors = CheckboxDefaults.colors(checkedColor = if (block) colors.error else colors.primary))
                            }
                        }
                    }
                }
                if (!current || error) Text(stringResource(Res.string.desktop_access_retry), color = colors.error)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(Res.string.agent_rules_count, count), Modifier.weight(1f),
                        style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                    TextButton(dismiss, enabled = !saving) { Text(stringResource(Res.string.cancel)) }
                    Button({
                        scope.launch {
                            try {
                                bridge.saveRules(initial, draft)
                                dismiss()
                            } catch (e: CancellationException) { throw e }
                            catch (_: Exception) { error = true }
                        }
                    }, enabled = !saving && current && data != null && draft != initial,
                        modifier = Modifier.testTag("agent-rule-save")) { Text(stringResource(Res.string.save)) }
                }
            }
        }
    }
}
