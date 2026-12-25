package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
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
    val desktop = isDesktopUi && LocalWindowInfo.current.containerDpSize.width >= 600.dp
    val colors = MaterialTheme.colorScheme
    val original = remember(item.id) { item }
    var face by remember(item.id) { mutableStateOf(original.walletCardFace()) }
    var files by remember(item.id) { mutableStateOf(original.attachments) }
    var stackPreview by remember(item.id) { mutableStateOf(false) }
    var saving by remember(item.id) { mutableStateOf(false) }
    val busy = saving || state.editorSaveBusy
    DisposableEffect(item.id) { onDispose { if (!saving) state.discardSecureItemAttachmentDrafts(item.id) } }
    fun cancel() {
        if (!busy) {
            state.discardSecureItemAttachmentDrafts(item.id)
            onDismiss()
        }
    }
    fun submit() {
        if (!busy) {
            saving = true
            state.saveSecureItem(original.withWalletFace(face, files), closeEditorAfterSave = false) { saved ->
                saving = false
                if (saved) onDismiss()
            }
        }
    }
    Dialog(onDismissRequest = ::cancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        EditorInteractionGate(busy) {
            Scaffold(
                modifier = Modifier.onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown || busy) return@onPreviewKeyEvent false
                    when {
                        event.key == Key.Escape -> {
                            cancel()
                            true
                        }
                        event.key == Key.S && (event.isCtrlPressed || event.isMetaPressed) -> {
                            submit()
                            true
                        }
                        else -> false
                    }
                },
                containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface,
                topBar = {
                    Column(Modifier.fillMaxWidth()) {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface,
                            ),
                            title = {
                                Text(
                                    stringResource(Res.string.migration_wallet_card_face_customize),
                                    style = if (desktop) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                                    fontWeight = if (desktop) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            navigationIcon = {
                                IconButton(onClick = ::cancel, enabled = !busy) {
                                    Icon(MonicaIcons.Action.clear, stringResource(Res.string.migration_wallet_close))
                                }
                            },
                            actions = {
                                if (!desktop) {
                                    WalletFaceStackPreviewButton(
                                        checked = stackPreview,
                                        onCheckedChange = { stackPreview = it },
                                        labeled = false,
                                        enabled = !busy,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Button(
                                        onClick = ::submit,
                                        enabled = !busy,
                                        shapes = ButtonDefaults.shapes(),
                                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
                                    ) {
                                        Text(
                                            stringResource(Res.string.migration_wallet_save),
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                }
                            },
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
                                    TextButton(onClick = ::cancel, enabled = !busy) {
                                        Text(stringResource(Res.string.migration_wallet_cancel))
                                    }
                                    Button(onClick = ::submit, enabled = !busy, shapes = ButtonDefaults.shapes()) {
                                        Text(stringResource(Res.string.migration_wallet_save))
                                    }
                                }
                            }
                        }
                    }
                },
            ) { padding ->
                Box(
                    Modifier.fillMaxSize().padding(padding).padding(
                        horizontal = if (desktop) 24.dp else 16.dp,
                        vertical = if (desktop) 24.dp else 12.dp,
                    ),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Box(Modifier.widthIn(max = 1120.dp)) {
                        WalletFaceEditor(
                            itemId = item.id,
                            config = face,
                            attachments = files,
                            state = state,
                            onConfig = { face = it },
                            onAttachments = { files = it },
                            previewItem = original,
                            stackPreview = stackPreview,
                            onStackPreviewChange = { stackPreview = it },
                            showStackToggleInPreview = desktop,
                        )
                    }
                }
            }
        }
    }
}
