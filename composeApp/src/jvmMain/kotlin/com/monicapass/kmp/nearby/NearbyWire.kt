package com.monicapass.kmp.nearby

import com.monicapass.kmp.domain.*
import java.util.UUID
import kotlinx.serialization.json.*

private val commonFields = setOf("entry_type", "title", "folder", "folder_path", "assets", "trashed")
private val loginFields = commonFields + setOf("login_type", "password_history", "username", "password_plain", "website",
    "notes", "app_package_name", "app_name", "email", "phone", "address_line", "city", "state", "zip_code", "country",
    "authenticator_key", "ssh_key_data", "wifi_metadata", "credit_card_number_plain", "credit_card_holder",
    "credit_card_expiry", "credit_card_cvv_plain", "sso_provider", "is_archived", "archived_at", "custom_fields", "extensions")

// Preserve unknown JSON (including unsigned integers) on edits returned to the
// originating peer. Never promote these fields into another peer's snapshot.
internal fun JsonObject.wireExtras(): JsonObject? {
    val data = getValue("data").jsonObject
    val login = data.string("entry_type") == "login"
    val extra = data.filterKeys { if (login) it !in loginFields else it !in commonFields && it != "payload" }.toMutableMap()
    if (login) {
        val extensions = data.getValue("extensions").jsonObject - "is_favorite"
        if (extensions.isNotEmpty()) extra["extensions"] = JsonObject(extensions)
    }
    return JsonObject(extra).takeIf { it.isNotEmpty() }
}

internal fun NearbyRecord.wireFor(peer: NearbyPeer): JsonObject {
    val row = wire(peer.clocks[id], peer.fullVault)
    val extra = peer.wireExtras[id] ?: return row
    if (trash != null || !peer.rtc) return row
    val data = row.getValue("data").jsonObject
    val merged = buildJsonObject {
        extra.forEach { (key, value) -> put(key, value) }
        data.forEach { (key, value) -> put(key, value) }
        if (login != null && "extensions" in extra) {
            put("extensions", JsonObject(extra.getValue("extensions").jsonObject + data.getValue("extensions").jsonObject))
        }
    }
    return JsonObject(row + ("data" to merged))
}

internal fun NearbyRecord.wire(clock: JsonObject?, fullVault: Boolean = false): JsonObject {
    if (trash != null) return buildJsonObject {
        if (clock != null) put("observed_clock", clock)
        put("local_id", id)
        put("global_id", id)
        put("scope", "local")
        put("guard", "trash")
        put("deleted", true)
        put("trash_previous", trash.type)
        putJsonObject("data") { put("trashed", true) }
    }
    val base = login?.wireRow(clock)
    return buildJsonObject {
        if (base != null) base.forEach { (k, v) -> put(k, v) } else {
            if (clock != null) put("observed_clock", clock)
            put("local_id", id)
            if (folderId != null) put("global_id", path.last().id)
            else if (imported) put("global_id", id.removePrefix("nearby-"))
            put("scope", "local")
            put("guard", secure?.updatedAtEpochMillis?.toString() ?: path.last().id)
            put("deleted", isDeleted)
        }
        if (nativeId != null) put("global_id", nativeId)
        putJsonObject("data") {
            if (base != null) base.getValue("data").jsonObject.forEach { (k, v) -> put(k, v) } else {
                put("title", title)
                put("trashed", isDeleted)
                put("folder", path.lastOrNull()?.title.orEmpty())
                put("entry_type", secure?.let { nearbyTypes.getValue(it.itemType) } ?: "folder")
                put("payload", secure?.nearbyPayload() ?: buildJsonObject { put("path", Json.encodeToJsonElement(path)) })
            }
            if (path.isNotEmpty() && folderId == null) {
                put("folder_path", Json.encodeToJsonElement(path))
                put("folder", path.last().title)
            }
            // Android treats an absent array as "leave attachments alone".
            if (files.isNotEmpty() || fullVault && folderId == null) putJsonArray("assets") {
                files.forEach { file -> addJsonObject {
                    put("id", checkNotNull(file.sha256Hex).lowercase())
                    put("attachment_id", UUID.nameUUIDFromBytes(file.id.encodeToByteArray()).toString())
                    put("file_name", file.fileName)
                    put("media_type", file.mimeType)
                    put("size", file.sizeBytes)
                    file.walletPhotoRole?.let { put("wallet_photo_role", it) }
                    if (secure?.imageReferences?.any { it == file.id || it == file.localPath } == true) put("image", true)
                } }
            }
        }
    }
}

