package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.BorderStroke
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
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.components.ConnectedFieldGroup
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.password.*
import kotlinx.serialization.json.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Android AddEditApiTokenScreen forms; a native token never enters the local password table. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MdbxApiTokenEditor(state: MdbxWorkspaceState, original: MdbxDetail?, app: VaultAppState? = null,
    inMonica: Boolean = false, onDismiss: () -> Unit) {
    val initial = remember(original) { original?.payload ?: MdbxApiTokenPayload.empty().toString() }
    val initialMetadata = remember(original) { original?.tokenMetadata?.payload ?: MdbxApiTokenMetadata.empty() }
    var title by remember(original) { mutableStateOf(original?.item?.title.orEmpty()) }
    var payload by remember(original) { mutableStateOf(initial) }
    var metadata by remember(original) { mutableStateOf(initialMetadata) }
    var favorite by remember(original) { mutableStateOf(original?.tokenMetadata?.favorite == true) }
    var uploads by remember(original) { mutableStateOf(emptyList<MdbxUpload>()) }
    var removed by remember(original) { mutableStateOf(emptySet<String>()) }
    var import by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    var exceeded by remember { mutableStateOf(false) }
    val fields = remember(payload) { MdbxApiTokenPayload.decodeDraft(payload) }
    val supported = original == null || original.item.schema == 1u && MdbxApiTokenPayload.decode(original.payload) != null &&
        original.tokenMetadata != null && MdbxApiTokenMetadata.valid(initialMetadata)
    val count = original?.attachments.orEmpty().size - removed.size + uploads.size
    val valid = supported && MdbxApiTokenPayload.isValidForStorage(payload) && MdbxApiTokenPayload.isValidStorageName(title) &&
        MdbxApiTokenMetadata.valid(metadata) && count <= MdbxAttachmentLimits.MAX_COUNT && MdbxApiTokenPayload.text(fields, "token").let { it.length < 16 || !title.contains(it) }
    val changed = title != original?.item?.title.orEmpty() || payload != initial || metadata != initialMetadata ||
        favorite != (original?.tokenMetadata?.favorite == true) || uploads.isNotEmpty() || removed.isNotEmpty()
    if (inMonica) com.monicapass.kmp.ui.platform.TrackDesktopEditorChanges("monica-mdbx-token", changed)
    fun leave() { if (changed) discard = true else onDismiss() }
    DisposableEffect(original) { onDispose { uploads.forEach(MdbxUpload::clear); uploads = emptyList(); payload = ""; metadata = ""; title = "" } }
    val colors = MaterialTheme.colorScheme
    val scroll = rememberScrollState()

    Scaffold(
        containerColor = colors.surface,
        topBar = {
            NativeWorkspaceHeaderBar(
                title = stringResource(if (original == null) Res.string.mdbx_pc_token_add else Res.string.mdbx_pc_token_edit),
                subtitle = listOfNotNull(state.connection?.name, state.folder?.title).joinToString(" / "),
                badge = stringResource(Res.string.migration_content_block_api_token),
                icon = MonicaIcons.Action.code,
                navigationIcon = {
                    DesktopTooltip(stringResource(Res.string.back)) {
                        IconButton(onClick = ::leave, enabled = !state.busy, modifier = Modifier.testTag("mdbx-token-back")) {
                            Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                        }
                    }
                },
                actions = {
                    IconToggleButton(
                        checked = favorite,
                        onCheckedChange = { favorite = it },
                        enabled = supported && !state.busy,
                        modifier = Modifier.testTag("mdbx-token-favorite"),
                    ) {
                        Icon(
                            if (favorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
                            stringResource(if (favorite) Res.string.remove_from_favorites else Res.string.add_to_favorites),
                            tint = if (favorite) colors.primary else colors.onSurfaceVariant,
                        )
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
                                onClick = { state.saveApiToken(original, title, payload, metadata, favorite, uploads, removed, onDismiss) },
                                enabled = valid && !state.busy,
                                shapes = ButtonDefaults.shapes(),
                                modifier = (if (isDesktopUi) Modifier.heightIn(min = 44.dp) else Modifier.fillMaxWidth().heightIn(min = 52.dp))
                                    .testTag("mdbx-token-save"),
                                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp),
                            ) {
                                if (state.busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                                else {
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
                    if (!supported) {
                        NativeStatusBanner(stringResource(Res.string.mdbx_pc_token_unknown), tone = NativeBannerTone.WARNING, icon = MonicaIcons.Field.security)
                    } else {
                        NativeDetailSectionCard(
                            title = stringResource(Res.string.migration_content_block_api_token),
                            icon = MonicaIcons.Action.code,
                            headerTrailing = {
                                NativeToolChip(
                                    label = stringResource(Res.string.mdbx_pc_token_import),
                                    onClick = { import = true },
                                    icon = MonicaIcons.Action.importFile,
                                    enabled = !state.busy,
                                    modifier = Modifier.testTag("mdbx-token-import"),
                                )
                            },
                        ) {
                            PasswordCredentialField(
                                title, { title = it }, stringResource(Res.string.providers_name),
                                enabled = !state.busy, shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth().testTag("mdbx-token-title"),
                            )
                            ConnectedFieldGroup(*listOf("provider", "api_base", "token").map { key ->
                                val field: @Composable () -> Unit = {
                                    TemplateCredentialField(
                                        if (key == "api_base") "url" else key,
                                        MdbxApiTokenPayload.text(fields, key),
                                        onChange = { value ->
                                            val endpoint = MdbxApiTokenPayload.text(fields, "api_base")
                                            payload = MdbxApiTokenPayload.update(payload, key, value)
                                            if (key == "provider" && (endpoint.isBlank() || endpoint in setOf("https://gitlab.com/api/v4/", "https://api.github.com/"))) {
                                                val next = when (value) { "gitlab" -> "https://gitlab.com/api/v4/"; "github" -> "https://api.github.com/"; else -> null }
                                                if (next != null) payload = MdbxApiTokenPayload.update(payload, "api_base", next)
                                            }
                                        },
                                        label = stringResource(when (key) {
                                            "provider" -> Res.string.migration_content_block_provider
                                            "api_base" -> Res.string.mdbx_pc_token_endpoint
                                            else -> Res.string.migration_content_block_token
                                        }),
                                        enabled = !state.busy,
                                        modifier = Modifier.fillMaxWidth().testTag("mdbx-token-$key"),
                                    )
                                }
                                field
                            }.toTypedArray())
                            if (MdbxApiTokenPayload.text(fields, "token").isNotBlank() && !MdbxApiTokenPayload.isValidForStorage(payload)) {
                                Text(stringResource(Res.string.mdbx_pc_token_validation), color = colors.error, style = MaterialTheme.typography.bodySmall)
                            }
                            PasswordCredentialField(
                                MdbxApiTokenMetadata.notes(metadata, MdbxApiTokenPayload.text(fields, "note")),
                                { metadata = MdbxApiTokenMetadata.withNotes(metadata, it) },
                                stringResource(Res.string.providers_notes),
                                minLines = 2, shape = RoundedCornerShape(16.dp), enabled = !state.busy,
                                modifier = Modifier.fillMaxWidth().testTag("mdbx-token-notes"),
                            )
                        }

                        NativeDetailSectionCard(
                            title = stringResource(Res.string.mdbx_pc_token_fields),
                            icon = MonicaIcons.Action.list,
                        ) {
                            MdbxApiTokenMetadata.fields(metadata).forEachIndexed { index, field ->
                                if (MdbxTokenContent.managed(field.jsonObject["title"]!!.jsonPrimitive.content)) return@forEachIndexed
                                key((field.jsonObject["id"] as? JsonPrimitive)?.longOrNull ?: -(index + 1L)) {
                                    var visible by remember { mutableStateOf(false) }
                                    val protected = field.jsonObject["protected"]?.jsonPrimitive?.booleanOrNull == true
                                    Surface(
                                        shape = RoundedCornerShape(18.dp),
                                        color = colors.surfaceContainer,
                                        border = if (isDesktopUi) BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.2f)) else null,
                                    ) {
                                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedTextField(
                                                field.jsonObject["title"]!!.jsonPrimitive.content,
                                                { metadata = MdbxApiTokenMetadata.editField(metadata, index, "title", JsonPrimitive(it)) },
                                                label = { Text(stringResource(Res.string.providers_name)) }, enabled = !state.busy,
                                                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().testTag("mdbx-token-field-title-$index"),
                                            )
                                            OutlinedTextField(
                                                field.jsonObject["value"]!!.jsonPrimitive.content,
                                                { metadata = MdbxApiTokenMetadata.editField(metadata, index, "value", JsonPrimitive(it)) },
                                                label = { Text(stringResource(Res.string.mdbx_pc_token_field_value)) }, enabled = !state.busy,
                                                visualTransformation = if (protected && !visible) PasswordVisualTransformation() else VisualTransformation.None,
                                                shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().testTag("mdbx-token-field-value-$index"),
                                                trailingIcon = {
                                                    if (protected) IconButton(onClick = { visible = !visible }) {
                                                        Icon(if (visible) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility, stringResource(Res.string.show_password))
                                                    }
                                                },
                                            )
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Checkbox(
                                                    protected,
                                                    { metadata = MdbxApiTokenMetadata.editField(metadata, index, "protected", JsonPrimitive(it)); visible = false },
                                                    enabled = !state.busy, modifier = Modifier.testTag("mdbx-token-field-protected-$index"),
                                                )
                                                Text(stringResource(Res.string.mdbx_pc_token_protected), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                                IconButton(onClick = { metadata = MdbxApiTokenMetadata.removeField(metadata, index) }, enabled = !state.busy) {
                                                    Icon(MonicaIcons.Action.clear, stringResource(Res.string.delete))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                            FilledTonalButton(
                                onClick = { metadata = MdbxApiTokenMetadata.addField(metadata) },
                                enabled = !state.busy && MdbxApiTokenMetadata.fields(metadata).size < 128,
                                shapes = ButtonDefaults.shapes(),
                                modifier = Modifier.testTag("mdbx-token-add-field"),
                            ) {
                                Icon(MonicaIcons.Action.add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(Res.string.mdbx_pc_token_add_field))
                            }
                        }

                        MdbxTokenContentEditor(
                            state, original, app, metadata, uploads,
                            onMetadata = { metadata = it },
                            onInstall = { next, added ->
                                require(count + added.size <= MdbxAttachmentLimits.MAX_COUNT &&
                                    uploads.sumOf { it.bytes.size.toLong() } + added.sumOf { it.bytes.size.toLong() } <= MdbxAttachmentLimits.MAX_BYTES)
                                metadata = next; uploads = uploads + added
                            },
                        )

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
                            val managedAssets = MdbxTokenContent.managedAssetNames(metadata)
                            original?.attachments.orEmpty().filterNot { it.id in removed || it.name in managedAssets }.forEach { attachment ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = colors.surfaceContainer,
                                    border = if (isDesktopUi) desktopCardBorder() else null,
                                ) {
                                    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(attachment.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        IconButton(
                                            onClick = { removed = removed + attachment.id },
                                            enabled = !state.busy &&
                                                !MdbxApiTokenMetadata.referencesAttachment(metadata, attachment.name) &&
                                                !MdbxApiTokenMetadata.referencesAttachment(initialMetadata, attachment.name),
                                        ) { Icon(MonicaIcons.Action.clear, stringResource(Res.string.providers_remove_attachment)) }
                                    }
                                }
                            }
                            uploads.filterNot { it.name in managedAssets }.forEach { upload ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = colors.surfaceContainer,
                                    border = if (isDesktopUi) desktopCardBorder() else null,
                                ) {
                                    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(upload.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        IconButton(onClick = { uploads = uploads - upload; upload.clear() }, enabled = !state.busy) {
                                            Icon(MonicaIcons.Action.clear, stringResource(Res.string.providers_remove_attachment))
                                        }
                                    }
                                }
                            }
                            if (!state.canCreate && state.pendingOperations.isNotEmpty()) MdbxRecoveryOperations(state)
                            FilledTonalButton(
                                onClick = {
                                    state.chooseAttachment { upload ->
                                        if (count >= MdbxAttachmentLimits.MAX_COUNT || uploads.sumOf { it.bytes.size.toLong() } + upload.bytes.size > MdbxAttachmentLimits.MAX_BYTES) {
                                            upload.clear(); exceeded = true
                                        } else { uploads = uploads + upload; exceeded = false }
                                    }
                                },
                                enabled = !state.busy && state.canCreate && count < MdbxAttachmentLimits.MAX_COUNT,
                                shapes = ButtonDefaults.shapes(),
                                modifier = Modifier.testTag("mdbx-token-add-attachment"),
                            ) {
                                Icon(MonicaIcons.Action.add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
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
            }
            if (isDesktopUi) {
                DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
    if (import) {
        var json by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { import = false },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.mdbx_pc_token_import)) },
            text = {
                OutlinedTextField(
                    json, { json = it }, minLines = 4, label = { Text("JSON") },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().testTag("mdbx-token-import-json"),
                )
            },
            dismissButton = { TextButton(onClick = { import = false }) { Text(stringResource(Res.string.providers_cancel)) } },
            confirmButton = {
                Button(
                    onClick = { payload = json; import = false },
                    enabled = MdbxApiTokenPayload.decode(json) != null,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.testTag("mdbx-token-import-confirm"),
                ) { Text(stringResource(Res.string.providers_save)) }
            },
        )
    }
    if (discard) {
        AlertDialog(
            onDismissRequest = { discard = false },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.mdbx_pc_token_discard)) },
            dismissButton = { TextButton(onClick = { discard = false }) { Text(stringResource(Res.string.providers_cancel)) } },
            confirmButton = {
                Button(
                    onClick = onDismiss,
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
                    modifier = Modifier.testTag("mdbx-token-discard"),
                ) { Text(stringResource(Res.string.mdbx_pc_token_discard_action)) }
            },
        )
    }
}
