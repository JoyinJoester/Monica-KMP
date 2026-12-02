package com.monicapass.kmp.ui.providers

import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Android MdbxNativeObjectEditor: 12dp gutters/gaps, 16dp fields and a persistent 56dp Save. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MdbxObjectEditor(state: MdbxWorkspaceState, original: MdbxDetail?, onDismiss: () -> Unit) {
    val decoded = remember(original) { original?.let { runCatching { MdbxLoginPayload.decode(it) }.getOrNull() } }
    var createType by remember(original) { mutableStateOf("login") }
    val login = original == null && createType == "login" || decoded != null
    val baseline = remember(original, createType) {
        original ?: if (createType != "login") MdbxSecureFields.seed(createType, state.folder?.id.orEmpty()) else null
    }
    var draft by remember(original) { mutableStateOf(decoded ?: MdbxLoginDraft(original?.item?.title.orEmpty())) }
    val structured = remember(baseline) { baseline?.let(MdbxSecureFields::read) }
    var edited by remember(baseline) { mutableStateOf(structured?.values.orEmpty()) }
    var discard by remember(original) { mutableStateOf(false) }
    var visible by remember { mutableStateOf(false) }
    var uploads by remember { mutableStateOf(emptyList<MdbxUpload>()) }
    var removed by remember { mutableStateOf(emptySet<String>()) }
    var exceeded by remember { mutableStateOf(false) }
    val initial = decoded ?: MdbxLoginDraft(original?.item?.title.orEmpty())
    fun leave() {
        if (state.busy) return
        if (draft != initial || edited != structured?.values.orEmpty() || uploads.isNotEmpty() || removed.isNotEmpty()) discard = true
        else onDismiss()
    }
    com.monicapass.kmp.ui.platform.PlatformBackHandler(enabled = !discard) { leave() }
    DisposableEffect(original) { onDispose { uploads.forEach(MdbxUpload::clear) } }
    val count = original?.attachments.orEmpty().size - removed.size + uploads.size
    val valid = login || structured != null
    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(if (original == null) Res.string.providers_new_entry else Res.string.providers_edit)) },
        navigationIcon = { IconButton(onClick = ::leave, enabled = !state.busy, modifier = Modifier.testTag("mdbx-entry-back")) { Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back)) } }) },
        bottomBar = {
            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                Button(onClick = {
                    if (login) state.saveLogin(draft, original, uploads, removed, onDismiss)
                    else if (baseline != null) state.saveSecureFields(baseline, draft.title, edited, uploads, removed, create = original == null, onSaved = onDismiss)
                }, enabled = state.canWrite && !state.busy && valid && draft.title.isNotBlank() && draft.title.length <= 512 && count <= MdbxAttachmentLimits.MAX_COUNT,
                    modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth().heightIn(min = 56.dp).testTag("mdbx-entry-save")) {
                    if (state.busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Text(stringResource(Res.string.providers_save))
                }
            }
        }) { padding ->
        Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 784.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                state.problem?.let { MdbxError(it) }
                if (original == null) {
                    val types = listOf("login") + MdbxSecureFields.supportedTypes
                    var chooseType by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { chooseType = true }, enabled = !state.busy && draft.copy(title = "") == MdbxLoginDraft("") &&
                            edited == structured?.values.orEmpty(), modifier = Modifier.testTag("mdbx-new-type")) {
                            Text(mdbxTypeLabel(createType))
                        }
                        DropdownMenu(chooseType, { chooseType = false }) {
                            for (value in types) MonicaDropdownMenuItem(text = { Text(mdbxTypeLabel(value)) },
                                onClick = { createType = value; chooseType = false }, modifier = Modifier.testTag("mdbx-type-" + value))
                        }
                    }
                }
                OutlinedTextField(draft.title, { draft = draft.copy(title = it) }, label = { Text(stringResource(Res.string.providers_name)) },
                    singleLine = true, enabled = !state.busy, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().testTag("mdbx-entry-title"))
                if (login) {
                    OutlinedTextField(draft.username, { draft = draft.copy(username = it) }, label = { Text(stringResource(Res.string.providers_account)) },
                        singleLine = true, enabled = !state.busy, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().testTag("mdbx-entry-account"))
                    OutlinedTextField(draft.password, { draft = draft.copy(password = it) }, label = { Text(stringResource(Res.string.providers_password)) },
                        singleLine = true, enabled = !state.busy, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth().testTag("mdbx-entry-password"),
                        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(), trailingIcon = {
                            IconButton(onClick = { visible = !visible }) { Icon(if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                                stringResource(if (visible) Res.string.hide_password else Res.string.show_password)) }
                        })
                    OutlinedTextField(draft.website, { draft = draft.copy(website = it) }, label = { Text(stringResource(Res.string.providers_url)) },
                        singleLine = true, enabled = !state.busy, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(draft.notes, { draft = draft.copy(notes = it) }, label = { Text(stringResource(Res.string.providers_notes)) },
                        minLines = 3, enabled = !state.busy, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
                    draft.fields.forEachIndexed { index, field ->
                        key(field.index) {
                            var show by remember { mutableStateOf(false) }
                            OutlinedTextField(field.value, { value ->
                                draft = draft.copy(fields = draft.fields.toMutableList().also { it[index] = field.copy(value = value) })
                            }, label = { Text(field.title) }, enabled = !state.busy, shape = RoundedCornerShape(16.dp),
                                visualTransformation = if (field.protected && !show) PasswordVisualTransformation() else VisualTransformation.None,
                                trailingIcon = if (field.protected) ({ IconButton(onClick = { show = !show }) {
                                    Icon(if (show) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                                        stringResource(if (show) Res.string.hide_password else Res.string.show_password))
                                } }) else null, modifier = Modifier.fillMaxWidth().testTag("mdbx-custom-" + field.index))
                        }
                    }
                } else if (structured != null) {
                    for (field in structured.fields) key(field.key) {
                        var reveal by remember { mutableStateOf(false) }
                        OutlinedTextField(edited[field.key].orEmpty(), { edited = edited + (field.key to it) },
                            label = { Text(stringResource(field.label)) }, enabled = !state.busy, shape = RoundedCornerShape(16.dp),
                            visualTransformation = if (field.secret && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
                            trailingIcon = if (field.secret) ({ IconButton(onClick = { reveal = !reveal }) {
                                Icon(if (reveal) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                                    stringResource(if (reveal) Res.string.hide_password else Res.string.show_password))
                            } }) else null,
                            modifier = Modifier.fillMaxWidth().testTag("mdbx-secure-" + field.key))
                    }
                } else Text(stringResource(Res.string.providers_read_only))
                Text(stringResource(Res.string.providers_attachments), style = MaterialTheme.typography.titleMedium)
                original?.attachments.orEmpty().filterNot { it.id in removed }.forEach { attachment ->
                    ListItem(headlineContent = { Text(attachment.name) }, supportingContent = { Text("${attachment.size} B") }, trailingContent = {
                        IconButton(onClick = { removed = removed + attachment.id }, enabled = !state.busy && structured == null,
                            modifier = Modifier.testTag("mdbx-remove-${attachment.id}")) { Icon(MonicaIcons.Action.clear, stringResource(Res.string.providers_remove_attachment)) }
                    })
                }
                uploads.forEach { upload ->
                    ListItem(headlineContent = { Text(upload.name) }, supportingContent = { Text("${upload.bytes.size} B") }, trailingContent = {
                        IconButton(onClick = { uploads = uploads - upload; upload.clear() }, enabled = !state.busy) {
                            Icon(MonicaIcons.Action.clear, stringResource(Res.string.providers_remove_attachment))
                        }
                    })
                }
                if (!state.canCreate && state.pendingOperations.isNotEmpty()) MdbxRecoveryOperations(state)
                OutlinedButton(onClick = { state.chooseAttachment { selected ->
                    if (count >= MdbxAttachmentLimits.MAX_COUNT || uploads.sumOf { it.bytes.size.toLong() } + selected.bytes.size > MdbxAttachmentLimits.MAX_BYTES) {
                        selected.clear(); exceeded = true
                    } else { uploads = uploads + selected; exceeded = false }
                } }, enabled = !state.busy && state.canCreate && count < MdbxAttachmentLimits.MAX_COUNT, modifier = Modifier.fillMaxWidth().testTag("mdbx-add-attachment")) {
                    Text(stringResource(Res.string.providers_add_attachment))
                }
                Text(stringResource(Res.string.mdbx_pc_attachment_limits), style = MaterialTheme.typography.bodySmall,
                    color = if (exceeded) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(Res.string.providers_preserve_note), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    if (discard) AlertDialog(onDismissRequest = { discard = false },
        title = { Text(stringResource(Res.string.desktop_discard_title)) },
        text = { Text(stringResource(Res.string.desktop_discard_message)) },
        dismissButton = { TextButton(onClick = { discard = false }, modifier = Modifier.testTag("mdbx-entry-continue")) {
            Text(stringResource(Res.string.providers_cancel))
        } },
        confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.testTag("mdbx-entry-discard")) {
            Text(stringResource(Res.string.mdbx_pc_token_discard_action))
        } })
}
