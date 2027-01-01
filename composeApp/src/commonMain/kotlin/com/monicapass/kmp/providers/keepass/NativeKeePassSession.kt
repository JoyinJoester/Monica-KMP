package com.monicapass.kmp.providers.keepass

import com.monicapass.kmp.exchange.KdbxCredentials
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultPasswordHistoryEntry

enum class KeePassFailureCode {
    LOCKED, READ_ONLY, CONFLICT, WRITE_UNCERTAIN, INVALID_CREDENTIALS, INVALID_FORMAT,
    RESOURCE_LIMIT, NOT_FOUND, INVALID_OPERATION, IO_ERROR, RECOVERY_FAILED,
}

class KeePassProviderException(val code: KeePassFailureCode) : Exception(code.name)

enum class KeePassReadOnlyReason { SOURCE_READ_ONLY, UNSUPPORTED_HEADER, UNSUPPORTED_XML, DUPLICATE_FIELDS }

data class KeePassSourceSnapshot(val bytes: ByteArray, val revision: String)

/** Backing adapters must save and verify encrypted previousBytes before a conditional write.
 * A write with an unknown result throws WRITE_UNCERTAIN; callers must reload rather than retry.
 * Invoke ensureActive immediately before the side effect. Source adapters must not follow links.
 */
interface KeePassSource {
    val writable: Boolean
    suspend fun read(): KeePassSourceSnapshot
    suspend fun write(
        expectedRevision: String,
        previousBytes: ByteArray,
        newBytes: ByteArray,
        ensureActive: () -> Unit,
    ): String
    suspend fun create(newBytes: ByteArray, ensureActive: () -> Unit): String =
        throw KeePassProviderException(KeePassFailureCode.READ_ONLY)
}

/** value is the original expression used for editing and writing; displayValue is read-only. */
data class NativeKeePassField(val name: String, val value: String, val protected: Boolean,
    val displayValue: String = value)
data class NativeKeePassAttachment(val name: String, val hash: String)

data class NativeKeePassAttachmentRead(val detail: NativeKeePassEntryDetail, val bytes: ByteArray)
enum class NativeKeePassPolicy { INHERIT, ENABLED, DISABLED }
data class NativeKeePassGroupOptions(val defaultSequence: String? = null,
    val autoType: NativeKeePassPolicy = NativeKeePassPolicy.INHERIT, val searching: NativeKeePassPolicy = NativeKeePassPolicy.INHERIT,
    val expires: Boolean = false, val expiryUtc: String? = null, val tags: List<String> = emptyList())
data class NativeKeePassDatabaseOptions(val name: String = "", val description: String = "", val defaultUser: String = "",
    val historyMaxItems: Int = -1, val historyMaxBytes: Int = -1, val recycleBinEnabled: Boolean = true)
data class NativeKeePassGroup(
    val id: String,
    val parentId: String?,
    val name: String,
    val notes: String,
    val recycled: Boolean,
    val writable: Boolean,
    val options: NativeKeePassGroupOptions = NativeKeePassGroupOptions(),
    val acceptsLoginMoves: Boolean = false,
)
data class NativeKeePassEntry(
    val id: String,
    val groupId: String,
    val title: String,
    val userName: String,
    val url: String,
    val recycled: Boolean,
    val historyCount: Int,
    val writable: Boolean,
    val rawTitle: String = title,
    val fillEligible: Boolean = false,
    val plainLoginTitle: Boolean = false,
    val catalogType: String? = null,
    val overviewEligible: Boolean = false,
    val passwordListEligible: Boolean = false,
    val plainLoginUsername: Boolean = false,
    val plainLoginUrl: Boolean = false,
    val favorite: Boolean = false,
    val tags: List<String> = emptyList(),
    val expiresAt: Long? = null,
    val searchable: Boolean = true,
    val reportEligible: Boolean = false,
)
data class NativeKeePassEntryDetail(
    val entry: NativeKeePassEntry,
    val fields: List<NativeKeePassField>,
    val attachments: List<NativeKeePassAttachment>,
    val tags: List<String>,
    val expiresAtEpochMillis: Long?,
    val sourceRevision: String = "",
    /** Short histories are inline. For longer histories use historyPage and entry.historyCount. */
    val historyVersions: List<NativeKeePassHistoryVersion> = emptyList(),
    val options: NativeKeePassEntryOptions = NativeKeePassEntryOptions(),
    val historical: Boolean = false,
)

