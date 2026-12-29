package com.monicapass.kmp.ui.password

import com.monicapass.kmp.ui.components.connectedRowShape
import com.monicapass.kmp.ui.AdaptiveModalPanel

import com.monicapass.kmp.ui.components.rowAction
import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.components.MonicaMenuStyle
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.platform.FullScreenDialog
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.platform.keys.parsePasswordGpgKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal enum class PasswordContentSection { NOTES, AUTHENTICATOR, CONTACT, ADDRESS, PAYMENT, DOCUMENT, CUSTOM_FIELDS, ATTACHMENTS, BOUND_NOTE }

/** A mouse drag starts on the leading icon, leaving the text and menu available for clicks. */
@Composable
internal fun PasswordContentRow(
    icon: ImageVector,
    title: String,
    summary: String,
    dragHandle: Modifier?,
    actions: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val desktop = isDesktopUi
    Row(
        modifier = if (desktop) Modifier.fillMaxWidth().heightIn(min = 60.dp)
            else Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (desktop) 0.dp else 12.dp),
    ) {
        if (desktop) {
            val interaction = remember { MutableInteractionSource() }
            val hovered by interaction.collectIsHoveredAsState()
            val handle = dragHandle?.hoverable(interaction)?.pointerHoverIcon(PointerIcon.Hand)
            Box(Modifier.width(48.dp).height(52.dp).then(handle ?: Modifier), contentAlignment = Alignment.Center) {
                Icon(
                    if (hovered && handle != null) Icons.Default.DragIndicator else icon,
                    if (handle != null) stringResource(Res.string.desktop_drag_reorder) else null,
                    Modifier.size(22.dp), tint = if (hovered) colors.primary else colors.onSurfaceVariant,
                )
            }
        } else Icon(icon, null, tint = colors.primary)
        Column(Modifier.weight(1f).then(if (desktop) Modifier.padding(start = 4.dp, top = 8.dp, bottom = 8.dp) else Modifier),
            verticalArrangement = Arrangement.spacedBy(if (desktop) 1.dp else 3.dp)) {
            Text(title, style = if (desktop) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyLarge,
                maxLines = if (desktop) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
            if (summary.isNotBlank() && summary != title) {
                Text(summary, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = if (desktop) 1 else 2, overflow = TextOverflow.Ellipsis)
            }
        }
        actions()
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PasswordAddContentButton(modifier: Modifier = Modifier.fillMaxWidth(), onClick: () -> Unit) {
    val desktop = isDesktopUi
    FilledTonalButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        modifier = modifier.then(if (desktop) Modifier.heightIn(min = 44.dp) else Modifier).testTag("password_content_add"),
    ) {
        Icon(MonicaIcons.Action.add, null, Modifier.size(20.dp))
        Text(stringResource(Res.string.migration_password_content_add), Modifier.padding(start = 8.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PasswordContentMenu(
    onDismiss: () -> Unit,
    onAddSection: (PasswordContentSection) -> Unit,
    onAddCredential: (() -> Unit)?,
    onAddBlock: (PasswordContentBlocks.Kind) -> Unit,
    sections: List<PasswordContentSection> = listOf(PasswordContentSection.NOTES, PasswordContentSection.DOCUMENT, PasswordContentSection.PAYMENT,
        PasswordContentSection.ADDRESS, PasswordContentSection.CUSTOM_FIELDS, PasswordContentSection.ATTACHMENTS),
    includeBlocks: Boolean = true,
) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    AdaptiveModalPanel(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding()
            .padding(horizontal = if (desktop) 20.dp else 12.dp).padding(bottom = 24.dp)) {
            Text(
                stringResource(Res.string.migration_password_content_add),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = if (desktop) androidx.compose.ui.text.font.FontWeight.Bold else null,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 10.dp),
            )
            Text(
                stringResource(Res.string.migration_password_content_same_item),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp).padding(bottom = 16.dp),
            )
            if (onAddCredential != null) Surface(
                onClick = { onDismiss(); onAddCredential() },
                shape = RoundedCornerShape(if (desktop) 16.dp else 24.dp),
                color = colors.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp).testTag("add_project_credential"),
            ) {
                ListItem(
                    headlineContent = { Text(stringResource(Res.string.migration_project_credential), fontWeight = if (desktop) androidx.compose.ui.text.font.FontWeight.SemiBold else null) },
                    leadingContent = { Icon(MonicaIcons.Field.account, null, tint = colors.primary) },
                    trailingContent = { Icon(MonicaIcons.Action.add, null) },
                    colors = ListItemDefaults.colors(containerColor = colors.surfaceContainerHigh),
                )
            }
            var more by remember { mutableStateOf(false) }
            val kinds = listOf(PasswordContentBlocks.Kind.API_KEY, PasswordContentBlocks.Kind.API_TOKEN,
                PasswordContentBlocks.Kind.SSH_KEY, PasswordContentBlocks.Kind.QR_CODE,
                PasswordContentBlocks.Kind.ENV_FILE) + if (more) listOf(PasswordContentBlocks.Kind.GPG_KEY) else emptyList()
            if (includeBlocks) kinds.forEachIndexed { index, kind -> Surface(
                onClick = { onDismiss(); onAddBlock(kind) },
                shape = passwordContentGroupShape(index, kinds.size),
                color = colors.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp).testTag("block_add_${kind.name}"),
            ) {
                ListItem(
                    headlineContent = { Text(passwordContentKindLabel(kind)) },
                    leadingContent = { Icon(if (kind == PasswordContentBlocks.Kind.QR_CODE) MonicaIcons.Action.scan else MonicaIcons.Field.key, null, tint = colors.primary) },
                    trailingContent = { Icon(MonicaIcons.Action.add, null) },
                    colors = ListItemDefaults.colors(containerColor = colors.surfaceContainerHigh),
                )
            } }
            if (includeBlocks && !more) TextButton(onClick = { more = true }) { Text(stringResource(Res.string.migration_content_block_more)) }
            Spacer(Modifier.height(12.dp))
            sections.forEachIndexed { index, section -> ListItem(
                headlineContent = { Text(passwordContentSectionLabel(section), fontWeight = if (desktop) androidx.compose.ui.text.font.FontWeight.Medium else null) },
                supportingContent = { Text(passwordContentSectionDescription(section)) },
                leadingContent = { Icon(passwordContentSectionIcon(section), null, tint = colors.primary) },
                trailingContent = { Icon(MonicaIcons.Action.add, null) },
                colors = ListItemDefaults.colors(containerColor = colors.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp).clip(passwordContentGroupShape(index, sections.size))
                    .testTag("password_content_choose_${section.name}").rowAction(role = Role.Button) { onDismiss(); onAddSection(section) },
            ) }
        }
    }
}

