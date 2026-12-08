package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.decodeImageBitmap
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.desktop.desktopCardBorder
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import com.monicapass.kmp.ui.desktop.desktopItemClickable

internal fun VaultSecureItem.walletCardFace(): VaultCardFaceConfig? = bankCard?.cardFace ?: document?.cardFace ?: billingAddress?.cardFace

@Composable
internal fun rememberWalletFaceBitmap(itemId: String, config: VaultCardFaceConfig?, attachments: List<VaultAttachment>, state: VaultAppState,
    readAttachment: suspend (String) -> ByteArray? = { state.loadSecureItemDraftAttachmentBytes(itemId, it) }): ImageBitmap? {
    val currentRead by rememberUpdatedState(readAttachment)
    var image by remember(itemId, config?.imageAttachmentName, state.isUnlocked) { mutableStateOf<ImageBitmap?>(null) }
    val attachment = attachments.firstOrNull { it.id == config?.imageAttachmentName || it.fileName == config?.imageAttachmentName }
    LaunchedEffect(itemId, attachment, state.isUnlocked) {
        image = null
        if (state.isUnlocked && attachment != null) {
            val bytes = try { currentRead(attachment.id) }
                catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) { null }
            if (bytes != null) try {
                val decoded = decodeImageBitmap(bytes)
                if (state.isUnlocked) image = decoded
            } finally { bytes.fill(0) }
        }
    }
    return image.takeIf { state.isUnlocked }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun WalletCustomFaceCard(item: VaultSecureItem, state: VaultAppState, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, onFavorite: () -> Unit, onDelete: () -> Unit,
    onDoubleClick: (() -> Unit)? = null, onModifiedClick: ((Boolean, Boolean) -> Unit)? = null, modifier: Modifier = Modifier) {
    val config = item.walletCardFace() ?: return
    val bitmap = rememberWalletFaceBitmap(item.id, config, item.attachments, state)
    var menu by remember { mutableStateOf(false) }
    Box(modifier.fillMaxWidth().aspectRatio(85.6f / 53.98f).clip(RoundedCornerShape(percent = 6))
        .background(MaterialTheme.colorScheme.surfaceContainer).desktopItemClickable(onClick = onClick, onLongClick = onLongClick,
            onDoubleClick = onDoubleClick, onModifiedClick = onModifiedClick)) {
        if (bitmap != null) WalletFaceImage(bitmap, config, Modifier.fillMaxSize())
        if (config.displayMode != VaultCardFaceDisplayMode.HIDDEN) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .22f)))
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (config.displayMode == VaultCardFaceDisplayMode.ALL) Text(item.title, Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.titleMedium)
                    else Spacer(Modifier.weight(1f))
                    if (selected) Icon(MonicaIcons.Action.check, null, tint = Color.White)
                    IconButton(onClick = { menu = true }) { Icon(MonicaIcons.Action.more, stringResource(Res.string.migration_wallet_more_options), tint = Color.White) }
                    MonicaDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_wallet_favorite)) }, onClick = { onFavorite(); menu = false },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.favorite, null) })
                        MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_wallet_delete)) }, onClick = { onDelete(); menu = false },
                            destructive = true,
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.delete, null) })
                    }
                }
                Text(item.bankCard?.let { maskBankCardNumberForPreview(it.cardNumber) }
                    ?: item.document?.let { maskDocumentNumberForPreview(it.documentNumber, it.documentType) }
                    ?: item.billingAddress?.streetAddress.orEmpty(), color = Color.White, style = MaterialTheme.typography.titleLarge)
                if (config.displayMode == VaultCardFaceDisplayMode.ALL) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(item.bankCard?.cardholderName ?: item.document?.fullName ?: item.billingAddress?.fullName.orEmpty(), color = Color.White)
                    if (config.showBrandIcon && item.bankCard != null) CardBrandIcon(CardBrandDetector.detect(item.bankCard.cardNumber, item.bankCard.brand), Color.White, Modifier.size(36.dp))
                }
            }
        } else Row(Modifier.align(Alignment.TopEnd).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selected) Icon(MonicaIcons.Action.check, null, tint = Color.White)
            Box {
                IconButton(onClick = { menu = true }) { Icon(MonicaIcons.Action.more, stringResource(Res.string.migration_wallet_more_options), tint = Color.White) }
                MonicaDropdownMenu(menu, { menu = false }) {
                    MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_wallet_favorite)) }, onClick = { onFavorite(); menu = false },
                        leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.favorite, null) })
                    MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_wallet_delete)) }, onClick = { onDelete(); menu = false },
                        destructive = true,
                        leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.delete, null) })
                }
            }
        }
    }
}

