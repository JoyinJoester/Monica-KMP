package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal fun VaultSecureItem.withWalletFace(face: VaultCardFaceConfig?, files: List<VaultAttachment>) = copy(
    attachments = files,
    bankCard = bankCard?.copy(cardFace = face),
    document = document?.copy(cardFace = face),
    billingAddress = billingAddress?.copy(cardFace = face),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun WalletDetailFaceCustomizer(item: VaultSecureItem, state: VaultAppState, onDismiss: () -> Unit) {
    val original = remember(item.id) { item }
    var face by remember(item.id) { mutableStateOf(original.walletCardFace()) }
    var files by remember(item.id) { mutableStateOf(original.attachments) }
    var saving by remember(item.id) { mutableStateOf(false) }
    var sawBusy by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(state.editorSaveBusy, saving) {
        if (saving && state.editorSaveBusy) sawBusy = true
        if (saving && sawBusy && !state.editorSaveBusy) {
            if (state.operationError == null) onDismiss()
            saving = false
            sawBusy = false
        }
    }
    DisposableEffect(item.id) { onDispose { if (!saving) state.discardSecureItemAttachmentDrafts(item.id) } }
    fun cancel() { if (!saving && !state.editorSaveBusy) { state.discardSecureItemAttachmentDrafts(item.id); onDismiss() } }
    Dialog(onDismissRequest = ::cancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        EditorInteractionGate(saving || state.editorSaveBusy) {
            Scaffold(topBar = { TopAppBar(title = { Text(stringResource(Res.string.migration_wallet_card_face_customize)) },
                navigationIcon = { IconButton(::cancel) { Icon(MonicaIcons.Action.clear, stringResource(Res.string.migration_wallet_close)) } },
                actions = { TextButton(onClick = {
                    if (!saving && !state.editorSaveBusy) {
                        saving = true
                        state.saveSecureItem(original.withWalletFace(face, files), closeEditorAfterSave = false)
                    }
                }) { Text(stringResource(Res.string.migration_wallet_save)) } }) }) { padding ->
                Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    WalletFaceEditor(item.id, face, files, state, { face = it }, { files = it }, original)
                }
            }
        }
    }
}
