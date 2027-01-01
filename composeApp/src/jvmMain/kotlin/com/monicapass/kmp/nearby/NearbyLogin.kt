package com.monicapass.kmp.nearby

import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultPasswordHistoryEntry
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.json.*

private val unsupported = listOf("authenticator_key", "ssh_key_data", "wifi_metadata", "credit_card_number_plain",
    "credit_card_holder", "credit_card_expiry", "credit_card_cvv_plain", "sso_provider")

internal fun VaultEntry.wireRow(clock: JsonObject? = null) = buildJsonObject {
    if (clock != null) put("observed_clock", clock)
    put("local_id", id)
    if (id.startsWith("nearby-")) put("global_id", id.removePrefix("nearby-"))
    put("scope", "local")
    put("guard", updatedAtEpochMillis.toString())
    put("deleted", isDeleted)
    putJsonObject("data") {
        put("trashed", isDeleted)
        putJsonArray("password_history") {
            passwordHistory.forEach { version ->
                addJsonObject {
                    put("password", version.password)
                    put("lastUsedAt", Instant.ofEpochMilli(version.lastUsedAtEpochMillis).toString())
                }
            }
        }
        put("title", title)
        put("folder", category.takeUnless { it == "未分类" }.orEmpty())
        put("entry_type", "login")
        put("login_type", "PASSWORD")
        put("username", username)
        put("password_plain", password)
        put("website", allWebsites.firstOrNull().orEmpty())
        put("notes", notes)
        put("app_package_name", appPackageName)
        put("app_name", appName)
        put("email", email)
        put("phone", phone)
        put("address_line", addressLine)
        put("city", city)
        put("state", state)
        put("zip_code", zipCode)
        put("country", country)
        unsupported.forEach { put(it, "") }
        put("is_archived", false)
        put("archived_at", JsonNull)
        putJsonArray("custom_fields") {
            customFields.forEachIndexed { index, field -> addJsonObject {
                put("title", field.title)
                put("value", field.value)
                put("is_protected", field.isProtected || field.fieldType == VaultCustomField.FIELD_TYPE_PASSWORD)
                put("sort_order", index)
                put("field_type", field.fieldType)
                put("placeholder", field.placeholder)
                put("is_required", field.isRequired)
                field.presetId?.let { put("preset_id", it) }
            } }
        }
        putJsonObject("extensions") { put("is_favorite", isFavorite) }
    }
}

internal fun JsonObject.toLogin(): VaultEntry? {
    val trashed = (get("deleted") as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull ?: return null
    val data = get("data") as? JsonObject ?: return null
    if (data["entry_type"] != JsonPrimitive("login") || data["login_type"] != JsonPrimitive("PASSWORD") ||
        data["is_archived"] != JsonPrimitive(false) || (data["trashed"] ?: JsonPrimitive(false)) != JsonPrimitive(trashed) ||
        unsupported.any { data[it] != JsonPrimitive("") }) return null
    val fields = (data["custom_fields"] as? JsonArray ?: return null).also { require(it.size <= 1024) }
        .mapIndexed { index, value ->
            val field = value.jsonObject
            VaultCustomField(UUID.randomUUID().toString(), field.string("title"), field.string("value"),
                field.getValue("is_protected").jsonPrimitive.boolean, field["sort_order"]?.jsonPrimitive?.int ?: index,
                presetId = field["preset_id"]?.jsonPrimitive?.contentOrNull, fieldType = field.string("field_type", "TEXT"),
                placeholder = field.string("placeholder", ""), isRequired = field["is_required"]?.jsonPrimitive?.boolean ?: false)
        }.sortedBy { it.sortOrder }
    val extras = data["extensions"] as? JsonObject ?: return null
    if (listOf("bound_note_entry_id", "sso_ref_entry_id", "passkey_bindings", "password_group_id").any {
            extras[it] != null && extras[it] != JsonNull && extras[it] != JsonPrimitive("")
        }) return null
    fun field(key: String) = data.getValue(key).jsonPrimitive.also { require(it.isString) }.content
    val history = (data["password_history"] ?: JsonArray(emptyList())) as? JsonArray ?: return null
    val versions = history.map { item ->
        val version = item as? JsonObject ?: return null
        val secret = (version["password"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
        val time = (version["lastUsedAt"] ?: version["last_used_at"]) as? JsonPrimitive ?: return null
        val millis = if (time.isString) runCatching { Instant.parse(time.content).toEpochMilli() }.getOrNull() else time.longOrNull
        VaultPasswordHistoryEntry(UUID.randomUUID().toString(), secret, millis ?: return null)
    }
    val now = System.currentTimeMillis()
    return VaultEntry(id = "nearby-" + getValue("id").jsonPrimitive.content,
        customFields = fields, isDeleted = trashed, deletedAtEpochMillis = now.takeIf { trashed }, passwordHistory = versions,
        title = field("title"), username = field("username"), password = field("password_plain"),
        website = field("website"), notes = field("notes"), category = field("folder").ifBlank { "未分类" },
        isFavorite = extras["is_favorite"] == JsonPrimitive(true), appPackageName = field("app_package_name"),
        appName = field("app_name"), email = field("email"), phone = field("phone"), addressLine = field("address_line"),
        city = field("city"), state = field("state"), zipCode = field("zip_code"), country = field("country"),
        createdAtEpochMillis = now, updatedAtEpochMillis = now).takeIf { it.title.isNotBlank() && it.password.isNotEmpty() }
}
