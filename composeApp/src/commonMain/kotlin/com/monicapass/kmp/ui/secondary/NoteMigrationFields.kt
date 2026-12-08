package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.rowAction
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultSecureField
import com.monicapass.kmp.domain.VaultSecureFieldType
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlinx.coroutines.launch

@Composable
internal fun NoteCustomFieldDetails(fields: List<VaultSecureField>) {
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    fields.forEach { field ->
        var revealed by remember(field) { mutableStateOf(false) }
        val hidden = field.type == VaultSecureFieldType.HIDDEN && !revealed
        if (LocalDesktopNotePane.current != null) {
            NoteToolGroup {
                Text(field.label, style = MaterialTheme.typography.labelLarge)
                Text(if (hidden) "••••••••" else field.value, style = MaterialTheme.typography.bodyMedium)
                Row {
                    if (field.type == VaultSecureFieldType.HIDDEN) NoteToolIcon(
                        if (revealed) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                        stringResource(if (revealed) Res.string.migration_notes_custom_field_hide_content else Res.string.migration_notes_custom_field_show_content)) { revealed = !revealed }
                    NoteToolIcon(MonicaIcons.Action.copy, stringResource(Res.string.migration_notes_copy)) { scope.launch { clipboard.copySensitive(field.value) } }
                }
            }
            return@forEach
        }
        ListItem(
            headlineContent = { Text(field.label) },
            supportingContent = { Text(if (hidden) "••••••••" else field.value) },
            trailingContent = {
                Row {
                    if (field.type == VaultSecureFieldType.HIDDEN) IconButton(onClick = { revealed = !revealed }) {
                        Icon(if (revealed) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                            stringResource(if (revealed) Res.string.migration_notes_custom_field_hide_content else Res.string.migration_notes_custom_field_show_content))
                    }
                    IconButton(onClick = { scope.launch { clipboard.copySensitive(field.value) } }) { Icon(MonicaIcons.Action.copy, stringResource(Res.string.migration_notes_copy)) }
                }
            },
        )
    }
}

@Composable
internal fun NoteCustomFieldEditor(fields: List<VaultSecureField>, onChange: (List<VaultSecureField>) -> Unit) {
    var editIndex by remember { mutableStateOf<Int?>(null) }
    var editing by remember { mutableStateOf<VaultSecureField?>(null) }
    if (fields.isNotEmpty()) {
        Text(stringResource(Res.string.migration_notes_custom_field_title), style = MaterialTheme.typography.titleSmall)
        fields.forEachIndexed { index, field ->
            if (LocalDesktopNotePane.current != null) {
                NoteToolGroup {
                    Text(field.label, style = MaterialTheme.typography.labelLarge)
                    Text(if (field.type == VaultSecureFieldType.HIDDEN) "••••••••" else field.value, style = MaterialTheme.typography.bodySmall)
                    Row {
                        NoteToolIcon(MonicaIcons.Action.edit, stringResource(Res.string.migration_notes_edit)) { editIndex = index; editing = field }
                        NoteToolIcon(MonicaIcons.Action.delete, stringResource(Res.string.migration_notes_delete)) { onChange(fields.filterIndexed { i, _ -> i != index }) }
                    }
                }
                return@forEachIndexed
            }
            ListItem(headlineContent = { Text(field.label) },
                supportingContent = { Text(if (field.type == VaultSecureFieldType.HIDDEN) "••••••••" else field.value) },
                trailingContent = { Row {
                    IconButton(onClick = { editIndex = index; editing = field }) { Icon(MonicaIcons.Action.edit, stringResource(Res.string.migration_notes_edit)) }
                    IconButton(onClick = { onChange(fields.filterIndexed { i, _ -> i != index }) }) { Icon(MonicaIcons.Action.delete, stringResource(Res.string.migration_notes_delete)) }
                } })
        }
    }
    TextButton(onClick = { editIndex = null; editing = VaultSecureField("") }) {
        Icon(MonicaIcons.Action.add, null); Spacer(Modifier.width(8.dp)); Text(stringResource(Res.string.migration_notes_custom_field_add))
    }
    editing?.let { field ->
        val fieldShape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp)
        AlertDialog(
            onDismissRequest = { editing = null },
            shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.migration_notes_custom_field_title)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(field.label, { editing = field.copy(label = it) }, label = { Text(stringResource(Res.string.migration_notes_custom_field_name)) }, singleLine = true, shape = fieldShape, modifier = Modifier.fillMaxWidth())
                if (field.type == VaultSecureFieldType.BOOLEAN) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(field.value.equals("true", true), { editing = field.copy(value = it.toString()) })
                        Text(stringResource(Res.string.migration_notes_custom_field_value))
                    }
                } else OutlinedTextField(field.value, { editing = field.copy(value = it) }, label = { Text(stringResource(Res.string.migration_notes_custom_field_value)) },
                    shape = fieldShape, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = if (field.type == VaultSecureFieldType.HIDDEN) PasswordVisualTransformation() else VisualTransformation.None)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(field.type == VaultSecureFieldType.HIDDEN, { editing = field.copy(type = if (it) VaultSecureFieldType.HIDDEN else VaultSecureFieldType.TEXT) })
                    Text(stringResource(Res.string.migration_notes_custom_field_sensitive))
                }
            } },
            confirmButton = { TextButton(enabled = field.label.isNotBlank(), onClick = {
                val index = editIndex
                onChange(if (index == null) fields + field else fields.mapIndexed { i, old -> if (i == index) field else old })
                editing = null
            }) { Text(stringResource(Res.string.migration_notes_save)) } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(stringResource(Res.string.migration_notes_cancel)) } })
    }
}