internal const val KEEPASS_HISTORY_PAGE_SIZE = 10

/** Original native indices are retained even when display order differs. */
data class NativeKeePassHistoryVersion(val index: Int, val title: String,
    val modifiedAtEpochMillis: Long?, val fieldCount: Int)

fun List<NativeKeePassHistoryVersion>.newestFirst() = sortedWith(
    compareByDescending<NativeKeePassHistoryVersion> { it.modifiedAtEpochMillis }.thenByDescending { it.index })
data class NativeKeePassWorkspace(
    val name: String,
    val rootGroupId: String,
    val groups: List<NativeKeePassGroup>,
    val entries: List<NativeKeePassEntry>,
    val revision: String,
    val writable: Boolean,
    val readOnlyReasons: Set<KeePassReadOnlyReason>,
    val databaseOptions: NativeKeePassDatabaseOptions = NativeKeePassDatabaseOptions(),
    val supportsGroupTags: Boolean = false,
    val customIcons: Map<String, String> = emptyMap(),
    val builtInIcons: List<String> = emptyList(),
    val supportsEntryCustomData: Boolean = false,
    val security: KeePassSecurity? = null,
)

data class NativeKeePassWindowRule(val window: String, val sequence: String)
data class NativeKeePassAutoType(val enabled: Boolean = true, val useClipboard: Boolean = false,
    val defaultSequence: String? = null, val rules: List<NativeKeePassWindowRule> = emptyList())
data class NativeKeePassEntryOptions(
    val overrideUrl: String = "", val foregroundColor: String? = null, val backgroundColor: String? = null,
    val qualityCheck: Boolean = true, val expires: Boolean = false, val expiryUtc: String? = null,
    val autoType: NativeKeePassAutoType? = null,
    val iconName: String = "Key", val customIconId: String? = null,
)

/** Field updates are patches: unmentioned fields, protection and native metadata are retained. */
data class NativeKeePassEntryPatch(
    val fields: List<NativeKeePassField>,
    val removedFieldNames: Set<String> = emptySet(),
    val tags: List<String>? = null,
    val options: NativeKeePassEntryOptions? = null,
    val expectedRevision: String? = null,
)

internal const val MAX_ATTACHMENT_BYTES = 16 * 1024 * 1024
internal const val TRANSFER_MILLIS = "Monica.PasswordHistory.v1.LastUsedMillis"
class KeePassLoginFile(val name: String, val mime: String, val bytes: ByteArray)
class KeePassLoginAssets(
    val files: List<VaultAttachment>?,
    val history: List<VaultPasswordHistoryEntry>?,
    val otherMetadata: Boolean,
)

