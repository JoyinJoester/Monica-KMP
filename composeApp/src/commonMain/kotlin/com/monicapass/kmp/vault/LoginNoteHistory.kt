package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultPasswordOwnership
import kotlinx.serialization.Serializable

/** Kept inside the encrypted snapshot, outside exchange records and search results. */
@Serializable
data class LoginNoteVersion(val text: String, val changedAt: Long) {
    override fun toString() = "LoginNoteVersion(<redacted>)"
}

internal fun Map<String, List<LoginNoteVersion>>.recordNoteChanges(
    before: Map<String, VaultEntry>, saved: List<VaultEntry>, now: Long,
): Map<String, List<LoginNoteVersion>> {
    val changes = saved.mapNotNull { item ->
        val old = before[item.id] ?: return@mapNotNull null
        if (old.notes == item.notes || old.resolveOwnership() != VaultPasswordOwnership.MonicaLocal) return@mapNotNull null
        item.id to (listOf(LoginNoteVersion(old.notes, now)) + get(item.id).orEmpty()).take(10)
    }
    return if (changes.isEmpty()) this else this + changes
}
