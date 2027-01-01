@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)

package com.monicapass.kmp.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.platform.DesktopAgentConnections.Event
import com.monicapass.kmp.ui.components.ConnectedChoiceGroup
import com.monicapass.kmp.ui.components.MonicaMorphingMedallion
import com.monicapass.kmp.ui.components.connectedRowShape
import com.monicapass.kmp.ui.components.monicaContentSizeMotion
import com.monicapass.kmp.ui.desktop.DesktopMetaPill
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.materialMotionEnabled
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun AgentConnectionPanel(
    enabled: Boolean,
    onEnable: (Boolean) -> Unit,
    hasAccess: Boolean = false,
    setup: (@Composable () -> Unit)? = null,
    copy: (McpClientFormat) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var format by remember { mutableStateOf(McpClientFormat.JSON) }
    var expanded by remember(enabled) { mutableStateOf(!hasAccess) }
    LaunchedEffect(hasAccess) { if (hasAccess) expanded = false }
    val showSetup = enabled && expanded
    val foreground = if (enabled) colors.onPrimaryContainer else colors.onSurface
    val switchLabel = stringResource(Res.string.agent_on_demand)
    val tint by animateColorAsState(
        if (enabled) colors.primaryContainer else colors.surfaceContainerHigh,
        if (materialMotionEnabled()) MaterialTheme.motionScheme.defaultEffectsSpec() else snap(),
    )
    Column(Modifier.fillMaxWidth().testTag("agent-connection").monicaContentSizeMotion(),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(color = tint, shape = connectedRowShape(true, !showSetup, outer = 26.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth().padding(16.dp)) {
                val narrow = maxWidth < 500.dp * LocalDensity.current.fontScale
                @Composable
                fun setupButton() {
                    TextButton(
                        onClick = { expanded = !expanded },
                        modifier = Modifier.testTag("agent-setup-toggle"),
                        colors = ButtonDefaults.textButtonColors(contentColor = foreground),
                    ) {
                        Text(stringResource(Res.string.ca_add))
                        Spacer(Modifier.width(6.dp))
                        Icon(if (expanded) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore, null, Modifier.size(18.dp))
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        MonicaMorphingMedallion(
                            icon = MonicaIcons.Settings.terminal,
                            active = enabled,
                            containerColor = if (enabled) colors.primary else colors.surface,
                            contentColor = if (enabled) colors.onPrimary else colors.onSurfaceVariant,
                            activePolygon = MaterialShapes.Cookie9Sided,
                            size = if (narrow) 44.dp else 56.dp, iconSize = 24.dp, rotationDegrees = 24f,
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(Res.string.desktop_ai_connections), Modifier.semantics { heading() },
                                style = if (narrow) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold, color = foreground)
                            Text(switchLabel, style = MaterialTheme.typography.bodyMedium, color = foreground)
                        }
                        if (enabled && !narrow) setupButton()
                        Switch(enabled, onEnable, Modifier.testTag("agent-switch").semantics { contentDescription = switchLabel },
                            thumbContent = if (enabled) {
                                { Icon(MonicaIcons.Action.check, null, Modifier.size(SwitchDefaults.IconSize)) }
                            } else null)
                    }
                    if (enabled && narrow) setupButton()
                    if (!enabled) Text(stringResource(Res.string.agent_setup), style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant)
                }
            }
        }
        if (showSetup) {
            Surface(color = colors.surfaceContainer, shape = connectedRowShape(false, true, outer = 26.dp)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(stringResource(Res.string.agent_setup), style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant)
                    setup?.invoke()
                    if (setup == null) AgentAdaptiveRow(
                        modifier = Modifier.fillMaxWidth(),
                        wideAt = 620.dp,
                        content = {
                            ConnectedChoiceGroup(McpClientFormat.entries.map { it.label }, format.ordinal) {
                                format = McpClientFormat.entries[it]
                            }
                        },
                        actions = {
                            var copied by remember(format) { mutableStateOf(false) }
                            Button({
                                copy(format)
                                copied = true
                            }, shapes = ButtonDefaults.shapes(), modifier = Modifier.widthIn(max = 280.dp).testTag("agent-config")) {
                                Icon(if (copied) MonicaIcons.Action.check else MonicaIcons.Action.copy, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(if (copied) Res.string.copied_to_clipboard else Res.string.agent_copy))
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun AgentAdaptiveRow(
    modifier: Modifier, wideAt: Dp, content: @Composable () -> Unit, actions: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier) {
        if (maxWidth >= wideAt * LocalDensity.current.fontScale) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.weight(1f)) { content() }
                actions()
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                content()
                actions()
            }
        }
    }
}

@Composable
internal fun AgentActionTile(
    label: String, icon: ImageVector, tag: String, open: Boolean, onClick: () -> Unit,
    modifier: Modifier = Modifier, summary: (@Composable () -> Unit)? = null,
) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val pressed by interactions.collectIsPressedAsState()
    val active = hovered || focused || pressed || open
    val colors = MaterialTheme.colorScheme
    val radius by animateDpAsState(
        when {
            pressed -> 12.dp
            active -> 32.dp
            else -> 20.dp
        },
        if (materialMotionEnabled()) MaterialTheme.motionScheme.fastSpatialSpec() else snap(),
    )
    Surface(onClick, modifier.testTag(tag), interactionSource = interactions, shape = RoundedCornerShape(radius),
        color = when {
            tag == "agent-audit" -> if (active) colors.surfaceContainerHighest else colors.surfaceContainer
            active -> colors.tertiary
            else -> colors.tertiaryContainer
        }) {
        Row(Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MonicaMorphingMedallion(
                icon = icon, active = active, size = 38.dp, iconSize = 20.dp,
                idlePolygon = MaterialShapes.Cookie7Sided, activePolygon = MaterialShapes.Clover4Leaf,
                containerColor = if (active) colors.secondary else colors.surface,
                contentColor = if (active) colors.onSecondary else colors.primary,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                summary?.invoke()
            }
            Icon(if (summary == null) MonicaIcons.Navigation.forward else MonicaIcons.Action.edit, null,
                Modifier.size(18.dp), tint = colors.primary)
        }
    }
}

@Composable
internal fun AgentGrantRow(
    title: String, client: String, allowOpen: Boolean, prefix: String?,
    remaining: String? = null, paused: Boolean = false, connected: Boolean = true, enabled: Boolean = true,
    onToggle: () -> Unit, onRevoke: () -> Unit,
) {
    val persistent = remaining == null
    val active = connected && !paused
    val colors = MaterialTheme.colorScheme
    val background by animateColorAsState(
        if (active) colors.secondaryContainer else colors.surfaceContainer,
        if (materialMotionEnabled()) MaterialTheme.motionScheme.defaultEffectsSpec() else snap(),
    )
    Surface(shape = RoundedCornerShape(24.dp), color = background,
        modifier = if (persistent) Modifier.testTag("agent-pair") else Modifier) {
        AgentAdaptiveRow(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            wideAt = 620.dp,
            content = {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    MonicaMorphingMedallion(
                        icon = when {
                            !active -> MonicaIcons.Action.linkOff
                            persistent -> MonicaIcons.Action.link
                            else -> MonicaIcons.Action.history
                        },
                        active = active,
                        activePolygon = if (persistent) MaterialShapes.Clover4Leaf else MaterialShapes.Cookie9Sided,
                        containerColor = when {
                            !active -> colors.surface
                            persistent -> colors.tertiary
                            else -> colors.secondaryContainer
                        },
                        contentColor = when {
                            !active -> colors.onSurfaceVariant
                            persistent -> colors.onTertiary
                            else -> colors.onSecondaryContainer
                        },
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            DesktopMetaPill(label = client, containerColor = colors.surface)
                        }
                        val access = stringResource(if (allowOpen) Res.string.agent_search_open else Res.string.agent_titles_only)
                        val scope = prefix?.let { stringResource(Res.string.ai_active_prefix, it) } ?: stringResource(Res.string.ai_all_titles)
                        Text("$access · $scope", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                        if (remaining != null) Text(remaining, style = MaterialTheme.typography.labelMedium, color = colors.primary)
                    }
                }
            },
            actions = {
                FlowRow(Modifier.widthIn(max = 310.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onToggle, modifier = Modifier.testTag(if (persistent) "agent-pair-toggle" else "agent-pause"),
                        enabled = enabled, shapes = ButtonDefaults.shapes()) {
                        Text(stringResource(if (paused) Res.string.agent_resume else Res.string.agent_pause))
                    }
                    TextButton(onRevoke, Modifier.testTag(if (persistent) "agent-pair-revoke" else "agent-revoke"), enabled = enabled) {
                        Text(stringResource(Res.string.desktop_source_revoke), color = if (enabled) colors.error else LocalContentColor.current)
                    }
                }
            },
        )
    }
}

