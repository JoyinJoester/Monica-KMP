package com.monicapass.kmp.ui.providers

import com.monicapass.kmp.ui.components.connectedFieldShape
import com.monicapass.kmp.ui.components.ConnectedFieldGroup
import com.monicapass.kmp.ui.components.ExpressiveFormField
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.components.MonicaMenuStyle
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun KeePassEntryOptionsEditor(
    value: NativeKeePassEntryOptions,
    change: (NativeKeePassEntryOptions) -> Unit,
    tags: String,
    changeTags: (String) -> Unit,
    workspace: NativeKeePassWorkspace?,
) {
    var expanded by remember { mutableStateOf(false) }
    NativeToolChip(
        label = stringResource(Res.string.keepass_native_metadata),
        onClick = { expanded = !expanded },
        icon = if (expanded) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore,
        emphasized = expanded,
        modifier = Modifier.testTag("keepass-advanced"),
    )
    if (!expanded) return
    NativeDetailSectionCard(title = stringResource(Res.string.keepass_native_metadata), icon = MonicaIcons.Navigation.settings) {
        ConnectedFieldGroup({
            EntryOptionText(stringResource(Res.string.desktop_note_tags), tags, changeTags)
        }, {
            EntryOptionText("OverrideURL", value.overrideUrl) { change(value.copy(overrideUrl = it)) }
        }, {
            EntryOptionText("ForegroundColor (#RRGGBB)", value.foregroundColor.orEmpty()) { change(value.copy(foregroundColor = it.ifEmpty { null })) }
        }, {
            EntryOptionText("BackgroundColor (#RRGGBB)", value.backgroundColor.orEmpty()) { change(value.copy(backgroundColor = it.ifEmpty { null })) }
        })
        EntryOptionSwitch("QualityCheck", value.qualityCheck) { change(value.copy(qualityCheck = it)) }
        EntryOptionSwitch(stringResource(Res.string.gpg_expiry), value.expires) { change(value.copy(expires = it)) }
        if (value.expires) EntryOptionText(stringResource(Res.string.expiry_date_label) + " (UTC: YYYY-MM-DDThh:mm:ssZ)", value.expiryUtc.orEmpty()) {
            change(value.copy(expiryUtc = it.ifBlank { null }))
        }
        workspace?.let { ws ->
            EntryOptionMenu(stringResource(Res.string.keepass_native_custom_icon_builtin_picker), value.iconName, ws.builtInIcons.map { it to it }) {
                change(value.copy(iconName = it, customIconId = null))
            }
            if (ws.customIcons.isNotEmpty()) {
                val none = stringResource(Res.string.keepass_native_custom_icon_none)
                EntryOptionMenu(
                    stringResource(Res.string.keepass_native_custom_icon_title),
                    value.customIconId?.let(ws.customIcons::get) ?: none,
                    listOf("" to none) + ws.customIcons.toList(),
                ) { change(value.copy(customIconId = it.ifBlank { null })) }
            }
        }
        val a = value.autoType
        EntryOptionSwitch(stringResource(Res.string.keepass_native_entry_auto_type_title), a?.enabled == true) {
            change(value.copy(autoType = (a ?: NativeKeePassAutoType()).copy(enabled = it)))
        }
        if (a != null && a.enabled) {
            fun update(updated: NativeKeePassAutoType) = change(value.copy(autoType = updated))
            EntryOptionText(stringResource(Res.string.keepass_native_auto_type_default_sequence), a.defaultSequence.orEmpty()) { update(a.copy(defaultSequence = it)) }
            Text(stringResource(Res.string.keepass_native_auto_type_tokens_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            EntryOptionSwitch(stringResource(Res.string.keepass_native_auto_type_clipboard), a.useClipboard) { update(a.copy(useClipboard = it)) }
            a.rules.forEachIndexed { i, rule ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        EntryOptionText(stringResource(Res.string.keepass_native_auto_type_window), rule.window) { text ->
                            update(a.copy(rules = a.rules.mapIndexed { j, r -> if (i == j) r.copy(window = text) else r }))
                        }
                        EntryOptionText(stringResource(Res.string.keepass_native_auto_type_sequence), rule.sequence) { text ->
                            update(a.copy(rules = a.rules.mapIndexed { j, r -> if (i == j) r.copy(sequence = text) else r }))
                        }
                        TextButton(
                            onClick = { update(a.copy(rules = a.rules.filterIndexed { j, _ -> i != j })) },
                            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) {
                            Text(stringResource(Res.string.keepass_native_auto_type_remove_rule))
                        }
                    }
                }
            }
            TextButton(onClick = { update(a.copy(rules = a.rules + NativeKeePassWindowRule("", ""))) }) {
                Text(stringResource(Res.string.keepass_native_auto_type_add_rule))
            }
        }
    }
}

@Composable
internal fun EntryOptionText(label: String, value: String, change: (String) -> Unit) {
    ExpressiveFormField(value, change, Modifier.fillMaxWidth(), label = { Text(label) }, shape = connectedFieldShape(RoundedCornerShape(16.dp)))
}

@Composable
internal fun EntryOptionSwitch(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, change)
    }
}

@Composable
internal fun EntryOptionMenu(label: String, current: String, options: List<Pair<String, String>>, pick: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        NativeToolChip(
            label = "$label · $current",
            onClick = { expanded = true },
            icon = MonicaIcons.Action.expandMore,
        )
        MonicaDropdownMenu(expanded, { expanded = false }, style = MonicaMenuStyle.CHOICE) {
            options.forEach { (id, name) ->
                MonicaDropdownMenuItem(
                    text = { Text(name) },
                    selected = name == current,
                    onClick = { expanded = false; pick(id) },
                )
            }
        }
    }
}
