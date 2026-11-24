package com.monicapass.kmp.domain

/** Roles are explicit metadata. Legacy and unknown-role images remain ordinary attachments. */
internal fun List<VaultAttachment>.walletPhoto(role: String): VaultAttachment? =
    firstOrNull { it.walletPhotoRole == role && it.mimeType.startsWith("image/") && !it.isDeleted }

internal fun List<VaultAttachment>.replaceWalletPhoto(role: String, photo: VaultAttachment): List<VaultAttachment> {
    require(role == VaultAttachment.PHOTO_FRONT || role == VaultAttachment.PHOTO_BACK)
    require(photo.walletPhotoRole == role && photo.mimeType == "image/jpeg")
    val previous = walletPhoto(role)
    return if (previous == null) this + photo else map { if (it.id == previous.id) photo else it }
}
