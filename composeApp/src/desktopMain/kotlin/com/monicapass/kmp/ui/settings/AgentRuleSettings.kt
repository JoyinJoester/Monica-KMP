package com.monicapass.kmp.ui.settings

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.domain.AgentLocation
import com.monicapass.kmp.domain.AgentLocation.Kind
import com.monicapass.kmp.domain.AgentReadPolicy
import com.monicapass.kmp.platform.AgentCatalog
import com.monicapass.kmp.platform.DesktopLoginBridge
import com.monicapass.kmp.ui.TrackDesktopModal
import com.monicapass.kmp.ui.components.DesktopToolbarSearch
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.components.connectedRowShape
import com.monicapass.kmp.ui.desktop.DesktopBannerTone
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopInlineBanner
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.DesktopMetaPill
import com.monicapass.kmp.ui.desktop.desktopHairlineColor
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.desktop.rememberDesktopEntrance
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
    val sites = if (policy.restrictSites) "   /   " + stringResource(Res.string.agent_sites) + " · " + policy.sites.size else ""
    Text("$inclusion   /   " + stringResource(Res.string.agent_rules_deny) + " · " + policy.deny.size + sites,
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AgentRuleSettings(bridge: DesktopLoginBridge) {
    val app = bridge.state()?.takeIf { it.isUnlocked } ?: return
    var open by remember(app, app.desktopSessionVersion) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainer,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.size(38.dp),
                shape = RoundedCornerShape(12.dp),
                color = colors.primaryContainer,
                contentColor = colors.onPrimaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(MonicaIcons.Settings.tune, null, Modifier.size(19.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    stringResource(Res.string.agent_rules_scope),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                AgentRuleSummary(bridge)
            }
            FilledTonalButton(
                onClick = { open = true },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.testTag("agent-rules"),
            ) {
                Icon(MonicaIcons.Action.edit, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(Res.string.edit))
            }
        }
    }
    if (open) AgentRuleEditor(bridge, app.agentReadPolicy) { open = false }
}

