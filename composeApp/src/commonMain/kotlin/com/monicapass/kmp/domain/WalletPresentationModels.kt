package com.monicapass.kmp.domain

import kotlinx.serialization.Serializable

/** The stack only stores identifiers. Its contents remain encrypted vault items. */
@Serializable
data class VaultWalletStack(
    val id: String,
    val memberIds: List<String>,
    val coverId: String,
) {
    fun normalized(availableIds: Set<String>): VaultWalletStack? {
        val members = memberIds.filter { it.isNotBlank() && it in availableIds }.distinct()
        return if (members.size < 2) null else copy(
            memberIds = members,
            coverId = coverId.takeIf { it in members } ?: members.first(),
        )
    }
}

@Serializable
enum class VaultCardFaceDisplayMode { ALL, CARD_NUMBER_ONLY, HIDDEN }

/** The image name identifies an encrypted attachment owned by the same vault item. */
@Serializable
data class VaultCardFaceConfig(
    val imageAttachmentName: String,
    val displayMode: VaultCardFaceDisplayMode = VaultCardFaceDisplayMode.ALL,
    val showBrandIcon: Boolean = true,
    val cropScale: Float = 1f,
    val cropOffsetX: Float = 0f,
    val cropOffsetY: Float = 0f,
    val crop: VaultCardCropGeometry? = null,
)

@Serializable
data class VaultBoardingPassBarcode(
    val rawValue: String,
    val format: String,
)

/** Original Android templates use the document envelope, including unknown future fields. */
enum class VaultWalletPassTemplate {
    MEMBERSHIP, REWARDS, TRAVEL;

    companion object {
        fun fromStored(value: String): VaultWalletPassTemplate? = entries.firstOrNull { it.name == value }
    }
}