@Composable
internal fun NoteFileAttachments(attachments: List<VaultAttachment>, onExport: ((String) -> Unit)?, onAdd: (() -> Unit)? = null, onRemove: ((String) -> Unit)? = null, exportableIds: Set<String>? = null,
    onOpen: ((VaultAttachment) -> Unit)? = null) {
    if (attachments.isNotEmpty()) Text(stringResource(Res.string.migration_notes_attachment_section_title), style = MaterialTheme.typography.titleSmall)
    attachments.forEach { file ->
        if (LocalDesktopNotePane.current != null) {
            NoteToolGroup {
                Column(Modifier.fillMaxWidth().testTag("note_file_${file.id}")
                    .then(if (onOpen != null && file.source == VaultAttachment.SOURCE_LOCAL) Modifier.rowAction { onOpen(file) } else Modifier)) {
                    Text(file.fileName, style = MaterialTheme.typography.labelLarge)
                    Text("${file.sizeBytes} B", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row {
                    if (onOpen != null && file.source == VaultAttachment.SOURCE_LOCAL) NoteToolIcon(MonicaIcons.Action.visibility, stringResource(Res.string.desktop_note_read)) { onOpen(file) }
                    if (onExport != null && (exportableIds == null || file.id in exportableIds)) NoteToolIcon(MonicaIcons.Action.exportFile, stringResource(Res.string.migration_notes_export_data_button)) { onExport(file.id) }
                    if (onRemove != null) NoteToolIcon(MonicaIcons.Action.delete, stringResource(Res.string.migration_notes_remove)) { onRemove(file.id) }
                }
            }
            return@forEach
        }
        ListItem(headlineContent = { Text(file.fileName) }, supportingContent = { Text("${file.sizeBytes} B") },
            modifier = Modifier.testTag("note_file_${file.id}").then(if (onOpen != null && file.source == VaultAttachment.SOURCE_LOCAL) Modifier.rowAction { onOpen(file) } else Modifier),
            leadingContent = { Icon(MonicaIcons.Field.document, null) },
            trailingContent = { Row {
                if (onExport != null && (exportableIds == null || file.id in exportableIds)) IconButton(onClick = { onExport(file.id) }) { Icon(MonicaIcons.Action.exportFile, stringResource(Res.string.migration_notes_export_data_button)) }
                if (onRemove != null) IconButton(onClick = { onRemove(file.id) }) { Icon(MonicaIcons.Action.delete, stringResource(Res.string.migration_notes_remove)) }
            } })
    }
    if (onAdd != null) TextButton(onClick = onAdd) {
        Icon(MonicaIcons.Action.add, null); Spacer(Modifier.width(8.dp)); Text(stringResource(Res.string.migration_notes_attachment_add))
    }
}
