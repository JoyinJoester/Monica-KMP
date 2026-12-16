package com.monicapass.kmp.vault

import com.monicapass.kmp.domain.PasswordUrlRules
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultPasswordHistoryEntry

internal fun savedPasswordEntry(entry: VaultEntry, existing: VaultEntry?, changedAtEpochMillis: Long, historyLimit: Int, createEntryId: () -> String): VaultEntry {
        val history = if (
            existing != null && existing.password.isNotEmpty() && existing.password != entry.password
        ) {
            (
                listOf(
                    VaultPasswordHistoryEntry(
                        id = createEntryId(),
                        password = existing.password,
                        lastUsedAtEpochMillis = changedAtEpochMillis,
                    ),
                ) + existing.passwordHistory
                ).take(historyLimit)
        } else {
            existing?.passwordHistory ?: entry.passwordHistory
        }
        val fields = if (existing == null) entry.customFields else
            entry.customFields.filterNot { it.title == PasswordUrlRules.FIELD } + PasswordUrlRules.afterEdit(existing, entry)
        val uriExtras = if (existing == null || existing.bitwardenUriExtras.isEmpty()) entry.bitwardenUriExtras else {
            val before = checkNotNull(PasswordUrlRules.read(existing.customFields))
            val after = checkNotNull(PasswordUrlRules.read(fields))
            require(before.size == existing.bitwardenUriExtras.size)
            val extras = before.zip(existing.bitwardenUriExtras).groupBy({ it.first }, { it.second })
                .mapValues { (_, values) -> ArrayDeque(values) }
            after.map { extras[it]?.removeFirstOrNull() ?: kotlinx.serialization.json.JsonObject(emptyMap()) }
        }
        val normalized = entry.copy(
            bitwardenItemExtras = existing?.bitwardenItemExtras ?: entry.bitwardenItemExtras,
            bitwardenLoginExtras = existing?.bitwardenLoginExtras ?: entry.bitwardenLoginExtras,
            bitwardenUriExtras = uriExtras,
            createdAtEpochMillis = existing?.createdAtEpochMillis
                ?: entry.createdAtEpochMillis.takeIf { it > 0 }
                ?: changedAtEpochMillis,
            updatedAtEpochMillis = changedAtEpochMillis,
            hasAuthenticator = entry.authenticatorKey.isNotBlank() || entry.hasAuthenticator,
            customFields = fields
                .filter { it.isValid() }
                .sortedBy { it.sortOrder },
            attachments = entry.attachments.filter { it.sizeBytes >= 0 },
            passwordHistory = history,
        )
        return normalized
}
