package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.*
import kotlinx.serialization.json.*
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

private val archiveJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
private val secureDirectories = mapOf("notes" to "NOTE", "totp" to "TOTP", "authenticators" to "TOTP",
    "bank_cards" to "BANK_CARD", "documents" to "DOCUMENT", "billing_addresses" to "BILLING_ADDRESS", "payment_accounts" to "PAYMENT_ACCOUNT")
private val payloadKeys = mapOf("NOTE" to "note", "TOTP" to "authenticator", "BANK_CARD" to "bankCard",
    "DOCUMENT" to "document", "BILLING_ADDRESS" to "billingAddress", "PAYMENT_ACCOUNT" to "paymentAccount")
private val dateKeys = mapOf("createdAt" to "createdAtEpochMillis", "updatedAt" to "updatedAtEpochMillis",
    "deletedAt" to "deletedAtEpochMillis", "archivedAt" to "archivedAtEpochMillis")
private val providerKeys = setOf("keepassDatabaseId", "keepassGroupPath", "keepassEntryUuid", "keepassGroupUuid",
    "bitwardenVaultId", "bitwardenCipherId", "bitwardenFolderId", "bitwardenRevisionDate", "mdbxDatabaseId", "mdbxFolderId")

private fun recordFamily(path: String): String? = path.split('/').dropLast(1).lastOrNull { it == "passwords" || it in secureDirectories }
internal fun isAndroidRecordPath(path: String): Boolean = path.endsWith(".json") && recordFamily(path) != null

internal fun isAndroidAssetPath(path: String): Boolean = path.split('/').dropLast(1).any {
    it in setOf("passkeys", "keepass", "steam_mafiles", "monica_config", "attachments", "attachments_portable", "password_icons")
} || path in setOf("native_api_tokens.json", "common_accounts.json", "timeline_history.json")

internal fun retainAndroidArchiveAssets(files: Map<String, ByteArray>, authenticated: Boolean): Map<String, String> {
    require(authenticated || files.keys.none { path ->
        path.split('/').dropLast(1).any { it in setOf("passkeys", "keepass", "steam_mafiles", "monica_config", "attachments", "attachments_portable") } ||
            path == "native_api_tokens.json" || path == "common_accounts.json"
    }) { "Private assets require an encrypted Android archive" }
    return files.mapValues { Base64.getEncoder().encodeToString(it.value) }
}

internal fun retainedAndroidAssetPreview(paths: Collection<String>): List<MonicaMigrationSkippedItem> =
    paths.mapIndexed { index, path -> MonicaMigrationSkippedItem(index + 1, null, "RETAINED_ASSET", path,
        "保留在加密库并可重新导出；平台密钥、原生库或设置未在本机自动启用") }

internal fun validateAndroidArchiveManifest(files: Map<String, ByteArray>) {
    files["database_export.json"]?.let { bytes ->
        val marker = archiveJson.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)).jsonObject
        require(marker["version"]?.jsonPrimitive?.int == 1) { "Unsupported Android database export version" }
        marker["nativeTokenCount"]?.let { count ->
            require(count is JsonPrimitive && !count.isString && count.intOrNull != null && count.int >= 0) { "Invalid native token count" }
            val actual = files["native_api_tokens.json"]?.let { tokens -> archiveJson.parseToJsonElement(tokens.decodeToString(throwOnInvalidSequence = true)).jsonArray.size } ?: 0
            require(actual == count.int) { "Android archive native token file is incomplete" }
        }
    }
}

