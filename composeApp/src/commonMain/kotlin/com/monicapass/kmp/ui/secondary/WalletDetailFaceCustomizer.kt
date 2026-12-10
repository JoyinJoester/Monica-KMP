package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal fun VaultSecureItem.withWalletFace(face: VaultCardFaceConfig?, files: List<VaultAttachment>) = copy(
    attachments = files,
    bankCard = bankCard?.copy(cardFace = face),
    document = document?.copy(cardFace = face),
    billingAddress = billingAddress?.copy(cardFace = face),
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun WalletDetailFaceCustomizer(item: VaultSecureItem, state: VaultAppState, onDismiss: () -> Unit) {
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    val original = remember(item.id) { item }
    var face by remember(item.id) { mutableStateOf(original.walletCardFace()) }
    var files by remember(item.id) { mutableStateOf(original.attachments) }
    var saving by remember(item.id) { mutableStateOf(false) }
    var sawBusy by remember(item.id) { mutableStateOf(false) }
    val scroll = rememberScrollState()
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
    fun submit() {
        if (!saving && !state.editorSaveBusy) {
            saving = true
            state.saveSecureItem(original.withWalletFace(face, files), closeEditorAfterSave = false)
        }
    }
    Dialog(onDismissRequest = ::cancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        EditorInteractionGate(saving || state.editorSaveBusy) {
            Scaffold(
                containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface,
                topBar = {
                    Column(Modifier.fillMaxWidth()) {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface),
                            title = {
                                Text(
                                    stringResource(Res.string.migration_wallet_card_face_customize),
                                    style = if (desktop) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                                    fontWeight = if (desktop) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            navigationIcon = { IconButton(::cancel) { Icon(MonicaIcons.Action.clear, stringResource(Res.string.migration_wallet_close)) } },
                            actions = { if (!desktop) TextButton(onClick = ::submit) { Text(stringResource(Res.string.migration_wallet_save)) } },
                        )
                        if (desktop) HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
                    }
                },
                bottomBar = {
                    if (desktop) {
                        Surface(color = colors.surfaceContainerLow) {
                            Column(Modifier.fillMaxWidth()) {
                                HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    TextButton(onClick = ::cancel, enabled = !saving && !state.editorSaveBusy) { Text(stringResource(Res.string.migration_wallet_cancel)) }
                                    Button(onClick = ::submit, enabled = !saving && !state.editorSaveBusy, shapes = ButtonDefaults.shapes()) {
                                        Text(stringResource(Res.string.migration_wallet_save))
                                    }
                                }
                            }
                        }
                    }
                },
            ) { padding ->
                Box(Modifier.fillMaxSize().padding(padding)) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = if (desktop) 24.dp else 20.dp, vertical = if (desktop) 20.dp else 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Column(
                            Modifier.then(if (desktop) Modifier.widthIn(max = 720.dp) else Modifier).fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            WalletFaceEditor(item.id, face, files, state, { face = it }, { files = it }, original)
                        }
                    }
                    if (desktop) DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            }
        }
    }
}
