package com.monicapass.kmp.ui.secondary

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.decodeImageBitmap
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal fun VaultSecureItem.walletCardFace(): VaultCardFaceConfig? =
    bankCard?.cardFace ?: document?.cardFace ?: billingAddress?.cardFace

internal fun defaultWalletCardFaceConfig(): VaultCardFaceConfig = VaultCardFaceConfig(
    imageAttachmentName = "",
    layout = VaultCardFaceLayout.BRAND,
    fontWeight = 550,
)

@Composable
internal fun rememberWalletFaceBitmap(
    itemId: String,
    config: VaultCardFaceConfig?,
    attachments: List<VaultAttachment>,
    state: VaultAppState,
    readAttachment: suspend (String) -> ByteArray? = { state.loadSecureItemDraftAttachmentBytes(itemId, it) },
): ImageBitmap? {
    val currentRead by rememberUpdatedState(readAttachment)
    val name = config?.imageAttachmentName?.takeIf {
        it.isNotBlank() && !config.autoMatch && config.template.isBlank()
    }
    val attachment = name?.let { key ->
        attachments.singleOrNull { !it.isDeleted && it.id == key }
            ?: attachments.singleOrNull { !it.isDeleted && it.fileName == key }
    }
    var image by remember(itemId, attachment, state.isUnlocked) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(itemId, attachment, state.isUnlocked) {
        image = null
        if (state.isUnlocked && attachment != null) {
            val bytes = try {
                currentRead(attachment.id)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            if (bytes != null) try {
                val decoded = decodeImageBitmap(bytes)
                if (state.isUnlocked) image = decoded
            } finally {
                bytes.fill(0)
            }
        }
    }
    return image.takeIf { state.isUnlocked }
}

@Composable
internal fun WalletFaceImage(
    bitmap: ImageBitmap,
    config: VaultCardFaceConfig,
    modifier: Modifier = Modifier,
    onChange: ((VaultCardFaceConfig) -> Unit)? = null,
) {
    val current by rememberUpdatedState(config)
    val change by rememberUpdatedState(onChange)
    Canvas(
        modifier.then(
            if (onChange != null) {
                Modifier.pointerInput(bitmap) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val region = current.resolvedCrop(bitmap.width, bitmap.height)
                        val sourcePerPixel = region.width / size.width.coerceAtLeast(1)
                        change?.invoke(
                            current.copy(
                                crop = region.transform(
                                    bitmap.width,
                                    bitmap.height,
                                    zoom,
                                    pan.x * sourcePerPixel,
                                    pan.y * sourcePerPixel,
                                ),
                            ),
                        )
                    }
                }
            } else {
                Modifier
            },
        ),
    ) {
        drawWalletCrop(bitmap, config.resolvedCrop(bitmap.width, bitmap.height))
    }
}

internal fun VaultCardFaceConfig.resolvedCrop(width: Int, height: Int): VaultCardCropGeometry {
    crop?.let { return it }
    val centered = VaultCardCropGeometry.centered(width, height)
    val zoomed = centered.transform(width, height, cropScale.coerceIn(1f, 8f), 0f, 0f)
    return zoomed.transform(width, height, 1f, cropOffsetX * zoomed.width, cropOffsetY * zoomed.height)
}

