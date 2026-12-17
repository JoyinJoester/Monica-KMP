package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.platform.DesktopAgentConnections.Action
import com.monicapass.kmp.platform.DesktopAgentConnections.Decision
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.desktop.DesktopBannerTone
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopInlineBanner
import com.monicapass.kmp.ui.desktop.DesktopMetaPill
import com.monicapass.kmp.ui.desktop.DesktopSectionHeader
import com.monicapass.kmp.ui.desktop.desktopFilledTextFieldColors
import com.monicapass.kmp.ui.desktop.desktopHairlineColor
import com.monicapass.kmp.ui.icons.MonicaIcons
import java.io.File
import kotlinx.coroutines.delay
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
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
        val colors = MaterialTheme.colorScheme
        fun decline() { prompt.decline() }
        AlertDialog(
            onDismissRequest = ::decline,
            shape = DesktopExpressive.dialog,
            containerColor = colors.surfaceContainerHigh,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Surface(
                        modifier = Modifier.size(36.dp),
                        shape = RoundedCornerShape(11.dp),
                        color = colors.primaryContainer,
                        contentColor = colors.onPrimaryContainer,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(MonicaIcons.Field.security, null, Modifier.size(18.dp))
                        }
                    }
                    Text(
                        stringResource(Res.string.agent_request, prompt.client.toString().take(8)),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
            text = {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    DesktopInlineBanner(
                        icon = MonicaIcons.Settings.info,
                        message = stringResource(Res.string.agent_identity_hint),
                        tone = DesktopBannerTone.INFO,
                    )
                    Text(
                        stringResource(if (prompt.namesOnly) Res.string.agent_share_names else Res.string.desktop_ai_scope),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                    if (prompt.namesOnly) {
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
                                    it.keys.joinToString("\n"),
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = FontFamily.Monospace,
                                    color = colors.onSurface,
                                )
                            }
                        }
                    } else {
                        AgentRuleSummary(bridge)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            prompt.sources.forEach { source ->
                                ExpressiveFilterChip(
                                    selected = source in selected,
                                    onClick = { if (!selected.remove(source)) selected.add(source) },
                                    enabled = source.current(),
                                    label = { Text(source.displayName()) },
                                    modifier = Modifier.testTag("agent-source-${source.kind}"),
                                )
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(1 to Res.string.auto_lock_1_minute, 5 to Res.string.auto_lock_5_minutes,
                                10 to Res.string.auto_lock_10_minutes).forEach { (duration, label) ->
                                ExpressiveFilterChip(
                                    selected = minutes == duration,
                                    onClick = { minutes = duration },
                                    selectionRole = Role.RadioButton,
                                    label = { Text(stringResource(label)) },
                                )
                            }
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            ExpressiveFilterChip(
                                selected = !limited,
                                onClick = { limited = false },
                                selectionRole = Role.RadioButton,
                                label = { Text(stringResource(Res.string.ai_all_titles)) },
                            )
                            ExpressiveFilterChip(
                                selected = limited,
                                onClick = { limited = true },
                                selectionRole = Role.RadioButton,
                                label = { Text(stringResource(Res.string.ai_prefix_only)) },
                                modifier = Modifier.testTag("agent-limit"),
                            )
                        }
                        if (limited) TextField(
                            value = prefix,
                            onValueChange = { prefix = it },
                            singleLine = true,
                            label = { Text(stringResource(Res.string.ai_prefix_label)) },
                            shape = DesktopExpressive.field,
                            colors = desktopFilledTextFieldColors(colors.surfaceContainerLow),
                            modifier = Modifier.fillMaxWidth().testTag("agent-prefix"),
                            isError = prefix.isNotEmpty() && !isValidTitlePrefix(prefix),
                        )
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
                }, enabled = allowed, shapes = ButtonDefaults.shapes(), modifier = Modifier.testTag("agent-approve")) {
                    Text(stringResource(if (prompt.namesOnly) Res.string.ca_allow_once else Res.string.desktop_source_read))
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AgentCenter(bridge: DesktopLoginBridge, binary: File) {
    val agents = bridge.agents
    val clipboard = LocalClipboardManager.current
    var format by remember { mutableStateOf(McpClientFormat.JSON) }
    var copied by remember(format, agents.enabled) { mutableStateOf(false) }
    var temporary by remember { mutableStateOf(bridge.grant?.manage == false) }
    val colors = MaterialTheme.colorScheme
    SettingsSectionCard(stringResource(Res.string.desktop_ai_connections)) {
        AgentRuleSettings(bridge)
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
                    color = if (agents.enabled) colors.primaryContainer else colors.surfaceContainerHigh,
                    contentColor = if (agents.enabled) colors.onPrimaryContainer else colors.onSurfaceVariant,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(MonicaIcons.Settings.terminal, null, Modifier.size(19.dp))
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        stringResource(Res.string.agent_on_demand),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        stringResource(Res.string.agent_setup),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                Switch(agents.enabled, agents::setEnabled, Modifier.testTag("agent-switch"))
            }
        }
        if (agents.failed) {
            DesktopInlineBanner(
                icon = MonicaIcons.Field.warning,
                message = stringResource(Res.string.desktop_access_retry),
                tone = DesktopBannerTone.ERROR,
            )
        }
        if (agents.enabled) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = colors.surfaceContainer,
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    McpClientPicker(format) { format = it }
                    FilledTonalButton({
                        val args = listOf("desktop", "--client", agents.file.absolutePath, "mcp")
                        clipboard.setText(AnnotatedString(format.render("monica-desktop", binary, args)))
                        copied = true
                    }, shapes = ButtonDefaults.shapes(), modifier = Modifier.testTag("agent-config")) {
                        Icon(if (copied) MonicaIcons.Action.check else MonicaIcons.Action.copy, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(if (copied) Res.string.copied_to_clipboard else Res.string.agent_copy))
                    }
                }
            }
            agents.active.forEach { lease -> key(lease) {
                var seconds by remember { mutableLongStateOf(lease.seconds) }
                LaunchedEffect(lease) { while (lease.live()) { seconds = lease.seconds; delay(1000) } }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = colors.secondaryContainer.copy(alpha = 0.72f),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val names = lease.scope.sources.map { it.displayName() }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    names.joinToString(" · "),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSecondaryContainer,
                                )
                                DesktopMetaPill(
                                    label = lease.client.toString().take(8),
                                    containerColor = colors.surface.copy(alpha = 0.72f),
                                    contentColor = colors.onSurfaceVariant,
                                )
                            }
                            Text(
                                lease.scope.prefix?.let { stringResource(Res.string.ai_active_prefix, it) }
                                    ?: stringResource(Res.string.ai_all_titles),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSecondaryContainer.copy(alpha = 0.88f),
                            )
                            DesktopMetaPill(
                                label = "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')} · " +
                                    stringResource(Res.string.ai_requests_left, lease.remaining),
                                containerColor = colors.surface.copy(alpha = 0.72f),
                                contentColor = colors.onSecondaryContainer,
                            )
                        }
                        TextButton({ agents.revoke(lease) }, Modifier.testTag("agent-revoke")) { Text(stringResource(Res.string.desktop_source_revoke)) }
                    }
                }
            } }
            if (agents.recent.isNotEmpty()) {
                DesktopSectionHeader(
                    title = stringResource(Res.string.agent_recent),
                    icon = MonicaIcons.Action.history,
                )
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = colors.surfaceContainer,
                ) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        agents.recent.forEachIndexed { index, event ->
                            if (index > 0) HorizontalDivider(color = desktopHairlineColor())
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
                            Text(
                                "${event.time} · ${event.client} · $operation$result",
                                style = MaterialTheme.typography.bodySmall,
                                fontFamily = FontFamily.Monospace,
                                color = if (event.declined || !event.success) colors.error else colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        ExpressiveFilterChip(
            selected = temporary,
            onClick = { temporary = !temporary },
            label = { Text(stringResource(Res.string.agent_manual)) },
        )
        if (temporary) {
            Text(stringResource(Res.string.desktop_ai_scope), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            DesktopSourceSettings(binary)
        }
    }
    EnvironmentSettings(bridge)
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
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
    val colors = MaterialTheme.colorScheme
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
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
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
            FilledTonalButton(
                onClick = { edit(null) },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.testTag("env-add"),
            ) {
                Icon(MonicaIcons.Action.add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(Res.string.add))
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
