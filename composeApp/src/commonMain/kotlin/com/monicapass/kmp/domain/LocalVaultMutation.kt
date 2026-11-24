package com.monicapass.kmp.domain

/** Local operations are applied to one latest snapshot, then encrypted and committed once. */
sealed interface LocalVaultMutation {
    data class Favorite(val ids: Set<String>, val value: Boolean) : LocalVaultMutation
    data class Archive(val ids: Set<String>, val value: Boolean) : LocalVaultMutation
    data class Delete(val ids: Set<String>) : LocalVaultMutation
    data class Move(val ids: Set<String>, val categoryId: String?) : LocalVaultMutation
    data class Stack(val ids: Set<String>, val groupId: String?, val neverStack: Boolean = false) : LocalVaultMutation
    data class Cover(val id: String, val groupIds: Set<String>) : LocalVaultMutation
    data class BindNote(val id: String, val noteId: String?) : LocalVaultMutation
    data class History(val id: String, val historyId: String?) : LocalVaultMutation
}

/** No UI or platform dependencies; unknown fields and unrelated entries retain their original values. */
fun applyLocalVaultMutation(
    entries: List<VaultEntry>,
    categories: List<VaultCategory>,
    secureItems: List<VaultSecureItem>,
    mutation: LocalVaultMutation,
    changedAt: Long,
    newId: () -> String,
): List<VaultEntry> {
    val ids = when (mutation) {
        is LocalVaultMutation.Favorite -> mutation.ids
        is LocalVaultMutation.Archive -> mutation.ids
        is LocalVaultMutation.Delete -> mutation.ids
        is LocalVaultMutation.Move -> mutation.ids
        is LocalVaultMutation.Stack -> mutation.ids
        is LocalVaultMutation.Cover -> mutation.groupIds
        is LocalVaultMutation.BindNote -> setOf(mutation.id)
        is LocalVaultMutation.History -> setOf(mutation.id)
    }
    if (ids.isEmpty()) return entries
    val selected = entries.filter { it.id in ids }
    require(selected.size == ids.size && selected.none { it.isDeleted }) { "Selection changed; reopen the items" }
    require(selected.all { it.resolveOwnership() == VaultPasswordOwnership.MonicaLocal }) { "Only local items can be changed" }
    val category = (mutation as? LocalVaultMutation.Move)?.categoryId?.let { id ->
        requireNotNull(categories.firstOrNull { it.id == id }) { "Category no longer exists" }
    }
    if (mutation is LocalVaultMutation.Cover) require(mutation.id in ids)
    if (mutation is LocalVaultMutation.BindNote && mutation.noteId != null) {
        require(secureItems.any { it.id == mutation.noteId && it.itemType == VaultSecureItemType.NOTE && !it.isDeleted }) {
            "Note no longer exists"
        }
    }
    return entries.map { entry ->
        if (entry.id !in ids) return@map entry
        val updated = when (mutation) {
            is LocalVaultMutation.Favorite -> entry.copy(isFavorite = mutation.value)
            is LocalVaultMutation.Archive -> entry.copy(isArchived = mutation.value, archivedAtEpochMillis = changedAt.takeIf { mutation.value })
            is LocalVaultMutation.Delete -> entry.copy(isDeleted = true, deletedAtEpochMillis = changedAt)
            is LocalVaultMutation.Move -> entry.copy(categoryId = category?.id, category = category?.name ?: "未分类", legacyCategoryId = null)
            is LocalVaultMutation.Cover -> entry.copy(isGroupCover = entry.id == mutation.id)
            is LocalVaultMutation.BindNote -> entry.copy(boundNoteId = mutation.noteId, legacyBoundNoteId = null)
            is LocalVaultMutation.History -> entry.copy(passwordHistory = mutation.historyId?.let { id ->
                entry.passwordHistory.filterNot { it.id == id }
            } ?: emptyList())
            is LocalVaultMutation.Stack -> {
                val kept = entry.customFields.filterNot { it.title == VaultCustomField.MANUAL_STACK_GROUP_FIELD_TITLE || it.title == VaultCustomField.NO_STACK_FIELD_TITLE }
                val marker = when {
                    mutation.neverStack -> VaultCustomField(newId(), VaultCustomField.NO_STACK_FIELD_TITLE, "1", sortOrder = kept.size)
                    mutation.groupId != null -> VaultCustomField(newId(), VaultCustomField.MANUAL_STACK_GROUP_FIELD_TITLE, mutation.groupId, sortOrder = kept.size)
                    else -> null
                }
                entry.copy(customFields = kept + listOfNotNull(marker), isGroupCover = false)
            }
        }
        if (updated == entry) entry else updated.copy(updatedAtEpochMillis = changedAt)
    }
}
