package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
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
            OutlinedTextField(name, { name = it }, label = { Text(stringResource(Res.string.title)) }, enabled = !blocked, modifier = Modifier.fillMaxWidth().testTag("send-edit-name"))
            if (item.isTextType) OutlinedTextField(text, { text = it }, label = { Text(stringResource(Res.string.send_content_label)) }, enabled = !blocked, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(notes, { notes = it }, label = { Text(stringResource(Res.string.notes)) }, enabled = !blocked, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(limit, { limit = it }, label = { Text(stringResource(Res.string.send_max_access_count)) }, enabled = !blocked, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(renew, { renew = it }, label = { Text(stringResource(Res.string.pc_send_renew)) }, enabled = !blocked, modifier = Modifier.fillMaxWidth())
            listOf(Res.string.send_tag_disabled to disabled, Res.string.send_hide_email to hideEmail,
                *if (item.isTextType) arrayOf(Res.string.send_hide_text to hideText) else emptyArray()).forEachIndexed { index, (label, checked) ->
                Row { Checkbox(checked, { when(index) { 0 -> disabled=it; 1 -> hideEmail=it; else -> hideText=it } }, enabled = !blocked)
                    Text(stringResource(label), Modifier.weight(1f)) }
            }
            SendPasswordAction.entries.forEach { action -> Row {
                RadioButton(passwordAction == action, { passwordAction = action }, enabled = !blocked)
                Text(stringResource(when(action) { SendPasswordAction.KEEP -> Res.string.pc_send_password_keep
                    SendPasswordAction.REPLACE -> Res.string.pc_send_password_replace
                    SendPasswordAction.REMOVE -> Res.string.pc_send_password_remove }), Modifier.weight(1f))
            } }
            if (passwordAction == SendPasswordAction.REPLACE) OutlinedTextField(password, { password=it },
                label = { Text(stringResource(Res.string.send_access_password_optional)) }, visualTransformation = PasswordVisualTransformation(), enabled = !blocked, modifier = Modifier.fillMaxWidth())
        }
    }
    val saveButton: @Composable () -> Unit = { TextButton(enabled = !blocked && name.isNotBlank() && (!item.isTextType || text.isNotEmpty()) &&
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
        Scaffold(modifier = modifier.testTag("send-edit-dialog"), contentWindowInsets = WindowInsets(0),
            topBar = { TopAppBar(title = { Text(stringResource(Res.string.pc_send_edit)) }, navigationIcon = {
                IconButton(onClick = requestLeave, enabled = !state.bitwardenSendBusy) {
                    Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                }
            }) },
            bottomBar = { Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.End) { cancelButton(); saveButton() } },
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
