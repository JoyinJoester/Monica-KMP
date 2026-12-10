package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.password.*
import com.monicapass.kmp.ui.platform.FullScreenDialog
import com.monicapass.kmp.ui.secondary.*
import kotlinx.coroutines.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Child edits return content to the native parent draft. Only the parent's Save publishes it. */
@Composable
internal fun MdbxTokenContentEditor(state: MdbxWorkspaceState, original: MdbxDetail?, app: VaultAppState?,
    metadata: String, uploads: List<MdbxUpload>, onMetadata: (String) -> Unit,
    onInstall: (String, List<MdbxUpload>) -> Unit) {
    val fields = remember(metadata) { MdbxTokenContent.fields(metadata) }
    val currentMetadata by rememberUpdatedState(metadata)
    val scope = rememberCoroutineScope()
    var menu by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf<PasswordContentBlocks.Block?>(null) }
    var wallet by remember { mutableStateOf<EmbeddedWalletContent.Snapshot?>(null) }
    var sources by remember { mutableStateOf<List<VaultSecureItem>?>(null) }
    var copyKind by remember { mutableStateOf<VaultSecureItemType?>(null) }
    var copying by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    fun putBlock(block: PasswordContentBlocks.Block) {
        onMetadata(MdbxTokenContent.withFields(currentMetadata, PasswordContentBlocks.put(MdbxTokenContent.fields(currentMetadata), block)))
    }
    PasswordContentBlocks.read(fields).forEach { stored -> key(stored.token) {
        PasswordContentBlockEditor(stored, onChange = { runCatching { putBlock(it) }.onFailure { failed = true } },
            onDelete = { runCatching { onMetadata(MdbxTokenContent.withFields(currentMetadata,
                PasswordContentBlocks.remove(MdbxTokenContent.fields(currentMetadata), stored.token))) }.onFailure { failed = true } })
    } }
    fields.filter { EmbeddedWalletContent.isMetadata(it.title) }.forEach { field -> key(field.id) {
        val kind = EmbeddedWalletContent.Kind.entries.firstOrNull { EmbeddedWalletContent.fieldName(it) == field.title }
        val read = kind?.let { readPasswordWallet(fields, it) } ?: EmbeddedWalletContent.ReadResult.Unavailable(field.value)
        val snapshot = (read as? EmbeddedWalletContent.ReadResult.Available)?.snapshot
        Card(onClick = { if (snapshot != null && app != null) wallet = snapshot }, enabled = snapshot != null && app != null && !state.busy,
            shape = RoundedCornerShape(24.dp), modifier = Modifier.fillMaxWidth().testTag("mdbx-content-wallet-${field.id}"),
            border = if (isDesktopUi) desktopCardBorder() else null,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
            ListItem(headlineContent = { Text(snapshot?.title ?: stringResource(Res.string.migration_content_block_unavailable)) },
                supportingContent = { Text(if (snapshot != null) embeddedWalletLabel(snapshot.kind) else stringResource(Res.string.migration_content_block_preserved)) },
                colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer))
        }
    } }
    PasswordAddContentButton { menu = true }
    if (failed) Text(stringResource(Res.string.migration_content_block_save_error), color = MaterialTheme.colorScheme.error)
    if (menu) PasswordContentMenu(onDismiss = { menu = false }, onAddCredential = null,
        sections = if (app != null) listOf(PasswordContentSection.PAYMENT, PasswordContentSection.NOTES) else emptyList(),
        onAddSection = { section ->
            copyKind = if (section == PasswordContentSection.PAYMENT) VaultSecureItemType.BANK_CARD else VaultSecureItemType.NOTE
            copying = true
            scope.launch {
                try { sources = state.contentWalletSources().filter { it.itemType == copyKind } }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { failed = true; copyKind = null }
                finally { copying = false }
            }
        }, onAddBlock = { adding = PasswordContentBlocks.create(it) })
    adding?.let { block -> key(block.id) {
        PasswordContentBlockEditor(PasswordContentBlocks.Stored(PasswordContentBlocks.token(block.id), block),
            onChange = { runCatching { putBlock(it); adding = null }.onFailure { failed = true } }, onDelete = { adding = null },
            initiallyOpen = true, showCard = false, onEditorDismiss = { adding = null })
    } }
    sources?.let { choices ->
        val capturedSlot = remember(choices) { MdbxTokenContent.fields(currentMetadata).filter { it.title ==
            EmbeddedWalletContent.fieldName(if (copyKind == VaultSecureItemType.BANK_CARD) EmbeddedWalletContent.Kind.BANK_CARD else EmbeddedWalletContent.Kind.NOTE) } }
        val colors = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { if (!copying) { sources = null; copyKind = null } },
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) colors.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(if (copyKind == VaultSecureItemType.BANK_CARD) Res.string.embedded_wallet_copy_card else Res.string.embedded_wallet_copy_note)) },
            text = { Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(Res.string.migration_password_content_same_item), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                choices.forEach { source ->
                    Surface(
                        onClick = {
                            if (!copying) { copying = true; scope.launch {
                                var copied: List<MdbxUpload> = emptyList()
                                try {
                                    val prepared = state.copyContentWallet(source); copied = prepared.second
                                    val snapshot = (EmbeddedWalletContent.read(prepared.first) as EmbeddedWalletContent.ReadResult.Available).snapshot
                                    val current = MdbxTokenContent.fields(currentMetadata)
                                    require(current.filter { it.title == EmbeddedWalletContent.fieldName(snapshot.kind) } == capturedSlot)
                                    val next = MdbxTokenContent.withFields(currentMetadata, EmbeddedWalletContent.put(current, snapshot))
                                    onInstall(next, copied); copied = emptyList(); sources = null; copyKind = null
                                } catch (cancelled: CancellationException) { throw cancelled }
                                catch (_: Exception) { failed = true }
                                finally { copied.forEach(MdbxUpload::clear); copying = false }
                            } }
                        },
                        enabled = !copying,
                        shape = RoundedCornerShape(14.dp),
                        color = colors.surfaceContainerLow,
                        border = if (isDesktopUi) desktopCardBorder() else null,
                        modifier = Modifier.fillMaxWidth().testTag("mdbx-content-copy-${source.id}"),
                    ) {
                        Text(source.title, modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            } }, confirmButton = { TextButton(onClick = { sources = null; copyKind = null }, enabled = !copying) { Text(stringResource(Res.string.back)) } })
    }
    wallet?.let { snapshot ->
        val capturedSlot = remember(snapshot) { fields.filter { it.title == EmbeddedWalletContent.fieldName(snapshot.kind) } }
        MdbxTokenWalletEditor(state, original, requireNotNull(app), snapshot, uploads,
            onDismiss = { wallet = null }, onConfirm = { result, added ->
                val current = MdbxTokenContent.fields(currentMetadata)
                require(current.filter { it.title == EmbeddedWalletContent.fieldName(snapshot.kind) } == capturedSlot)
                onInstall(MdbxTokenContent.withFields(currentMetadata, EmbeddedWalletContent.put(current, result)), added)
                wallet = null
            })
    }
}

