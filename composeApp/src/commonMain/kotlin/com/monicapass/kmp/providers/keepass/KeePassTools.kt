package com.monicapass.kmp.providers.keepass

import kotlinx.serialization.Serializable

const val MAX_KEEPASS_ICON_BYTES = 1024 * 1024

enum class KeePassFieldFilter { ALL, TITLE, USERNAME, URL }
enum class KeePassExpiry { ALL, EXPIRED, ACTIVE, NEVER }

data class KeePassFilter(
    val query: String = "",
    val field: KeePassFieldFilter = KeePassFieldFilter.ALL,
    val regex: Boolean = false,
    val tags: List<String> = emptyList(),
    val allTags: Boolean = true,
    val expiry: KeePassExpiry = KeePassExpiry.ALL,
)

internal expect fun filterKeePassEntries(entries: List<NativeKeePassEntry>, filter: KeePassFilter): List<NativeKeePassEntry>?

sealed interface KeePassChange {
    data class Transfer(val entries: Set<String>, val groups: Set<String>, val destination: String, val copy: Boolean) : KeePassChange
    data class Tags(val entries: Set<String>, val tags: List<String>, val remove: Boolean) : KeePassChange
    data class Icon(val id: String?, val name: String, val png: ByteArray) : KeePassChange
    data class RemoveIcons(val ids: Set<String>) : KeePassChange
    data class TrimHistory(val keep: Int) : KeePassChange
}

data class KeePassBinaryUsage(val name: String, val bytes: Long, val references: Int)
data class KeePassInspection(
    val valid: Boolean,
    val iconReferences: Map<String, Int>,
    val attachments: List<KeePassBinaryUsage>,
)

@Serializable
data class KeePassBackup(val directory: String, val onOpen: Boolean = false, val beforeWrite: Boolean = false) {
    override fun toString() = "KeePassBackup(<redacted>)"
}

enum class KeePassEvent { OPENED, BEFORE_WRITE, MANUAL }

interface KeePassAutomation {
    var backup: KeePassBackup?
    suspend fun trigger(event: KeePassEvent, revision: String, guard: () -> Unit)
}

class KeePassPasswordRisks(val weak: Set<String>, val reused: Set<String>)

interface KeePassTools {
    suspend fun passwordRisks(revision: String, ids: Set<String>): KeePassPasswordRisks = unsupported()
    suspend fun privateMatches(revision: String, ids: Set<String>, query: String, notes: Boolean): Set<String> = unsupported()
    suspend fun inspect(revision: String): KeePassInspection = unsupported()
    suspend fun icon(revision: String, id: String): ByteArray? = unsupported()
    suspend fun applyChange(revision: String, change: KeePassChange): NativeKeePassWorkspace = unsupported()
    suspend fun streamAttachment(id: String, name: String, historyIndex: Int?, revision: String,
        consume: (ByteArray, Int) -> Unit): Unit = unsupported()

    private fun unsupported(): Nothing = throw KeePassProviderException(KeePassFailureCode.INVALID_OPERATION)
}
