package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.ExpressiveFormField
import com.monicapass.kmp.ui.components.FormFieldGroup
import com.monicapass.kmp.ui.components.connectedRowShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.send.*
import androidx.compose.ui.Alignment
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.rememberDesktopEditorValue
import com.monicapass.kmp.ui.platform.TrackDesktopEditorChanges
import com.monicapass.kmp.ui.platform.rememberDesktopLeave
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    val fieldShape = RoundedCornerShape(if (desktop) 14.dp else 12.dp)
    LaunchedEffect(state.bitwardenSendBusy, state.bitwardenSendMessage) {
        if (submitted && !state.bitwardenSendBusy && state.bitwardenSendMessage != null) { state.desktopWorkspace.resetEditors(); onDismiss() }
    }
    val scrollState = rememberScrollState()
    val fields: @Composable (Modifier) -> Unit = { fieldModifier ->
        Column(fieldModifier.verticalScroll(scrollState), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (state.bitwardenSendError != null) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = colors.errorContainer,
                    contentColor = colors.onErrorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(Res.string.pc_send_failed),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
            SecondaryEditorSection(stringResource(Res.string.send_content_label)) {
                val titleField: @Composable () -> Unit = {
                    ExpressiveFormField(name, { name = it }, label = { Text(stringResource(Res.string.title)) },
                        singleLine = true, enabled = !blocked, shape = fieldShape, modifier = Modifier.fillMaxWidth().testTag("send-edit-name"))
                }
                val notesField: @Composable () -> Unit = {
                    ExpressiveFormField(notes, { notes = it }, label = { Text(stringResource(Res.string.notes)) },
                        enabled = !blocked, shape = fieldShape, modifier = Modifier.fillMaxWidth())
                }
                if (item.isTextType) FormFieldGroup(titleField, {
                    ExpressiveFormField(text, { text = it }, label = { Text(stringResource(Res.string.send_content_label)) },
                        minLines = 3, enabled = !blocked, shape = fieldShape, modifier = Modifier.fillMaxWidth())
                }, notesField) else FormFieldGroup(titleField, notesField)
            }
            SecondaryEditorSection(stringResource(Res.string.send_options_section_title)) {
                FormFieldGroup({
                    ExpressiveFormField(limit, { limit = it }, isError = limit.isNotBlank() && (limit.toIntOrNull() ?: 0) <= 0, label = { Text(stringResource(Res.string.send_max_access_count)) }, singleLine = true, enabled = !blocked, shape = fieldShape, modifier = Modifier.fillMaxWidth())
                }, {
                    ExpressiveFormField(renew, { renew = it }, isError = renew.isNotBlank() && renew.toIntOrNull() !in 1..30, label = { Text(stringResource(Res.string.pc_send_renew)) }, singleLine = true, enabled = !blocked, shape = fieldShape, modifier = Modifier.fillMaxWidth())
                })
                val options = listOf(Res.string.send_tag_disabled to disabled, Res.string.send_hide_email to hideEmail,
                    *if (item.isTextType) arrayOf(Res.string.send_hide_text to hideText) else emptyArray())
                if (desktop) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceContainerLowest,
                    ) {
                        Column(Modifier.fillMaxWidth()) {
                            options.forEachIndexed { index, (label, checked) ->
                                Row(
                                    Modifier.fillMaxWidth().toggleable(value = checked, enabled = !blocked, role = Role.Checkbox,
                                        onValueChange = { when (index) { 0 -> disabled = it; 1 -> hideEmail = it; else -> hideText = it } })
                                        .heightIn(min = 46.dp).padding(horizontal = 12.dp, vertical = 6.dp).testTag("send-edit-option-$index"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Checkbox(checked, onCheckedChange = null, enabled = !blocked)
                                    Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                }
                                if (index < options.lastIndex) {
                                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.22f))
                                }
                            }
                        }
                    }
                } else {
                    options.forEachIndexed { index, (label, checked) ->
                        Row(Modifier.fillMaxWidth().toggleable(value = checked, enabled = !blocked, role = Role.Checkbox,
                            onValueChange = { when (index) { 0 -> disabled = it; 1 -> hideEmail = it; else -> hideText = it } })
                            .heightIn(min = 48.dp).padding(horizontal = 12.dp).testTag("send-edit-option-$index"), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Checkbox(checked, onCheckedChange = null, enabled = !blocked)
                            Text(stringResource(label), Modifier.weight(1f))
                        }
                    }
                }
            }
            SecondaryEditorSection(stringResource(Res.string.settings_group_security)) {
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(if (desktop) 2.dp else 0.dp)) {
                    SendPasswordAction.entries.forEach { action ->
                        val selected = passwordAction == action
                        val isRemove = action == SendPasswordAction.REMOVE
                        val labelText = stringResource(when (action) {
                            SendPasswordAction.KEEP -> Res.string.pc_send_password_keep
                            SendPasswordAction.REPLACE -> Res.string.pc_send_password_replace
                            SendPasswordAction.REMOVE -> Res.string.pc_send_password_remove
                        })
                        if (desktop) {
                            val rowShape = connectedRowShape(action == SendPasswordAction.entries.first(), action == SendPasswordAction.entries.last())
                            val rowBg = when {
                                selected && isRemove -> colors.errorContainer.copy(alpha = 0.55f)
                                selected -> colors.secondaryContainer
                                else -> colors.surfaceContainerLowest
                            }
                            Surface(
                                shape = rowShape,
                                color = rowBg,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(rowShape)
                                    .selectable(selected = selected, enabled = !blocked, role = Role.RadioButton, onClick = { passwordAction = action })
                                    .testTag("send-edit-password-${action.name}"),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 46.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    RadioButton(selected, onClick = null, enabled = !blocked)
                                    Text(
                                        labelText,
                                        Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (isRemove) colors.error else if (selected) colors.onSecondaryContainer else colors.onSurface,
                                    )
                                }
                            }
                        } else {
                            Row(Modifier.fillMaxWidth()
                                .selectable(selected = selected, enabled = !blocked, role = Role.RadioButton, onClick = { passwordAction = action })
                                .heightIn(min = 48.dp).padding(horizontal = 12.dp).testTag("send-edit-password-${action.name}"), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                RadioButton(selected, onClick = null, enabled = !blocked)
                                Text(labelText, Modifier.weight(1f),
                                    color = if (isRemove) colors.error else colors.onSurface)
                            }
                        }
                    }
                }
                if (passwordAction == SendPasswordAction.REPLACE) ExpressiveFormField(password, { password = it },
                    label = { Text(stringResource(Res.string.send_access_password_optional)) }, singleLine = true, shape = fieldShape, visualTransformation = PasswordVisualTransformation(), enabled = !blocked, modifier = Modifier.fillMaxWidth())
            }
        }
    }
    val saveButton: @Composable () -> Unit = {
        Button(
            enabled = !blocked && name.isNotBlank() && (!item.isTextType || text.isNotEmpty()) &&
                (limit.isBlank() || limit.toIntOrNull()?.let { it > 0 } == true) &&
                (renew.isBlank() || renew.toIntOrNull() in 1..30) && (passwordAction != SendPasswordAction.REPLACE || password.isNotEmpty()),
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier.testTag("send-edit-save"),
            onClick = {
                val now = state.currentEpochMillis()
                val days = renew.toIntOrNull()
                val expiration = days?.let { now + it * 86_400_000L } ?: item.expirationAtEpochMillis
                val deletion = days?.let { now + (it + 1).coerceAtMost(31) * 86_400_000L } ?: item.deletionAtEpochMillis ?: now
                state.clearBitwardenSendResult(); submitted = true
                state.editBitwardenSend(item, BitwardenSendEditDraft(name, text, notes, disabled, hideEmail, hideText,
                    limit.toIntOrNull(), deletion, expiration, passwordAction, password))
            },
        ) { Text(stringResource(Res.string.save)) }
    }
    val cancelButton: @Composable () -> Unit = { TextButton(onClick = requestLeave, enabled = !state.bitwardenSendBusy) { Text(stringResource(Res.string.cancel)) } }
    if (inline) {
        Scaffold(
            modifier = modifier.testTag("send-edit-dialog"),
            containerColor = colors.surfaceContainerLowest,
            contentWindowInsets = WindowInsets(0),
            topBar = {
                Column(Modifier.fillMaxWidth()) {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surfaceContainerLowest),
                        title = { Text(stringResource(Res.string.pc_send_edit), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold) },
                        navigationIcon = {
                            IconButton(onClick = requestLeave, enabled = !state.bitwardenSendBusy) {
                                Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                            }
                        },
                    )
                    HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
                }
            },
            bottomBar = {
                Surface(color = colors.surfaceContainerLow) {
                    Column {
                        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.24f))
                        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) { cancelButton(); saveButton() }
                    }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    fields(Modifier.widthIn(max = 760.dp).fillMaxWidth().fillMaxHeight().padding(horizontal = 24.dp, vertical = 20.dp))
                }
                DesktopContentScrollbar(scrollState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    } else {
        AlertDialog(
            onDismissRequest = { if (!state.bitwardenSendBusy) requestLeave() },
            shape = DesktopExpressive.dialog,
            modifier = modifier.testTag("send-edit-dialog"),
            title = {
                Text(
                    stringResource(Res.string.pc_send_edit),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            },
            text = { fields(Modifier.widthIn(min = 320.dp, max = 560.dp).heightIn(max = 560.dp)) },
            confirmButton = saveButton,
            dismissButton = cancelButton,
        )
    }
}
