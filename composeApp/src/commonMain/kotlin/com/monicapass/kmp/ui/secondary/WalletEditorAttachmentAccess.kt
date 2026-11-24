package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultCardCropGeometry
import com.monicapass.kmp.presentation.PhotoImportSelection
import com.monicapass.kmp.presentation.VaultAppState

/** The caller owns attachment drafts and their lifetime; the wallet editor never commits or discards them. */
internal data class WalletEditorAttachmentAccess(
    val ownerId: String,
    val cameraAvailable: Boolean,
    val read: suspend (String) -> ByteArray?,
    val pick: suspend (imageOnly: Boolean) -> VaultAttachment?,
    val preparePhoto: suspend (camera: Boolean) -> PhotoImportSelection?,
    val confirmPhoto: suspend (PhotoImportSelection, Int, VaultCardCropGeometry?, String?) -> VaultAttachment?,
    val exportableIds: Set<String> = emptySet(),
    val onExport: (String) -> Unit = {},
)

internal fun secureWalletAttachmentAccess(ownerId: String, state: VaultAppState,
    exportableIds: Set<String> = emptySet()) = WalletEditorAttachmentAccess(
    ownerId = ownerId,
    cameraAvailable = state.photoCaptureAvailable,
    read = { state.loadSecureItemDraftAttachmentBytes(ownerId, it) },
    pick = { state.prepareSecureItemAttachmentDraft(ownerId, it) },
    preparePhoto = { state.preparePhotoImportSelection(ownerId, it) },
    confirmPhoto = { selection, quality, crop, role ->
        require(selection.ownerId == ownerId)
        state.confirmPhotoImport(selection, quality, crop, role)
    },
    exportableIds = exportableIds,
    onExport = { id -> if (id in exportableIds) state.exportSecureItemImage(ownerId, id) },
)
