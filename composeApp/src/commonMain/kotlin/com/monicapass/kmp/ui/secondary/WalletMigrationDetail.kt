package com.monicapass.kmp.ui.secondary

import androidx.compose.ui.platform.LocalDensity
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.components.ActionStrip
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.components.DesktopDetailToolbar
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.materialMotionEnabled
import com.monicapass.kmp.ui.platform.FullScreenDialog
import com.monicapass.kmp.ui.attachments.AttachmentPreviewDialog
import com.monicapass.kmp.ui.attachments.AttachmentCarousel
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal class WalletEmbeddedDetailAccess(val ownerId: String,
    val read: suspend (String) -> ByteArray?, val export: (String) -> Unit,
    val files: List<VaultAttachment>, val onBack: () -> Unit,
    val isCurrent: () -> Boolean = { true }, val save: suspend (String) -> Unit = { export(it) },
    val ownerKey: Any = ownerId)

private val legacyManagedCardFaceName = Regex("^monica_card_face_[a-z0-9]{16,64}\\.jpg$")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MigratedWalletDetail(item: VaultSecureItem, state: VaultAppState, modifier: Modifier = Modifier,
    embeddedAccess: WalletEmbeddedDetailAccess? = null) {
    var delete by remember(item.id) { mutableStateOf(false) }
    var customizeFace by remember(item.id) { mutableStateOf(false) }
    var selectedFile by remember(item, embeddedAccess?.ownerKey) { mutableStateOf<VaultAttachment?>(null) }
    val savedAccess = if (embeddedAccess == null) remember(item, state) { state.createSecureItemAttachmentDetailAccess(item) } else null
    DisposableEffect(savedAccess) { onDispose { savedAccess?.close() } }
    val fields = item.bankCard?.let { walletBankFields(it) {} } ?: item.document?.let { walletDocumentFields(it) {} } ?: item.billingAddress?.let { walletAddressFields(it) {} }.orEmpty()
    val sectionTitles = mapOf("primary" to Res.string.migration_wallet_section_basic_info, "name_parts" to Res.string.migration_wallet_wallet_name_parts,
        "billing" to Res.string.migration_wallet_billing_address, "extended" to Res.string.migration_wallet_extended_fields_title,
        "identity" to Res.string.migration_wallet_document_identity_extended_title, "address" to Res.string.migration_wallet_document_address_extra_title,
        "address_extra" to Res.string.migration_wallet_wallet_address_extra, "home_contact" to Res.string.migration_wallet_wallet_home_contact,
        "work_contact" to Res.string.migration_wallet_wallet_work_contact, "contact" to Res.string.migration_wallet_billing_address_contact_title)
    val template = item.document?.let { VaultWalletPassTemplate.fromStored(it.walletTemplate) }
    val read: suspend (String) -> ByteArray? = embeddedAccess?.read ?: { savedAccess?.read(it) }
    val fileAccessCurrent = { state.isUnlocked && (embeddedAccess?.isCurrent?.invoke() ?: (savedAccess?.isCurrent == true)) }
    val walletActions = listOf(
        ActionStripItem(
            if (item.isFavorite) MonicaIcons.Action.favorite else MonicaIcons.Action.favoriteBorder,
            stringResource(Res.string.migration_wallet_favorite),
            { state.toggleSecureItemFavorite(item.id) },
            tint = if (item.isFavorite) MaterialTheme.colorScheme.primary else null,
        ),
        ActionStripItem(MonicaIcons.Action.edit, stringResource(Res.string.migration_wallet_edit), { state.openSecondaryEditor(item.id) }),
        ActionStripItem(MonicaIcons.Action.delete, stringResource(Res.string.migration_wallet_delete), { delete = true }, tint = MaterialTheme.colorScheme.error),
    )
    val desktop = isDesktopUi
    val showToolbar = embeddedAccess != null || !com.monicapass.kmp.ui.desktop.LocalDesktopDetailOnly.current
    val colors = MaterialTheme.colorScheme
    val detailScroll = key(item.id, embeddedAccess?.ownerKey) { rememberScrollState() }
    Scaffold(
        modifier,
        containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface,
        topBar = {
            if (showToolbar) {
                val title = item.title
                val back = embeddedAccess?.onBack ?: state::closeSecondaryDetail
                val backLabel = stringResource(Res.string.migration_wallet_back)
                val backModifier = if (embeddedAccess != null) Modifier.testTag("embedded_wallet_detail_back") else Modifier
                if (desktop) {
                    DesktopDetailToolbar(title, back, backLabel = backLabel, backModifier = backModifier)
                } else {
                    TopAppBar(
                        title = {
                            Text(title, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        },
                        navigationIcon = {
                            FilledTonalIconButton(
                                onClick = back, modifier = backModifier.padding(start = 8.dp),
                                colors = IconButtonDefaults.filledTonalIconButtonColors(
                                    containerColor = colors.surfaceContainerHigh, contentColor = colors.onSurface,
                                ),
                            ) { Icon(MonicaIcons.Navigation.back, backLabel) }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surface),
                    )
                }
            }
        },
        bottomBar = {
            if (embeddedAccess == null && desktop) {
                com.monicapass.kmp.ui.components.DesktopDetailActionBar(
                    actions = walletActions,
                    primaryAction = walletActions[1],
                )
            }
        },
        floatingActionButton = {
            if (embeddedAccess == null && !desktop) ActionStrip(
                walletActions,
                containerColor = colors.tertiaryContainer,
                contentColor = colors.onTertiaryContainer,
            )
        },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            val horizontalPadding = if (maxWidth >= 520.dp) 20.dp else 14.dp
            val wide = desktop && maxWidth >= 740.dp && LocalDensity.current.fontScale <= 1.25f
            Column(
                Modifier.widthIn(max = if (wide) 920.dp else 680.dp).fillMaxWidth().verticalScroll(detailScroll)
                    .padding(horizontal = horizontalPadding, vertical = 10.dp)
                    .then(if (embeddedAccess != null) Modifier.testTag("embedded_wallet_detail_list") else Modifier),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                key(item.id, embeddedAccess?.ownerKey) {
                    WalletPrimaryDetails(item, template, wide) {
                        WalletDetailFaceStage(item, state, template, read,
                            onCustomize = if (embeddedAccess == null) ({ customizeFace = true }) else null)
                    }
                    fields.forEach { (section, values) ->
                        if (section != "primary" || (item.bankCard == null && template == null)) {
                            key(section) { WalletAdditionalDetails(section, sectionTitles.getValue(section), values) }
                        }
                    }
                    if (template != null) {
                        WalletPassCode(item.document, onAddCode = if (embeddedAccess == null) ({ state.openSecondaryEditor(item.id) }) else null)
                    }
                }
                NoteCustomFieldDetails(item.bankCard?.customFields ?: item.document?.customFields ?: item.billingAddress?.customFields.orEmpty())
                if (item.notes.isNotBlank()) WalletDetailGroup(stringResource(Res.string.migration_wallet_notes), MonicaIcons.Field.notes) { Text(item.notes) }
                val front = item.attachments.walletPhoto(VaultAttachment.PHOTO_FRONT)
                val back = item.attachments.walletPhoto(VaultAttachment.PHOTO_BACK)
                if (embeddedAccess != null) {
                    WalletEmbeddedDetailPhotos(item, state, embeddedAccess)
                    AttachmentCarousel(embeddedAccess.files, embeddedAccess.ownerKey, state.isUnlocked,
                        readThumbnail = { read(it.id) }, isCurrent = fileAccessCurrent, onOpen = { selectedFile = it })
                } else {
                    val nonNullPhotos = listOfNotNull(
                        front?.let { VaultAttachment.PHOTO_FRONT to it },
                        back?.let { VaultAttachment.PHOTO_BACK to it },
                    )
                    if (desktop && nonNullPhotos.size == 2) {
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            if (maxWidth >= 560.dp) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    nonNullPhotos.forEach { (role, photo) ->
                                        Box(Modifier.weight(1f)) {
                                            WalletPhotoCard(item.id, photo,
                                                stringResource(if (role == VaultAttachment.PHOTO_FRONT) Res.string.photo_front_label else Res.string.photo_back_label),
                                                state, role.lowercase(), onExport = { state.exportSecureItemImage(item.id, photo.id) })
                                        }
                                    }
                                }
                            } else {
                                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                    nonNullPhotos.forEach { (role, photo) ->
                                        WalletPhotoCard(item.id, photo,
                                            stringResource(if (role == VaultAttachment.PHOTO_FRONT) Res.string.photo_front_label else Res.string.photo_back_label),
                                            state, role.lowercase(), onExport = { state.exportSecureItemImage(item.id, photo.id) })
                                    }
                                }
                            }
                        }
                    } else {
                        nonNullPhotos.forEach { (role, photo) ->
                            WalletPhotoCard(item.id, photo,
                                stringResource(if (role == VaultAttachment.PHOTO_FRONT) Res.string.photo_front_label else Res.string.photo_back_label),
                                state, role.lowercase(), onExport = { state.exportSecureItemImage(item.id, photo.id) })
                        }
                    }
                    val cardFaceName = item.walletCardFace()?.imageAttachmentName
                    AttachmentCarousel(item.attachments.filter {
                        it.id != front?.id && it.id != back?.id && it.id != cardFaceName && it.fileName != cardFaceName &&
                            !legacyManagedCardFaceName.matches(it.fileName)
                    }, savedAccess ?: item, state.isUnlocked,
                        readThumbnail = { read(it.id) }, isCurrent = fileAccessCurrent, onOpen = { selectedFile = it })
                }
                Spacer(Modifier.height(if (desktop || embeddedAccess != null) 24.dp else 96.dp))
            }
            if (desktop) DesktopContentScrollbar(detailScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
    selectedFile?.takeIf { selected -> fileAccessCurrent() && (embeddedAccess?.files ?: item.attachments).any { it == selected } }?.let { file ->
        AttachmentPreviewDialog(file, embeddedAccess?.ownerId ?: item.id, state.isUnlocked,
            read = { read(file.id) }, isCurrent = fileAccessCurrent,
            onSave = { if (embeddedAccess != null) embeddedAccess.save(file.id) else savedAccess?.export(file.id) },
            onDismiss = { selectedFile = null })
    }
    if (customizeFace && embeddedAccess == null) WalletDetailFaceCustomizer(item, state) { customizeFace = false }
    if (delete && embeddedAccess == null) AlertDialog(
        onDismissRequest = { delete = false },
        shape = DesktopExpressive.dialog,
        title = { Text(stringResource(Res.string.migration_wallet_delete), fontWeight = FontWeight.SemiBold) },
        text = { Text(stringResource(Res.string.migration_wallet_delete_card_message)) },
        confirmButton = {
            Button(
                onClick = { delete = false; state.requestSecureItemsDeletion(setOf(item.id)) },
                shapes = ButtonDefaults.shapes(),
                colors = ButtonDefaults.buttonColors(containerColor = colors.error, contentColor = colors.onError),
            ) { Text(stringResource(Res.string.migration_wallet_delete)) }
        },
        dismissButton = { TextButton(onClick = { delete = false }) { Text(stringResource(Res.string.migration_wallet_cancel)) } },
    )
}