internal fun passwordContentGroupShape(index: Int, count: Int): RoundedCornerShape {
    return connectedRowShape(index == 0, index == count - 1, outer = if (isDesktopUi) 16.dp else 24.dp)
}

internal fun passwordContentSectionIcon(section: PasswordContentSection): ImageVector = when (section) {
    PasswordContentSection.NOTES, PasswordContentSection.BOUND_NOTE -> MonicaIcons.Field.notes
    PasswordContentSection.DOCUMENT -> MonicaIcons.Field.identityDocument
    PasswordContentSection.AUTHENTICATOR -> MonicaIcons.Field.security
    PasswordContentSection.CONTACT -> MonicaIcons.Field.account
    PasswordContentSection.ADDRESS -> MonicaIcons.Navigation.home
    PasswordContentSection.PAYMENT -> MonicaIcons.Navigation.wallet
    PasswordContentSection.CUSTOM_FIELDS -> MonicaIcons.Action.list
    PasswordContentSection.ATTACHMENTS -> Icons.Default.AttachFile
}

@Composable
private fun passwordContentSectionDescription(section: PasswordContentSection): String = stringResource(when (section) {
    PasswordContentSection.NOTES, PasswordContentSection.BOUND_NOTE -> Res.string.migration_password_content_notes_description
    PasswordContentSection.DOCUMENT -> Res.string.migration_password_content_document_description
    PasswordContentSection.AUTHENTICATOR -> Res.string.migration_password_content_otp_description
    PasswordContentSection.CONTACT -> Res.string.migration_password_content_contact_description
    PasswordContentSection.ADDRESS -> Res.string.migration_password_content_address_description
    PasswordContentSection.PAYMENT -> Res.string.migration_password_content_payment_description
    PasswordContentSection.CUSTOM_FIELDS -> Res.string.migration_password_content_fields_description
    PasswordContentSection.ATTACHMENTS -> Res.string.migration_password_content_attachments_description
})

