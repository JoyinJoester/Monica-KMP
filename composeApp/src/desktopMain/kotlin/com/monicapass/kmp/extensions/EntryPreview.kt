package com.monicapass.kmp.extensions

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultPasswordOwnership
import java.net.URI
import java.net.URISyntaxException

/** Keep the lookup key in the host. Never retain the original entry in the dialog. */
internal class EntryPreview private constructor(private val id: String, val title: String, val host: String) {
    fun isCurrent(entries: List<VaultEntry>): Boolean {
        val entry = entries.singleOrNull { it.id == id } ?: return false
        val current = from(entry) ?: return false
        return current.title == title && current.host == host
    }

    companion object {
        fun from(entry: VaultEntry): EntryPreview? {
            if (entry.isDeleted || entry.isArchived || entry.isGroupCover || entry.id.isBlank() ||
                entry.loginType != VaultEntry.LOGIN_TYPE_PASSWORD || !entry.title.isLabel() ||
                entry.resolveOwnership() != VaultPasswordOwnership.MonicaLocal ||
                entry.keepassDatabaseId != null || entry.keepassEntryUuid != null ||
                entry.keepassGroupUuid != null || entry.keepassGroupPath != null ||
                entry.mdbxDatabaseId != null || entry.mdbxFolderId != null ||
                entry.bitwardenVaultId != null || entry.bitwardenCipherId != null ||
                entry.bitwardenFolderId != null || entry.bitwardenRevisionDate != null || entry.bitwardenLocalModified
            ) return null
            return EntryPreview(entry.id, entry.title, websiteHost(entry.website))
        }

        private fun websiteHost(website: String): String {
            if (website.isBlank() || website.length > TEXT_LIMIT) return ""
            val uri = try {
                URI(website)
            } catch (_: URISyntaxException) {
                return ""
            }
            if (uri.rawUserInfo != null || uri.scheme?.lowercase() !in setOf("http", "https")) return ""
            return uri.host.orEmpty()
        }
    }
}
