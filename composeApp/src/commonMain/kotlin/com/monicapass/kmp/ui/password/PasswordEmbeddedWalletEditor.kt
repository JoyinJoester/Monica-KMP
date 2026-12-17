package com.monicapass.kmp.ui.password

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.platform.FullScreenDialog
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.PasswordEntryDraft
import com.monicapass.kmp.domain.PreparedLocalWalletCopy
import com.monicapass.kmp.domain.canCopyLocalWallet
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.secondary.MigratedWalletDraftEditor
import com.monicapass.kmp.ui.secondary.WalletEditorAttachmentAccess
import com.monicapass.kmp.ui.secondary.NoteDraftEditor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal val LocalPasswordEmbeddedEditorState = staticCompositionLocalOf<VaultAppState?> { null }
internal val LocalPasswordEmbeddedEditorContext = staticCompositionLocalOf<PasswordEmbeddedEditorContext?> { null }

internal class PasswordEmbeddedEditorContext(
    val state: VaultAppState,
    val ownerId: String,
    val busy: Boolean,
    val read: suspend (String) -> ByteArray?,
    val editing: (Boolean) -> Unit,
    val accept: (EmbeddedWalletDraftResult, List<VaultCustomField>) -> Boolean,
)

@Composable
internal fun PasswordEmbeddedWalletDirectEditor(draft: PasswordEntryDraft, kind: EmbeddedWalletContent.Kind,
    context: PasswordEmbeddedEditorContext, onDismiss: () -> Unit) {
    val label = embeddedWalletLabel(kind)
    val read = remember(draft.customFields, kind) { readPasswordWallet(draft.customFields, kind) }
    val snapshot = remember(read, kind) { when (read) {
        is EmbeddedWalletContent.ReadResult.Available -> read.snapshot
        EmbeddedWalletContent.ReadResult.Missing -> defaultPasswordWallet(draft, kind, label)
        is EmbeddedWalletContent.ReadResult.Unavailable -> null
    } }
    if (snapshot == null) AlertDialog(onDismissRequest = onDismiss,
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.migration_content_block_unavailable)) },
        text = { Text(stringResource(Res.string.migration_content_block_preserved)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.back)) } })
    else key(snapshot.id) { PasswordEmbeddedWalletEditor(snapshot, draft.attachments,
        draft.customFields.filter { it.title == EmbeddedWalletContent.fieldName(kind) }, context, onDismiss) }
}

