package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.decodeImageBitmap
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.components.MonicaSlider
import com.monicapass.kmp.ui.components.connectedRowShape
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

internal fun VaultSecureItem.walletCardFace(): VaultCardFaceConfig? = bankCard?.cardFace ?: document?.cardFace ?: billingAddress?.cardFace

@Composable
internal fun rememberWalletFaceBitmap(itemId: String, config: VaultCardFaceConfig?, attachments: List<VaultAttachment>, state: VaultAppState,
    readAttachment: suspend (String) -> ByteArray? = { state.loadSecureItemDraftAttachmentBytes(itemId, it) }): ImageBitmap? {
    val currentRead by rememberUpdatedState(readAttachment)
    val name = config?.imageAttachmentName?.takeIf { it.isNotBlank() && !config.autoMatch }
    val attachment = name?.let { key ->
        attachments.singleOrNull { !it.isDeleted && it.id == key }
            ?: attachments.singleOrNull { !it.isDeleted && it.fileName == key }
    }
    var image by remember(itemId, attachment, state.isUnlocked) { mutableStateOf<ImageBitmap?>(null) }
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun WalletFaceEditor(
    itemId: String,
    config: VaultCardFaceConfig?,
    attachments: List<VaultAttachment>,
    state: VaultAppState,
    onConfig: (VaultCardFaceConfig?) -> Unit,
    onAttachments: (List<VaultAttachment>) -> Unit,
    previewItem: VaultSecureItem,
    access: WalletEditorAttachmentAccess = secureWalletAttachmentAccess(itemId, state),
) {
    require(access.ownerId == itemId)
    val scope = rememberCoroutineScope()
    val currentAccess by rememberUpdatedState(access)
    val draft = config ?: VaultCardFaceConfig("")
    val bitmap = rememberWalletFaceBitmap(itemId, config, attachments, state, access.read)
    var cropping by remember(itemId) { mutableStateOf<VaultAttachment?>(null) }
    var picking by remember(itemId) { mutableStateOf(false) }
    val cropAttachment = cropping
    if (cropAttachment != null) {
        val source = rememberWalletFaceBitmap(itemId, VaultCardFaceConfig(cropAttachment.id), listOf(cropAttachment), state, access.read)
        if (source != null) WalletCardCropDialog(source, onDismiss = { cropping = null }, onApply = { region ->
            onAttachments(attachments + cropAttachment)
            onConfig(draft.copy(imageAttachmentName = cropAttachment.id, crop = region, autoMatch = false))
            cropping = null
        })
    }
    val desktop = isDesktopUi
    val scroll = rememberScrollState()
    val colors = MaterialTheme.colorScheme
    val controls: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            FaceSwitch(stringResource(Res.string.wallet_face_match), draft.autoMatch) {
                onConfig(draft.copy(autoMatch = it))
            }
            FilledTonalButton(
                onClick = {
                    picking = true
                    scope.launch {
                        try { cropping = currentAccess.pick(true) } finally { picking = false }
                    }
                },
                enabled = !picking,
                shapes = ButtonDefaults.shapes(),
            ) {
                Icon(MonicaIcons.Action.image, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(if (draft.imageAttachmentName.isBlank()) Res.string.migration_wallet_card_face_choose_image
                    else Res.string.migration_wallet_card_face_replace_image))
            }
            if (draft.imageAttachmentName.isNotBlank()) {
                TextButton(onClick = {
                    onConfig(draft.copy(imageAttachmentName = "", crop = null, cropScale = 1f, cropOffsetX = 0f, cropOffsetY = 0f))
                }) { Text(stringResource(Res.string.wallet_face_detach_image)) }
            }
            if (bitmap != null) {
                Text(stringResource(Res.string.migration_wallet_card_face_crop_hint), style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant)
                TextButton(onClick = { onConfig(draft.copy(cropScale = 1f, cropOffsetX = 0f, cropOffsetY = 0f, crop = null)) }) {
                    Text(stringResource(Res.string.migration_wallet_card_face_crop_reset))
                }
            }
            Text(stringResource(Res.string.wallet_face_layout), style = MaterialTheme.typography.titleSmall, color = colors.primary)
            FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                VaultCardFaceLayout.entries.forEach { layout ->
                    val label = when (layout) {
                        VaultCardFaceLayout.CLASSIC -> Res.string.wallet_face_classic
                        VaultCardFaceLayout.TICKET -> Res.string.wallet_face_ticket
                        VaultCardFaceLayout.POSTER -> Res.string.wallet_face_poster
                        VaultCardFaceLayout.BRAND -> Res.string.wallet_face_brand
                        VaultCardFaceLayout.BADGE -> Res.string.wallet_face_badge
                        VaultCardFaceLayout.RAIL -> Res.string.wallet_face_rail
                    }
                    ExpressiveFilterChip(
                        selected = draft.layout == layout,
                        onClick = { onConfig(draft.copy(layout = layout)) },
                        label = { Text(stringResource(label)) },
                        animated = !state.reduceAnimations,
                        selectionRole = Role.RadioButton,
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                FaceEffect(stringResource(Res.string.wallet_face_brightness), draft.brightness, 50..150, true) {
                    onConfig(draft.copy(brightness = it))
                }
                FaceEffect(stringResource(Res.string.wallet_face_blur), draft.blur, 0..100, false) {
                    onConfig(draft.copy(blur = it))
                }
            }
            if (draft.displayMode != VaultCardFaceDisplayMode.HIDDEN) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    FaceEffect(stringResource(Res.string.wallet_face_weight), draft.fontWeight, 300..900, true, percent = false) {
                        onConfig(draft.copy(fontWeight = it))
                    }
                    FaceEffect(stringResource(Res.string.wallet_face_width), draft.fontWidth, 50..150, false) {
                        onConfig(draft.copy(fontWidth = it))
                    }
                }
            }
            Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                VaultCardFaceDisplayMode.entries.forEach { mode ->
                    val label = when (mode) {
                        VaultCardFaceDisplayMode.ALL -> Res.string.migration_wallet_card_face_display_all
                        VaultCardFaceDisplayMode.CARD_NUMBER_ONLY -> if (previewItem.billingAddress != null) {
                            Res.string.wallet_face_street_only
                        } else Res.string.migration_wallet_card_face_display_number
                        VaultCardFaceDisplayMode.HIDDEN -> Res.string.migration_wallet_card_face_display_hidden
                    }
                    val selected = draft.displayMode == mode
                    val shape = connectedRowShape(mode == VaultCardFaceDisplayMode.ALL, mode == VaultCardFaceDisplayMode.HIDDEN)
                    Surface(
                        modifier = Modifier.fillMaxWidth().clip(shape).selectable(selected, role = Role.RadioButton,
                            onClick = { onConfig(draft.copy(displayMode = mode)) }),
                        shape = shape,
                        color = if (selected) colors.secondaryContainer else colors.surfaceContainerLow,
                    ) {
                        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            RadioButton(selected, null)
                            Text(stringResource(label), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            if (previewItem.bankCard != null && draft.displayMode != VaultCardFaceDisplayMode.HIDDEN) {
                FaceSwitch(stringResource(Res.string.migration_wallet_card_face_show_brand), draft.showBrandIcon) {
                    onConfig(draft.copy(showBrandIcon = it))
                }
            }
            if (config != null) TextButton(onClick = { onConfig(null) },
                colors = ButtonDefaults.textButtonColors(contentColor = colors.error)) {
                Text(stringResource(Res.string.migration_wallet_card_face_remove))
            }
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val split = maxWidth >= 760.dp && maxHeight >= 300.dp
        val pinned = !split && maxHeight >= 480.dp
        val previewWidth = when {
            split -> minOf(maxWidth * .48f, maxHeight * WALLET_CARD_ASPECT_RATIO)
            pinned -> minOf(maxWidth, 420.dp, maxHeight * .38f * WALLET_CARD_ASPECT_RATIO)
            else -> minOf(maxWidth, 420.dp)
        }
        val preview: @Composable () -> Unit = {
            WalletFaceArtwork(previewItem, draft, bitmap,
                Modifier.width(previewWidth).aspectRatio(WALLET_CARD_ASPECT_RATIO).testTag("wallet_face_preview"),
                onCropChange = onConfig)
        }
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            if (split) preview()
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (pinned) preview()
                Box(Modifier.weight(1f)) {
                    Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(end = if (desktop) 16.dp else 0.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        if (!split && !pinned) preview()
                        controls()
                    }
                    if (desktop) DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun FaceSwitch(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Surface(Modifier.fillMaxWidth().clip(shape).toggleable(checked, role = Role.Switch, onValueChange = onChange),
        color = MaterialTheme.colorScheme.surfaceContainerLow, shape = shape) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Switch(checked, null)
        }
    }
}

@Composable
private fun FaceEffect(
    label: String, value: Int, range: IntRange, first: Boolean,
    percent: Boolean = true, onChange: (Int) -> Unit,
) {
    val current = value.coerceIn(range)
    val haptic = LocalHapticFeedback.current
    Surface(shape = connectedRowShape(first, !first), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                Text(if (percent) "$current%" else current.toString(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            MonicaSlider(value = current.toFloat(), valueRange = range.first.toFloat()..range.last.toFloat(),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
                onValueChange = { position ->
                    val next = position.roundToInt().coerceIn(range)
                    if (next != current) {
                        if (next / 10 != current / 10) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onChange(next)
                    }
                })
        }
    }
}
