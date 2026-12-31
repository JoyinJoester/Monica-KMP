package com.monicapass.kmp.providers.mdbx

import com.monicapass.kmp.domain.VaultPasswordHistoryEntry
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable
data class SavedMdbxConnection(val location: String, val name: String, val sourceIdentity: String? = null, val externalSource: String? = null, val privateWorkingCopy: Boolean = false,
    val remoteSync: MdbxSyncBinding? = null) {
    override fun toString() = "SavedMdbxConnection(<redacted>)"
}
internal fun SavedMdbxConnection.displayNameIn(connections: List<SavedMdbxConnection>) =
    if (connections.count { it.name == name } > 1) location else name

interface MdbxRevision { val writeAllowed: Boolean get() = true; val frontierProof: String? get() = null; val vaultIdentity: String? get() = null }
data class MdbxFolder(val id: String, val title: String, val parentId: String?, val deleted: Boolean, val writeAllowed: Boolean = true)
@Serializable
data class MdbxSyncBinding(val webDavId: String, val path: String, val automatic: Boolean = true, val bootstrapDigest: String? = null)
enum class MdbxSyncStatus(val warning: Boolean = false) {
    PENDING, LOCAL_SAVED, VERIFIED,
    UNCONFIRMED(true), CONFLICT(true), MISSING_BLOB(true), BLOCKED(true), AUTH_REQUIRED(true), UNAVAILABLE(true),
}

class MdbxSyncException(val status: MdbxSyncStatus, val retryAfterMillis: Long? = null) : Exception(status.name)

data class MdbxSyncSummary(
    val sent: Int, val received: Int, val blobs: Int, val conflicts: Int, val blocked: Int,
    val status: MdbxSyncStatus? = when {
        conflicts > 0 -> MdbxSyncStatus.CONFLICT
        blocked > 0 -> MdbxSyncStatus.BLOCKED
        else -> null
    },
)
data class MdbxItem(val id: String, val folderId: String, val type: String, val title: String, val schema: UInt, val deleted: Boolean, val favorite: Boolean = false, val writeAllowed: Boolean = true)

@Serializable
data class MdbxTokenStack(val source: String, val ids: List<String>) {
    override fun toString() = "MdbxTokenStack(<redacted>)"
}
data class MdbxPage<T>(val items: List<T>, val cursor: String?, val revision: MdbxRevision)
data class MdbxAttachment(val id: String, val entryId: String, val folderId: String, val name: String,
    val mimeType: String?, val size: Long, val sha256: String)
/** Matches Android NativeApiTokenAssets; bytes apply to new content in one guarded save. */
object MdbxAttachmentLimits {
    const val MAX_COUNT = 128
    const val MAX_BYTES = 64L * 1024 * 1024
}
class MdbxUpload(val name: String, val mimeType: String?, val bytes: ByteArray) {
    fun clear() = bytes.fill(0)
    override fun toString() = "MdbxUpload(<redacted>)"
}
data class MdbxCommit(val id: String, val time: String, val device: String, val kind: String, val changes: List<MdbxCommitChange>)
data class MdbxCommitChange(val type: String, val id: String, val action: String, val fields: List<String>)
class MdbxTokenMetadata(val payload: String, val favorite: Boolean) { override fun toString() = "MdbxTokenMetadata(<redacted>)" }
class MdbxDetail(val item: MdbxItem, val payload: String, val attachments: List<MdbxAttachment> = emptyList(),
    val tokenMetadata: MdbxTokenMetadata? = null) { override fun toString() = "MdbxDetail(<redacted>)" }
data class MdbxPendingOperation(val id: String, val proof: String, val commitId: String?, val status: String,
    val recoveryPath: String, val reviewed: Boolean = false) { override fun toString() = "MdbxPendingOperation(<redacted>)" }
