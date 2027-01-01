package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.AgentOperation
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.platform.DesktopAgentConnections.Action
import com.monicapass.kmp.platform.DesktopAgentConnections.Decision
import com.monicapass.kmp.ui.components.ConnectedChoiceGroup
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.components.MonicaMorphingMedallion
import com.monicapass.kmp.ui.components.connectedRowShape
import com.monicapass.kmp.ui.components.monicaContentSizeMotion
import com.monicapass.kmp.ui.components.rememberConnectedRowShape
import com.monicapass.kmp.ui.desktop.DesktopBannerTone
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopInlineBanner
import com.monicapass.kmp.ui.desktop.DesktopMetaPill
import com.monicapass.kmp.ui.desktop.DesktopSectionHeader
import com.monicapass.kmp.ui.desktop.desktopFilledTextFieldColors
import com.monicapass.kmp.ui.icons.EntryIconContent
import com.monicapass.kmp.ui.icons.MonicaIcons
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AgentRequestHost(bridge: DesktopLoginBridge) {
    val agents = bridge.agents
    agents.organization?.let { preview ->
        if (bridge.state()?.isUnlocked == true) key(preview) { OrganizationDialog(agents, preview) }
        return
    }
    val prompt = agents.pending ?: return
    key(prompt) {
        val selected = remember { mutableStateListOf<DesktopLoginLibrary>() }
        var environment by remember { mutableStateOf<AgentEnvironment?>(null) }
        var minutes by remember { mutableIntStateOf(5) }
        var allowOpen by remember { mutableStateOf(false) }
        var prefix by remember { mutableStateOf("") }
        var limited by remember { mutableStateOf(false) }
        val organize = prompt.action == Action.ORGANIZE
        var proposal by remember { mutableStateOf<OrganizationPreview?>(null) }
        val report = prompt.action == Action.REPORT
        var preview by remember { mutableStateOf<Decision.Report?>(null) }
        var clientName by remember {
            mutableStateOf(prompt.profile?.let { bridge.setup?.matchingClient(it)?.label })
        }
        var seconds by remember { mutableLongStateOf(prompt.secondsLeft) }
        LaunchedEffect(prompt) {
            while (seconds > 0) {
                delay(500)
                seconds = prompt.secondsLeft
            }
        }
        LaunchedEffect(prompt.profile) {
            val setup = bridge.setup ?: return@LaunchedEffect
            val profile = prompt.profile ?: return@LaunchedEffect
            val matches = AgentClient.entries.filter { client ->
                try { setup.inspect(agents.file, client).profile == profile }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { false }
            }
            clientName = matches.singleOrNull()?.label
        }
        val review = prompt.action == Action.REVIEW
        var choice by remember { mutableStateOf<Decision.Review?>(null) }
        val environments = if (prompt.namesOnly) agents.environments() else emptyList()
        val allowed = when {
            organize -> proposal?.let { it.current() && it.source.current() } == true
            report -> preview?.source?.current() == true
            review -> choice?.source?.current() == true
            prompt.namesOnly -> environment != null && environment in environments
            else -> selected.isNotEmpty() && selected.all { it.current() } && (!limited || isValidTitlePrefix(prefix))
        }
        val colors = MaterialTheme.colorScheme
        fun decline() { prompt.decline() }
        AgentDialog(
            tag = "agent-prompt", width = 584.dp,
            onDismissRequest = ::decline,
            title = {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MonicaMorphingMedallion(
                        icon = when {
                            organize -> MonicaIcons.Action.folder
                            review -> MonicaIcons.Field.key
                            report -> MonicaIcons.Field.socialSecurity
                            prompt.namesOnly -> MonicaIcons.Settings.terminal
                            else -> MonicaIcons.Settings.permissions
                        },
                        active = allowed, idlePolygon = MaterialShapes.Cookie9Sided, activePolygon = MaterialShapes.Sunny,
                        containerColor = colors.primary, contentColor = colors.onPrimary,
                        size = 54.dp, iconSize = 26.dp, rotationDegrees = 0f,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(Res.string.agent_request,
                            clientName?.let { "$it · " }.orEmpty() + (prompt.profile?.take(8) ?: prompt.client.toString().take(8))),
                            style = MaterialTheme.typography.labelLarge, color = colors.primary)
                        Text(stringResource(when {
                            organize -> Res.string.workflow_organize
                            review -> Res.string.hardware_key_choose_account
                            report -> Res.string.ai_health_report
                            prompt.namesOnly -> Res.string.agent_keys
                            else -> Res.string.search
                        }), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                    }
                    val timerColor = if (seconds <= 5) colors.error else colors.tertiary
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(48.dp)) {
                        CircularProgressIndicator(progress = { seconds.toFloat() / prompt.timeoutSeconds },
                            modifier = Modifier.fillMaxSize(), strokeWidth = 4.dp, color = timerColor,
                            trackColor = timerColor.copy(alpha = .15f))
                        Text(seconds.toString(), style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold, color = timerColor)
                    }
                }
            },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Icon(MonicaIcons.Settings.info, null, Modifier.size(17.dp), tint = colors.onSurfaceVariant)
                    Text(stringResource(Res.string.agent_identity_hint, seconds.toInt()),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
                val showQuery = !prompt.namesOnly && !report && !organize
                if (showQuery || prompt.reason != null) {
                    Surface(shape = DesktopExpressive.pane, color = colors.surfaceContainerLowest) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (showQuery) {
                                val query = prompt.query.ifEmpty { stringResource(Res.string.ai_all_titles) }
                                val page = if (prompt.offset == 0) "" else " · +" + prompt.offset
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Icon(MonicaIcons.Action.search, null, Modifier.size(21.dp), tint = colors.primary)
                                    Text(query + page, Modifier.weight(1f).testTag("agent-query"),
                                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    if (prompt.allWords) Text(stringResource(Res.string.agent_all_words),
                                        modifier = Modifier.fillMaxWidth(.42f), style = MaterialTheme.typography.labelMedium,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.End, color = colors.onSurfaceVariant)
                                }
                            }
                            prompt.reason?.let { reason ->
                                if (showQuery) HorizontalDivider(color = colors.outlineVariant.copy(alpha = .5f))
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(stringResource(Res.string.agent_client_reason), style = MaterialTheme.typography.labelMedium,
                                        color = colors.tertiary)
                                    Text(reason, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("agent-reason"))
                                }
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(MonicaIcons.Field.security, null, Modifier.size(20.dp), tint = colors.tertiary)
                    Text(stringResource(when {
                        organize -> Res.string.workflow_organize_hint
                        report -> Res.string.ai_report_scope
                        review -> Res.string.agent_review_scope
                        prompt.requiredKeys.isNotEmpty() -> Res.string.agent_compare
                        prompt.namesOnly -> Res.string.agent_share_names
                        minutes == 0 -> Res.string.agent_search_once
                        !allowOpen -> Res.string.agent_titles_scope
                        else -> Res.string.desktop_ai_scope
                    }), style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
                }
                if (organize) {
                    val suggestion = checkNotNull(prompt.proposal)
                    val source = prompt.sources.single()
                    var failed by remember { mutableStateOf(false) }
                    Text(source.displayName(), style = MaterialTheme.typography.titleMedium)
                    Text(suggestion.site + " → " + suggestion.group, color = colors.primary)
                    LaunchedEffect(prompt) {
                        try { proposal = agents.previewOrganization(prompt, source) }
                        catch (e: CancellationException) { throw e }
                        catch (_: Exception) { failed = true }
                    }
                    if (failed) Text(stringResource(Res.string.kmp_ui_operation_failed), color = colors.error)
                    else if (proposal == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                } else if (report) {
                    AgentReportPicker(agents, prompt) { preview = it }
                } else if (review) {
                    PrivateLoginPicker(agents, prompt) { choice = it }
                    choice?.let { selectedLogin ->
                        selectedLogin.browser?.let { hint ->
                            Surface(shape = RoundedCornerShape(20.dp), color = colors.tertiaryContainer) {
                                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(hint.origin, style = MaterialTheme.typography.titleSmall)
                                    Text(stringResource(Res.string.workflow_browser_hint), style = MaterialTheme.typography.bodyMedium)
                                    FilledTonalButton({
                                        if (agents.pending === prompt && allowed) prompt.answer.complete(agents.forBrowser(selectedLogin))
                                    }, Modifier.testTag("agent-browser"), enabled = allowed) { Text(stringResource(Res.string.autofill)) }
                                }
                            }
                        }
                    }
                } else if (prompt.namesOnly) {
                    if (prompt.requiredKeys.isNotEmpty()) {
                        Text(prompt.requiredKeys.joinToString(", "), style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.testTag("agent-required-keys"))
                    }
                    if (environments.isEmpty()) {
                        Text(stringResource(Res.string.agent_empty), color = colors.onSurfaceVariant)
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            environments.forEach { env ->
                                ExpressiveFilterChip(
                                    selected = environment == env,
                                    onClick = { environment = env },
                                    selectionRole = Role.RadioButton,
                                    label = { Text(env.name) },
                                )
                            }
                        }
                    }
                    environment?.let {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = colors.surfaceContainerLow,
                        ) {
                            Text(
                                if (prompt.requiredKeys.isEmpty()) it.keys.joinToString("\n")
                                else stringResource(Res.string.agent_missing) + " · " +
                                    (prompt.requiredKeys - it.keys.toSet()).joinToString(", ").ifEmpty { "0" },
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = colors.onSurface,
                            )
                        }
                    }
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp),
                        itemVerticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(Res.string.ca_source), style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, color = colors.primary)
                        prompt.sources.forEach { source ->
                            ExpressiveFilterChip(
                                selected = source in selected,
                                onClick = { if (!selected.remove(source)) selected.add(source) },
                                leadingIcon = { Checkbox(checked = source in selected, onCheckedChange = null,
                                    enabled = source.current(), modifier = Modifier.size(20.dp)) },
                                enabled = source.current(),
                                label = { Text(source.displayName()) },
                                modifier = Modifier.testTag("agent-source-${source.kind}"),
                            )
                        }
                        AgentRuleSummary(bridge)
                    }
                    Text(stringResource(Res.string.field_expiry), style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold, color = colors.primary)
                    var advanced by remember { mutableStateOf(false) }
                    val durations = if (advanced) listOf(0, 1, 5, 10, UNTIL_REVOKED) else listOf(0, 5)
                    ConnectedChoiceGroup(
                        labels = durations.map { duration ->
                            stringResource(when (duration) {
                                0 -> Res.string.ca_allow_once
                                1 -> Res.string.auto_lock_1_minute
                                5 -> Res.string.auto_lock_5_minutes
                                10 -> Res.string.auto_lock_10_minutes
                                else -> Res.string.agent_until_revoked
                            })
                        },
                        selectedIndex = durations.indexOf(minutes),
                        compact = true,
                        enabled = { durations[it] != UNTIL_REVOKED || prompt.profile != null },
                        itemModifier = { Modifier.testTag("agent-minutes-" + durations[it]) },
                    ) {
                        minutes = durations[it]
                        if (minutes == 0) allowOpen = false
                    }
                    if (!advanced) {
                        TextButton({ advanced = true }, modifier = Modifier.testTag("agent-advanced")) {
                            Text(stringResource(Res.string.advanced_options))
                            Icon(MonicaIcons.Action.expandMore, null, Modifier.size(18.dp))
                        }
                    } else {
                        if (prompt.profile == null) {
                            Text(stringResource(Res.string.agent_update_config), style = MaterialTheme.typography.bodySmall)
                        } else if (minutes == UNTIL_REVOKED) {
                            Surface(shape = RoundedCornerShape(18.dp), color = colors.tertiaryContainer) {
                                Text(stringResource(Res.string.agent_pair_help), Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        Text(stringResource(Res.string.developer_scopes), style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, color = colors.primary)
                        if (minutes != 0) {
                            ConnectedChoiceGroup(
                                labels = listOf(stringResource(Res.string.agent_titles_only), stringResource(Res.string.agent_search_open)),
                                selectedIndex = if (allowOpen) 1 else 0,
                                enabled = { it == 0 || bridge.state()?.agentReadPolicy?.allows(AgentOperation.OPEN) == true },
                                itemModifier = { Modifier.testTag(if (it == 0) "agent-titles-only" else "agent-allow-open") },
                            ) { allowOpen = it == 1 }
                        }
                        ConnectedChoiceGroup(
                            labels = listOf(stringResource(Res.string.ai_all_titles), stringResource(Res.string.ai_prefix_only)),
                            selectedIndex = if (limited) 1 else 0,
                            itemModifier = { if (it == 1) Modifier.testTag("agent-limit") else Modifier },
                        ) { limited = it == 1 }
                        if (limited) TextField(
                            value = prefix,
                            onValueChange = { prefix = it },
                            singleLine = true,
                            label = { Text(stringResource(Res.string.ai_prefix_label)) },
                            shape = DesktopExpressive.field,
                            colors = desktopFilledTextFieldColors(colors.surfaceContainerHigh),
                            modifier = Modifier.fillMaxWidth().testTag("agent-prefix"),
                            isError = prefix.isNotEmpty() && !isValidTitlePrefix(prefix),
                        )
                    }
                }
            },
            dismissButton = {
                FilledTonalButton(::decline, modifier = Modifier.testTag("agent-deny").heightIn(min = 46.dp),
                    shapes = ButtonDefaults.shapes(), colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.errorContainer, contentColor = colors.onErrorContainer)) {
                    Text(stringResource(Res.string.ca_deny))
                }
            },
            confirmButton = {
                Button({
                    if (agents.pending === prompt && allowed) prompt.answer.complete(
                        when {
                            organize -> Decision.Organize(checkNotNull(proposal))
                            report -> checkNotNull(preview)
                            review -> checkNotNull(choice)
                            prompt.namesOnly -> Decision.Names(checkNotNull(environment))
                            else -> Decision.Login(selected.toList(), minutes, prefix.takeIf { limited }, allowOpen)
                        }
                    )
                }, enabled = allowed, shapes = ButtonDefaults.shapes(), modifier = Modifier.testTag("agent-approve").heightIn(min = 46.dp)) {
                    Icon(if (review) MonicaIcons.Action.login else MonicaIcons.Action.check, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    val action = stringResource(when {
                        organize -> Res.string.settings_page_preview
                        review -> Res.string.agent_review_open
                        report || prompt.namesOnly || minutes == 0 -> Res.string.ca_allow_once
                        !allowOpen -> Res.string.agent_titles_only
                        else -> Res.string.desktop_source_read
                    })
                    Text(if (minutes == UNTIL_REVOKED) "$action · " + stringResource(Res.string.agent_until_revoked) else action)
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PrivateLoginPicker(
    agents: DesktopAgentConnections, prompt: DesktopAgentConnections.Prompt, onSelect: (Decision.Review?) -> Unit,
) {
    var source by remember { mutableStateOf(prompt.sources.singleOrNull()) }
    var offset by remember { mutableIntStateOf(0) }
    fun changePage(library: DesktopLoginLibrary, start: Int) {
        onSelect(null)
        source = library
        offset = start
    }
    val colors = MaterialTheme.colorScheme
    if (prompt.sources.size == 1) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(MonicaIcons.Settings.storage, null, Modifier.size(18.dp), tint = colors.primary)
            Text(prompt.sources.single().displayName(), style = MaterialTheme.typography.labelLarge, color = colors.primary)
        }
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            prompt.sources.forEach { library ->
                ExpressiveFilterChip(
                    selected = source === library, enabled = library.current(), selectionRole = Role.RadioButton,
                    onClick = { if (source !== library) changePage(library, 0) }, label = { Text(library.displayName()) },
                    leadingIcon = { Icon(if (source === library) MonicaIcons.Action.check else MonicaIcons.Settings.storage,
                        null, Modifier.size(18.dp)) },
                )
            }
        }
    }
    val library = source ?: return
    var query by remember { mutableStateOf(prompt.query) }
    var field by remember { mutableStateOf(PrivateField.TITLE) }
    TextField(query, { value ->
        if (value.length <= 128 && value.none(Char::isISOControl)) {
            changePage(library, 0)
            query = value
        }
    }, Modifier.fillMaxWidth().testTag("agent-private-query"), singleLine = true,
        label = { Text(stringResource(Res.string.kmp_ui_this_device_only)) }, shape = DesktopExpressive.field,
        leadingIcon = { Icon(MonicaIcons.Action.search, null) })
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PrivateField.entries.forEach { option ->
            ExpressiveFilterChip(field == option, onClick = {
                if (field != option) {
                    changePage(library, 0)
                    field = option
                }
            }, modifier = Modifier.testTag("agent-private-$option"), selectionRole = Role.RadioButton,
                label = { Text(stringResource(when (option) {
                    PrivateField.TITLE -> Res.string.title
                    PrivateField.USERNAME -> Res.string.username
                    PrivateField.NOTES -> Res.string.notes
                })) })
        }
    }
    if (query.isBlank()) return
    key(library, offset, query, field) {
        var page by remember { mutableStateOf<DesktopAgentConnections.ReviewPage?>(null) }
        var failed by remember { mutableStateOf(false) }
        var selection by remember { mutableIntStateOf(-1) }
        LaunchedEffect(Unit) {
            try {
                if (query != prompt.query || field != PrivateField.TITLE) delay(180)
                page = agents.reviewPage(prompt, library, offset, query, field)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failed = true
            }
        }
        val result = page
        when {
            failed -> Text(stringResource(Res.string.kmp_ui_operation_failed), color = MaterialTheme.colorScheme.error)
            result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            else -> {
                if (result.items.isEmpty()) Text(stringResource(Res.string.no_results))
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    result.items.forEachIndexed { index, item ->
                        val selected = index == selection
                        val interactions = remember { MutableInteractionSource() }
                        Surface(
                            shape = rememberConnectedRowShape(index, result.items.size, interactions, selected),
                            color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
                            border = if (selected) BorderStroke(1.5.dp, colors.primary) else null,
                        ) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 72.dp).testTag("agent-match-$index")
                                    .selectable(selected, interactionSource = interactions, indication = ripple(), role = Role.RadioButton, onClick = {
                                        selection = index
                                        onSelect(result.select(index))
                                    }).padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Surface(shape = CircleShape, color = colors.surfaceContainerLowest, contentColor = colors.primary) {
                                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                                        EntryIconContent(VaultEntry.ICON_TYPE_NONE, null, website = item.site.orEmpty(), title = item.title)
                                    }
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                    val details = listOfNotNull(item.account, item.site)
                                    if (details.isNotEmpty()) Text(details.joinToString(" · "),
                                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                                    item.folder?.let { folder ->
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Icon(MonicaIcons.Action.folder, null, Modifier.size(14.dp))
                                            Text(folder, style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                                RadioButton(selected, onClick = null, modifier = Modifier.padding(end = 4.dp))
                            }
                        }
                    }
                }
                if (offset > 0 || result.next != null) Row {
                    if (offset > 0) TextButton({ changePage(library, (offset - 25).coerceAtLeast(0)) }) {
                        Text(stringResource(Res.string.desktop_shortcut_previous_page))
                    }
                    result.next?.let { next ->
                        TextButton({ changePage(library, next) }) { Text(stringResource(Res.string.desktop_shortcut_next_page)) }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AgentCenter(bridge: DesktopLoginBridge, binary: File, connectionsOnly: Boolean = false) {
    val agents = bridge.agents
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val pairs = agents.pairings
    LaunchedEffect(agents.enabled, bridge.state()?.agentReadPolicy?.pairingScope) { pairs.refresh() }
    fun manage(block: suspend () -> Unit) {
        scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Secure storage errors are shown below. */ }
        }
    }
    var temporary by remember { mutableStateOf(bridge.grant?.manage == false) }
    val colors = MaterialTheme.colorScheme
    val active = agents.active
    val hasAccess = pairs.entries.isNotEmpty() || active.isNotEmpty() || agents.paused.isNotEmpty()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        val setup = bridge.setup
        fun copyConfig(format: McpClientFormat) {
            val args = listOf("desktop", "--client", agents.file.absolutePath, "mcp")
            clipboard.setText(AnnotatedString(format.render("monica-desktop", binary, args, java.util.UUID.randomUUID())))
        }
        if (!connectionsOnly) AgentConnectionPanel(agents.enabled, agents::setEnabled, hasAccess,
            setup = if (setup == null) null else { { AgentSetupPanel(agents, setup, ::copyConfig, connectedOnly = false) } },
            copy = ::copyConfig)
        if (connectionsOnly && setup != null && agents.enabled) {
            AgentSetupPanel(agents, setup, ::copyConfig, connectedOnly = true)
        }
        if (agents.failed) {
            DesktopInlineBanner(
                icon = MonicaIcons.Field.warning,
                message = stringResource(Res.string.desktop_access_retry),
                tone = DesktopBannerTone.ERROR,
            )
        }
        if (pairs.failed) {
            Text(stringResource(Res.string.desktop_access_retry), color = colors.error)
            TextButton({ manage { pairs.refresh() } }) { Text(stringResource(Res.string.local_retry)) }
        }
        if (pairs.entries.isNotEmpty()) {
            DesktopSectionHeader(title = stringResource(Res.string.agent_until_revoked) + " · " + pairs.entries.size,
                icon = MonicaIcons.Field.security,
                trailing = {
                    if (pairs.entries.size + active.size > 1) {
                        TextButton({ manage { agents.revokeAll() } }, Modifier.testTag("agent-revoke-all"), enabled = !pairs.updating) {
                            Text(stringResource(Res.string.agent_revoke_all))
                        }
                    }
                })
            pairs.entries.forEach { pair -> key(pair.fingerprint) {
                AgentGrantRow(
                    title = pair.sources.values.joinToString(" · "),
                    client = listOfNotNull(setup?.matchingClient(pair.fingerprint)?.label, pair.fingerprint.take(8)).joinToString(" · "),
                    allowOpen = pair.allowOpen,
                    prefix = pair.prefix,
                    paused = pair.paused,
                    connected = agents.enabled,
                    enabled = !pairs.updating,
                    onToggle = { manage { agents.changePair(pair, !pair.paused) } },
                    onRevoke = { manage { agents.changePair(pair, null) } },
                )
            } }
        }
        if (agents.enabled) {
            if (active.isNotEmpty()) {
                DesktopSectionHeader(
                    title = stringResource(Res.string.agent_grants) + " · " + active.size,
                    icon = MonicaIcons.Field.security,
                    trailing = {
                        if (active.size > 1 && pairs.entries.isEmpty()) TextButton(agents::revokeReads, Modifier.testTag("agent-revoke-all")) {
                            Text(stringResource(Res.string.agent_revoke_all))
                        }
                    },
                )
            }
            active.forEach { lease -> key(lease) {
                var seconds by remember { mutableLongStateOf(lease.seconds) }
                LaunchedEffect(lease) { while (lease.live()) { seconds = lease.seconds; delay(1000) } }
                AgentGrantRow(
                    title = lease.scope.sources.map { it.displayName() }.joinToString(" · "),
                    client = listOfNotNull(lease.profile?.let { setup?.matchingClient(it)?.label }, lease.client.toString().take(8)).joinToString(" · "),
                    allowOpen = lease.scope.allowOpen,
                    prefix = lease.scope.prefix,
                    remaining = "%d:%02d".format(seconds / 60, seconds % 60) + " · " +
                        stringResource(Res.string.ai_requests_left, lease.remaining),
                    onToggle = { agents.pause(lease) },
                    onRevoke = { agents.revoke(lease) },
                )
            } }
            if (agents.paused.isNotEmpty()) {
                DesktopSectionHeader(title = stringResource(Res.string.agent_paused))
                agents.paused.forEach { client ->
                    Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceContainer) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(client.toString().take(8), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                            TextButton({ agents.resume(client) }, Modifier.testTag("agent-resume")) {
                                Text(stringResource(Res.string.agent_resume))
                            }
                        }
                    }
                }
            }
        }
        if (connectionsOnly) return@Column
        AgentPolicyControls(bridge)
        Column(Modifier.fillMaxWidth().monicaContentSizeMotion(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { temporary = !temporary }, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(Res.string.agent_manual))
                Spacer(Modifier.width(8.dp))
                Icon(if (temporary) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore, null, Modifier.size(18.dp))
            }
            if (temporary) {
                val policy = bridge.state()?.agentReadPolicy
                Text(stringResource(when {
                    policy?.allows(AgentOperation.SEARCH) != true -> Res.string.agent_search_disabled
                    !policy.allows(AgentOperation.OPEN) -> Res.string.agent_titles_scope
                    else -> Res.string.desktop_ai_scope
                }), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                DesktopSourceSettings(binary)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun EnvironmentSettings(bridge: DesktopLoginBridge) {
    val state = bridge.state()?.takeIf { it.isUnlocked } ?: return
    val environments = bridge.agents.environments()
    var editing by remember { mutableStateOf(false) }
    var previous by remember { mutableStateOf<AgentEnvironment?>(null) }
    var name by remember { mutableStateOf("") }
    var keys by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val colors = MaterialTheme.colorScheme
    fun edit(env: AgentEnvironment?) {
        previous = env
        name = env?.name.orEmpty()
        keys = env?.keys.orEmpty().joinToString("\n")
        error = false
        editing = true
    }
    SettingsSectionCard(stringResource(Res.string.agent_environments)) {
        Column(Modifier.fillMaxWidth().monicaContentSizeMotion(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MonicaMorphingMedallion(
                    icon = if (editing) MonicaIcons.Action.edit else MonicaIcons.Action.code,
                    active = editing,
                    idlePolygon = MaterialShapes.Clover4Leaf,
                    activePolygon = MaterialShapes.Sunny,
                    containerColor = if (editing) colors.primary else colors.tertiaryContainer,
                    contentColor = if (editing) colors.onPrimary else colors.onTertiaryContainer,
                )
                Text(stringResource(Res.string.agent_env_help), Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                if (!editing) {
                    FilledTonalButton(onClick = { edit(null) }, shapes = ButtonDefaults.shapes(), modifier = Modifier.testTag("env-add")) {
                        Icon(MonicaIcons.Action.add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(Res.string.add))
                    }
                }
            }
            if (!editing) {
                environments.forEachIndexed { index, env ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = connectedRowShape(index == 0, index == environments.lastIndex),
                        color = colors.surfaceContainer,
                    ) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    env.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                DesktopMetaPill(label = "${env.keys.size}")
                            }
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                color = colors.surfaceContainerHigh,
                            ) {
                                Text(
                                    env.keys.joinToString(", "),
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton({ edit(env) }, Modifier.testTag("env-edit")) { Text(stringResource(Res.string.edit)) }
                                TextButton({ clipboard.setText(AnnotatedString(env.keys.joinToString("\n") { "$it=" })) }) {
                                    Icon(MonicaIcons.Action.copy, null, Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(Res.string.copy) + " .env.example")
                                }
                            }
                        }
                    }
                }
            } else {
                val validName = AgentEnvironment.validName(name) && environments.none {
                    it.item.id != previous?.item?.id && it.name.equals(name.trim(), ignoreCase = true)
                }
                val validKeys = AgentEnvironment.parse(keys) != null
                TextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(Res.string.name)) },
                    enabled = !saving,
                    singleLine = true,
                    shape = DesktopExpressive.field,
                    colors = desktopFilledTextFieldColors(),
                    isError = name.isNotEmpty() && !validName,
                    modifier = Modifier.fillMaxWidth().testTag("env-name"),
                )
                TextField(
                    value = keys,
                    onValueChange = { keys = it },
                    label = { Text(stringResource(Res.string.agent_keys)) },
                    enabled = !saving,
                    minLines = 3,
                    maxLines = 6,
                    shape = DesktopExpressive.field,
                    colors = desktopFilledTextFieldColors(),
                    isError = keys.isNotEmpty() && !validKeys,
                    modifier = Modifier.fillMaxWidth().testTag("env-keys"),
                )
                if (error) {
                    DesktopInlineBanner(
                        icon = MonicaIcons.Field.warning,
                        message = stringResource(Res.string.kmp_ui_operation_failed),
                        tone = DesktopBannerTone.ERROR,
                    )
                }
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
                    }, enabled = validName && validKeys && !saving, shapes = ButtonDefaults.shapes(), modifier = Modifier.testTag("env-save")) { Text(stringResource(Res.string.save)) }
                    TextButton({ editing = false }, enabled = !saving) { Text(stringResource(Res.string.cancel)) }
                }
            }
        }
    }
}
