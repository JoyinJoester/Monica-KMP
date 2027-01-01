package com.monicapass.kmp.extensions

import com.monicapass.kmp.ui.components.DesktopConnectedAction
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.components.ConnectedChoiceGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.components.MonicaMorphingMedallion
import com.monicapass.kmp.ui.components.connectedRowShape
import com.monicapass.kmp.ui.components.monicaContentSizeMotion
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal enum class ExtensionKind { Tools, Script, Wallet, Theme }

internal val ExtensionManifest.kind get() = when (type) {
    "wallet.template" -> ExtensionKind.Wallet
    "wheel.theme" -> ExtensionKind.Theme
    else -> ExtensionKind.Script
}

@Composable
internal fun ExtensionManifest.typeLabel() = when (kind) {
    ExtensionKind.Wallet -> stringResource(Res.string.plugin_wallet)
    ExtensionKind.Theme -> stringResource(Res.string.wheel_theme)
    else -> engineName
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ExtensionMark(kind: ExtensionKind, active: Boolean) {
    val colors = MaterialTheme.colorScheme
    val (icon, background, foreground) = when (kind) {
        ExtensionKind.Tools -> Triple(Icons.Default.Extension, colors.primary, colors.onPrimary)
        ExtensionKind.Script -> Triple(MonicaIcons.Action.code, colors.primaryContainer, colors.onPrimaryContainer)
        ExtensionKind.Wallet -> Triple(MonicaIcons.Navigation.wallet, colors.secondaryContainer, colors.onSecondaryContainer)
        ExtensionKind.Theme -> Triple(MonicaIcons.Settings.palette, colors.tertiaryContainer, colors.onTertiaryContainer)
    }
    MonicaMorphingMedallion(icon, active = active, rotationDegrees = 0f, size = 46.dp, iconSize = 23.dp,
        containerColor = if (active) background else colors.surfaceContainerHighest,
        contentColor = if (active) foreground else colors.onSurfaceVariant)
}

@Composable
internal fun StatusFilter(total: Int, enabled: Int, selected: Boolean?, select: (Boolean?) -> Unit) {
    val filters = listOf(null, true, false)
    ConnectedChoiceGroup(
        labels = listOf(
            stringResource(Res.string.filter_all) + "  " + total,
            stringResource(Res.string.notification_validator_enabled) + "  " + enabled,
            stringResource(Res.string.notification_validator_disabled) + "  " + (total - enabled),
        ),
        selectedIndex = filters.indexOf(selected),
        itemModifier = { Modifier.testTag("extensions_filter_${filters[it]}") },
        compact = true,
        prominent = true,
    ) { select(filters[it]) }
}

@Composable
internal fun CatalogStatus(catalog: ExtensionCatalog) {
    if (catalog.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    catalog.problem?.let { error ->
        Surface(color = MaterialTheme.colorScheme.errorContainer, shape = MaterialTheme.shapes.large) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(MonicaIcons.Field.warning, null)
                Text(stringResource(error), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                if (error != Res.string.plugin_invalid) {
                    TextButton(onClick = catalog::reload) { Text(stringResource(Res.string.refresh)) }
                }
            }
        }
    }
}

@Composable
internal fun IncludedList(items: List<IncludedExtension>, ready: Boolean, choose: (IncludedExtension) -> Unit) {
    Column(Modifier.fillMaxWidth().monicaContentSizeMotion(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(stringResource(Res.string.plugin_included), Modifier.padding(start = 12.dp, bottom = 6.dp),
            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        items.forEachIndexed { index, item ->
            val (kind, label) = when (item.id) {
                "example.student" -> ExtensionKind.Wallet to stringResource(Res.string.plugin_wallet)
                "example.lagoon" -> ExtensionKind.Theme to stringResource(Res.string.wheel_theme)
                else -> ExtensionKind.Script to if (item.id == "example.trim") "Lua 5.4" else "Luau"
            }
            Surface(onClick = { choose(item) }, enabled = ready, modifier = Modifier.testTag("included_" + item.id),
                shape = connectedRowShape(index == 0, index == items.lastIndex),
                color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ExtensionMark(kind, true)
                    Column(Modifier.weight(1f)) {
                        Text(item.name, style = MaterialTheme.typography.titleMedium)
                        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(MonicaIcons.Action.add, null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
internal fun RunBlocker(item: LocalExtension, supported: Boolean) {
    if (!item.enabled) return
    val message = when {
        !supported -> stringResource(Res.string.plugin_missing_runtime, item.manifest.engineName)
        !item.canRun -> stringResource(Res.string.plugin_needs_access)
        else -> return
    }
    Text(message, style = MaterialTheme.typography.bodyMedium,
        color = if (supported) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.error)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ExtensionCard(
    item: LocalExtension,
    modifier: Modifier,
    ready: Boolean,
    supported: Boolean,
    shortcut: Boolean,
    first: Boolean,
    last: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onRun: () -> Unit,
    onOptions: () -> Unit,
    onRevoke: () -> Unit,
    onPreview: () -> Unit,
    onRemove: () -> Unit,
) {
    val manifest = item.manifest
    val colors = MaterialTheme.colorScheme
    var expanded by remember(manifest) { mutableStateOf(false) }
    Surface(modifier = modifier, shape = connectedRowShape(first, last),
        color = if (item.themeApplied) colors.tertiaryContainer else colors.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().monicaContentSizeMotion().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                ExtensionMark(manifest.kind, item.enabled)
                Column(Modifier.weight(1f)) {
                    Text(manifest.name, Modifier.semantics { heading() }, maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(listOfNotNull(manifest.typeLabel(), manifest.version, manifest.author).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Switch(item.enabled, onEnabledChange, enabled = ready,
                    modifier = Modifier.semantics { contentDescription = manifest.name })
            }
            if (manifest.requestsEntry) {
                Text(stringResource(manifest.riskLabel) + " · " + item.pickerStatus(),
                    style = MaterialTheme.typography.labelLarge, color = colors.tertiary)
            }
            RunBlocker(item, supported)
            if (manifest.type == "wallet.template") Text(stringResource(Res.string.plugin_preset),
                style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            if (shortcut) Text(stringResource(Res.string.pointer_menu) + " · " + manifest.wheel?.label,
                style = MaterialTheme.typography.labelMedium, color = colors.primary)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!manifest.declarative) {
                        FilledTonalButton(onClick = onRun, enabled = ready && item.canRun && supported,
                            shapes = ButtonDefaults.shapes(), contentPadding = ButtonDefaults.ButtonWithIconContentPadding) {
                            Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(Res.string.plugin_run))
                        }
                    }
                    if (manifest.wheelTheme != null) {
                        FilledTonalButton(onClick = onPreview, enabled = ready, shapes = ButtonDefaults.shapes()) {
                            Icon(if (item.themeApplied) MonicaIcons.Action.check else MonicaIcons.Settings.palette, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(if (item.themeApplied) Res.string.wheel_theme_active else Res.string.wheel_theme_preview))
                        }
                    }
                    TextButton(onClick = { expanded = !expanded }, modifier = Modifier.testTag("extension_details_" + manifest.id)) {
                        Icon(MonicaIcons.Settings.shield, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(stringResource(Res.string.plugin_risk_title))
                        Icon(if (expanded) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore, null, Modifier.size(18.dp))
                    }
                }
                val configurable = manifest.requestsEntry || manifest.form.any { it.configurable }
                if (configurable) {
                    DesktopConnectedAction(
                        ActionStripItem(MonicaIcons.Settings.tune, stringResource(Res.string.settings), onOptions,
                            enabled = ready, modifier = Modifier.testTag("tool_options_" + manifest.id)),
                        first = true, last = false, compact = true,
                    )
                    Spacer(Modifier.width(2.dp))
                }
                DesktopConnectedAction(
                    ActionStripItem(MonicaIcons.Action.delete, stringResource(Res.string.remove), onRemove, enabled = ready),
                    first = !configurable, last = true, compact = true,
                )
            }
            if (expanded) {
                ExtensionPermissions(item, ready = ready, revoke = onRevoke)
                SelectionContainer { Text(manifest.id, style = MaterialTheme.typography.labelLarge) }
                val fields = manifest.fields.map { it.label } + manifest.form.map { it.label }
                if (fields.isNotEmpty()) Text(fields.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
