package com.monicapass.kmp.extensions

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.components.MonicaMenuStyle
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ToolControl(
    field: ToolField,
    value: String,
    enabled: Boolean,
    rejected: Boolean,
    onChange: (String) -> Unit,
) {
    val modifier = Modifier.fillMaxWidth().testTag("tool_field_${field.id}")
    when (field.type) {
        "text" -> OutlinedTextField(
            value, onChange,
            label = {
                val label = if (field.required) field.label + " · " + stringResource(Res.string.plugin_required) else field.label
                Text(label)
            },
            maxLines = 5, enabled = enabled, isError = rejected, modifier = modifier,
        )
        "boolean" -> {
            val checked = value.toBooleanStrict()
            Row(
                modifier.toggleable(checked, enabled, Role.Switch) { onChange(it.toString()) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(field.label, Modifier.weight(1f))
                Switch(checked, onCheckedChange = null, enabled = enabled)
            }
        }
        "counter" -> {
            val number = value.toInt()
            Row(modifier, verticalAlignment = Alignment.CenterVertically) {
                Text(field.label, Modifier.weight(1f))
                IconButton(onClick = { onChange((number - 1).toString()) }, enabled = enabled && number > 1) {
                    Icon(Icons.Default.Remove, stringResource(Res.string.remove))
                }
                Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) {
                    Text(value, style = MaterialTheme.typography.titleMedium)
                }
                IconButton(onClick = { onChange((number + 1).toString()) }, enabled = enabled && number < 100) {
                    Icon(Icons.Default.Add, stringResource(Res.string.add))
                }
            }
        }
        "radio" -> Column(modifier.selectableGroup()) {
            Text(field.label, style = MaterialTheme.typography.labelLarge)
            field.options.forEach { option ->
                val selected = value == option
                Row(
                    Modifier.fillMaxWidth().selectable(selected, enabled, Role.RadioButton) { onChange(option) }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RadioButton(selected, onClick = null, enabled = enabled)
                    Text(option)
                }
            }
        }
        "select" -> {
            var expanded by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(
                    onClick = { expanded = true }, enabled = enabled, modifier = modifier,
                    shape = MaterialTheme.shapes.medium,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(field.label, style = MaterialTheme.typography.labelMedium)
                        Text(value, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Icon(MonicaIcons.Action.expandMore, null)
                }
                MonicaDropdownMenu(expanded, { expanded = false }, style = MonicaMenuStyle.CHOICE) {
                    field.options.forEach { option ->
                        MonicaDropdownMenuItem(text = { Text(option) }, selected = option == value, onClick = {
                            expanded = false
                            onChange(option)
                        })
                    }
                }
            }
        }
    }
}