private data class FaceFieldToggle(
    val label: StringResource,
    val checked: Boolean,
    val onToggle: (Boolean) -> Unit,
)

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
    stackPreview: Boolean? = null,
    onStackPreviewChange: ((Boolean) -> Unit)? = null,
    showStackToggleInPreview: Boolean = true,
) {
    require(access.ownerId == itemId)
    val scope = rememberCoroutineScope()
    val currentAccess by rememberUpdatedState(access)
    val draft = config ?: defaultWalletCardFaceConfig()
    val bitmap = rememberWalletFaceBitmap(itemId, config, attachments, state, access.read)
    var cropping by remember(itemId) { mutableStateOf<VaultAttachment?>(null) }
    var picking by remember(itemId) { mutableStateOf(false) }
    var activeTab by remember(itemId) { mutableStateOf(WalletFaceTab.Design) }
    var showTemplates by remember(itemId) { mutableStateOf(true) }
    var localStackPreview by remember(itemId) { mutableStateOf(false) }

    val isStackPreview = stackPreview ?: localStackPreview
    val setStackPreview: (Boolean) -> Unit = { next ->
        if (onStackPreviewChange != null) onStackPreviewChange(next) else localStackPreview = next
    }
    val animated = !state.reduceAnimations
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme

    val cropAttachment = cropping
    if (cropAttachment != null) {
        val source = rememberWalletFaceBitmap(
            itemId,
            VaultCardFaceConfig(cropAttachment.id, autoMatch = false),
            listOf(cropAttachment),
            state,
            access.read,
        )
        if (source != null) {
            WalletCardCropDialog(
                source = source,
                onDismiss = { cropping = null },
                onApply = { region ->
                    onAttachments(attachments + cropAttachment)
                    onConfig(
                        draft.copy(
                            imageAttachmentName = cropAttachment.id,
                            crop = region,
                            autoMatch = false,
                            template = "",
                        ),
                    )
                    cropping = null
                },
            )
        }
    }

    val tabContent: @Composable (Boolean) -> Unit = { widePane ->
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (activeTab) {
                WalletFaceTab.Design -> {
                    WalletFaceSwitchRow(
                        label = stringResource(Res.string.wallet_face_match),
                        checked = draft.autoMatch,
                        first = true,
                        last = true,
                        onChange = { onConfig(draft.copy(autoMatch = it)) },
                    )

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .pointerHoverIcon(PointerIcon.Hand)
                                .clickable { showTemplates = !showTemplates }
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = stringResource(Res.string.wallet_face_templates),
                                color = colors.onSurface,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                            Icon(
                                imageVector = if (showTemplates) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                                tint = colors.onSurfaceVariant,
                            )
                        }
                        AnimatedVisibility(visible = showTemplates) {
                            WalletFaceTemplateGrid(
                                selectedKey = if (!draft.autoMatch && draft.imageAttachmentName.isBlank()) draft.template else "",
                                animated = animated,
                                columns = if (widePane) 3 else 2,
                                onSelect = { template ->
                                    onConfig(
                                        draft.copy(
                                            template = template.name,
                                            autoMatch = false,
                                            imageAttachmentName = "",
                                            crop = null,
                                            cropScale = 1f,
                                            cropOffsetX = 0f,
                                            cropOffsetY = 0f,
                                        ),
                                    )
                                },
                            )
                        }
                    }

                    val hasImage = draft.imageAttachmentName.isNotBlank()
                    val chooseTitle = stringResource(
                        if (!hasImage) Res.string.migration_wallet_card_face_choose_image
                        else Res.string.migration_wallet_card_face_replace_image,
                    )
                    WalletFaceArtworkRow(
                        icon = Icons.Rounded.AddPhotoAlternate,
                        title = chooseTitle,
                        hint = if (bitmap != null) stringResource(Res.string.migration_wallet_card_face_crop_hint) else null,
                        enabled = !picking,
                        onClick = {
                            picking = true
                            scope.launch {
                                try {
                                    cropping = currentAccess.pick(true)
                                } finally {
                                    picking = false
                                }
                            }
                        },
                    )

                    if (hasImage || bitmap != null || config != null) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (bitmap != null) {
                                TextButton(
                                    onClick = {
                                        onConfig(
                                            draft.copy(
                                                cropScale = 1f,
                                                cropOffsetX = 0f,
                                                cropOffsetY = 0f,
                                                crop = null,
                                            ),
                                        )
                                    },
                                ) {
                                    Icon(MonicaIcons.Action.refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(Res.string.migration_wallet_card_face_crop_reset))
                                }
                            }
                            if (hasImage) {
                                TextButton(
                                    onClick = {
                                        onConfig(
                                            draft.copy(
                                                imageAttachmentName = "",
                                                crop = null,
                                                cropScale = 1f,
                                                cropOffsetX = 0f,
                                                cropOffsetY = 0f,
                                                autoMatch = draft.template.isBlank(),
                                            ),
                                        )
                                    },
                                ) {
                                    Text(stringResource(Res.string.wallet_face_detach_image))
                                }
                            }
                            if (config != null) {
                                TextButton(
                                    onClick = { onConfig(null) },
                                    colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                                ) {
                                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(Res.string.migration_wallet_card_face_remove))
                                }
                            }
                        }
                    }
                }

                WalletFaceTab.Effects -> {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        WalletFaceEffectSlider(
                            label = stringResource(Res.string.wallet_face_brightness),
                            icon = Icons.Rounded.Brightness6,
                            value = draft.brightness,
                            range = 50..150,
                            first = true,
                            last = false,
                            percent = true,
                            onChange = { onConfig(draft.copy(brightness = it)) },
                        )
                        WalletFaceEffectSlider(
                            label = stringResource(Res.string.wallet_face_blur),
                            icon = Icons.Rounded.BlurOn,
                            value = draft.blur,
                            range = 0..100,
                            first = false,
                            last = true,
                            percent = true,
                            onChange = { onConfig(draft.copy(blur = it)) },
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                        TextButton(
                            onClick = { onConfig(draft.copy(brightness = 100, blur = 0)) },
                            enabled = draft.brightness != 100 || draft.blur != 0,
                        ) {
                            Icon(MonicaIcons.Action.refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(Res.string.wallet_face_reset_effects))
                        }
                    }
                }

                WalletFaceTab.Info -> {
                    WalletFaceDisplayModeSelector(
                        previewItem = previewItem,
                        current = draft.displayMode,
                        animated = animated,
                        onSelect = { onConfig(draft.copy(displayMode = it)) },
                    )

                    if (draft.displayMode != VaultCardFaceDisplayMode.HIDDEN) {
                        WalletFaceLayoutPicker(
                            previewItem = previewItem,
                            draft = draft,
                            animated = animated,
                            onSelect = { onConfig(draft.copy(layout = it)) },
                        )

                        Text(stringResource(Res.string.wallet_face_font), Modifier.padding(start = 4.dp),
                            color = colors.onSurface, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            WalletFaceEffectSlider(
                                label = stringResource(Res.string.wallet_face_weight),
                                icon = Icons.Rounded.FormatBold,
                                value = draft.fontWeight,
                                range = 300..900,
                                first = true,
                                last = false,
                                percent = false,
                                hapticStep = 50,
                                onChange = { onConfig(draft.copy(fontWeight = it)) },
                            )
                            WalletFaceEffectSlider(
                                label = stringResource(Res.string.wallet_face_width),
                                icon = Icons.Rounded.SwapHoriz,
                                value = draft.fontWidth,
                                range = 50..150,
                                first = false,
                                last = true,
                                percent = true,
                                onChange = { onConfig(draft.copy(fontWidth = it)) },
                            )
                        }
                    }

                    val toggles = buildFaceFieldToggles(previewItem, draft, onConfig)
                    if (toggles.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            toggles.forEachIndexed { index, toggle ->
                                WalletFaceSwitchRow(
                                    label = stringResource(toggle.label),
                                    checked = toggle.checked,
                                    first = index == 0,
                                    last = index == toggles.lastIndex,
                                    onChange = toggle.onToggle,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val split = maxWidth >= 760.dp && maxHeight >= 300.dp
        val compactHeight = !split && (maxHeight < 470.dp || density.fontScale > 1.6f)
        val previewWidth = when {
            split -> minOf(maxWidth * 0.45f, 440.dp, (maxHeight - 88.dp).coerceAtLeast(160.dp) * WALLET_CARD_ASPECT_RATIO)
            compactHeight -> minOf(maxWidth, 320.dp)
            else -> minOf(maxWidth, maxHeight * 0.67f, 520.dp)
        }
        val showTabIcons = if (split) true else maxWidth >= 322.dp && density.fontScale <= 1.15f

        if (split) {
            Row(
                modifier = Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                Surface(
                    modifier = Modifier
                        .width(previewWidth + 32.dp)
                        .align(Alignment.Top),
                    shape = RoundedCornerShape(28.dp),
                    color = colors.surfaceContainerLow,
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        WalletFacePreviewCard(
                            item = previewItem,
                            config = draft,
                            bitmap = bitmap,
                            stackPreview = isStackPreview,
                            animated = animated,
                            modifier = Modifier.width(previewWidth),
                            onCropChange = onConfig,
                        )
                        if (showStackToggleInPreview) {
                            WalletFaceStackPreviewButton(
                                checked = isStackPreview,
                                onCheckedChange = setStackPreview,
                                labeled = true,
                            )
                        }
                        if (bitmap != null && !isStackPreview) {
                            Text(
                                text = stringResource(Res.string.migration_wallet_card_face_crop_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
                Column(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    WalletFaceTabs(
                        selected = activeTab,
                        showIcons = showTabIcons,
                        animated = animated,
                        onSelect = { activeTab = it },
                    )
                    key(activeTab) {
                        val paneScroll = rememberScrollState()
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(paneScroll)
                                    .padding(end = if (desktop) 16.dp else 0.dp, bottom = 12.dp),
                            ) {
                                tabContent(true)
                            }
                            if (desktop) {
                                DesktopContentScrollbar(paneScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                            }
                        }
                    }
                }
            }
        } else if (compactHeight) {
            val wholeScroll = rememberScrollState()
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 520.dp)
                        .fillMaxSize()
                        .verticalScroll(wholeScroll)
                        .padding(end = if (desktop) 16.dp else 0.dp, bottom = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    WalletFacePreviewCard(
                        item = previewItem,
                        config = draft,
                        bitmap = bitmap,
                        stackPreview = isStackPreview,
                        animated = animated,
                        modifier = Modifier.width(previewWidth),
                        onCropChange = onConfig,
                    )
                    if (showStackToggleInPreview) {
                        WalletFaceStackPreviewButton(
                            checked = isStackPreview,
                            onCheckedChange = setStackPreview,
                            labeled = true,
                        )
                    }
                    WalletFaceTabs(
                        selected = activeTab,
                        showIcons = showTabIcons,
                        animated = animated,
                        onSelect = { activeTab = it },
                    )
                    tabContent(false)
                }
                if (desktop) {
                    DesktopContentScrollbar(wholeScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                }
            }
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Column(
                    modifier = Modifier.widthIn(max = 520.dp).fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(6.dp))
                    WalletFacePreviewCard(
                        item = previewItem,
                        config = draft,
                        bitmap = bitmap,
                        stackPreview = isStackPreview,
                        animated = animated,
                        modifier = Modifier.width(previewWidth),
                        onCropChange = onConfig,
                    )
                    if (showStackToggleInPreview) {
                        Spacer(Modifier.height(10.dp))
                        WalletFaceStackPreviewButton(
                            checked = isStackPreview,
                            onCheckedChange = setStackPreview,
                            labeled = true,
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    WalletFaceTabs(
                        selected = activeTab,
                        showIcons = showTabIcons,
                        animated = animated,
                        onSelect = { activeTab = it },
                    )
                    key(activeTab) {
                        val paneScroll = rememberScrollState()
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(paneScroll)
                                    .padding(top = 12.dp, bottom = 16.dp, end = if (desktop) 16.dp else 0.dp),
                            ) {
                                tabContent(false)
                            }
                            if (desktop) {
                                DesktopContentScrollbar(paneScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun buildFaceFieldToggles(
    previewItem: VaultSecureItem,
    draft: VaultCardFaceConfig,
    onConfig: (VaultCardFaceConfig?) -> Unit,
): List<FaceFieldToggle> = buildList {
    val bank = previewItem.bankCard
    val doc = previewItem.document
    val address = previewItem.billingAddress
    if (draft.displayMode == VaultCardFaceDisplayMode.ALL) {
        val subtitleLabel = when {
            bank != null && bank.bankName.isNotBlank() -> Res.string.bank_name
            doc != null && doc.issuedBy.isNotBlank() -> Res.string.issued_by
            address != null && address.fullName.isNotBlank() -> Res.string.full_name
            else -> null
        }
        if (subtitleLabel != null) {
            add(
                FaceFieldToggle(
                    label = subtitleLabel,
                    checked = !draft.hideSubtitle,
                    onToggle = { onConfig(draft.copy(hideSubtitle = !it)) },
                ),
            )
        }
        val footerStartLabel = when {
            bank != null && bank.cardholderName.isNotBlank() -> Res.string.cardholder_name
            doc != null && doc.fullName.isNotBlank() -> Res.string.full_name
            address != null && listOf(address.city, address.stateProvince).any(String::isNotBlank) -> Res.string.city
            else -> null
        }
        if (footerStartLabel != null) {
            add(
                FaceFieldToggle(
                    label = footerStartLabel,
                    checked = !draft.hideFooterStart,
                    onToggle = { onConfig(draft.copy(hideFooterStart = !it)) },
                ),
            )
        }
        val footerEndLabel = when {
            bank != null && listOf(bank.expiryMonth, bank.expiryYear).any(String::isNotBlank) -> Res.string.expiry_date
            doc != null && doc.walletFields["serviceNumber"].orEmpty().isNotBlank() -> Res.string.migration_wallet_wallet_pass_service
            doc != null && doc.expiryDate.isNotBlank() -> Res.string.expiry_date
            address != null && listOf(address.postalCode, address.country).any(String::isNotBlank) -> Res.string.postal_code
            else -> null
        }
        if (footerEndLabel != null) {
            add(
                FaceFieldToggle(
                    label = footerEndLabel,
                    checked = !draft.hideFooterEnd,
                    onToggle = { onConfig(draft.copy(hideFooterEnd = !it)) },
                ),
            )
        }
    }
    if (bank != null && draft.displayMode != VaultCardFaceDisplayMode.HIDDEN) {
        add(
            FaceFieldToggle(
                label = Res.string.migration_wallet_card_face_show_brand,
                checked = draft.showBrandIcon,
                onToggle = { onConfig(draft.copy(showBrandIcon = it)) },
            ),
        )
    }
}