@Composable
internal fun AgentActivityRow(
    event: Event, index: Int, count: Int, showDate: Boolean, modifier: Modifier = Modifier, inline: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val status = when {
        event.declined -> Res.string.agent_declined
        event.success -> Res.string.agent_success
        else -> Res.string.sync_status_failed_badge
    }
    val tint = when {
        event.declined -> colors.error
        event.success -> colors.primary
        else -> colors.error
    }
    Surface(modifier, shape = connectedRowShape(index == 0, index == count - 1), color = colors.surfaceContainer) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val icon = when {
                event.declined -> MonicaIcons.Action.clear
                event.success -> MonicaIcons.Action.check
                else -> MonicaIcons.Field.warning
            }
            Icon(icon, null, Modifier.size(18.dp), tint = tint)
            val time = if (showDate) event.time.replace('T', ' ') else event.time.substringAfter('T')
            val metaStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            val action = stringResource(event.action.label())
            if (inline) {
                Text(action, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                Text(event.client, style = metaStyle, color = colors.onSurfaceVariant)
                Text(time, Modifier.padding(horizontal = 12.dp), style = metaStyle, color = colors.onSurfaceVariant)
            } else {
                Column(Modifier.weight(1f)) {
                    Text(action, style = MaterialTheme.typography.titleSmall)
                    Text("$time · " + event.client, style = metaStyle, color = colors.onSurfaceVariant)
                }
            }
            Text(stringResource(status), Modifier.widthIn(min = if (inline) 96.dp else 0.dp, max = 140.dp),
                textAlign = TextAlign.End, style = MaterialTheme.typography.labelLarge, color = tint)
        }
    }
}
