package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.send.*
import androidx.compose.ui.Alignment
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.rememberDesktopEditorValue
import com.monicapass.kmp.ui.platform.TrackDesktopEditorChanges
import com.monicapass.kmp.ui.platform.rememberDesktopLeave
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SendEditDialog(state: VaultAppState, item: BitwardenSendItem, inline: Boolean = false, modifier: Modifier = Modifier, onDismiss: () -> Unit) {
    var name by rememberDesktopEditorValue("send.edit.name", state.desktopSessionVersion, item.id, item.encryptedJson) { mutableStateOf(item.name) }
    var text by rememberDesktopEditorValue("send.edit.text", state.desktopSessionVersion, item.id, item.encryptedJson) { mutableStateOf(item.textContent) }
    var notes by rememberDesktopEditorValue("send.edit.notes", state.desktopSessionVersion, item.id, item.encryptedJson) { mutableStateOf(item.notes) }
    var disabled by rememberDesktopEditorValue("send.edit.disabled", state.desktopSessionVersion, item.id, item.encryptedJson) { mutableStateOf(item.disabled) }
    var hideEmail by rememberDesktopEditorValue("send.edit.hideEmail", state.desktopSessionVersion, item.id, item.encryptedJson) { mutableStateOf(item.hideEmail) }
    var hideText by rememberDesktopEditorValue("send.edit.hideText", state.desktopSessionVersion, item.id, item.encryptedJson) { mutableStateOf(item.isTextHidden) }
    var limit by rememberDesktopEditorValue("send.edit.limit", state.desktopSessionVersion, item.id, item.encryptedJson) { mutableStateOf(item.maxAccessCount?.toString().orEmpty()) }
    var renew by rememberDesktopEditorValue("send.edit.renew", state.desktopSessionVersion, item.id, item.encryptedJson) { mutableStateOf("") }
    var password by remember(item) { mutableStateOf("") }
    var passwordAction by rememberDesktopEditorValue("send.edit.passwordAction", state.desktopSessionVersion, item.id, item.encryptedJson) { mutableStateOf(SendPasswordAction.KEEP) }
    var submitted by remember { mutableStateOf(false) }
    TrackDesktopEditorChanges("send.edit", name != item.name || text != item.textContent || notes != item.notes ||
        disabled != item.disabled || hideEmail != item.hideEmail || hideText != item.isTextHidden ||
        limit != item.maxAccessCount?.toString().orEmpty() || renew.isNotEmpty() || passwordAction != SendPasswordAction.KEEP)
    val requestLeave = rememberDesktopLeave(onDismiss)
    val blocked = state.bitwardenSendBusy || state.bitwardenSendWriteFrozen
    LaunchedEffect(state.bitwardenSendBusy, state.bitwardenSendMessage) {
        if (submitted && !state.bitwardenSendBusy && state.bitwardenSendMessage != null) { state.desktopWorkspace.resetEditors(); onDismiss() }
    }
    val fields: @Composable (Modifier) -> Unit = { fieldModifier ->
        Column(fieldModifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (state.bitwardenSendError != null) Text(stringResource(Res.string.pc_send_failed), color = MaterialTheme.colorScheme.error)
            SecondaryEditorSection(stringResource(Res.string.send_content_label)) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(Res.string.title)) }, singleLine = true, enabled = !blocked, modifier = Modifier.fillMaxWidth().testTag("send-edit-name"))
                if (item.isTextType) OutlinedTextField(text, { text = it }, label = { Text(stringResource(Res.string.send_content_label)) }, minLines = 3, enabled = !blocked, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(notes, { notes = it }, label = { Text(stringResource(Res.string.notes)) }, enabled = !blocked, modifier = Modifier.fillMaxWidth())
            }
            SecondaryEditorSection(stringResource(Res.string.send_options_section_title)) {
                OutlinedTextField(limit, { limit = it }, label = { Text(stringResource(Res.string.send_max_access_count)) }, enabled = !blocked, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(renew, { renew = it }, label = { Text(stringResource(Res.string.pc_send_renew)) }, enabled = !blocked, modifier = Modifier.fillMaxWidth())
                listOf(Res.string.send_tag_disabled to disabled, Res.string.send_hide_email to hideEmail,
                    *if (item.isTextType) arrayOf(Res.string.send_hide_text to hideText) else emptyArray()).forEachIndexed { index, (label, checked) ->
                    Row(Modifier.fillMaxWidth().toggleable(value = checked, enabled = !blocked, role = Role.Checkbox,
                        onValueChange = { when(index) { 0 -> disabled=it; 1 -> hideEmail=it; else -> hideText=it } })
                        .heightIn(min = 48.dp).padding(horizontal = 12.dp).testTag("send-edit-option-$index"), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Checkbox(checked, onCheckedChange = null, enabled = !blocked)
                        Text(stringResource(label), Modifier.weight(1f)) }
                }
            }
            SecondaryEditorSection(stringResource(Res.string.settings_group_security)) {
                Column(Modifier.selectableGroup()) {
                SendPasswordAction.entries.forEach { action -> Row(Modifier.fillMaxWidth()
                    .selectable(selected = passwordAction == action, enabled = !blocked, role = Role.RadioButton, onClick = { passwordAction = action })
                    .heightIn(min = 48.dp).padding(horizontal = 12.dp).testTag("send-edit-password-${action.name}"), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    RadioButton(passwordAction == action, onClick = null, enabled = !blocked)
                    Text(stringResource(when(action) { SendPasswordAction.KEEP -> Res.string.pc_send_password_keep
                        SendPasswordAction.REPLACE -> Res.string.pc_send_password_replace
                        SendPasswordAction.REMOVE -> Res.string.pc_send_password_remove }), Modifier.weight(1f),
                        color = if (action == SendPasswordAction.REMOVE) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                } }
                }
                if (passwordAction == SendPasswordAction.REPLACE) OutlinedTextField(password, { password=it },
                    label = { Text(stringResource(Res.string.send_access_password_optional)) }, visualTransformation = PasswordVisualTransformation(), enabled = !blocked, modifier = Modifier.fillMaxWidth())
            }
        }
    }
    val saveButton: @Composable () -> Unit = { Button(enabled = !blocked && name.isNotBlank() && (!item.isTextType || text.isNotEmpty()) &&
            (limit.isBlank() || limit.toIntOrNull()?.let { it > 0 } == true) &&
            (renew.isBlank() || renew.toIntOrNull() in 1..30) && (passwordAction != SendPasswordAction.REPLACE || password.isNotEmpty()),
            modifier = Modifier.testTag("send-edit-save"), onClick = {
                val now = state.currentEpochMillis()
                val days = renew.toIntOrNull()
                val expiration = days?.let { now + it * 86_400_000L } ?: item.expirationAtEpochMillis
                val deletion = days?.let { now + (it + 1).coerceAtMost(31) * 86_400_000L } ?: item.deletionAtEpochMillis ?: now
                state.clearBitwardenSendResult(); submitted = true
                state.editBitwardenSend(item, BitwardenSendEditDraft(name, text, notes, disabled, hideEmail, hideText,
                    limit.toIntOrNull(), deletion, expiration, passwordAction, password))
            }) { Text(stringResource(Res.string.save)) } }
    val cancelButton: @Composable () -> Unit = { TextButton(onClick = requestLeave, enabled = !state.bitwardenSendBusy) { Text(stringResource(Res.string.cancel)) } }
    if (inline) {
        val colors = MaterialTheme.colorScheme
        Scaffold(
            modifier = modifier.testTag("send-edit-dialog"),
            containerColor = colors.surfaceContainerLowest,
            contentWindowInsets = WindowInsets(0),
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surfaceContainerLowest),
                    title = { Text(stringResource(Res.string.pc_send_edit), style = MaterialTheme.typography.headlineSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = requestLeave, enabled = !state.bitwardenSendBusy) {
                            Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                        }
                    },
                )
            },
            bottomBar = {
                Surface(color = colors.surfaceContainerLow) {
                    Column {
                        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.28f))
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) { cancelButton(); saveButton() }
                    }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
                fields(Modifier.widthIn(max = 760.dp).fillMaxWidth().fillMaxHeight().padding(16.dp))
            }
        }
    } else {
        AlertDialog(onDismissRequest = { if (!state.bitwardenSendBusy) requestLeave() },
            modifier = modifier.testTag("send-edit-dialog"), title = { Text(stringResource(Res.string.pc_send_edit)) },
            text = { fields(Modifier.heightIn(max = 580.dp)) }, confirmButton = saveButton, dismissButton = cancelButton)
    }
}