private class Choice(val location: AgentLocation, val name: String, val path: String)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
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
    TrackDesktopModal()
    Dialog(onDismissRequest = { if (!saving) dismiss() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val colors = MaterialTheme.colorScheme
        val listState = rememberLazyListState()
        val motion = desktopMotionEnabled()
        val denyChipTarget = if (block) DesktopExpressive.chipRadiusSelected else DesktopExpressive.chipRadiusIdle
        val denyChipRadius by animateDpAsState(
            targetValue = denyChipTarget,
            animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
            label = "DenyChipRadius",
        )
        Surface(
            Modifier
                .padding(16.dp)
                .widthIn(max = 620.dp)
                .fillMaxWidth()
                .heightIn(max = 680.dp)
                .then(rememberDesktopEntrance(Unit, modal = true))
                .testTag("agent-rule-editor"),
            shape = DesktopExpressive.dialog,
            color = colors.surfaceContainerLow,
            shadowElevation = 16.dp,
        ) {
            Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        modifier = Modifier.size(38.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = colors.primaryContainer,
                        contentColor = colors.onPrimaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(MonicaIcons.Settings.tune, null, Modifier.size(20.dp))
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            stringResource(Res.string.agent_rules_scope),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            stringResource(Res.string.agent_rules_help),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = colors.surfaceContainerHighest.copy(alpha = 0.65f),
                    ) {
                        IconButton(
                            onClick = { if (!saving) dismiss() },
                            enabled = !saving,
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                MonicaIcons.Action.clear,
                                stringResource(Res.string.close),
                                Modifier.size(16.dp),
                                tint = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
                Surface(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)),
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceContainer,
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .toggleable(
                                draft.allowOnly,
                                enabled = !saving,
                                role = Role.Switch,
                                onValueChange = { draft = draft.copy(allowOnly = it) },
                            )
                            .testTag("agent-only")
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            stringResource(Res.string.agent_rules_only),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium,
                        )
                        Switch(draft.allowOnly, null)
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ExpressiveFilterChip(
                        selected = !block,
                        onClick = { block = false },
                        enabled = !saving,
                        selectionRole = Role.RadioButton,
                        modifier = Modifier.testTag("agent-allow-list"),
                        label = { Text(stringResource(Res.string.agent_rules_allow) + " · " + draft.allow.size) },
                    )
                    FilterChip(
                        selected = block,
                        onClick = { block = true },
                        enabled = !saving,
                        border = null,
                        shape = RoundedCornerShape(if (motion) denyChipRadius else denyChipTarget),
                        modifier = Modifier.testTag("agent-deny-list"),
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = colors.surfaceContainer,
                            labelColor = colors.onSurfaceVariant,
                            selectedContainerColor = colors.errorContainer,
                            selectedLabelColor = colors.onErrorContainer,
                        ),
                        label = { Text(stringResource(Res.string.agent_rules_deny) + " · " + draft.deny.size) },
                    )
                    ExpressiveFilterChip(
                        selected = selectedOnly,
                        onClick = { selectedOnly = !selectedOnly },
                        enabled = !saving,
                        modifier = Modifier.testTag("agent-selected-only"),
                        label = { Text(stringResource(Res.string.local_settings_selected)) },
                        leadingIcon = if (selectedOnly) ({ Icon(MonicaIcons.Action.check, null, Modifier.size(16.dp)) }) else null,
                    )
                }
                DesktopToolbarSearch(query, { query = it }, stringResource(Res.string.search), wide = false,
                    modifier = Modifier.fillMaxWidth(), registerShortcut = false, searchTag = "agent-rule-search",
                    clearTag = "agent-rule-clear", backEnabled = query.isNotEmpty())
                Box(Modifier.weight(1f, fill = false).fillMaxWidth().heightIn(min = 136.dp)) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (visible.isEmpty()) item {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = colors.surfaceContainer,
                            ) {
                                Text(
                                    stringResource(if (data == null && !error) Res.string.loading else Res.string.no_results),
                                    Modifier.padding(16.dp),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }
                        itemsIndexed(visible, key = { _, item -> item.location }) { index, choice ->
                            val checked = choice.location in selected
                            val (icon, type) = when (choice.location.kind) {
                                Kind.VAULT -> MonicaIcons.Settings.storage to Res.string.ca_source
                                Kind.FOLDER -> MonicaIcons.Action.folder to Res.string.providers_folder
                                Kind.ITEM -> MonicaIcons.Navigation.passwords to Res.string.providers_type_login
                            }
                            val rowShape = connectedRowShape(index == 0, index == visible.lastIndex, outer = 16.dp, inner = 5.dp)
                            val rowColor = when {
                                !checked -> colors.surfaceContainer
                                block -> colors.errorContainer
                                else -> colors.secondaryContainer
                            }
                            val badgeBg = when {
                                !checked -> colors.surfaceContainerHigh
                                block -> colors.error.copy(alpha = 0.16f)
                                else -> colors.primary.copy(alpha = 0.14f)
                            }
                            val badgeFg = when {
                                !checked -> colors.onSurfaceVariant
                                block -> colors.onErrorContainer
                                else -> colors.onSecondaryContainer
                            }
                            Surface(
                                modifier = Modifier.fillMaxWidth().clip(rowShape),
                                shape = rowShape,
                                color = rowColor,
                            ) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .toggleable(
                                            checked,
                                            enabled = !saving && current,
                                            role = Role.Checkbox,
                                            onValueChange = { toggle(choice.location) },
                                        )
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Surface(
                                        modifier = Modifier.size(32.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        color = badgeBg,
                                        contentColor = badgeFg,
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(icon, stringResource(type), Modifier.size(17.dp))
                                        }
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            choice.name,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (checked) FontWeight.Medium else FontWeight.Normal,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (choice.path.isNotEmpty()) Text(
                                            choice.path,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Checkbox(
                                        checked,
                                        null,
                                        colors = CheckboxDefaults.colors(checkedColor = if (block) colors.error else colors.primary),
                                    )
                                }
                            }
                        }
                    }
                    DesktopListScrollbar(listState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
                if (!current || error) {
                    DesktopInlineBanner(
                        icon = MonicaIcons.Field.warning,
                        message = stringResource(Res.string.desktop_access_retry),
                        tone = DesktopBannerTone.ERROR,
                    )
                }
                HorizontalDivider(color = desktopHairlineColor())
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.weight(1f)) {
                        DesktopMetaPill(
                            label = stringResource(Res.string.agent_rules_count, count),
                            containerColor = colors.surfaceContainerHigh,
                            contentColor = colors.onSurfaceVariant,
                        )
                    }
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
                        shapes = ButtonDefaults.shapes(),
                        modifier = Modifier.testTag("agent-rule-save")) { Text(stringResource(Res.string.save)) }
                }
            }
        }
    }
}