interface NativeKeePassSession : KeePassTools {
    suspend fun open(credentials: KdbxCredentials): NativeKeePassWorkspace
    suspend fun create(name: String, credentials: KdbxCredentials): NativeKeePassWorkspace
    suspend fun workspace(): NativeKeePassWorkspace
    /** Checks the retained revision and encrypted source without projecting entry credentials. */
    suspend fun validateRevision(expectedRevision: String): Unit = throw KeePassProviderException(KeePassFailureCode.INVALID_OPERATION)
    suspend fun entry(id: String, historyIndex: Int? = null): NativeKeePassEntryDetail
    /** Revalidates the encrypted source before resolving a previously displayed search result. */
    suspend fun checkedEntry(id: String, expectedRevision: String): NativeKeePassEntryDetail
    suspend fun checkedHistoryEntry(id: String, historyIndex: Int?, expectedRevision: String): NativeKeePassEntryDetail =
        throw KeePassProviderException(KeePassFailureCode.INVALID_OPERATION)
    /** Zero-based, newest first. Returned indices refer to the original revision. */
    suspend fun historyPage(id: String, page: Int, expectedRevision: String): List<NativeKeePassHistoryVersion> =
        throw KeePassProviderException(KeePassFailureCode.INVALID_OPERATION)
    suspend fun createGroup(parentId: String, name: String, notes: String = ""): NativeKeePassWorkspace
    suspend fun updateGroup(id: String, name: String, notes: String): NativeKeePassWorkspace
    suspend fun updateGroupOptions(id: String, name: String, notes: String, options: NativeKeePassGroupOptions,
        revision: String): NativeKeePassWorkspace = throw KeePassProviderException(KeePassFailureCode.INVALID_OPERATION)
    suspend fun updateSecurity(revision: String, current: KdbxCredentials, replacement: KdbxCredentials?,
        security: KeePassSecurity): NativeKeePassWorkspace = throw KeePassProviderException(KeePassFailureCode.READ_ONLY)
    suspend fun updateDatabaseOptions(options: NativeKeePassDatabaseOptions, revision: String): NativeKeePassWorkspace =
        throw KeePassProviderException(KeePassFailureCode.INVALID_OPERATION)
    suspend fun moveGroup(id: String, parentId: String): NativeKeePassWorkspace
    suspend fun createEntry(groupId: String, patch: NativeKeePassEntryPatch): NativeKeePassWorkspace
    suspend fun acceptsLoginHistory(fields: List<NativeKeePassField>, history: List<VaultPasswordHistoryEntry>, revision: String): Boolean = false
    suspend fun createLogin(groupId: String, fields: List<NativeKeePassField>, files: List<KeePassLoginFile>,
        history: List<VaultPasswordHistoryEntry>, revision: String): NativeKeePassWorkspace =
        throw KeePassProviderException(KeePassFailureCode.INVALID_OPERATION)
    suspend fun loginAssets(id: String, revision: String): KeePassLoginAssets =
        throw KeePassProviderException(KeePassFailureCode.INVALID_OPERATION)
    /** One conditional save, with the attachment present from the first persisted version. */
    suspend fun createEntryWithAttachment(groupId: String, patch: NativeKeePassEntryPatch,
        name: String, bytes: ByteArray, expectedRevision: String): NativeKeePassWorkspace
    /** Detail and bounded attachment are read together after encrypted-source revalidation. */
    suspend fun checkedEntryWithAttachment(id: String, expectedRevision: String,
        name: String, maxBytes: Int): NativeKeePassAttachmentRead
    /** Replace one attachment in one conditional save, retaining native fields and attachment history. */
    suspend fun replaceAttachment(id: String, name: String, expectedHash: String, bytes: ByteArray,
        expectedRevision: String): NativeKeePassWorkspace = throw KeePassProviderException(KeePassFailureCode.INVALID_OPERATION)
    suspend fun updateEntry(id: String, patch: NativeKeePassEntryPatch): NativeKeePassWorkspace
    suspend fun moveEntry(id: String, groupId: String): NativeKeePassWorkspace
    suspend fun retireLogins(ids: Set<String>, group: String, expectedRevision: String): NativeKeePassWorkspace =
        throw KeePassProviderException(KeePassFailureCode.INVALID_OPERATION)
    suspend fun trashEntry(id: String): NativeKeePassWorkspace
    suspend fun restoreEntry(id: String, groupId: String? = null): NativeKeePassWorkspace
    suspend fun trashGroup(id: String): NativeKeePassWorkspace
    suspend fun restoreGroup(id: String, parentId: String? = null): NativeKeePassWorkspace
    /** Reviewed version actions revalidate the exact retained ciphertext before the conditional write. */
    suspend fun restoreHistory(id: String, historyIndex: Int, expectedRevision: String): NativeKeePassWorkspace =
        throw KeePassProviderException(KeePassFailureCode.INVALID_OPERATION)
    suspend fun deleteHistory(id: String, historyIndex: Int, expectedRevision: String): NativeKeePassWorkspace =
        throw KeePassProviderException(KeePassFailureCode.INVALID_OPERATION)
    suspend fun readAttachment(id: String, name: String, historyIndex: Int? = null): ByteArray
    suspend fun addAttachment(id: String, name: String, bytes: ByteArray): NativeKeePassWorkspace
    suspend fun removeAttachment(id: String, name: String): NativeKeePassWorkspace
    /** Immediately revokes pending reads and writes; does not wait for a slow source/KDF. */
    fun lock()
}

expect fun createNativeKeePassSession(source: KeePassSource): NativeKeePassSession
