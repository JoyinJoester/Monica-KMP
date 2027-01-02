package com.monicapass.kmp.ui.settings

import androidx.compose.ui.platform.LocalDensity
import com.monicapass.kmp.ui.components.MonicaMorphingMedallion
import com.monicapass.kmp.ui.components.ChoiceMenu
import com.monicapass.kmp.ui.components.ConnectedChoiceGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.AgentOperation
import com.monicapass.kmp.platform.LocalLoginBridge
import com.monicapass.kmp.platform.isValidTitlePrefix
import com.monicapass.kmp.platform.DesktopLoginLibrary
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopFilledTextFieldColors
import com.monicapass.kmp.ui.icons.MonicaIcons
import java.io.File
import kotlinx.coroutines.delay
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun DesktopLoginLibrary.displayName(): String = when (kind) {
    "local" -> stringResource(Res.string.ux_local_vault)
    "kdbx" -> "KeePass · $name"
    "bitwarden" -> "Bitwarden · $name"
    else -> name
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopSourceSettings(binary: File, management: Boolean = false) {
    val bridge = LocalLoginBridge.current ?: return
    val policy = bridge.state()?.agentReadPolicy ?: return
    val sources = if (management) bridge.choices() else bridge.readChoices().filter { policy.allows(AgentOperation.SEARCH) }
    val readLabel = if (policy.allows(AgentOperation.OPEN)) Res.string.desktop_source_read else Res.string.agent_titles_only
    val clip = LocalClipboardManager.current
    var error by remember(bridge) { mutableStateOf(false) }
    var minutes by remember(bridge, management) { mutableIntStateOf(if (management) 10 else 5) }
    var restricted by remember(bridge) { mutableStateOf(false) }
    var prefix by remember(bridge) { mutableStateOf("") }
    val titlePrefix = if (!management && restricted) prefix else null
    val validScope = titlePrefix == null || isValidTitlePrefix(titlePrefix)
    val showPrefixError = !validScope && prefix.isNotEmpty()
    var format by remember(bridge) { mutableStateOf(McpClientFormat.JSON) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val activeGrant = bridge.grant?.takeIf { it.manage == management }
        if (!management && activeGrant == null && sources.isNotEmpty()) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val wide = maxWidth >= 560.dp * LocalDensity.current.fontScale
                val expiry: @Composable (Modifier) -> Unit = { modifier ->
                    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(Res.string.field_expiry), style = MaterialTheme.typography.titleSmall, color = colors.primary)
                        val durations = listOf(1, 5, 10)
                        ConnectedChoiceGroup(
                            labels = listOf(stringResource(Res.string.auto_lock_1_minute), stringResource(Res.string.auto_lock_5_minutes),
                                stringResource(Res.string.auto_lock_10_minutes)),
                            selectedIndex = durations.indexOf(minutes),
                            compact = true,
                            itemModifier = { Modifier.testTag("ai-duration-" + durations[it]) },
                        ) { minutes = durations[it] }
                    }
                }
                val client: @Composable () -> Unit = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(Res.string.steam_client_label), style = MaterialTheme.typography.titleSmall, color = colors.primary)
                        ChoiceMenu(McpClientFormat.entries.map { it.label }, format.ordinal) {
                            format = McpClientFormat.entries[it]
                        }
                    }
                }
                if (wide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        expiry(Modifier.weight(1f))
                        client()
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        expiry(Modifier.fillMaxWidth())
                        client()
                    }
                }
            }
            Surface(shape = DesktopExpressive.pane, color = colors.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(Res.string.agent_rules_scope), style = MaterialTheme.typography.titleSmall)
                    AgentRuleSummary(bridge)
                    ConnectedChoiceGroup(
                        labels = listOf(stringResource(Res.string.ai_all_titles), stringResource(Res.string.ai_prefix_only)),
                        selectedIndex = if (restricted) 1 else 0,
                        prominent = true,
                        itemModifier = { Modifier.testTag(if (it == 0) "ai-all-titles" else "ai-prefix-only") },
                    ) { restricted = it == 1 }
                    if (restricted) TextField(
                        value = prefix,
                        onValueChange = { prefix = it },
                        isError = showPrefixError,
                        supportingText = if (showPrefixError) ({ Text(stringResource(Res.string.ai_prefix_invalid)) }) else null,
                        label = { Text(stringResource(Res.string.ai_prefix_label)) },
                        singleLine = true,
                        shape = DesktopExpressive.field,
                        colors = desktopFilledTextFieldColors(),
                        modifier = Modifier.fillMaxWidth().testTag("ai-prefix-input"),
                    )
                }
            }
        } else if (!management) AgentRuleSummary(bridge)
        if (!management && activeGrant == null && sources.size > 1) {
            val selection = remember(sources.map { it.sourceId }) { mutableStateListOf<String>() }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                sources.forEach { source ->
                    ExpressiveFilterChip(
                        selected = source.sourceId in selection,
                        onClick = {
                            if (!selection.remove(source.sourceId)) selection.add(source.sourceId)
                        },
                        label = { Text(source.displayName()) },
                    )
                }
            }
            FilledTonalButton(onClick = {
                error = runCatching {
                    bridge.enable(sources.filter { it.sourceId in selection }, false, minutes, titlePrefix)
                }.isFailure
            }, enabled = validScope && selection.isNotEmpty(), shapes = ButtonDefaults.shapes()) { Text(stringResource(readLabel)) }
        } else if (activeGrant == null) for (source in sources) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = DesktopExpressive.pane,
                color = colors.surfaceContainer,
            ) {
                FlowRow(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        Modifier.widthIn(min = 156.dp).weight(1f).align(Alignment.CenterVertically),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MonicaMorphingMedallion(
                            icon = if (management) MonicaIcons.Settings.permissions else MonicaIcons.Action.folder,
                            active = management, activePolygon = MaterialShapes.Cookie9Sided,
                            containerColor = if (management) colors.tertiaryContainer else colors.secondaryContainer,
                            contentColor = if (management) colors.onTertiaryContainer else colors.onSecondaryContainer,
                            size = 38.dp, iconSize = 19.dp, rotationDegrees = 0f,
                        )
                        Text(
                            source.displayName(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    FilledTonalButton(
                        enabled = validScope,
                        onClick = { error = runCatching { bridge.enable(source, management, minutes, titlePrefix) }.isFailure },
                        shapes = ButtonDefaults.shapes(),
                    ) { Text(stringResource(if (management) Res.string.desktop_source_manage else readLabel)) }
                }
            }
        }
        activeGrant?.let { grant ->
            var copied by remember(grant, format) { mutableStateOf(false) }
            var seconds by remember(grant) { mutableStateOf(grant.remainingSeconds()) }
            var requests by remember(grant) { mutableIntStateOf(grant.remainingRequests()) }
            LaunchedEffect(grant) {
                while (bridge.grant === grant && grant.live() && grant.source.current()) {
                    seconds = grant.remainingSeconds()
                    requests = grant.remainingRequests()
                    delay(1000)
                }
                if (bridge.grant === grant) bridge.revokeManual()
            }
            val path = grant.file.absolutePath
            val read = !grant.manage
            val args = listOf("desktop", "--client", path, if (read) "mcp" else "sources")
            val example = if (read) format.render("monica-desktop", binary, args) else {
                val windows = com.sun.jna.Platform.isWindows()
                fun quote(s: String) = "'" + s.replace("'", if (windows) "''" else "'\"'\"'") + "'"
                (if (windows) "& " else "") + (listOf(binary.absolutePath) + args).joinToString(" ", transform = ::quote)
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = DesktopExpressive.pane,
                color = colors.surfaceContainerLow,
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            grant.approvedSources.map { it.displayName() }.joinToString(" · "),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Surface(
                            shape = CircleShape,
                            color = colors.secondaryContainer,
                            contentColor = colors.onSecondaryContainer,
                        ) {
                            Text(
                                "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}",
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                    if (read) {
                        Text(grant.titlePrefix?.let { stringResource(Res.string.ai_active_prefix, it) }
                            ?: stringResource(Res.string.ai_all_titles), style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.testTag("ai-active-scope"))
                        Text(stringResource(Res.string.ai_requests_left, requests), style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant, modifier = Modifier.testTag("ai-requests-left"))
                        McpClientPicker(format) { format = it }
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceContainerLowest,
                    ) {
                        SelectionContainer {
                            Text(
                                example,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                            )
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        FilledTonalButton(
                            onClick = {
                                if (bridge.grant === grant && grant.live() && grant.source.current()) {
                                    clip.setText(AnnotatedString(example))
                                    copied = true
                                } else error = true
                            },
                            shapes = ButtonDefaults.shapes(),
                        ) { Text(stringResource(if (copied) Res.string.copied_to_clipboard else Res.string.copy)) }
                        TextButton(
                            onClick = { if (bridge.grant === grant) bridge.revokeManual() },
                            colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                        ) { Text(stringResource(Res.string.desktop_source_revoke)) }
                    }
                }
            }
        }
        if (error) Text(stringResource(Res.string.desktop_access_retry), color = colors.error, style = MaterialTheme.typography.bodySmall)
    }
}
