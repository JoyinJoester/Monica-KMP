package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.*
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlinx.serialization.json.*

private fun JsonObject.text(name: String) = get(name)?.jsonPrimitive?.contentOrNull.orEmpty()
private fun JsonObject.objects(name: String) = get(name)?.takeUnless { it == JsonNull }?.jsonArray.orEmpty().map { it.jsonObject }
private fun JsonObject.millis(name: String, fallback: Long) = text(name).takeIf(String::isNotEmpty)?.let {
    Math.multiplyExact(it.toLong(), 1000L)
} ?: fallback

// Never resolve an archive name against the local filesystem.
internal actual fun readOnePassword(bytes: ByteArray, now: Long): PortableVaultData {
    val files = mutableMapOf<String, ByteArray>()
    val chunk = ByteArray(32768)
    var total = 0
    try {
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val name = zip.nextEntry?.name ?: break
                if (name == "files/" || name == "files") {
                    require(zip.read() == -1)
                    continue
                }
                require(files.size < 10000 && name.length <= 2048 && name !in files)
                require(name == "export.data" || name == "export.attributes" ||
                    (name.startsWith("files/") && name.substringAfter('/').none { it in "/\\\u0000" }))
                val limit = if (name == "export.attributes") 65536 else ExchangeReadLimits.ATTACHMENT
                val output = ByteArrayOutputStream()
                while (true) {
                    val n = zip.read(chunk)
                    if (n < 0) break
                    total += n
                    require(output.size() + n <= limit && total <= ExchangeReadLimits.JSON)
                    output.write(chunk, 0, n)
                }
                files[name] = output.toByteArray()
            }
        }
        fun json(name: String) = Json.parseToJsonElement(files.getValue(name).decodeToString(throwOnInvalidSequence = true)).jsonObject
        require(json("export.attributes").text("version") == "3")
        val payloads = mutableMapOf<String, String>()
        val usedDocuments = mutableSetOf<String>()
        val entries = mutableListOf<VaultEntry>()
        for (account in json("export.data").getValue("accounts").jsonArray) {
            for (vault in account.jsonObject.objects("vaults")) {
                for (item in vault.objects("items")) {
                    require(entries.size < 100_000)
                    entries += onePasswordEntry(item, files, payloads, usedDocuments, now)
                }
            }
        }
        require(entries.isNotEmpty())
        return PortableVaultData(exportedAtEpochMillis = now, entries = entries, attachmentPayloads = payloads)
    } finally {
        chunk.fill(0)
        files.values.forEach { it.fill(0) }
    }
}

private fun onePasswordEntry(item: JsonObject, files: Map<String, ByteArray>, payloads: MutableMap<String, String>,
    usedDocuments: MutableSet<String>, now: Long): VaultEntry {
    val details = item.getValue("details").jsonObject
    val overview = item.getValue("overview").jsonObject
    val created = item.millis("createdAt", now)
    val updated = item.millis("updatedAt", created)
    val attachments = mutableListOf<VaultAttachment>()
    val fields = mutableListOf<VaultCustomField>()
    fun id() = UUID.randomUUID().toString()
    fun document(doc: JsonObject) {
        val name = doc.text("fileName")
        val key = doc.text("documentId")
        require(name.isNotBlank() && name !in setOf(".", "..") && name.none { it in "/\\\u0000" })
        require(key.isNotBlank() && "___" !in key && key.none { it in "/\\" })
        val prefix = "files/" + key + "___"
        val path = if (prefix + name in files) prefix + name else files.keys.single { it.startsWith(prefix) }
        require(usedDocuments.add(path))
        val content = files.getValue(path)
        require(doc.text("decryptedSize").let { it.isEmpty() || it.toLong() == content.size.toLong() })
        val fileId = id()
        payloads[fileId] = Base64.getEncoder().encodeToString(content)
        attachments += VaultAttachment(fileId, VaultAttachment.SOURCE_LOCAL, name, sizeBytes = content.size.toLong(),
            createdAtEpochMillis = created, updatedAtEpochMillis = updated)
    }
    val urls = mutableListOf(overview.text("url"))
    urls += overview.objects("urls").map { it.text("url") }
    var username: String? = null
    var password: String? = null
    var otp = ""
    for (login in details.objects("loginFields")) {
        val value = login.text("value")
        when {
            login.text("designation") == "username" && username == null -> username = value
            login.text("designation") == "password" && password == null -> password = value
            else -> fields += VaultCustomField(id(), login.text("name").ifBlank { "1Password" }, value, true)
        }
    }
    details["documentAttributes"]?.takeUnless { it == JsonNull }?.let { document(it.jsonObject) }
    for (section in details.objects("sections")) {
        for (field in section.objects("fields")) {
            val title = field.text("title").ifBlank { field.text("id").ifBlank { "1Password" } }
            val label = listOf(section.text("title"), title).filter(String::isNotBlank).joinToString(" · ")
            val raw = field.getValue("value")
            val pair = (raw as? JsonObject)?.entries?.singleOrNull()
            val value = pair?.value ?: raw
            val text = when {
                pair?.key in setOf("file", "document") -> {
                    document(value.jsonObject)
                    value.jsonObject.text("fileName")
                }
                value is JsonPrimitive -> value.contentOrNull.orEmpty()
                pair?.key == "email" -> value.jsonObject.text("email_address").ifBlank { value.toString() }
                else -> value.toString()
            }
            val hidden = field.text("guarded") == "true" || pair?.key !in setOf("string", "email", "url", "phone")
            if (pair?.key == "totp" && otp.isEmpty()) otp = text
            if (pair?.key == "url" && !hidden) urls += text
            fields += VaultCustomField(id(), label, text, hidden)
        }
    }
    val websites = urls.filter(String::isNotBlank).distinct()
    return VaultEntry(id(), overview.text("title").ifBlank { item.text("uuid") }, username.orEmpty(), password ?: details.text("password"),
        website = websites.firstOrNull().orEmpty(), websites = websites.drop(1), notes = details.text("notesPlain"),
        isFavorite = (item.text("favIndex").toIntOrNull() ?: 0) > 0, isArchived = item.text("state") == "archived",
        createdAtEpochMillis = created, updatedAtEpochMillis = updated, customFields = fields, attachments = attachments,
        hasAuthenticator = otp.isNotBlank(), authenticatorKey = otp, passwordHistory = details.objects("passwordHistory").map {
            VaultPasswordHistoryEntry(id(), it.text("value"), it.millis("time", updated))
        })
}