data class MdbxWriteResult(val revision: MdbxRevision, val recoveryPath: String, val operation: MdbxPendingOperation? = null, val noOp: Boolean = false)
enum class MdbxFolderAction { SAVE, MOVE, TRASH, RESTORE }
sealed interface MdbxChange {
    data class Folder(val id: String? = null, val title: String, val parent: String? = null, val action: MdbxFolderAction = MdbxFolderAction.SAVE,
        val createId: String? = null) : MdbxChange
    data class Entry(val id: String? = null, val folder: String, val type: String, val title: String, val payload: String, val uploads: List<MdbxUpload> = emptyList(), val removed: Set<String> = emptySet(),
        val tokenMetadata: MdbxTokenMetadata? = null, val createId: String? = null) : MdbxChange {
        override fun toString() = "Entry(<redacted>)"
    }
    data class Trash(val item: MdbxItem, val restore: Boolean) : MdbxChange
    data class Move(val item: MdbxItem, val folder: String) : MdbxChange
}
enum class MdbxProblem { SAVED_REFRESH, FAILED, LOCKED, CHANGED, MIGRATION_REQUIRED, UNSUPPORTED, POLICY, UNCERTAIN, RECOVERY }
class MdbxWorkspaceException(val problem: MdbxProblem) : Exception(problem.name)
data class MdbxSnapshot(val id: String, val name: String, val time: String, val automatic: Boolean, val intact: Boolean)
data class MdbxSnapshotNode(val id: String, val name: String, val path: String, val type: String, val status: String, val parentId: String? = null)
data class MdbxSnapshotPreview(val id: String, val current: List<MdbxSnapshotNode>, val saved: List<MdbxSnapshotNode>)
enum class MdbxSnapshotAction { CREATE, RESTORE, DELETE }
interface MdbxWorkspaceSession {
    val readOnlyRecovery: Boolean get() = false
    suspend fun openRecoveryReader(password: String, key: ByteArray?): MdbxRevision = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    val remoteSyncAvailable: Boolean get() = false
    suspend fun synchronizeOneDrive(drive: com.monicapass.kmp.providers.cloud.CloudDrive, path: String,
        registrationOnly: Boolean = false, reviewOnly: Boolean = false): MdbxSyncSummary =
        throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun checkDownloadedBootstrap(digest: String) { throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED) }
    suspend fun registerDownloadedRemote(account: com.monicapass.kmp.providers.SavedWebDavConnection, path: String): Unit =
        throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun reviewRemote(account: com.monicapass.kmp.providers.SavedWebDavConnection, path: String): MdbxSyncStatus =
        throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun synchronizeRemote(account: com.monicapass.kmp.providers.SavedWebDavConnection, path: String): MdbxSyncSummary =
        throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    val completeBackupAvailable: Boolean get() = false
    suspend fun exportComplete(expected: MdbxRevision): String? = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun treeInfo(expected: MdbxRevision, root: String, moving: Boolean): MdbxTreeInfo = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun checkTreeDestination(expected: MdbxRevision, root: String, policy: String): Unit = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun treeReceipt(expected: MdbxRevision, operation: String): Boolean = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun installTree(expected: MdbxRevision, source: MdbxWorkspaceSession, from: MdbxRevision, plan: MdbxTreeIntent): MdbxWriteResult =
        throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun retireTree(expected: MdbxRevision, target: MdbxWorkspaceSession, to: MdbxRevision, plan: MdbxTreeIntent): MdbxWriteResult =
        throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun sourceIdentity(): String? = null
    val durableOperations: Boolean get() = false
    suspend fun pendingOperations(): List<MdbxPendingOperation> = emptyList()
    suspend fun acknowledgeOperation(operation: MdbxPendingOperation) { throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED) }
    suspend fun reviewUnknownOperation(operation: MdbxPendingOperation): MdbxRevision = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun authorizeNewAction(expected: MdbxRevision, operations: List<MdbxPendingOperation>): Unit = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun open(password: String, key: ByteArray?, create: Boolean, glitter: Boolean): MdbxRevision
    suspend fun folders(cursor: String? = null, expected: MdbxRevision? = null, deleted: Boolean = false): MdbxPage<MdbxFolder>
    suspend fun items(folder: String, expected: MdbxRevision, cursor: String? = null, deleted: Boolean = false): MdbxPage<MdbxItem>
    suspend fun searchItems(expected: MdbxRevision, query: String, folder: String, type: String? = null,
        deleted: Boolean = false, cursor: String? = null): MdbxPage<MdbxItem> =
        throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun apiTokens(folder: String, expected: MdbxRevision, cursor: String? = null, deleted: Boolean = false): MdbxPage<MdbxItem> = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun saveLoginProject(expected: MdbxRevision, group: String, original: List<MdbxDetail>, edited: List<MdbxLoginDraft>): MdbxWriteResult =
        throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun changeApiTokens(expected: MdbxRevision, targets: List<MdbxItem>, favorite: Boolean? = null, restore: Boolean? = null): MdbxWriteResult = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun moveApiTokens(expected: MdbxRevision, targets: List<MdbxItem>, destination: String): MdbxWriteResult = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun clipboardTtlMillis(id: String, expected: MdbxRevision): Long = throw MdbxWorkspaceException(MdbxProblem.POLICY)
    suspend fun reveal(id: String, expected: MdbxRevision): MdbxDetail
    suspend fun unlinkedLogin(id: String, expected: MdbxRevision): Boolean = false
    suspend fun unlinkedLogins(ids: List<String>, expected: MdbxRevision): Set<String> =
        ids.filter { unlinkedLogin(it, expected) }.toSet()
    suspend fun retireLogins(ids: Set<String>, folder: String, expected: MdbxRevision): MdbxWriteResult =
        throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun exportItem(id: String, expected: MdbxRevision): MdbxDetail = throw MdbxWorkspaceException(MdbxProblem.POLICY)
    suspend fun exportItems(ids: List<String>, expected: MdbxRevision): List<MdbxDetail> =
        ids.map { exportItem(it, expected) }
    suspend fun write(expected: MdbxRevision, change: MdbxChange): MdbxWriteResult
    suspend fun writeBatch(expected: MdbxRevision, changes: List<MdbxChange>): MdbxWriteResult {
        if (changes.size != 1) throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
        return write(expected, changes.single())
    }
    suspend fun history(expected: MdbxRevision, cursor: String? = null): MdbxPage<MdbxCommit> = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun attachment(expected: MdbxRevision, attachment: MdbxAttachment): ByteArray = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun snapshots(expected: MdbxRevision, cursor: String? = null): MdbxPage<MdbxSnapshot> = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun snapshotPreview(expected: MdbxRevision, id: String): MdbxSnapshotPreview = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun changeSnapshot(expected: MdbxRevision, action: MdbxSnapshotAction, value: String): MdbxWriteResult = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    fun lock()
}
enum class MdbxFileKind { CURRENT, SEALED_V2, UNSEALED_V2, LEGACY_V1, UNSUPPORTED }