/** Owns one modal child transaction. The parent remains the only vault writer. */
@Composable
internal fun PasswordEmbeddedWalletEditor(snapshot: EmbeddedWalletContent.Snapshot,
    attachments: List<VaultAttachment>, expectedSlot: List<VaultCustomField>,
    context: PasswordEmbeddedEditorContext, onDismiss: () -> Unit) {
    val captured = remember(snapshot.id, context.ownerId) { context }
    val adapter = remember(snapshot.id, captured.ownerId) { runCatching { EmbeddedWalletDraftAdapter(snapshot, attachments) } }
    val session = remember(snapshot.id, captured.ownerId) { captured.state.createEmbeddedWalletDraftSession(captured.ownerId, captured.read) }
    val capturedSlot = remember(session) { expectedSlot }
    var failed by remember { mutableStateOf(false) }
    var accepted by remember { mutableStateOf(false) }
    var copying by remember { mutableStateOf(false) }
    var showCopy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val copySources = LocalPasswordWalletCopyActions.current?.items.orEmpty()
    DisposableEffect(session) {
        captured.editing(true)
        onDispose { if (!accepted) session.cancel(); captured.editing(false) }
    }
    val access = remember(session) { WalletEditorAttachmentAccess(captured.ownerId,
        captured.state.photoCaptureAvailable, session::read, session::pick, session::preparePhoto, session::confirmPhoto,
        exportableIds = adapter.getOrNull()?.initial?.attachments?.mapTo(hashSetOf()) { it.id }.orEmpty(),
        onExport = { id -> adapter.getOrNull()?.initial?.attachments?.firstOrNull { it.id == id }?.let { file -> scope.launch {
            try { session.export(file) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed = true }
        } } }) }
    FullScreenDialog(onDismissRequest = onDismiss) {
        val projection = adapter.getOrNull()
        if (projection == null) AlertDialog(onDismissRequest = onDismiss,
            shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
            title = { Text(stringResource(Res.string.migration_content_block_unavailable)) },
            text = { Text(stringResource(Res.string.migration_content_block_preserved)) },
            confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.back)) } })
        else Box(Modifier.fillMaxSize().testTag("embedded_wallet_editor_${snapshot.kind.name}")) {
            val confirm: (VaultSecureItem) -> Unit = { item ->
                    if (session.isCurrent && !session.busy) runCatching {
                        val result = projection.complete(item)
                        require(captured.accept(result, capturedSlot)) { "Parent draft changed" }
                        accepted = true
                        session.finish(result.attachments.mapTo(hashSetOf()) { it.id })
                        onDismiss()
                    }.onFailure { failed = true }
            }
            if (snapshot.kind == EmbeddedWalletContent.Kind.NOTE) NoteDraftEditor(projection.initial,
                captured.ownerId, captured.state, access, confirm, onDismiss, Modifier.fillMaxSize(), busy = copying,
                attachmentBusy = session.busy)
            else MigratedWalletDraftEditor(projection.initial, captured.ownerId, captured.state, access,
                onConfirm = confirm, onCancel = { if (!copying) onDismiss() }, modifier = Modifier.fillMaxSize(), embeddedContent = true,
                busy = copying, attachmentBusy = session.busy,
                embeddedCopyContent = if (snapshot.kind == EmbeddedWalletContent.Kind.BANK_CARD || snapshot.kind == EmbeddedWalletContent.Kind.DOCUMENT) ({
                    FilledTonalButton(onClick = { showCopy = true }, enabled = !copying,
                        modifier = Modifier.fillMaxWidth().testTag("wallet_copy_open_${snapshot.kind.name}")) {
                        Icon(if (snapshot.kind == EmbeddedWalletContent.Kind.BANK_CARD) com.monicapass.kmp.ui.icons.MonicaIcons.Navigation.wallet
                            else com.monicapass.kmp.ui.icons.MonicaIcons.Field.identityDocument, null)
                        Spacer(Modifier.width(8.dp))
                        Text(embeddedWalletCopyLabel(snapshot.kind))
                    }
                }) else null)
            if (failed || session.failed) Text(stringResource(Res.string.migration_content_block_save_error),
                Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
        }
    }
    if (showCopy) PasswordEmbeddedSourcePicker(snapshot.kind,
        copySources.filter { it.itemType == snapshot.kind.itemType && it.canCopyLocalWallet() },
        onDismiss = { showCopy = false }, onSelect = { source ->
            showCopy = false
            if (!copying && session.isCurrent) {
                copying = true
                scope.launch {
                    var prepared: PreparedLocalWalletCopy? = null
                    var applied = false
                    try {
                        prepared = captured.state.prepareLocalEmbeddedWalletCopy(source, captured.ownerId)
                        val copy = prepared
                        if (copy != null && session.isCurrent) {
                            val result = EmbeddedWalletContent.read(copy.snapshotJson) as? EmbeddedWalletContent.ReadResult.Available
                                ?: error("Unreadable wallet copy")
                            applied = captured.accept(EmbeddedWalletDraftResult(result.snapshot, copy.attachments,
                                adapter.getOrNull()?.initial?.attachments?.mapTo(hashSetOf()) { it.id }.orEmpty()), capturedSlot)
                            require(applied) { "Parent draft changed" }
                        }
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: Exception) { failed = true }
                    finally {
                        if (!applied) prepared?.let { withContext(NonCancellable) { captured.state.discardLocalEmbeddedWalletCopy(it) } }
                        copying = false
                    }
                }
            }
        })
}
