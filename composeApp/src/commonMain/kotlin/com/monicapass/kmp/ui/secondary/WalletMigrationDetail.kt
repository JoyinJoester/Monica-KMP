package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.components.ActionStrip
import com.monicapass.kmp.ui.components.ActionStripItem
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import com.monicapass.kmp.ui.platform.FullScreenDialog
import com.monicapass.kmp.ui.attachments.AttachmentPreviewDialog
import com.monicapass.kmp.ui.attachments.AttachmentCarousel
import kotlinx.coroutines.launch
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
    val bankFace = desktop && item.bankCard != null && item.walletCardFace() == null
    val colors = MaterialTheme.colorScheme
    val detailScroll = rememberScrollState()
    Scaffold(
        modifier,
        containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface,
        topBar = {
            if (embeddedAccess != null || !com.monicapass.kmp.ui.desktop.LocalDesktopDetailOnly.current) Column(Modifier.fillMaxWidth()) {
                TopAppBar(
                    title = {
                        Text(
                            if (bankFace) stringResource(Res.string.card_details) else item.title,
                            style = if (desktop) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                            fontWeight = if (desktop) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = embeddedAccess?.onBack ?: state::closeSecondaryDetail,
                            modifier = if (embeddedAccess != null) Modifier.testTag("embedded_wallet_detail_back") else Modifier,
                        ) { Icon(MonicaIcons.Navigation.back, stringResource(Res.string.migration_wallet_back)) }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = if (desktop) colors.surfaceContainerLowest else colors.surface,
                    ),
                )
                if (desktop) HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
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
        Box(Modifier.fillMaxSize().padding(padding)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(detailScroll)
                .padding(horizontal = if (desktop) 24.dp else 12.dp, vertical = if (desktop) 20.dp else 12.dp)
                .then(if (embeddedAccess != null) Modifier.testTag("embedded_wallet_detail_list") else Modifier),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
        Column(
            Modifier.then(if (desktop) Modifier.widthIn(max = 840.dp) else Modifier).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                if (bankFace) DesktopBankFace(item, checkNotNull(item.bankCard),
                    onCustomize = if (embeddedAccess == null) ({ customizeFace = true }) else null)
                else WalletStackFace(item, state, Modifier.widthIn(max = if (desktop) 440.dp else 520.dp).fillMaxWidth().aspectRatio(85.6f / 53.98f)
                    .then(if (embeddedAccess == null) Modifier.clickable { customizeFace = true } else Modifier), elevation = 0.dp, readAttachment = read)
                if (embeddedAccess == null) Text(stringResource(Res.string.migration_wallet_card_face_preview_hint), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            item.bankCard?.let { bank ->
                WalletDetailGroup(stringResource(if (bankFace) Res.string.migration_wallet_section_basic_info else Res.string.card_details), spacing = 16.dp) {
                    if (!bankFace) WalletBankNumberField(bank.cardNumber)
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val expiry: @Composable () -> Unit = { WalletMigrationCopyField(stringResource(Res.string.expiry_date), "${bank.expiryMonth}/${bank.expiryYear}") }
                        val cvv: @Composable () -> Unit = { WalletMigrationCopyField(stringResource(Res.string.migration_wallet_cvv), bank.cvv, hidden = true) }
                        if (desktop && maxWidth < 400.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { expiry(); cvv() }
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                Box(Modifier.weight(1f)) { expiry() }
                                Box(Modifier.weight(1f)) { cvv() }
                            }
                        }
                    }
                    WalletMigrationCopyField(stringResource(Res.string.card_holder), bank.cardholderName)
                    if (bank.bankName.isNotBlank()) WalletMigrationCopyField(stringResource(Res.string.migration_wallet_bank_name), bank.bankName)
                    if (bank.bankBranch.isNotBlank()) WalletMigrationCopyField(stringResource(Res.string.migration_wallet_bank_branch), bank.bankBranch)
                }
            }
            fields.forEach { (section, values) ->
                val shown = values.filter { it.value.isNotBlank() }
                if (shown.isNotEmpty() && !((template != null || item.bankCard != null) && section == "primary")) WalletDetailGroup(stringResource(sectionTitles.getValue(section))) {
                    shown.forEach { field -> WalletMigrationCopyField(stringResource(field.label), if (section == "billing") formatWalletBillingAddress(field.value) else field.value, field.hidden) }
                }
            }
            if (template != null && item.document != null) {
                val data = item.document
                WalletDetailGroup(stringResource(when(template) { VaultWalletPassTemplate.MEMBERSHIP -> Res.string.migration_wallet_wallet_membership_card; VaultWalletPassTemplate.REWARDS -> Res.string.migration_wallet_wallet_rewards_card; VaultWalletPassTemplate.TRAVEL -> Res.string.migration_wallet_wallet_travel_pass })) {
                    WalletMigrationCopyField(stringResource(Res.string.migration_wallet_wallet_pass_issuer), data.issuedBy)
                    WalletMigrationCopyField(stringResource(if (template == VaultWalletPassTemplate.TRAVEL) Res.string.migration_wallet_wallet_pass_booking else Res.string.migration_wallet_wallet_pass_number), data.documentNumber)
                    WalletMigrationCopyField(stringResource(if (template == VaultWalletPassTemplate.TRAVEL) Res.string.migration_wallet_wallet_pass_passenger else Res.string.migration_wallet_wallet_pass_holder), data.fullName)
                    template.walletFields().forEach { (key, label) -> if (!data.walletFields[key].isNullOrBlank()) WalletMigrationCopyField(stringResource(label), data.walletFields.getValue(key)) }
                    if (data.expiryDate.isNotBlank()) WalletMigrationCopyField(stringResource(Res.string.migration_wallet_expiry_date_label), data.expiryDate)
                    WalletPassCode(data, onAddCode = if (embeddedAccess == null) ({ state.openSecondaryEditor(item.id) }) else null)
                }
            }
            NoteCustomFieldDetails(item.bankCard?.customFields ?: item.document?.customFields ?: item.billingAddress?.customFields.orEmpty())
            if (item.notes.isNotBlank()) WalletDetailGroup(stringResource(Res.string.migration_wallet_notes)) { Text(item.notes) }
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
            Spacer(Modifier.height(if (desktop) 24.dp else 96.dp))
        }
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
    if (photos.isNotEmpty()) WalletDetailGroup(stringResource(Res.string.card_photos)) {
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

@Composable
private fun DesktopBankFace(item: VaultSecureItem, bank: VaultBankCardData, onCustomize: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val brand = walletCardBrand(bank, item.title)
    Surface(
        modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth().testTag("wallet-bank-face"),
        color = colors.primaryContainer, contentColor = colors.onPrimaryContainer, shape = RoundedCornerShape(28.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().drawBehind {
                val center = Offset(size.width * .91f, size.height * .06f)
                drawCircle(colors.primary.copy(alpha = .09f), size.minDimension * .68f, center)
                drawCircle(colors.primary.copy(alpha = .09f), size.minDimension * .48f, center)
            }.then(if (onCustomize != null) Modifier.clickable(onClick = onCustomize) else Modifier).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(item.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    if (bank.bankName.isNotBlank() && bank.bankName != item.title) Text(bank.bankName, style = MaterialTheme.typography.bodyMedium)
                }
                CardBrandIcon(brand, colors.onPrimaryContainer, Modifier.size(58.dp, 36.dp))
            }
            if (bank.cardNumber.isNotBlank()) Surface(shape = RoundedCornerShape(16.dp), color = colors.surfaceContainerLowest) {
                Box(Modifier.padding(6.dp)) { WalletBankNumberField(bank.cardNumber) }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(bank.cardholderName, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                Text(listOf(bank.expiryMonth, bank.expiryYear).filter(String::isNotBlank).joinToString("/"), style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun WalletDetailGroup(title: String, spacing: androidx.compose.ui.unit.Dp = 12.dp, content: @Composable ColumnScope.() -> Unit) {
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = if (desktop) com.monicapass.kmp.ui.desktop.DesktopExpressive.pane else RoundedCornerShape(24.dp),
        color = colors.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().padding(if (desktop) 18.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(spacing)) {
            Text(
                text = title,
                style = if (desktop) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                color = if (desktop) colors.primary else colors.onSurface,
                fontWeight = if (desktop) FontWeight.SemiBold else FontWeight.Bold,
            )
            content()
        }
    }
}

