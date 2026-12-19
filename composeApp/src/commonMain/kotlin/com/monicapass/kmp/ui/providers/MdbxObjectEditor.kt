package com.monicapass.kmp.ui.providers

import com.monicapass.kmp.ui.components.ExpressiveFormField
import com.monicapass.kmp.ui.components.FormFieldGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.MdbxWorkspaceState
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.components.MonicaMenuStyle
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.password.PasswordCredentialField
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
private fun MdbxRecordEditorField(
    inMonica: Boolean,
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier,
    enabled: Boolean,
    singleLine: Boolean = false,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailingIcon: (@Composable () -> Unit)? = null,
) {
    if (inMonica && !isDesktopUi) PasswordCredentialField(value, onValueChange, label, modifier,
        enabled = enabled, singleLine = singleLine, maxLines = if (singleLine) 1 else 6,
        visualTransformation = visualTransformation, trailing = trailingIcon)
    else ExpressiveFormField(value, onValueChange, modifier, enabled = enabled, label = { Text(label) },
        singleLine = singleLine, maxLines = if (inMonica && !singleLine) 6 else if (singleLine) 1 else Int.MAX_VALUE,
        shape = RoundedCornerShape(16.dp),
        visualTransformation = visualTransformation, trailingIcon = trailingIcon)
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MdbxObjectEditor(state: MdbxWorkspaceState, original: MdbxDetail?, inMonica: Boolean = false, onDismiss: () -> Unit) {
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
    val dirty = draft != initial || edited != structured?.values.orEmpty() || uploads.isNotEmpty() || removed.isNotEmpty()
    if (inMonica) com.monicapass.kmp.ui.platform.TrackDesktopEditorChanges("monica-mdbx-object", dirty)
    fun leave() {
        if (state.busy) return
        if (dirty) discard = true
        else onDismiss()
    }
    com.monicapass.kmp.ui.platform.PlatformBackHandler(enabled = !discard) { leave() }
    DisposableEffect(original) { onDispose { uploads.forEach(MdbxUpload::clear) } }
    val count = original?.attachments.orEmpty().size - removed.size + uploads.size
    val valid = login || structured != null
    val canSave = state.canWrite && !state.busy && valid && draft.title.isNotBlank() && draft.title.length <= 512 && count <= MdbxAttachmentLimits.MAX_COUNT
    val activeType = original?.item?.type ?: createType
    val colors = MaterialTheme.colorScheme
    val scroll = rememberScrollState()

    Scaffold(
        containerColor = colors.surface,
        topBar = {
            NativeWorkspaceHeaderBar(
                title = stringResource(if (original == null) Res.string.providers_new_entry else Res.string.providers_edit),
                subtitle = listOfNotNull(state.connection?.name, state.folder?.title).joinToString(" / "),
                badge = mdbxTypeLabel(activeType),
                icon = mdbxTypeIcon(activeType),
                navigationIcon = {
                    DesktopTooltip(stringResource(Res.string.back)) {
                        IconButton(
                            onClick = ::leave,
                            enabled = !state.busy,
                            modifier = Modifier.testTag("mdbx-entry-back"),
                        ) {
                            Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                        }
                    }
                },
            )
        },
        bottomBar = {
            Surface(color = colors.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth()) {
                    HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
                    Box(Modifier.fillMaxWidth().padding(horizontal = if (isDesktopUi) 24.dp else 12.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                        Row(
                            modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                        ) {
                            if (isDesktopUi) {
                                TextButton(onClick = ::leave, enabled = !state.busy) {
                                    Text(stringResource(Res.string.providers_cancel))
                                }
                            }
                            Button(
                                onClick = {
                                    if (login) state.saveLogin(draft, original, uploads, removed, onDismiss)
                                    else if (baseline != null) state.saveSecureFields(baseline, draft.title, edited, uploads, removed, create = original == null, onSaved = onDismiss)
                                },
                                enabled = canSave,
                                shapes = ButtonDefaults.shapes(),
                                modifier = (if (isDesktopUi) Modifier.heightIn(min = 44.dp) else Modifier.fillMaxWidth().heightIn(min = 52.dp))
                                    .testTag("mdbx-entry-save"),
                                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp),
                            ) {
                                if (state.busy) {
                                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    Icon(MonicaIcons.Action.save, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(Res.string.providers_save))
                                }
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            Box(Modifier.fillMaxSize().verticalScroll(scroll), contentAlignment = Alignment.TopCenter) {
                Column(
                    modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth().padding(horizontal = if (isDesktopUi) 24.dp else 12.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    state.problem?.let { MdbxError(it) }

                    NativeDetailSectionCard(
                        title = mdbxTypeLabel(activeType),
                        icon = mdbxTypeIcon(activeType),
                        headerTrailing = if (original == null && !inMonica) {
                            {
                                val types = listOf("login") + MdbxSecureFields.supportedTypes
                                var chooseType by remember { mutableStateOf(false) }
                                Box {
                                    FilledTonalButton(
                                        onClick = { chooseType = true },
                                        enabled = !state.busy && draft.copy(title = "") == MdbxLoginDraft("") &&
                                            edited == structured?.values.orEmpty(),
                                        shapes = ButtonDefaults.shapes(),
                                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                        modifier = Modifier.testTag("mdbx-new-type"),
                                    ) {
                                        Text(mdbxTypeLabel(createType), style = MaterialTheme.typography.labelLarge)
                                        Spacer(Modifier.width(4.dp))
                                        Icon(MonicaIcons.Action.expandMore, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                    MonicaDropdownMenu(chooseType, { chooseType = false }, style = MonicaMenuStyle.CHOICE) {
                                        for (value in types) MonicaDropdownMenuItem(
                                            text = { Text(mdbxTypeLabel(value)) },
                                            leadingIcon = { Icon(mdbxTypeIcon(value), null) },
                                            selected = createType == value,
                                            onClick = { createType = value; chooseType = false },
                                            modifier = Modifier.testTag("mdbx-type-" + value),
                                        )
                                    }
                                }
                            }
                        } else null,
                    ) {
                        MdbxRecordEditorField(inMonica,
                            value = draft.title,
                            onValueChange = { draft = draft.copy(title = it) },
                            label = stringResource(Res.string.providers_name),
                            singleLine = true,
                            enabled = !state.busy,
                            modifier = Modifier.fillMaxWidth().testTag("mdbx-entry-title"),
                        )
                        if (login) {
                            FormFieldGroup({
                                MdbxRecordEditorField(inMonica,
                                    value = draft.username,
                                    onValueChange = { draft = draft.copy(username = it) },
                                    label = stringResource(Res.string.providers_account),
                                    singleLine = true,
                                    enabled = !state.busy,
                                    modifier = Modifier.fillMaxWidth().testTag("mdbx-entry-account"),
                                )
                            }, {
                                MdbxRecordEditorField(inMonica,
                                    value = draft.password,
                                    onValueChange = { draft = draft.copy(password = it) },
                                    label = stringResource(Res.string.providers_password),
                                    singleLine = true,
                                    enabled = !state.busy,
                                    modifier = Modifier.fillMaxWidth().testTag("mdbx-entry-password"),
                                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        IconButton(onClick = { visible = !visible }) {
                                            Icon(
                                                if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                                                stringResource(if (visible) Res.string.hide_password else Res.string.show_password),
                                            )
                                        }
                                    },
                                )
                            }, {
                                MdbxRecordEditorField(inMonica,
                                    value = draft.website,
                                    onValueChange = { draft = draft.copy(website = it) },
                                    label = stringResource(Res.string.providers_url),
                                    singleLine = true,
                                    enabled = !state.busy,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            })
                        } else if (structured != null) {
                            for (field in structured.fields) key(field.key) {
                                var reveal by remember { mutableStateOf(false) }
                                MdbxRecordEditorField(inMonica,
                                    value = edited[field.key].orEmpty(),
                                    onValueChange = { edited = edited + (field.key to it) },
                                    label = stringResource(field.label),
                                    enabled = !state.busy,
                                    visualTransformation = if (field.secret && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
                                    trailingIcon = if (field.secret) {
                                        {
                                            IconButton(onClick = { reveal = !reveal }) {
                                                Icon(
                                                    if (reveal) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                                                    stringResource(if (reveal) Res.string.hide_password else Res.string.show_password),
                                                )
                                            }
                                        }
                                    } else null,
                                    modifier = Modifier.fillMaxWidth().testTag("mdbx-secure-" + field.key),
                                )
                            }
                        } else {
                            Text(stringResource(Res.string.providers_read_only), color = colors.onSurfaceVariant)
                        }
                    }

                    if (login) {
                        NativeDetailSectionCard(
                            title = stringResource(Res.string.providers_notes),
                            icon = MonicaIcons.Field.notes,
                        ) {
                            ExpressiveFormField(
                                value = draft.notes,
                                onValueChange = { draft = draft.copy(notes = it) },
                                label = { Text(stringResource(Res.string.providers_notes)) },
                                minLines = 3,
                                enabled = !state.busy,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            draft.fields.forEachIndexed { index, field ->
                                key(field.index) {
                                    var show by remember { mutableStateOf(false) }
                                    ExpressiveFormField(
                                        value = field.value,
                                        onValueChange = { value ->
                                            draft = draft.copy(fields = draft.fields.toMutableList().also { it[index] = field.copy(value = value) })
                                        },
                                        label = { Text(field.title) },
                                        enabled = !state.busy,
                                        shape = RoundedCornerShape(16.dp),
                                        visualTransformation = if (field.protected && !show) PasswordVisualTransformation() else VisualTransformation.None,
                                        trailingIcon = if (field.protected) {
                                            {
                                                IconButton(onClick = { show = !show }) {
                                                    Icon(
                                                        if (show) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                                                        stringResource(if (show) Res.string.hide_password else Res.string.show_password),
                                                    )
                                                }
                                            }
                                        } else null,
                                        modifier = Modifier.fillMaxWidth().testTag("mdbx-custom-" + field.index),
                                    )
                                }
                            }
                        }
                    }

                    NativeDetailSectionCard(
                        title = stringResource(Res.string.providers_attachments),
                        icon = MonicaIcons.Field.document,
                        headerTrailing = {
                            NativeBadgePill(
                                label = "$count / ${MdbxAttachmentLimits.MAX_COUNT}",
                                containerColor = colors.surfaceContainerHigh,
                                contentColor = colors.onSurfaceVariant,
                            )
                        },
                    ) {
                        original?.attachments.orEmpty().filterNot { it.id in removed }.forEach { attachment ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.surfaceContainer,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(MonicaIcons.Field.document, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.primary)
                                    Column(Modifier.weight(1f)) {
                                        Text(attachment.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${attachment.size} B", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    }
                                    IconButton(
                                        onClick = { removed = removed + attachment.id },
                                        enabled = !state.busy && structured == null,
                                        modifier = Modifier.testTag("mdbx-remove-${attachment.id}"),
                                    ) {
                                        Icon(MonicaIcons.Action.clear, stringResource(Res.string.providers_remove_attachment))
                                    }
                                }
                            }
                        }
                        uploads.forEach { upload ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = colors.surfaceContainer,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(MonicaIcons.Field.document, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.primary)
                                    Column(Modifier.weight(1f)) {
                                        Text(upload.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${upload.bytes.size} B", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    }
                                    IconButton(onClick = { uploads = uploads - upload; upload.clear() }, enabled = !state.busy) {
                                        Icon(MonicaIcons.Action.clear, stringResource(Res.string.providers_remove_attachment))
                                    }
                                }
                            }
                        }
                        if (!state.canCreate && state.pendingOperations.isNotEmpty()) MdbxRecoveryOperations(state)
                        FilledTonalButton(
                            onClick = {
                                state.chooseAttachment { selected ->
                                    if (count >= MdbxAttachmentLimits.MAX_COUNT || uploads.sumOf { it.bytes.size.toLong() } + selected.bytes.size > MdbxAttachmentLimits.MAX_BYTES) {
                                        selected.clear(); exceeded = true
                                    } else { uploads = uploads + selected; exceeded = false }
                                }
                            },
                            enabled = !state.busy && state.canCreate && count < MdbxAttachmentLimits.MAX_COUNT,
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.testTag("mdbx-add-attachment"),
                        ) {
                            Icon(MonicaIcons.Action.add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.providers_add_attachment))
                        }
                        Text(
                            stringResource(Res.string.mdbx_pc_attachment_limits),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (exceeded) colors.error else colors.onSurfaceVariant,
                        )
                        Text(
                            stringResource(Res.string.providers_preserve_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
            if (isDesktopUi) {
                DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
    if (discard) {
        AlertDialog(
            onDismissRequest = { discard = false },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.desktop_discard_title)) },
            text = { Text(stringResource(Res.string.desktop_discard_message)) },
            dismissButton = {
                TextButton(onClick = { discard = false }, modifier = Modifier.testTag("mdbx-entry-continue")) {
                    Text(stringResource(Res.string.providers_cancel))
                }
            },
            confirmButton = {
                Button(
                    onClick = onDismiss,
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                    modifier = Modifier.testTag("mdbx-entry-discard"),
                ) {
                    Text(stringResource(Res.string.mdbx_pc_token_discard_action))
                }
            },
        )
    }
}
