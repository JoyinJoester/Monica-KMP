package com.monicapass.kmp.platform

import com.monicapass.kmp.domain.VaultNoteData
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import java.util.UUID

/** A dedicated note in the encrypted local vault. Only the reviewed name and keys cross MCP. */
internal data class AgentEnvironment private constructor(val item: VaultSecureItem, val keys: List<String>) {
    val name get() = item.title
    companion object {
        private const val PREFIX = "mcp-env-"
        private val tag = listOf("Monica/MCP/Environment/v1")
        private val identifier = Regex("[A-Za-z_][A-Za-z0-9_]{0,63}")
        private val label = Regex("[\\p{L}\\p{N}_.-][\\p{L}\\p{N}_. -]{0,63}")
        fun parse(text: String): List<String>? {
            if (text.length > 8192) return null
            return text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()
                .takeIf { it.size in 1..100 && it.all(identifier::matches) }
        }
        fun requiredKeys(names: List<String>): List<String> {
            require(names.size in 1..48 && names.all(identifier::matches) && names.distinct().size == names.size)
            return names
        }
        fun validName(name: String) = label.matches(name.trim())
        fun build(previous: AgentEnvironment?, name: String, text: String): VaultSecureItem {
            require(validName(name))
            val keys = requireNotNull(parse(text))
            val item = previous?.item ?: VaultSecureItem(PREFIX + UUID.randomUUID(), VaultSecureItemType.NOTE, name.trim())
            return item.copy(title = name.trim(), note = VaultNoteData(keys.joinToString("\n"), tag))
        }
        fun from(item: VaultSecureItem): AgentEnvironment? {
            if (!item.id.startsWith(PREFIX) || item.itemType != VaultSecureItemType.NOTE || item.isDeleted ||
                item.isArchived || item.keepassDatabaseId != null || item.mdbxDatabaseId != null ||
                item.bitwardenVaultId != null || item.replicaGroupId != null || item.notes.isNotEmpty() ||
                item.attachments.isNotEmpty() || item.imageReferences.isNotEmpty() || !validName(item.title)) return null
            val note = item.note ?: return null
            if (note.tags != tag || note.isMarkdown || note.customFields.isNotEmpty()) return null
            return AgentEnvironment(item, parse(note.content) ?: return null)
        }
    }
}