/** Parse modern records first; CSV is only used when no modern records are present. */
internal fun decodeAndroidArchiveFiles(files: Map<String, ByteArray>, now: Long, authenticated: Boolean): MonicaAndroidMigrationResult {
    require(now >= 0)
    val passwords = mutableListOf<JsonObject>()
    val items = mutableListOf<Pair<String, JsonObject>>()
    val consumed = mutableSetOf<String>()
    fun objectAt(path: String) = archiveJson.parseToJsonElement(files.getValue(path).decodeToString(throwOnInvalidSequence = true)).jsonObject
    validateAndroidArchiveManifest(files)
    for (path in files.keys.filter(::isAndroidRecordPath)) {
        val raw = objectAt(path)
        if (recordFamily(path) == "passwords") passwords += raw
        else items += secureDirectories.getValue(recordFamily(path)!!) to raw
        consumed += path
    }
    for ((path, type) in listOf("trash/trash_passwords.json" to "PASSWORD", "trash/trash_secure_items.json" to "SECURE")) {
        files[path]?.let { bytes ->
            for (element in archiveJson.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)).jsonArray) {
                val raw = JsonObject(element.jsonObject + ("isDeleted" to JsonPrimitive(true)))
                if (type == "PASSWORD") passwords += raw else items += raw.string("itemType") to raw
            }
            consumed += path
        }
    }
    fun checkedIds(records: List<JsonObject>, kind: String): Map<Long, String> {
        val ids = records.map { it.requiredId() }
        require(ids.size == ids.distinct().size) { "Duplicate Android $kind ID" }
        return ids.associateWith { "android-$kind:$it" }
    }
    val passwordIds = checkedIds(passwords, "password")
    val passkeys = files.keys.filter { "passkeys" in it.split('/').dropLast(1) && it.endsWith(".json") }.mapNotNull { path ->
        require(authenticated) { "Passkey private material requires encrypted import" }
        decodeAndroidPortablePasskey(objectAt(path), passwordIds, now)?.also { consumed += path }
    }
    require(passkeys.map { it.credentialId }.distinct().size == passkeys.size) { "Duplicate portable Passkey" }
    val itemIds = checkedIds(items.map { it.second }, "secure")
    val categories = linkedMapOf<String, VaultCategory>()
    files["categories.json"]?.let { bytes ->
        for (element in archiveJson.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)).jsonArray) {
            val raw = element.jsonObject
            val id = raw.requiredId()
            val name = raw.string("name")
            require(name.isNotBlank() && name !in categories) { "Invalid or duplicate Android category" }
            categories[name] = VaultCategory("android-category:$id", name, raw["sortOrder"]?.jsonPrimitive?.int ?: 0, legacyAndroidId = id)
        }
        require(categories.values.map { it.id }.distinct().size == categories.size)
        consumed += "categories.json"
    }
    fun category(raw: JsonObject): String? {
        val name = raw.string("categoryName").takeIf(String::isNotBlank) ?: return null
        return categories.getOrPut(name) { VaultCategory("android-category-name:$name", name) }.id
    }
    fun base(raw: JsonObject, id: String): MutableMap<String, JsonElement> = raw.toMutableMap().apply {
        put("id", JsonPrimitive(id)); put("legacyAndroidId", raw.getValue("id"))
        dateKeys.forEach { (old, new) -> raw[old]?.let { put(new, it) } }
        put("categoryId", category(raw)?.let(::JsonPrimitive) ?: JsonNull)
        put("androidBackupMetadata", raw)
        // Exported copies belong to the local vault, not to stale provider IDs from another installation.
        providerKeys.forEach(::remove)
        put("customFields", raw["customFields"] ?: JsonArray(emptyList()))
    }
    var entries = passwords.map { raw ->
        val value = base(raw, passwordIds.getValue(raw.requiredId()))
        value["category"] = JsonPrimitive(raw.string("categoryName").ifBlank { "未分类" })
        value["sourceLabel"] = JsonPrimitive("Monica Android")
        value["username"] = raw["username"] ?: JsonPrimitive("")
        value["password"] = raw["password"] ?: JsonPrimitive("")
        value["ssoRefEntryId"] = resolveImportLink(raw, "ssoRefEntryId", passwordIds)
        value["boundNoteId"] = resolveImportLink(raw, "boundNoteId", itemIds)
        value["customFields"] = JsonArray((raw["customFields"] as? JsonArray).orEmpty().mapIndexed { index, field ->
            JsonObject(field.jsonObject + mapOf("id" to JsonPrimitive("${passwordIds.getValue(raw.requiredId())}:field:$index"),
                "androidBackupMetadata" to field.jsonObject,
                "sortOrder" to (field.jsonObject["sortOrder"] ?: JsonPrimitive(index))))
        })
        rejectDeviceCiphertext(JsonObject(value.filterKeys { it in setOf("password", "authenticatorKey", "creditCardNumber", "creditCardCVV", "customFields") }))
        archiveJson.decodeFromJsonElement<VaultEntry>(JsonObject(value))
    }
    var secureItems = items.map { (type, raw) ->
        val payloadKey = payloadKeys[type] ?: error("Unsupported Android item type $type")
        val payload = archiveJson.parseToJsonElement(raw.string("itemData")).jsonObject.toMutableMap()
        rejectDeviceCiphertext(JsonObject(payload))
        if (type == "TOTP") payload["boundPasswordId"] = resolveImportLink(JsonObject(payload), "boundPasswordId", passwordIds)
        val value = base(raw, itemIds.getValue(raw.requiredId()))
        value["itemType"] = JsonPrimitive(if (type == "TOTP") "AUTHENTICATOR" else type)
        value[payloadKey] = JsonObject(payload)
        value["imageReferences"] = if (raw.string("imagePaths").isBlank()) JsonArray(emptyList())
            else archiveJson.parseToJsonElement(raw.string("imagePaths"))
        archiveJson.decodeFromJsonElement<VaultSecureItem>(JsonObject(value)).also { it.normalized(now) }
    }
    files["password_history.json"]?.let { bytes ->
        val histories = archiveJson.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)).jsonArray
        val byId = histories.mapIndexed { index, element ->
            val raw = element.jsonObject
            val owner = raw["entryId"]!!.jsonPrimitive.long
            require(owner in passwordIds) { "History owner missing from archive" }
            val password = raw.string("password")
            rejectDeviceCiphertext(JsonPrimitive(password))
            owner to VaultPasswordHistoryEntry("android-history:$index", password, raw["lastUsedAt"]!!.jsonPrimitive.long)
        }.groupBy({ it.first }, { it.second })
        entries = entries.map { it.copy(passwordHistory = byId[it.legacyAndroidId].orEmpty()) }
        consumed += "password_history.json"
    }
    val payloads = linkedMapOf<String, String>()
    val passwordAttachments = mutableMapOf<Long, MutableList<VaultAttachment>>()
    val itemAttachments = mutableMapOf<Long, MutableList<VaultAttachment>>()
    val manifestPath = "attachments_portable/attachments_portable.json"
    files[manifestPath]?.let {
        require(authenticated) { "Portable attachment import requires an encrypted Android archive" }
        val manifest = objectAt(manifestPath)
        require(manifest["version"]?.jsonPrimitive?.int == 2) { "Unsupported portable attachment version" }
        for ((index, element) in manifest["entries"]!!.jsonArray.withIndex()) {
            val raw = element.jsonObject
            val passwordId = raw.optionalLong("parentPasswordId")
            val itemId = raw.optionalLong("parentSecureItemId")
            require((passwordId != null).xor(itemId != null)) { "Ambiguous attachment owner" }
            require(if (passwordId != null) passwordId in passwordIds else itemId in itemIds) { "Attachment owner missing" }
            val path = raw.string("payloadPath")
            require(path.startsWith("attachments_portable/") && path != manifestPath) { "Invalid attachment payload path" }
            val bytes = files[path] ?: error("Attachment payload missing")
            require(bytes.size <= 32 * 1024 * 1024 && bytes.size.toLong() == raw["sizeBytes"]!!.jsonPrimitive.long) { "Attachment size differs" }
            val hash = sha256Hex(bytes)
            raw["sha256Hex"]?.takeUnless { it == JsonNull }?.let { expected -> require(hash.equals(expected.jsonPrimitive.content, true)) { "Attachment digest differs" } }
            val id = "android-attachment:$index"
            val attachment = VaultAttachment(id, VaultAttachment.SOURCE_LOCAL, raw.string("fileName"), raw.string("mimeType"),
                bytes.size.toLong(), sha256Hex = hash, downloadState = VaultAttachment.DOWNLOAD_DOWNLOADED,
                createdAtEpochMillis = raw["createdAt"]!!.jsonPrimitive.long, updatedAtEpochMillis = raw["updatedAt"]!!.jsonPrimitive.long,
                walletPhotoRole = raw["walletPhotoRole"]?.takeUnless { it == JsonNull }?.jsonPrimitive?.content)
            require(attachment.fileName.isNotBlank())
            (if (passwordId != null) passwordAttachments.getOrPut(passwordId) { mutableListOf() }
                else itemAttachments.getOrPut(itemId!!) { mutableListOf() }).add(attachment)
            payloads[id] = Base64.getEncoder().encodeToString(bytes)
            consumed += path
        }
        consumed += manifestPath
    }
    entries = entries.map { it.copy(attachments = passwordAttachments[it.legacyAndroidId].orEmpty()) }
    secureItems = secureItems.map { item ->
        val attachments = itemAttachments[item.legacyAndroidId].orEmpty()
        item.copy(attachments = attachments, imageReferences = item.imageReferences.map { reference ->
            attachments.singleOrNull { it.fileName == reference }?.id ?: reference
        })
    }
    val extras = files.filterKeys { it !in consumed && !isLegacyAndroidCsv(it.substringAfterLast('/')) && it != "database_export.json" }
    val data = PortableVaultData(exportedAtEpochMillis = now, entries = entries, secureItems = secureItems,
        categories = categories.values.toList(), passkeys = passkeys, attachmentPayloads = payloads,
        androidBackupExtras = retainAndroidArchiveAssets(extras, authenticated)).also { it.validate() }
    return MonicaAndroidMigrationResult(data, MonicaMigrationPreview("Monica Android ZIP backup", authenticated,
        entries.size, secureItems.size, passkeys.size, retainedAndroidAssetPreview(extras.keys)))
}