@Composable
private fun WalletEmbeddedDetailPhotos(item: VaultSecureItem, state: VaultAppState, access: WalletEmbeddedDetailAccess) {
    var shown by remember(item.id) { mutableStateOf<Pair<VaultAttachment, ImageBitmap>?>(null) }
    val photos = listOf(VaultAttachment.PHOTO_FRONT, VaultAttachment.PHOTO_BACK).mapNotNull { role ->
        item.attachments.walletPhoto(role)?.let { role to it }
    }
    if (photos.isNotEmpty()) WalletDetailGroup(stringResource(Res.string.card_photos), MonicaIcons.Action.image) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            photos.forEach { (role, photo) ->
                val preview = rememberAttachmentPhoto(access.ownerId, photo, state, access.read)
                val label = stringResource(if (role == VaultAttachment.PHOTO_FRONT) Res.string.photo_front_label else Res.string.photo_back_label)
                Box(Modifier.weight(1f).aspectRatio(1.6f).clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer).testTag("embedded_wallet_photo_${role.lowercase()}")
                    .then(if (preview is PhotoPreview.Ready) Modifier.clickable { shown = photo to preview.bitmap } else Modifier), contentAlignment = Alignment.Center) {
                    when (preview) {
                        is PhotoPreview.Ready -> Image(preview.bitmap, label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        PhotoPreview.Failed -> Text(stringResource(Res.string.photo_preview_failed), color = MaterialTheme.colorScheme.error)
                        PhotoPreview.Loading -> CircularProgressIndicator(Modifier.size(24.dp))
                    }
                    Surface(Modifier.align(Alignment.BottomStart).padding(4.dp), color = MaterialTheme.colorScheme.surface.copy(alpha = .8f), shape = RoundedCornerShape(4.dp)) {
                        Text(label, Modifier.padding(horizontal = 6.dp, vertical = 2.dp), style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
    shown?.takeIf { state.isUnlocked }?.let { (photo, bitmap) ->
        WalletEmbeddedImageDialog(bitmap, photo.id, onDismiss = { shown = null },
            onExport = if (item.document != null) ({ access.export(photo.id) }) else null)
    }
}

@Composable
private fun WalletEmbeddedImageDialog(bitmap: ImageBitmap, id: String, onDismiss: () -> Unit, onExport: (() -> Unit)?) {
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    val transform = rememberTransformableState { zoom, pan, _ -> scale = (scale * zoom).coerceIn(.5f, 5f); offset += pan }
    FullScreenDialog(onDismissRequest = onDismiss, darkBackground = true) {
        Box(Modifier.fillMaxSize().testTag("embedded_wallet_image_dialog").background(MaterialTheme.colorScheme.scrim.copy(alpha = .9f))
            .clickable { if (scale <= 1.05f) onDismiss() }, contentAlignment = Alignment.Center) {
            Image(bitmap, null, Modifier.fillMaxWidth().padding(16.dp).graphicsLayer {
                scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
            }.transformable(transform), contentScale = ContentScale.Fit)
            IconButton(onDismiss, Modifier.align(Alignment.TopEnd).padding(16.dp).testTag("embedded_wallet_image_close")) {
                Icon(MonicaIcons.Action.clear, stringResource(Res.string.migration_wallet_close), tint = Color.White)
            }
            if (onExport != null) IconButton(onExport, Modifier.align(Alignment.TopStart).padding(16.dp).testTag("embedded_wallet_photo_export_$id")) {
                Icon(MonicaIcons.Action.exportFile, stringResource(Res.string.migration_notes_export_data_button), tint = Color.White)
            }
            if (scale > 1.05f) FilledTonalButton(onClick = { scale = 1f; offset = Offset.Zero }, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp)) {
                Text(stringResource(Res.string.migration_notes_reset_zoom))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun WalletDetailFaceStage(
    item: VaultSecureItem,
    state: VaultAppState,
    template: VaultWalletPassTemplate?,
    read: suspend (String) -> ByteArray?,
    onCustomize: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val config = item.walletCardFace()
    val bitmap = rememberWalletFaceBitmap(item.id, config, item.attachments, state, read)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) .985f else 1f,
        animationSpec = if (materialMotionEnabled()) MaterialTheme.motionScheme.fastSpatialSpec() else snap(),
        label = "wallet-detail-face-press",
    )
    val customizeLabel = stringResource(Res.string.migration_wallet_card_face_customize)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val stage = Modifier.widthIn(max = if (isDesktopUi) 384.dp else 520.dp).fillMaxWidth()
        val face = stage.aspectRatio(85.6f / 53.98f)
            .then(if (item.bankCard != null) Modifier.testTag("wallet-bank-face") else Modifier)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .then(if (onCustomize == null) Modifier else Modifier.clickable(
                interactionSource = interaction, indication = null,
                onClickLabel = customizeLabel, role = Role.Button, onClick = onCustomize,
            ))
        WalletFaceArtwork(item, config, bitmap, face, elevation = 4.dp)
        FlowRow(
            Modifier.widthIn(max = if (isDesktopUi && LocalDensity.current.fontScale <= 1.25f) 384.dp else 520.dp)
                .fillMaxWidth().padding(horizontal = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            WalletDetailTypeBadge(item, template)
            if (onCustomize != null) {
                Surface(onClick = onCustomize, shape = CircleShape,
                    color = colors.surfaceContainerHigh, contentColor = colors.onSurfaceVariant) {
                    WalletBadgeContent(customizeLabel, MonicaIcons.Settings.palette, colors.primary)
                }
            }
        }
    }
}

@Composable
private fun WalletDetailTypeBadge(item: VaultSecureItem, template: VaultWalletPassTemplate?) {
    val colors = MaterialTheme.colorScheme
    val document = item.document
    val (icon, label) = when (item.bankCard?.cardType) {
        VaultCardType.CREDIT -> MonicaIcons.Navigation.wallet to stringResource(Res.string.migration_wallet_credit_card)
        VaultCardType.DEBIT -> Icons.Default.AccountBalance to stringResource(Res.string.migration_wallet_debit_card)
        VaultCardType.PREPAID -> Icons.Default.Payments to stringResource(Res.string.migration_wallet_prepaid_card)
        null -> when {
            template != null -> {
                val type = MigratedWalletType.entries.first { it.template == template }
                val icon = if (template == VaultWalletPassTemplate.TRAVEL) MonicaIcons.Field.passport else MonicaIcons.Navigation.wallet
                icon to stringResource(type.label)
            }
            document != null -> {
                val icon = when (document.documentType) {
                    VaultDocumentType.ID_CARD -> MonicaIcons.Field.identityDocument
                    VaultDocumentType.PASSPORT -> MonicaIcons.Field.passport
                    VaultDocumentType.DRIVER_LICENSE -> MonicaIcons.Field.driverLicense
                    VaultDocumentType.SOCIAL_SECURITY -> MonicaIcons.Field.socialSecurity
                    VaultDocumentType.OTHER -> MonicaIcons.Field.document
                }
                icon to walletDocumentTypeText(document.documentType)
            }
            else -> MonicaIcons.Field.source to stringResource(Res.string.migration_wallet_billing_address)
        }
    }
    val (background, foreground) = when {
        item.bankCard?.cardType == VaultCardType.PREPAID || template == VaultWalletPassTemplate.TRAVEL ||
            document?.documentType == VaultDocumentType.DRIVER_LICENSE -> colors.tertiaryContainer to colors.onTertiaryContainer
        item.bankCard?.cardType == VaultCardType.DEBIT || template == VaultWalletPassTemplate.REWARDS ||
            document?.documentType == VaultDocumentType.PASSPORT || document?.documentType == VaultDocumentType.SOCIAL_SECURITY ->
            colors.secondaryContainer to colors.onSecondaryContainer
        else -> colors.primaryContainer to colors.onPrimaryContainer
    }
    Surface(shape = CircleShape, color = background, contentColor = foreground) {
        WalletBadgeContent(label, icon, foreground)
    }
}

@Composable
private fun WalletBadgeContent(label: String, icon: ImageVector, tint: Color) {
    Row(Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(14.dp), tint = tint)
        Text(label, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun WalletDetailGroup(title: String, icon: ImageVector, content: @Composable ColumnScope.() -> Unit) {
    WalletDetailSectionHeader(title, icon) {
        Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
        }
    }
}