@OptIn(kotlin.uuid.ExperimentalUuidApi::class)
@Composable
internal fun MdbxTokenWalletEditor(state: MdbxWorkspaceState, original: MdbxDetail?, app: VaultAppState,
    snapshot: EmbeddedWalletContent.Snapshot, uploads: List<MdbxUpload>, onDismiss: () -> Unit,
    onConfirm: (EmbeddedWalletContent.Snapshot, List<MdbxUpload>) -> Unit) {
    val child = remember(snapshot) { mutableMapOf<String, MdbxUpload>() }
    val existing = remember(snapshot) { original?.attachments.orEmpty().map(MdbxTokenContent::attachment) +
        uploads.map { MdbxTokenContent.attachment(it, it.name) } }
    val adapter = remember(snapshot) { runCatching { EmbeddedWalletDraftAdapter(snapshot, existing) } }
    var failed by remember { mutableStateOf(false) }
    var accepted by remember { mutableStateOf(false) }
    DisposableEffect(snapshot) { onDispose { if (!accepted) child.values.forEach(MdbxUpload::clear); child.clear() } }
    val access = remember(snapshot) { WalletEditorAttachmentAccess(snapshot.id, false,
        read = { id ->
            child[id]?.bytes?.copyOf() ?: uploads.singleOrNull { it.name == id }?.bytes?.copyOf() ?: original?.attachments?.singleOrNull { it.id == id }?.let { state.readAttachment(original, it) }
        }, pick = { imageOnly ->
            var chosen: MdbxUpload? = null
            try {
                chosen = state.chooseContentAttachment(imageOnly)
                if (chosen == null) null else {
                    val selection = chosen

                    require(existing.size + child.size < MdbxAttachmentLimits.MAX_COUNT &&
                        selection.bytes.size.toLong() + child.values.sumOf { it.bytes.size.toLong() } + uploads.sumOf { it.bytes.size.toLong() } <= MdbxAttachmentLimits.MAX_BYTES)
                    val id = "wallet-${kotlin.uuid.Uuid.random()}"
                    val upload = MdbxUpload(id, selection.mimeType, selection.bytes)
                    val descriptor = MdbxTokenContent.attachment(upload, id).copy(fileName = selection.name)
                    child[id] = upload; descriptor
                }
            } catch (cancelled: CancellationException) { chosen?.clear(); throw cancelled }
            catch (_: Exception) { chosen?.clear(); failed = true; null }
        }, preparePhoto = { null }, confirmPhoto = { _, _, _, _ -> null }) }
    if (failed) AlertDialog(
        onDismissRequest = { failed = false },
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) MaterialTheme.colorScheme.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        modifier = Modifier.testTag("mdbx-content-image-error"),
        title = { Text(stringResource(Res.string.migration_content_block_save_error)) },
        confirmButton = { TextButton(onClick = { failed = false }) { Text(stringResource(Res.string.back)) } },
    )
    FullScreenDialog(onDismissRequest = onDismiss) {
        val projection = adapter.getOrNull()
        if (projection == null) AlertDialog(
            onDismissRequest = onDismiss,
            shape = DesktopExpressive.dialog,
            containerColor = if (isDesktopUi) MaterialTheme.colorScheme.surfaceContainerHigh else AlertDialogDefaults.containerColor,
            title = { Text(stringResource(Res.string.migration_content_block_unavailable)) },
            text = { Text(stringResource(Res.string.migration_content_block_preserved)) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.back)) } })
        else {
            val displayed = projection.initial.copy(attachments = projection.initial.attachments.map { file ->
                val asset = snapshot.assets.single { it.name == file.id || existing.single { originalFile -> originalFile.id == file.id }.fileName == it.name }
                file.copy(fileName = asset.displayName)
            })
            val confirm: (VaultSecureItem) -> Unit = { item -> runCatching {
                val result = projection.complete(item)
                val retained = result.attachments.mapTo(hashSetOf()) { it.id }
                val added = child.filterKeys { it in retained }.values.toList()
                onConfirm(result.snapshot, added)
                child.filterKeys { it !in retained }.values.forEach(MdbxUpload::clear)
                accepted = true
            }.onFailure { failed = true }; Unit }
            Box(Modifier.fillMaxSize().testTag("mdbx-content-wallet-editor")) {
                if (snapshot.kind == EmbeddedWalletContent.Kind.NOTE) {
                    val draft = remember(snapshot) { NoteEditorDraftState(displayed) }
                    NoteDraftEditorContent(draft, snapshot.id, access, state.unlocked, app.reduceAnimations,
                        onBack = onDismiss, onSave = { confirm(draft.item(normalized = true)) }, startedWithExistingNote = false,
                        showImageSection = true, allowAttachmentOnly = false, busy = state.busy)
                } else MigratedWalletDraftEditor(displayed, snapshot.id, app, access, confirm, onDismiss,
                    embeddedContent = true, busy = state.busy)
                if (failed) Text(stringResource(Res.string.migration_content_block_save_error), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