private val hashPattern = Regex("[a-f0-9]{64}")

internal fun JsonObject.toNearbyRecord(fullVault: Boolean): NearbyRecord? {
    val data = getValue("data").jsonObject
    val type = data.string("entry_type")
    if (data["relations"]?.let { it != JsonNull && it != JsonArray(emptyList()) && it != JsonObject(emptyMap()) } == true) return null
    if (type != "login" && type != "folder" && type !in nearbyTypes.values) return null
    if (!fullVault && (type != "login" || data["assets"]?.jsonArray?.isNotEmpty() == true ||
        data["custom_fields"]?.jsonArray?.isNotEmpty() == true)) return null
    val id = "nearby-" + string("id")
    val deleted = getValue("deleted").jsonPrimitive.boolean
    require((data["trashed"] ?: JsonPrimitive(false)) == JsonPrimitive(deleted))
    val payload = data["payload"]?.jsonObject
    val nodes = if (type == "folder") payload?.get("path") else data["folder_path"]
    val seen = hashSetOf<String>()
    val path = buildList<VaultFolderNode> {
        for (value in nodes?.jsonArray.orEmpty()) {
            val node = value.jsonObject
            val uuid = node.string("id")
            val parent = node["parent"]?.jsonPrimitive?.contentOrNull
            val name = node.string("title")
            require(size < 128 && UUID.fromString(uuid).toString().equals(uuid, true) && seen.add(uuid))
            require(name.isNotBlank() && name.length <= 4096 && parent == lastOrNull()?.id)
            add(VaultFolderNode(uuid, name, parent))
        }
    }
    if (type == "folder") {
        require(path.lastOrNull()?.id == string("id"))
        return NearbyRecord(path = path, folderId = id, folderDeleted = deleted)
    }
    val now = System.currentTimeMillis()
    val images = mutableListOf<String>()
    val files = data["assets"]?.jsonArray.orEmpty().also { require(it.size <= 128) }.map { asset ->
        val descriptor = asset.jsonObject
        if (descriptor["icon"] == JsonPrimitive(true)) return null
        val hash = descriptor.string("id").lowercase()
        val name = descriptor.string("file_name")
        require(hashPattern.matches(hash) && name !in listOf(".", "..") && name.none { it in "/\\:\u0000" })
        val ref = UUID.randomUUID().toString()
        if (descriptor["image"] == JsonPrimitive(true)) images.add(ref)
        VaultAttachment(ref, VaultAttachment.SOURCE_LOCAL, name, descriptor.string("media_type"),
            descriptor.getValue("size").jsonPrimitive.long, hash, createdAtEpochMillis = now, updatedAtEpochMillis = now,
            walletPhotoRole = descriptor["wallet_photo_role"]?.jsonPrimitive?.contentOrNull?.takeIf { it in listOf("FRONT", "BACK") })
    }
    require(files.portableFiles())
    if (type == "login") return NearbyRecord(login = toLogin()?.copy(attachments = files) ?: return null, path = if (fullVault) path else emptyList())
    val item = requireNotNull(payload).nearbySecure(type, id, data.string("title"), now)
    return NearbyRecord(secure = item.copy(attachments = files, imageReferences = images, isDeleted = deleted,
        deletedAtEpochMillis = now.takeIf { deleted }), path = path)
}