@Composable
internal fun WalletFaceImage(bitmap: ImageBitmap, config: VaultCardFaceConfig, modifier: Modifier = Modifier, onChange: ((VaultCardFaceConfig) -> Unit)? = null) {
    val current by rememberUpdatedState(config)
    val change by rememberUpdatedState(onChange)
    androidx.compose.foundation.Canvas(modifier.then(if (onChange != null) Modifier.pointerInput(bitmap) {
        detectTransformGestures { _, pan, zoom, _ ->
            val region = current.resolvedCrop(bitmap.width, bitmap.height)
            val sourcePerPixel = region.width / size.width.coerceAtLeast(1)
            change?.invoke(current.copy(crop = region.transform(bitmap.width, bitmap.height, zoom, pan.x * sourcePerPixel, pan.y * sourcePerPixel)))
        }
    } else Modifier)) {
        drawWalletCrop(bitmap, config.resolvedCrop(bitmap.width, bitmap.height))
    }
}

internal fun VaultCardFaceConfig.resolvedCrop(width: Int, height: Int): VaultCardCropGeometry {
    crop?.let { return it }
    val centered = VaultCardCropGeometry.centered(width, height)
    val zoomed = centered.transform(width, height, cropScale.coerceIn(1f, 8f), 0f, 0f)
    return zoomed.transform(width, height, 1f, cropOffsetX * zoomed.width, cropOffsetY * zoomed.height)
}

@Composable
internal fun WalletFaceEditor(itemId: String, config: VaultCardFaceConfig?, attachments: List<VaultAttachment>, state: VaultAppState,
    onConfig: (VaultCardFaceConfig?) -> Unit, onAttachments: (List<VaultAttachment>) -> Unit, previewItem: VaultSecureItem? = null,
    access: WalletEditorAttachmentAccess = secureWalletAttachmentAccess(itemId, state)) {
    require(access.ownerId == itemId)
    val scope = rememberCoroutineScope()
    val currentAccess by rememberUpdatedState(access)
    val bitmap = rememberWalletFaceBitmap(itemId, config, attachments, state, access.read)
    var cropping by remember { mutableStateOf<VaultAttachment?>(null) }
    val cropAttachment = cropping
    if (cropAttachment != null) {
        val source = rememberWalletFaceBitmap(itemId, VaultCardFaceConfig(cropAttachment.id), listOf(cropAttachment), state, access.read)
        if (source != null) WalletCardCropDialog(source, onDismiss = { cropping = null }, onApply = { region ->
            onAttachments(attachments + cropAttachment)
            onConfig((config ?: VaultCardFaceConfig(cropAttachment.id)).copy(imageAttachmentName = cropAttachment.id, crop = region))
            cropping = null
        })
    }
    val colors = MaterialTheme.colorScheme
    if (previewItem != null) WalletStackFace(previewItem.withWalletFace(config, attachments), state,
        Modifier.fillMaxWidth().aspectRatio(WALLET_CARD_ASPECT_RATIO), readAttachment = access.read)
    if (config != null && bitmap != null) {
        if (previewItem == null) Box(Modifier.fillMaxWidth().aspectRatio(85.6f / 53.98f).clip(RoundedCornerShape(percent = 6))) { WalletFaceImage(bitmap, config, Modifier.fillMaxSize()) }
        Text(stringResource(Res.string.migration_wallet_card_face_crop_hint), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        TextButton(onClick = { onConfig(config.copy(cropScale = 1f, cropOffsetX = 0f, cropOffsetY = 0f, crop = null)) }) { Text(stringResource(Res.string.migration_wallet_card_face_crop_reset)) }
    }
    FilledTonalButton(
        onClick = {
            scope.launch {
                val file = currentAccess.pick(true) ?: return@launch
                cropping = file
            }
        },
        shape = CircleShape,
    ) { Text(stringResource(if (config == null) Res.string.migration_wallet_card_face_choose_image else Res.string.migration_wallet_card_face_replace_image)) }
    if (config != null) {
        Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                VaultCardFaceDisplayMode.ALL to Res.string.migration_wallet_card_face_display_all,
                VaultCardFaceDisplayMode.CARD_NUMBER_ONLY to Res.string.migration_wallet_card_face_display_number,
                VaultCardFaceDisplayMode.HIDDEN to Res.string.migration_wallet_card_face_display_hidden,
            ).forEach { (mode, label) ->
                val selected = config.displayMode == mode
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .selectable(
                            selected = selected,
                            role = Role.RadioButton,
                            onClick = { onConfig(config.copy(displayMode = mode)) },
                        ),
                    shape = RoundedCornerShape(16.dp),
                    color = if (selected) colors.secondaryContainer else colors.surfaceContainerLow,
                    border = if (selected) BorderStroke(1.5.dp, colors.primary) else desktopCardBorder(),
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        RadioButton(selected = selected, onClick = null)
                        Text(
                            stringResource(label),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) colors.onSecondaryContainer else colors.onSurface,
                        )
                    }
                }
            }
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = colors.surfaceContainerLow,
            border = desktopCardBorder(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Checkbox(config.showBrandIcon, { onConfig(config.copy(showBrandIcon = it)) })
                Text(stringResource(Res.string.migration_wallet_card_face_show_brand), style = MaterialTheme.typography.bodyMedium)
            }
        }
        TextButton(
            onClick = { onConfig(null) },
            colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
        ) { Text(stringResource(Res.string.migration_wallet_card_face_remove)) }
    }
}