@Composable
internal fun passwordContentSectionLabel(section: PasswordContentSection): String = stringResource(when (section) {
    PasswordContentSection.NOTES -> Res.string.notes
    PasswordContentSection.AUTHENTICATOR -> Res.string.authenticator
    PasswordContentSection.CONTACT -> Res.string.personal_info
    PasswordContentSection.ADDRESS -> Res.string.address_info
    PasswordContentSection.PAYMENT -> Res.string.payment_info
    PasswordContentSection.DOCUMENT -> Res.string.migration_password_content_document
    PasswordContentSection.CUSTOM_FIELDS -> Res.string.custom_field_title
    PasswordContentSection.ATTACHMENTS -> Res.string.attachment_section_title
    PasswordContentSection.BOUND_NOTE -> Res.string.migration_password_bind_note
})

@Composable
internal fun PasswordContentBlockEditorFields(stored: PasswordContentBlocks.Stored, onChange: (PasswordContentBlocks.Block) -> Unit,
    showValidationErrors: Boolean = false) {
    val block = stored.block ?: return
    Column(Modifier.fillMaxWidth().testTag("content_block_${block.id}"), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PasswordCredentialField(block.title, { onChange(block.edited(it, emptyMap())) }, stringResource(Res.string.title),
            modifier = Modifier.fillMaxWidth().testTag("block_title"), shape = RoundedCornerShape(24.dp))
        TemplateCredentialFields(block.kind, PasswordContentBlocks.editableKeys(block.kind).associateWith(block::value),
            onChange = { values -> onChange(block.edited(block.title, values)) }, tagPrefix = "block_field_",
            showValidationErrors = showValidationErrors)
        PasswordCredentialField(block.value("notes"), { onChange(block.edited(block.title, mapOf("notes" to it))) },
            stringResource(Res.string.notes), modifier = Modifier.fillMaxWidth().testTag("block_field_notes"),
            minLines = 3, shape = RoundedCornerShape(24.dp))
        if (block.kind == PasswordContentBlocks.Kind.QR_CODE) {
            val template = PasswordQrTemplate.isTemplate(block)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = template, onCheckedChange = { enabled -> onChange(block.edited(block.title,
                    mapOf("mode" to if (enabled) "template" else "literal", "templateVersion" to "1"))) })
                Text(stringResource(Res.string.migration_qr_template_mode), Modifier.padding(start = 8.dp))
            }
            if (template) Text(PasswordQrTemplate.keys.joinToString("  ") { "%$it%" }, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

internal fun passwordContentBlockValid(block: PasswordContentBlocks.Block): Boolean = when (block.kind) {
    PasswordContentBlocks.Kind.ENV_FILE -> block.value("envText").isNotBlank() && '\u0000' !in block.value("envText")
    PasswordContentBlocks.Kind.API_KEY -> block.value("key").isNotBlank()
    PasswordContentBlocks.Kind.SSH_KEY -> block.value("publicKeyOpenSsh").isNotBlank() || block.value("privateKeyOpenSsh").isNotBlank()
    PasswordContentBlocks.Kind.GPG_KEY -> block.value("publicKey").isNotBlank()
    else -> true
}

internal suspend fun validatePasswordContentBlock(block: PasswordContentBlocks.Block) {
    require(passwordContentBlockValid(block))
    if (block.kind == PasswordContentBlocks.Kind.GPG_KEY) {
        val public = parsePasswordGpgKey(block.value("publicKey"))
        if (block.value("privateKey").isNotBlank()) require(parsePasswordGpgKey(block.value("privateKey"))["fingerprint"] == public["fingerprint"])
    }
}

/** Android PasswordContentBlockCard -> isolated full-height editor; Back cancels this block draft. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PasswordContentBlockEditor(
    stored: PasswordContentBlocks.Stored, onChange: (PasswordContentBlocks.Block) -> Unit, onDelete: () -> Unit,
    initiallyOpen: Boolean = false, showCard: Boolean = true, onEditorDismiss: () -> Unit = {},
    dragHandle: Modifier? = null, desktopShape: RoundedCornerShape = RoundedCornerShape(16.dp),
) {
    var editing by remember(stored.token) { mutableStateOf(initiallyOpen) }
    var draft by remember(stored.token) { mutableStateOf(stored.block) }
    var menu by remember(stored.token) { mutableStateOf(false) }
    var removing by remember(stored.token) { mutableStateOf(false) }
    var validationErrors by remember(stored.token) { mutableStateOf(false) }
    var saveFailure by remember(stored.token) { mutableStateOf(false) }
    var saving by remember(stored.token) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val block = stored.block
    val title = block?.title?.ifBlank { passwordContentKindLabel(block.kind) }
        ?: stringResource(Res.string.migration_content_block_unavailable)
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    if (showCard) Card(
        onClick = { if (block != null) { draft = block; editing = true } },
        shape = if (desktop) desktopShape else RoundedCornerShape(24.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth().testTag("block_card_${stored.token}"),
        colors = CardDefaults.cardColors(containerColor = if (desktop) colors.surfaceContainerLow else colors.surfaceContainer),
    ) {
        PasswordContentRow(
            icon = if (block?.kind == PasswordContentBlocks.Kind.QR_CODE) MonicaIcons.Action.scan else MonicaIcons.Field.key,
            title = title,
            summary = if (block != null) passwordContentKindLabel(block.kind) else stringResource(Res.string.migration_content_block_preserved),
            dragHandle = dragHandle,
        ) {
            if (block != null) Box {
                IconButton(onClick = { menu = true }) { Icon(MonicaIcons.Action.more, stringResource(Res.string.more_options)) }
                MonicaDropdownMenu(
                    menu,
                    onDismissRequest = { menu = false },
                    style = MonicaMenuStyle.EDITOR,
                ) {
                    MonicaDropdownMenuItem(
                        text = { Text(stringResource(Res.string.edit)) },
                        onClick = { menu = false; draft = block; editing = true },
                        leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.edit, null) },
                    )
                    MonicaDropdownMenuItem(
                        text = { Text(stringResource(Res.string.delete)) },
                        onClick = { menu = false; removing = true },
                        destructive = true,
                        leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.delete, null) },
                    )
                }
            }
        }
    }
    if (removing) PasswordDestructiveDialog(stringResource(Res.string.delete),
        stringResource(Res.string.migration_password_content_remove), stringResource(Res.string.delete),
        { removing = false }, { removing = false; onDelete() })
    if (editing && draft != null) FullScreenDialog(onDismissRequest = { editing = false; draft = null; onEditorDismiss() }) {
        val canvasColor = if (desktop) colors.surfaceContainerLowest else colors.surface
        Scaffold(
            Modifier.fillMaxSize().imePadding().testTag("content_block_editor"),
            containerColor = canvasColor,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = canvasColor),
                    title = {
                        Text(
                            block?.let { passwordContentKindLabel(it.kind) } ?: title,
                            style = if (desktop) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                            fontWeight = if (desktop) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = { editing = false; draft = null; onEditorDismiss() }) { Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back)) }
                    },
                )
            },
            floatingActionButton = {
                FloatingActionButton(
                    onClick = {
                        val pending = draft
                        if (!saving && pending != null) {
                            validationErrors = true
                            if (passwordContentBlockValid(pending)) scope.launch {
                                saving = true
                                try {
                                    validatePasswordContentBlock(pending)
                                    if (editing && draft == pending) { onChange(pending); editing = false; draft = null }
                                } catch (cancelled: CancellationException) { throw cancelled }
                                catch (_: Exception) { saveFailure = true }
                                finally { saving = false }
                            } else saveFailure = pending.kind != PasswordContentBlocks.Kind.API_KEY &&
                                !(pending.kind == PasswordContentBlocks.Kind.ENV_FILE && pending.value("envText").isBlank())
                        }
                    },
                    shape = if (desktop) RoundedCornerShape(18.dp) else FloatingActionButtonDefaults.shape,
                    modifier = Modifier.testTag("block_save"),
                ) {
                    if (saving) CircularProgressIndicator(Modifier.size(24.dp)) else Icon(MonicaIcons.Action.check, stringResource(Res.string.save))
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier.fillMaxHeight()
                        .then(if (desktop) Modifier.widthIn(max = 720.dp) else Modifier)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = if (desktop) 20.dp else 12.dp)
                        .padding(top = if (desktop) 12.dp else 8.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    PasswordContentBlockEditorFields(PasswordContentBlocks.Stored(stored.token, draft),
                        onChange = { draft = it; saveFailure = false }, showValidationErrors = validationErrors)
                    if (saveFailure) Text(stringResource(Res.string.migration_content_block_save_error), color = colors.error)
                }
            }
        }
    }
}