actual fun encodeAndroidArchive(data: PortableVaultData): ByteArray {
    data.validate()
    val files = linkedMapOf<String, ByteArray>()
    fun write(path: String, value: JsonElement) { files[path] = value.toString().encodeToByteArray() }
    val passwordIds = exportIds(data.entries.map { it.id to it.legacyAndroidId })
    val itemIds = exportIds(data.secureItems.map { it.id to it.legacyAndroidId })
    val categories = data.categories.associateBy { it.id }
    val categoryIds = exportIds(data.categories.map { it.id to it.legacyAndroidId })
    fun base(raw: JsonObject?, current: JsonObject, id: Long, categoryId: String?): MutableMap<String, JsonElement> =
        (raw.orEmpty() + current).toMutableMap().apply {
            remove("androidBackupMetadata"); remove("attachments"); remove("passwordHistory")
            providerKeys.forEach(::remove)
            put("id", JsonPrimitive(id))
            put("categoryId", categoryId?.let { categoryIds[it]?.let(::JsonPrimitive) } ?: JsonNull)
            dateKeys.forEach { (old, new) -> current[new]?.let { put(old, it) }; remove(new) }
            put("categoryName", categories[categoryId]?.name?.let(::JsonPrimitive) ?: JsonNull)
        }
    val history = mutableListOf<JsonElement>()
    val attachmentManifest = mutableListOf<JsonElement>()
    var attachmentIndex = 0
    fun attachments(values: List<VaultAttachment>, passwordId: Long?, itemId: Long?) {
        for (value in values.filterNot { it.isDeleted }) {
            require(value.source == VaultAttachment.SOURCE_LOCAL) { "Export provider attachments through their native database" }
            val bytes = Base64.getDecoder().decode(data.attachmentPayloads[value.id] ?: error("Attachment bytes missing from export"))
            require(bytes.size.toLong() == value.sizeBytes) { "Attachment size differs" }
            val hash = sha256Hex(bytes)
            require(value.sha256Hex == null || hash.equals(value.sha256Hex, true)) { "Attachment digest differs" }
            val path = "attachments_portable/attachment_${attachmentIndex++}.bin"
            files[path] = bytes
            attachmentManifest += buildJsonObject {
                put("parentPasswordId", passwordId?.let(::JsonPrimitive) ?: JsonNull)
                put("parentSecureItemId", itemId?.let(::JsonPrimitive) ?: JsonNull)
                put("fileName", value.fileName); put("mimeType", value.mimeType); put("sizeBytes", value.sizeBytes)
                put("sha256Hex", hash); put("payloadPath", path)
                put("createdAt", value.createdAtEpochMillis); put("updatedAt", value.updatedAtEpochMillis)
                put("walletPhotoRole", value.walletPhotoRole?.let(::JsonPrimitive) ?: JsonNull)
            }
        }
    }
    val trashPasswords = mutableListOf<JsonElement>()
    val trashItems = mutableListOf<JsonElement>()
    for (entry in data.entries) {
        val value = base(entry.androidBackupMetadata, archiveJson.encodeToJsonElement(entry).jsonObject, passwordIds.getValue(entry.id), entry.categoryId)
        value["categoryName"] = JsonPrimitive(categories[entry.categoryId]?.name ?: entry.category)
        value["boundNoteId"] = resolveExportLink(entry.boundNoteId, itemIds)
        value["ssoRefEntryId"] = resolveExportLink(entry.ssoRefEntryId, passwordIds)
        value["customFields"] = JsonArray(entry.customFields.map { field ->
            JsonObject(field.androidBackupMetadata.orEmpty() + archiveJson.encodeToJsonElement(field).jsonObject.filterKeys { it != "androidBackupMetadata" })
        })
        if (entry.isDeleted) trashPasswords += JsonObject(value)
        else write("passwords/password_${passwordIds.getValue(entry.id)}.json", JsonObject(value))
        for (record in entry.passwordHistory) history += buildJsonObject {
            put("entryId", passwordIds.getValue(entry.id)); put("password", record.password); put("lastUsedAt", record.lastUsedAtEpochMillis)
        }
        attachments(entry.attachments, passwordIds.getValue(entry.id), null)
    }
    for (item in data.secureItems) {
        val type = if (item.itemType == VaultSecureItemType.AUTHENTICATOR) "TOTP" else item.itemType.name
        val key = payloadKeys.getValue(type)
        val current = archiveJson.encodeToJsonElement(item).jsonObject
        val value = base(item.androidBackupMetadata, current, itemIds.getValue(item.id), item.categoryId)
        val oldPayload = item.androidBackupMetadata?.get("itemData")?.jsonPrimitive?.contentOrNull?.let {
            archiveJson.parseToJsonElement(it).jsonObject
        }.orEmpty()
        val payload = (oldPayload + current.getValue(key).jsonObject).toMutableMap()
        if (type == "TOTP") {
            payload["boundPasswordId"] = resolveExportLink(item.authenticator?.boundPasswordId, passwordIds)
            payload["categoryId"] = item.categoryId?.let { categoryIds[it]?.let(::JsonPrimitive) } ?: JsonNull
            payload["keepassDatabaseId"] = JsonNull
        }
        payloadKeys.values.forEach(value::remove)
        value["itemType"] = JsonPrimitive(type)
        value["itemData"] = JsonPrimitive(JsonObject(payload).toString())
        value["imagePaths"] = JsonPrimitive(JsonArray(item.imageReferences.map { reference ->
            JsonPrimitive(item.attachments.singleOrNull { it.id == reference }?.fileName ?: reference)
        }).toString())
        if (item.isDeleted) trashItems += JsonObject(value)
        else write("${secureDirectories.entries.first { it.value == type }.key}/item_${itemIds.getValue(item.id)}.json", JsonObject(value))
        attachments(item.attachments, null, itemIds.getValue(item.id))
    }
    if (history.isNotEmpty()) write("password_history.json", JsonArray(history))
    if (data.categories.isNotEmpty()) {
        write("categories.json", JsonArray(data.categories.map { category -> buildJsonObject {
            put("id", categoryIds.getValue(category.id)); put("name", category.name); put("sortOrder", category.sortOrder)
        } }))
    }
    if (trashPasswords.isNotEmpty()) write("trash/trash_passwords.json", JsonArray(trashPasswords))
    if (trashItems.isNotEmpty()) write("trash/trash_secure_items.json", JsonArray(trashItems))
    if (attachmentManifest.isNotEmpty()) write("attachments_portable/attachments_portable.json",
        buildJsonObject { put("version", 2); put("entries", JsonArray(attachmentManifest)) })
    // Unsupported platform assets remain verbatim. Re-export is always enclosed in password-authenticated encryption.
    for ((path, encoded) in data.androidBackupExtras) {
        validateAndroidArchivePath(path)
        require(path !in files && !isAndroidRecordPath(path)) { "Retained asset collides with current records" }
        val bytes = Base64.getDecoder().decode(encoded)
        if ("passkeys" in path.split('/').dropLast(1) && path.endsWith(".json")) {
            try {
                val raw = archiveJson.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true)).jsonObject
                val oldId = raw.optionalLong("boundPasswordId")
                val matching = oldId?.let { id -> data.entries.filter { it.androidBackupMetadata?.optionalLong("id") == id } }.orEmpty()
                require(matching.size <= 1) { "Ambiguous retained Passkey owner" }
                val mapped = matching.singleOrNull()?.let { passwordIds.getValue(it.id) }
                // Never bind an orphaned retained key to an unrelated record that received its former number.
                files[path] = JsonObject(raw + ("boundPasswordId" to (mapped?.let(::JsonPrimitive) ?: JsonNull))).toString().encodeToByteArray()
            } finally { bytes.fill(0) }
        } else files[path] = bytes
    }
    for ((index, passkey) in data.passkeys.withIndex()) {
        val path = "passkeys/kmp_passkey_$index.json"
        require(path !in files) { "Retained Passkey path collides with export" }
        write(path, encodeAndroidPortablePasskey(passkey, passwordIds))
    }
    val nativeCount = files["native_api_tokens.json"]?.let { archiveJson.parseToJsonElement(it.decodeToString()).jsonArray.size } ?: 0
    write("database_export.json", buildJsonObject { put("version", 1); put("source", "LOCAL"); put("nativeTokenCount", nativeCount) })
    val output = ByteArrayOutputStream()
    try {
        require(files.values.sumOf { it.size.toLong() } <= 64L * 1024 * 1024) { "Android archive is too large" }
        ZipOutputStream(output).use { zip ->
            for ((path, bytes) in files) { validateAndroidArchivePath(path); zip.putNextEntry(ZipEntry(path)); zip.write(bytes); zip.closeEntry() }
        }
        return output.toByteArray()
    } finally { files.values.forEach { it.fill(0) } }
}

