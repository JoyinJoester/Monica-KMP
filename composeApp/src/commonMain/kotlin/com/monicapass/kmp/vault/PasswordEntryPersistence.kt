package com.monicapass.kmp.vault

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
        val normalized = entry.copy(
            createdAtEpochMillis = existing?.createdAtEpochMillis
                ?: entry.createdAtEpochMillis.takeIf { it > 0 }
                ?: changedAtEpochMillis,
            updatedAtEpochMillis = changedAtEpochMillis,
            hasAuthenticator = entry.authenticatorKey.isNotBlank() || entry.hasAuthenticator,
            customFields = entry.customFields
                .filter { it.isValid() }
                .sortedBy { it.sortOrder },
            attachments = entry.attachments.filter { it.sizeBytes >= 0 },
            passwordHistory = history,
        )
        return normalized
}
