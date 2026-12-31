package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.nearby.*
import com.monicapass.kmp.providers.mdbx.*
import java.util.UUID
import kotlinx.serialization.json.*

/** A short-lived view of one unlocked native revision. All writes go through the workspace receipt flow. */
internal class MdbxNearbyDatabase(
    override val identity: String,
    private val session: MdbxWorkspaceSession,
    private val revision: () -> MdbxRevision,
    private val write: suspend (MdbxChange) -> Unit,
    private val reload: suspend () -> Unit,
) : NearbyDatabase {
    private val folders = mutableMapOf<String, MdbxFolder>()
    private val items = mutableMapOf<String, MdbxItem>()

    private suspend fun <T> pages(fetch: suspend (String?) -> MdbxPage<T>, visit: suspend (T) -> Unit) {
        var cursor: String? = null
        val seen = hashSetOf<String>()
        do {
            val page = fetch(cursor)
            revision()
            for (row in page.items) visit(row)
            cursor = page.cursor
            check(cursor == null || seen.add(cursor) && seen.size <= 4096)
        } while (cursor != null)
    }

    override suspend fun records(): List<NearbyRecord> {
        folders.clear()
        items.clear()
        pages({ session.folders(it, revision()) }) { folder -> if (!folder.deleted) folders[folder.id] = folder }
        val index = MdbxFolderIndex(folders.values.toList())
        val result = mutableListOf<NearbyRecord>()
        for (folder in folders.values) {
            val path = index.ancestors(folder.id).map { VaultFolderNode(it.id, it.title, it.parentId) }
            if (path.size > 128 || path.first().parent != null) continue
            result += NearbyRecord(path = path, folderId = folder.id, nativeId = folder.id)
            for (deleted in listOf(false, true)) pages({ session.items(folder.id, revision(), it, deleted) }) { item ->
                if (item.deleted != deleted || item.schema != 1u || item.type != "login" && item.type !in nearbyTypes.values) return@pages
                check(item.folderId == folder.id && items.put(item.id, item) == null)
                if (deleted) {
                    result += NearbyRecord(nativeId = item.id, path = path, trash = NearbyTrash(item.type, item.title))
                    return@pages
                }
                if (item.type == "login" && !session.unlinkedLogin(item.id, revision())) return@pages
                val detail = session.exportItem(item.id, revision())
                check(detail.item == item)
                val row = try { detail.record(path) } catch (_: IllegalArgumentException) { null }
                if (row != null) result += row
            }
        }
        revision()
        return result
    }

    private fun MdbxDetail.record(path: List<VaultFolderNode>): NearbyRecord? {
        val files = attachments.map { file ->
            require(file.folderId == item.folderId && file.entryId == item.id)
            VaultAttachment(file.id, VaultAttachment.SOURCE_LOCAL, file.name, file.mimeType ?: "application/octet-stream",
                file.size, file.sha256, createdAtEpochMillis = 0, updatedAtEpochMillis = 0)
        }
        if (!files.portableFiles()) return null
        val root = Json.parseToJsonElement(payload).jsonObject
        val trashed = 1L.takeIf { item.deleted }
        if (item.type == "login") {
            if (MdbxLoginPayload.groupId(this) != null || MdbxLoginPayload.boundNote(this) != null) return null
            val draft = MdbxLoginPayload.decode(this)
            val login = VaultEntry(item.id, item.title, draft.username, draft.password, draft.website, draft.notes,
                isFavorite = root["is_favorite"] == JsonPrimitive(true), category = path.last().title,
                customFields = draft.fields.map { VaultCustomField(it.index.toString(), it.title, it.value, it.protected, it.index) },
                passwordHistory = MdbxLoginPayload.history(this) ?: return null, attachments = files,
                isDeleted = item.deleted, deletedAtEpochMillis = trashed)
            if (!login.simpleNearbyLogin()) return null
            return NearbyRecord(login = login, path = path, nativeId = item.id)
        }
        val data = root.nearbySecure(item.type, item.id, item.title, 1L)
        return NearbyRecord(secure = data.copy(attachments = files, isDeleted = item.deleted, deletedAtEpochMillis = trashed),
            path = path, nativeId = item.id)
    }

    override suspend fun readAsset(record: NearbyRecord, file: VaultAttachment): ByteArray {
        val detail = session.exportItem(record.id, revision())
        val descriptor = detail.attachments.single { it.entryId == record.id && it.folderId == record.path.last().id &&
            it.id == file.id && it.sha256 == file.sha256Hex && it.size == file.sizeBytes }
        val bytes = session.attachment(revision(), descriptor)
        try { revision() } catch (failure: Throwable) { bytes.fill(0); throw failure }
        return bytes
    }

    private suspend fun ensurePath(path: List<VaultFolderNode>, rename: Boolean): String {
        val nodes = path.ifEmpty {
            listOf(VaultFolderNode(UUID.nameUUIDFromBytes(identity.encodeToByteArray()).toString(), "Monica"))
        }
        for (node in nodes) {
            val folder = folders[node.id]
            if (folder == null) {
                write(MdbxChange.Folder(title = node.title, parent = node.parent, createId = node.id))
                folders[node.id] = MdbxFolder(node.id, node.title, node.parent, false)
            } else if (rename && node == nodes.last()) {
                check(folder.writeAllowed)
                if (folder.parentId != node.parent) write(MdbxChange.Folder(node.id, folder.title, node.parent, MdbxFolderAction.MOVE))
                if (folder.title != node.title) write(MdbxChange.Folder(node.id, node.title, node.parent))
                folders[node.id] = folder.copy(title = node.title, parentId = node.parent)
            }
        }
        return nodes.last().id
    }

    override suspend fun apply(local: NearbyRecord?, remote: NearbyRecord, read: suspend (VaultAttachment) -> ByteArray) {
        val id = remote.id
        require(UUID.fromString(id).toString() == id && (local == null || local.id == id))
        if (remote.folderId != null) {
            require(remote.path.last().id == id && !remote.isDeleted)
            ensurePath(remote.path, true)
            return
        }
        val old = items[id]
        check((old == null) == (local == null) && old?.writeAllowed != false)
        check(old == null || old.type == remote.type)
        if (old?.deleted == true && !remote.isDeleted) {
            write(MdbxChange.Trash(old, true))
            return
        }
        if (remote.isDeleted) {
            if (old?.deleted == false) write(MdbxChange.Trash(old, false))
            return
        }
        val original = old?.let { session.exportItem(id, revision()) }
        val type = remote.type
        val payload = remote.payload(original)
        val uploads = mutableListOf<MdbxUpload>()
        val removed = mutableSetOf<String>()
        try {
            if (local?.files.orEmpty().portableContent() != remote.files.portableContent()) {
                require(remote.files.sumOf { it.sizeBytes } <= MdbxAttachmentLimits.MAX_BYTES)
                for (file in remote.files) uploads += MdbxUpload(file.fileName, file.mimeType, read(file))
                removed += original?.attachments.orEmpty().map { it.id }
            }
            val folder = ensurePath(remote.path, false)
            if (old != null && folder != old.folderId) write(MdbxChange.Move(old.copy(deleted = false), folder))
            write(MdbxChange.Entry(old?.id, folder, type, remote.title, payload, uploads, removed, createId = id.takeIf { old == null }))
        } finally { uploads.forEach { it.clear() } }
    }

    private fun NearbyRecord.payload(original: MdbxDetail?): String {
        val previous = original?.let { Json.parseToJsonElement(it.payload).jsonObject }.orEmpty()
        if (login != null) {
            require("data" !in previous && "password" !in previous && "passwordPlain" !in previous && "customFields" !in previous)
            val fields = Json.parseToJsonElement(MdbxLoginPayload.encode(null, login.mdbxDraft(), login.passwordHistory)).jsonObject
            val custom = previous["custom_fields"]?.jsonArray.orEmpty()
            val encoded = fields.toMutableMap()
            if (custom.size != (original?.let { MdbxLoginPayload.decode(it).fields.size } ?: 0) ||
                custom.any { it.jsonObject.keys.any { key -> key !in setOf("title", "value", "is_protected") } }) {
                // Preserve provider metadata when editing values. Reject ambiguous replacements.
                val patched = MdbxLoginPayload.encode(checkNotNull(original), login.mdbxDraft())
                encoded["custom_fields"] = Json.parseToJsonElement(patched).jsonObject.getValue("custom_fields")
            }
            return JsonObject(previous - "custom_fields" - "password_history" - "passwordHistory" + encoded +
                ("is_favorite" to JsonPrimitive(login.isFavorite))).toString()
        }
        val next = checkNotNull(secure).nearbyPayload().toMutableMap()
        val raw = previous["item_data"]?.jsonPrimitive?.content
        if (raw != null && raw.trimStart().startsWith("{")) {
            val old = Json.parseToJsonElement(raw).jsonObject
            val updated = Json.parseToJsonElement(next.getValue("item_data").jsonPrimitive.content).jsonObject
            next["item_data"] = JsonPrimitive(JsonObject(old + updated).toString())
        }
        return JsonObject(previous + next).toString()
    }

    override suspend fun refresh() = reload()
}