internal fun validateAndroidArchivePath(path: String) {
    require(path.isNotBlank() && !path.startsWith('/') && !path.contains('\\') && !path.contains(':') &&
        path.split('/').none { it == ".." || it == "." || it.isBlank() } && '\u0000' !in path) { "Unsafe Android archive path" }
}
private fun JsonObject.string(key: String): String = this[key]?.takeUnless { it == JsonNull }?.jsonPrimitive?.content ?: ""
private fun JsonObject.optionalLong(key: String): Long? = this[key]?.takeUnless { it == JsonNull }?.jsonPrimitive?.long
private fun JsonObject.requiredId(): Long = this["id"]!!.jsonPrimitive.long.also { require(it > 0) { "Invalid Android record ID" } }
private fun resolveImportLink(raw: JsonObject, key: String, ids: Map<Long, String>): JsonElement =
    raw.optionalLong(key)?.let { JsonPrimitive(ids[it] ?: error("Missing Android relationship target: $key")) } ?: JsonNull
private fun resolveExportLink(id: String?, ids: Map<String, Long>): JsonElement =
    id?.let { JsonPrimitive(ids[it] ?: error("Missing relationship target in export")) } ?: JsonNull
private fun exportIds(values: List<Pair<String, Long?>>): Map<String, Long> {
    val reserved = values.mapNotNull { it.second?.takeIf { id -> id > 0 } }.toMutableSet()
    val used = mutableSetOf<Long>()
    var next = 1L
    return values.associate { (id, legacy) ->
        val resolved = if (legacy != null && legacy > 0 && used.add(legacy)) legacy else {
            while (next in reserved || next in used) next++
            next.also { used += it; next++ }
        }
        id to resolved
    }
}
private fun sha256Hex(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 255) }
private fun rejectDeviceCiphertext(element: JsonElement) {
    when (element) {
        is JsonObject -> element.values.forEach(::rejectDeviceCiphertext)
        is JsonArray -> element.forEach(::rejectDeviceCiphertext)
        is JsonPrimitive -> require(listOf("MDK|", "V2|", "C2|", "AU|", "CP|").none { element.content.startsWith(it) }) {
            "Device-bound field ciphertext requires a portable Android export"
        }
    }
}
