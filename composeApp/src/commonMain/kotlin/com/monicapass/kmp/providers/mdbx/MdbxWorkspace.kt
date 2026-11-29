package com.monicapass.kmp.providers.mdbx

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

@Serializable
data class SavedMdbxConnection(val location: String, val name: String, val sourceIdentity: String? = null, val externalSource: String? = null, val privateWorkingCopy: Boolean = false) {
    override fun toString() = "SavedMdbxConnection(<redacted>)"
}
interface MdbxRevision
data class MdbxFolder(val id: String, val title: String, val parentId: String?, val deleted: Boolean)
data class MdbxItem(val id: String, val folderId: String, val type: String, val title: String, val schema: UInt, val deleted: Boolean, val favorite: Boolean = false)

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
sealed interface MdbxChange {
    data class Folder(val id: String? = null, val title: String, val parent: String? = null) : MdbxChange
    data class Entry(val id: String? = null, val folder: String, val type: String, val title: String, val payload: String, val uploads: List<MdbxUpload> = emptyList(), val removed: Set<String> = emptySet(),
        val tokenMetadata: MdbxTokenMetadata? = null) : MdbxChange {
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
    val completeBackupAvailable: Boolean get() = false
    suspend fun exportComplete(expected: MdbxRevision): String? = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun sourceIdentity(): String? = null
    val durableOperations: Boolean get() = false
    suspend fun pendingOperations(): List<MdbxPendingOperation> = emptyList()
    suspend fun acknowledgeOperation(operation: MdbxPendingOperation) { throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED) }
    suspend fun reviewUnknownOperation(operation: MdbxPendingOperation): MdbxRevision = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun authorizeNewAction(expected: MdbxRevision, operations: List<MdbxPendingOperation>): Unit = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun open(password: String, key: ByteArray?, create: Boolean, glitter: Boolean): MdbxRevision
    suspend fun folders(cursor: String? = null, expected: MdbxRevision? = null, deleted: Boolean = false): MdbxPage<MdbxFolder>
    suspend fun items(folder: String, expected: MdbxRevision, cursor: String? = null, deleted: Boolean = false): MdbxPage<MdbxItem>
    suspend fun apiTokens(folder: String, expected: MdbxRevision, cursor: String? = null, deleted: Boolean = false): MdbxPage<MdbxItem> = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun changeApiTokens(expected: MdbxRevision, targets: List<MdbxItem>, favorite: Boolean? = null, restore: Boolean? = null): MdbxWriteResult = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun moveApiTokens(expected: MdbxRevision, targets: List<MdbxItem>, destination: String): MdbxWriteResult = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun reveal(id: String, expected: MdbxRevision): MdbxDetail
    suspend fun exportItem(id: String, expected: MdbxRevision): MdbxDetail = throw MdbxWorkspaceException(MdbxProblem.POLICY)
    suspend fun write(expected: MdbxRevision, change: MdbxChange): MdbxWriteResult
    suspend fun history(expected: MdbxRevision, cursor: String? = null): MdbxPage<MdbxCommit> = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun attachment(expected: MdbxRevision, attachment: MdbxAttachment): ByteArray = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun snapshots(expected: MdbxRevision, cursor: String? = null): MdbxPage<MdbxSnapshot> = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun snapshotPreview(expected: MdbxRevision, id: String): MdbxSnapshotPreview = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    suspend fun changeSnapshot(expected: MdbxRevision, action: MdbxSnapshotAction, value: String): MdbxWriteResult = throw MdbxWorkspaceException(MdbxProblem.UNSUPPORTED)
    fun lock()
}
interface MdbxWorkspaceGateway {
    val available: Boolean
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

data class MdbxLoginDraft(val title: String, val username: String = "", val password: String = "", val website: String = "", val notes: String = "") {
    override fun toString() = "MdbxLoginDraft(<redacted>)"
}

/** Patch only supported fields; retain unknown JSON, native references, duplicate fields and number text. */
object MdbxLoginPayload {
    private fun source(detail: MdbxDetail): JsonObject {
        require(detail.item.type == "login" && detail.item.schema == 1u)
        val json = Json.parseToJsonElement(detail.payload).jsonObject
        require(json["kind"] == null || json["kind"]?.jsonPrimitive?.content == "password")
        require(listOf("bitwarden_mode", "keepass_mode").none { json[it]?.jsonPrimitive?.booleanOrNull == true })
        require("password_plain" in json || "password" !in json ||
            json["monica_password_encoding"]?.jsonPrimitive?.content == "plaintext-v1" || json["kind"] == null)
        return json
    }
    private fun JsonObject.string(key: String): String = when (val item = this[key]) {
        null, JsonNull -> ""
        is JsonPrimitive -> { require(item.isString); item.content }
        else -> error("Unsupported field")
    }
    fun decode(detail: MdbxDetail): MdbxLoginDraft {
        val json = source(detail)
        return MdbxLoginDraft(detail.item.title, json.string("username"),
            json.string(if ("password_plain" in json) "password_plain" else "password"), json.string("website"), json.string("notes"))
    }
    fun encode(original: MdbxDetail?, draft: MdbxLoginDraft): String {
        require(draft.title.isNotBlank())
        val old = original?.let(::decode)
        val values: MutableMap<String, JsonElement> = original?.let(::source)?.toMutableMap() ?: mutableMapOf(
            "kind" to JsonPrimitive("password"), "monica_password_encoding" to JsonPrimitive("plaintext-v1"))
        fun patch(key: String, next: String, previous: String?) { if (next != previous) values[key] = JsonPrimitive(next) }
        patch("username", draft.username, old?.username)
        patch("website", draft.website, old?.website)
        patch("notes", draft.notes, old?.notes)
        if (draft.password != old?.password) {
            values["password_plain"] = JsonPrimitive(draft.password)
            values["monica_password_encoding"] = JsonPrimitive("plaintext-v1")
            if ("password" in values) values["password"] = JsonPrimitive(draft.password)
        }
        return JsonObject(values).toString()
    }
}