class MdbxFormatReview(val kind: MdbxFileKind, val schema: UInt? = null, internal val sourceToken: Any? = null) {
    val needsUpgrade get() = kind == MdbxFileKind.SEALED_V2 || kind == MdbxFileKind.UNSEALED_V2 || kind == MdbxFileKind.LEGACY_V1
}

interface MdbxWorkspaceGateway {
    suspend fun inspect(value: SavedMdbxConnection): MdbxFormatReview? = null
    suspend fun upgradeCopy(value: SavedMdbxConnection, review: MdbxFormatReview, password: String, key: ByteArray?): SavedMdbxConnection =
        throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    val available: Boolean
    val remoteSyncAvailable: Boolean get() = false
    suspend fun saveDownloadedBootstrap(name: String, bytes: ByteArray): SavedMdbxConnection? = null
    suspend fun choose(create: Boolean): SavedMdbxConnection?
    suspend fun chooseKey(): ByteArray?
    suspend fun chooseAttachment(): MdbxUpload? = null
    fun session(location: String): MdbxWorkspaceSession
}
object UnavailableMdbxWorkspaceGateway : MdbxWorkspaceGateway {
    override val available = false
    override suspend fun choose(create: Boolean): SavedMdbxConnection? = null
    override suspend fun chooseKey(): ByteArray? = null
    override fun session(location: String): MdbxWorkspaceSession = error("MDBX unavailable")
}

