package com.monicapass.kmp.domain

import kotlinx.serialization.Serializable

/** Stored only inside the encrypted vault snapshot; never a published list item. */
@Serializable
data class VaultNoteDraft(
    val key: String,
    val item: VaultSecureItem,
    val selectionStart: Int = 0,
    val selectionEnd: Int = 0,
    val savedAtEpochMillis: Long = 0,
) {
    init {
        require(key.isNotBlank())
        require(item.itemType == VaultSecureItemType.NOTE && item.note != null)
        require(item.id.isNotBlank())
    }

    companion object {
        const val NEW_NOTE_KEY = "new-note"
    }
}
