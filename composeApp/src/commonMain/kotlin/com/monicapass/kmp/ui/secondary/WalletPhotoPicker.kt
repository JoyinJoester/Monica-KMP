package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.MonicaExpressiveLoader
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.preparePhotoImport
import com.monicapass.kmp.presentation.PhotoImportSelection
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal sealed interface PhotoPreview {
    data object Loading : PhotoPreview
    data object Failed : PhotoPreview
    data class Ready(val bitmap: ImageBitmap) : PhotoPreview
}

@Composable
internal fun rememberAttachmentPhoto(ownerId: String, attachment: VaultAttachment?, state: VaultAppState,
    readAttachment: suspend (String) -> ByteArray? = { state.loadSecureItemDraftAttachmentBytes(ownerId, it) }): PhotoPreview {
    val currentRead by rememberUpdatedState(readAttachment)
    var result by remember(ownerId, attachment, state.isUnlocked) { mutableStateOf<PhotoPreview>(PhotoPreview.Loading) }
    LaunchedEffect(ownerId, attachment, state.isUnlocked) {
        if (!state.isUnlocked || attachment == null) return@LaunchedEffect
        try {
            val bytes = currentRead(attachment.id)
            result = if (bytes == null) PhotoPreview.Failed else try {
                preparePhotoImport(bytes)?.let { PhotoPreview.Ready(it.preview) } ?: PhotoPreview.Failed
            } finally { bytes.fill(0) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { result = PhotoPreview.Failed }
    }
    return if (state.isUnlocked) result else PhotoPreview.Loading
}

@Composable
internal fun WalletPhotoPicker(ownerId: String, attachments: List<VaultAttachment>, state: VaultAppState,
    bank: Boolean, documentType: VaultDocumentType, onChange: (List<VaultAttachment>) -> Unit,
    access: WalletEditorAttachmentAccess = secureWalletAttachmentAccess(ownerId, state,
        state.secureItems.firstOrNull { it.id == ownerId }?.attachments?.mapTo(hashSetOf()) { it.id }.orEmpty())) {
    require(access.ownerId == ownerId)
    val currentAccess by rememberUpdatedState(access)
    val scope = rememberCoroutineScope()
    var opening by remember(ownerId) { mutableStateOf(false) }
    var failed by remember(ownerId) { mutableStateOf(false) }
    var pending by remember(ownerId) { mutableStateOf<Pair<String, PhotoImportSelection>?>(null) }
    val currentAttachments by rememberUpdatedState(attachments)
    val currentChange by rememberUpdatedState(onChange)
    val front = attachments.walletPhoto(VaultAttachment.PHOTO_FRONT)
    val back = attachments.walletPhoto(VaultAttachment.PHOTO_BACK)
    val frontLabel = if (bank) stringResource(Res.string.bank_card_photo_front_label)
        else stringResource(Res.string.document_photo_front, walletDocumentTypeText(documentType))
    val backLabel = if (bank) stringResource(Res.string.bank_card_photo_back_label)
        else stringResource(Res.string.document_photo_back, walletDocumentTypeText(documentType))
    fun open(role: String, camera: Boolean = false) {
        if (opening || pending != null) return
        opening = true; failed = false
        scope.launch {
            try { currentAccess.preparePhoto(camera)?.let { pending = role to it } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failed = true }
            finally { opening = false }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        listOf(Triple(VaultAttachment.PHOTO_FRONT, front, frontLabel), Triple(VaultAttachment.PHOTO_BACK, back, backLabel)).forEach { (role, photo, label) ->
            WalletPhotoCard(ownerId, photo, label, state, role.lowercase(), enabled = !opening && pending == null,
                onGallery = { open(role) }, onCamera = if (access.cameraAvailable) ({ open(role, true) }) else null,
                onRemove = { currentChange(currentAttachments.filterNot { it.id == photo?.id }) }, readAttachment = access.read)
        }
        if (opening) MonicaExpressiveLoader(Modifier.testTag("photo_import_opening"), size = 24.dp)
        if (failed) Text(stringResource(Res.string.photo_preview_failed), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("photo_open_error"))
        val slotted = setOfNotNull(front?.id, back?.id)
        NoteFileAttachments(attachments.filter { it.mimeType.startsWith("image/") && it.id !in slotted },
            onExport = access.onExport,
            exportableIds = access.exportableIds,
            onRemove = { id -> currentChange(currentAttachments.filterNot { it.id == id }) })
    }
    pending?.let { (role, selection) ->
        if (state.isUnlocked) PhotoImportDialog(selection, cropFirst = true, onDismiss = { pending = null }, onConfirm = { quality, crop ->
            val photo = currentAccess.confirmPhoto(selection, quality, crop, role)
            if (photo == null) false else {
                currentChange(currentAttachments.replaceWalletPhoto(role, photo)); pending = null; true
            }
        })
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun WalletPhotoCard(ownerId: String, photo: VaultAttachment?, label: String, state: VaultAppState,
    tag: String, enabled: Boolean = true, onGallery: (() -> Unit)? = null, onCamera: (() -> Unit)? = null,
    onRemove: (() -> Unit)? = null, onExport: (() -> Unit)? = null,
    readAttachment: suspend (String) -> ByteArray? = { state.loadSecureItemDraftAttachmentBytes(ownerId, it) }): Unit {
    val preview = rememberAttachmentPhoto(ownerId, photo, state, readAttachment)
    var show by remember(photo?.id) { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().testTag("dual_photo_$tag"), shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(12.dp))
            Box(Modifier.size(200.dp, 150.dp).clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceVariant), contentAlignment = Alignment.Center) {
                when {
                    photo == null -> Icon(MonicaIcons.Action.image, stringResource(Res.string.no_image), Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
                    preview is PhotoPreview.Ready -> Image(preview.bitmap, label,
                        Modifier.fillMaxSize().clickable { show = true }, contentScale = ContentScale.Crop)
                    preview == PhotoPreview.Failed -> Text(stringResource(Res.string.photo_preview_failed), Modifier.padding(12.dp).testTag("photo_failed_$tag"), color = MaterialTheme.colorScheme.error)
                    else -> MonicaExpressiveLoader(size = 24.dp)
                }
                if (photo != null && onRemove != null) IconButton(onRemove, Modifier.align(Alignment.TopEnd).padding(4.dp).size(32.dp)
                    .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(16.dp)).testTag("photo_remove_$tag"), enabled = enabled) {
                    Icon(MonicaIcons.Action.clear, stringResource(Res.string.delete_image), Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
            if (onGallery != null) {
                Spacer(Modifier.height(12.dp))
                // Original Material3 1.5 alpha16 outlined-button tokens, independent of the CMP default version.
                val colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f))
                val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (enabled) 1f else 0.1f))
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = if (maxWidth < 280.dp || LocalDensity.current.fontScale > 1.3f) 1 else 2,
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onGallery, enabled = enabled, colors = colors, border = border,
                            modifier = Modifier.weight(1f).testTag("photo_gallery_$tag")) {
                            Icon(Icons.Default.PhotoLibrary, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(stringResource(Res.string.gallery))
                        }
                        if (onCamera != null) OutlinedButton(onCamera, enabled = enabled, colors = colors, border = border,
                            modifier = Modifier.weight(1f).testTag("photo_camera_$tag")) {
                            Icon(Icons.Default.CameraAlt, null, Modifier.size(18.dp)); Spacer(Modifier.width(4.dp)); Text(stringResource(Res.string.camera))
                        }
                    }
                }
            }
            if (onExport != null) TextButton(onExport) {
                Icon(MonicaIcons.Action.exportFile, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                Text(stringResource(Res.string.migration_notes_export_data_button))
            }
        }
    }
    if (show && preview is PhotoPreview.Ready && state.isUnlocked) NoteImageDialog(preview.bitmap) { show = false }
}