data class MdbxLoginField(val index: Int, val title: String, val value: String, val protected: Boolean) {
    override fun toString() = "MdbxLoginField(<redacted>)"
}
data class MdbxLoginDraft(val title: String, val username: String = "", val password: String = "", val website: String = "", val notes: String = "", val fields: List<MdbxLoginField> = emptyList()) {
    override fun toString() = "MdbxLoginDraft(<redacted>)"
}

/** Patch only supported fields; retain unknown JSON, native references, duplicate fields and number text. */
object MdbxLoginPayload {
    private class Envelope(val root: JsonObject, val data: JsonObject?, val fields: JsonObject) {
        fun patch(next: JsonObject): JsonObject = when {
            data == null -> next
            "entry" in data -> JsonObject(root + ("data" to JsonObject(data + ("entry" to next))))
            else -> JsonObject(root + ("data" to next))
        }
    }
    private fun source(detail: MdbxDetail): Envelope {
        require(detail.item.type == "login" && detail.item.schema == 1u && !detail.item.deleted)
        val root = com.monicapass.kmp.providers.StrictVaultJson.parseObject(detail.payload, 1024 * 1024)
        val data = root["data"]?.jsonObject
        val fields = when {
            data == null -> root
            "entry" in data -> data.getValue("entry").jsonObject
            "id" in data -> data
            else -> error("Unsupported login envelope")
        }
        val loginKeys = setOf("username", "password", "password_plain", "passwordPlain", "website")
        require(loginKeys.any(fields::containsKey) && (fields === root || loginKeys.none(root::containsKey)))
        for (part in listOfNotNull(root, data, fields)) {
            require("schema" !in part && (part["kind"] == null || part["kind"] == JsonPrimitive("password")))
            require(listOf("bitwarden_mode", "keepass_mode", "bitwardenMode", "keepassMode").all { k ->
                part[k] == null || part[k] == JsonPrimitive(false)
            })
            require(part["monica_password_encoding"] in setOf(null, JsonNull, JsonPrimitive(""), JsonPrimitive("plaintext-v1")))
        }
        val explicit = fields["password_plain"] ?: fields["passwordPlain"]
        require(fields["password_plain"] == null || fields["passwordPlain"] == null || fields["password_plain"] == fields["passwordPlain"])
        if (explicit == null && "password" in fields) {
            require(listOf(root, fields).any { it["monica_password_encoding"] == JsonPrimitive("plaintext-v1") } ||
                (data == null && "kind" !in root))
        }
        return Envelope(root, data, fields)
    }
    private fun JsonObject.string(key: String): String = when (val item = this[key]) {
        null, JsonNull -> ""
        is JsonPrimitive -> { require(item.isString); item.content }
        else -> error("Unsupported field")
    }
    private val aliases = listOf("custom_fields", "customFields")
    private fun Envelope.custom(): JsonArray {
        val arrays = (listOfNotNull(fields, data).distinct().flatMap { container -> aliases.mapNotNull(container::get) }).distinct()
        require(arrays.size <= 1)
        return when (val value = arrays.singleOrNull()) {
            null, JsonNull -> JsonArray(emptyList())
            is JsonArray -> value.also { require(it.size <= 512) }
            else -> error("Unsupported MDBX custom fields")
        }
    }
    private fun customView(array: JsonArray): List<MdbxLoginField> = array.mapIndexedNotNull { index, element ->
        val field = element as? JsonObject ?: return@mapIndexedNotNull null
        val titles = listOf("title", "label").mapNotNull(field::get).distinct()
        val label = (titles.singleOrNull() as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapIndexedNotNull null
        val value = (field["value"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return@mapIndexedNotNull null
        val enabled = listOf("is_protected", "isProtected", "protected").mapNotNull(field::get).distinct()
        if (label.isBlank() || label.startsWith("monica.", true) || label.startsWith("kpxc:", true) ||
            enabled.size > 1 || enabled.any { it != JsonPrimitive(true) && it != JsonPrimitive(false) }) return@mapIndexedNotNull null
        MdbxLoginField(index, label, value, enabled.singleOrNull() == JsonPrimitive(true))
    }
    internal fun groupId(detail: MdbxDetail): String? {
        return groupId(source(detail).fields)
    }
    internal fun boundNote(detail: MdbxDetail): String? {
        val envelope = source(detail)
        val keys = listOf("bound_note_entry_id", "boundNoteEntryId")
        val ids = listOfNotNull(envelope.root, envelope.fields).distinct().flatMap { part -> keys.mapNotNull(part::get) }
            .filterNot { it == JsonNull || it == JsonPrimitive("") }.distinct()
        require(ids.size <= 1)
        return ids.singleOrNull()?.let { (it as JsonPrimitive).also { v -> require(v.isString && v.content.isNotBlank()) }.content }
    }
    private fun groupId(fields: JsonObject): String? {
        val ids = listOf("password_group_id", "passwordGroupId").mapNotNull(fields::get).distinct()
        require(ids.size <= 1)
        return when (val id = ids.singleOrNull()) {
            null, JsonNull -> null
            is JsonPrimitive -> { require(id.isString); id.content.takeIf(String::isNotBlank) }
            else -> error("Unsupported project identity")
        }
    }
    internal fun credentialMetadata(detail: MdbxDetail): JsonObject? {
        val raw = source(detail).custom().mapNotNull { (it as? JsonObject)?.takeIf { f ->
            listOf(f["title"], f["label"]).any { name -> name == JsonPrimitive("monica.content.credential") }
        } }.map { com.monicapass.kmp.providers.StrictVaultJson.parseObject(it.getValue("value").jsonPrimitive.content, 64 * 1024) }.distinct()
        require(raw.size <= 1)
        return raw.singleOrNull()?.also { metadata ->
            require(metadata["version"] == JsonPrimitive(1) &&
                listOf("groupId", "passwordId").all { (metadata[it] as? JsonPrimitive)?.let { v -> v.isString && v.content.isNotBlank() } == true })
        }
    }
    /** Browser candidate matching must not project a password before the user selects an account. */
    internal fun site(detail: MdbxDetail): Pair<String,List<String>> {
        val fields = source(detail).fields
        return fields.string("username") to listOf(fields.string("website"))
    }
    internal fun filterSummary(detail: MdbxDetail): Pair<Pair<String, List<String>>, com.monicapass.kmp.presentation.PasswordFilterFacts> {
        val envelope = source(detail)
        val fields = envelope.fields
        val metadata = fields.mapNotNull { (k, v) -> (v as? JsonPrimitive)?.let { k to it.content } }.toMap() +
            customView(envelope.custom()).associate { it.title to it.value }
        val facts = com.monicapass.kmp.providers.passwordFilterFacts(metadata,
            detail.attachments.isNotEmpty() || listOf("attachments").any { (fields[it] as? JsonArray)?.isNotEmpty() == true }, false,
            listOf("isFavorite", "is_favorite", "favorite").any { fields[it] == JsonPrimitive(true) })
        return (fields.string("username") to listOf(fields.string("website"))) to facts
    }
    fun decode(detail: MdbxDetail): MdbxLoginDraft {
        val envelope = source(detail)
        val json = envelope.fields
        groupId(json) // conflicting aliases must be read-only, including when opening the detail editor
        return MdbxLoginDraft(detail.item.title, json.string("username"),
            json.string(when { "password_plain" in json -> "password_plain"; "passwordPlain" in json -> "passwordPlain"; else -> "password" }),
            json.string("website"), json.string("notes"), customView(envelope.custom()))
    }
    internal fun history(detail: MdbxDetail): List<VaultPasswordHistoryEntry>? {
        val e = source(detail)
        val arrays = listOfNotNull(e.fields, e.data, e.root).distinct().flatMap { part ->
            listOfNotNull(part["password_history"], part["passwordHistory"])
        }.distinct()
        if (arrays.isEmpty()) return emptyList()
        val array = arrays.singleOrNull() as? JsonArray ?: return null
        return array.map { item ->
            val row = item as? JsonObject ?: return null
            if (row.keys.any { it !in setOf("password", "lastUsedAt", "last_used_at") }) return null
            val password = (row["password"] as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotEmpty() } ?: return null
            val time = listOfNotNull(row["lastUsedAt"], row["last_used_at"]).distinct().singleOrNull() as? JsonPrimitive ?: return null
            val millis = if (time.isString) runCatching { java.time.OffsetDateTime.parse(time.content).toInstant().let {
                require(it.nano % 1_000_000 == 0)
                it.toEpochMilli()
            } }.getOrNull() else time.longOrNull
            VaultPasswordHistoryEntry("", password.content, millis ?: return null)
        }
    }

    fun encode(original: MdbxDetail?, draft: MdbxLoginDraft, history: List<VaultPasswordHistoryEntry> = emptyList()): String {
        require(original == null || history.isEmpty())
        require(draft.title.isNotBlank())
        val old = original?.let(::decode)
        val envelope = original?.let(::source)
        if (original != null && old != null && draft.copy(title = old.title) == old) return original.payload
        val values = envelope?.fields?.toMutableMap() ?: mutableMapOf<String, JsonElement>(
            "kind" to JsonPrimitive("password"), "monica_password_encoding" to JsonPrimitive("plaintext-v1"))
        if (history.isNotEmpty()) values["password_history"] = buildJsonArray {
            history.forEach { row -> add(buildJsonObject {
                put("password", row.password)
                put("lastUsedAt", row.lastUsedAtEpochMillis)
            }) }
        }
        fun patch(key: String, next: String, previous: String?) { if (next != previous) values[key] = JsonPrimitive(next) }
        patch("username", draft.username, old?.username)
        patch("website", draft.website, old?.website)
        patch("notes", draft.notes, old?.notes)
        if (draft.password != old?.password) {
            val keys = listOf("password_plain", "passwordPlain").filter { it in values }.ifEmpty { listOf("password_plain") }
            keys.forEach { values[it] = JsonPrimitive(draft.password) }
            values["monica_password_encoding"] = JsonPrimitive("plaintext-v1")
            if ("password" in values && (envelope?.fields?.get("password") == JsonPrimitive(old?.password) ||
                    envelope?.fields?.get("monica_password_encoding") == JsonPrimitive("plaintext-v1")))
                values["password"] = JsonPrimitive(draft.password)
        }
        if (original == null && draft.fields.isNotEmpty()) {
            require(draft.fields.size <= 512)
            val fields = buildJsonArray {
                draft.fields.forEach { field -> add(buildJsonObject {
                    put("title", field.title); put("value", field.value); put("is_protected", field.protected)
                }) }
            }
            require(customView(fields).size == draft.fields.size)
            values["custom_fields"] = fields
        } else if (draft.fields != old?.fields.orEmpty()) {
            require(envelope != null && old != null && draft.fields.size == old.fields.size)
            val updated = envelope.custom().toMutableList()
            for ((before, next) in old.fields.zip(draft.fields)) {
                require(next.copy(value = before.value) == before)
                if (before.value != next.value) updated[next.index] = JsonObject(updated[next.index].jsonObject + ("value" to JsonPrimitive(next.value)))
            }
            val patched = JsonArray(updated)
            for (key in aliases.filter(envelope.fields::containsKey)) values[key] = patched
            val result = envelope.patch(JsonObject(values))
            val outer = result["data"] as? JsonObject
            if (outer != null && "entry" in outer) {
                val changed = aliases.filter(outer::containsKey).associateWith { patched }
                if (changed.isNotEmpty()) return JsonObject(result + ("data" to JsonObject(outer + changed))).toString()
            }
            return result.toString()
        }
        return (envelope?.patch(JsonObject(values)) ?: JsonObject(values)).toString()
    }
}
