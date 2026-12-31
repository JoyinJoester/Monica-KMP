package com.monicapass.kmp.nearby

import com.monicapass.kmp.domain.VaultEntry
import kotlinx.serialization.json.*

private val unsupported = listOf("authenticator_key", "ssh_key_data", "wifi_metadata", "credit_card_number_plain",
    "credit_card_holder", "credit_card_expiry", "credit_card_cvv_plain", "sso_provider")

internal fun VaultEntry.wireRow() = buildJsonObject {
    put("local_id", id)
    if (id.startsWith("nearby-")) put("global_id", id.removePrefix("nearby-"))
    put("scope", "local")
    put("guard", updatedAtEpochMillis.toString())
    put("deleted", false)
    putJsonObject("data") {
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
        putJsonArray("custom_fields") {}
        putJsonObject("extensions") { put("is_favorite", isFavorite) }
    }
}

internal fun JsonObject.toLogin(): VaultEntry? {
    if (get("deleted") != JsonPrimitive(false)) return null
    val data = get("data") as? JsonObject ?: return null
    if (data["entry_type"] != JsonPrimitive("login") || data["login_type"] != JsonPrimitive("PASSWORD") ||
        data["is_archived"] != JsonPrimitive(false) || data["trashed"] == JsonPrimitive(true) ||
        data["custom_fields"] != JsonArray(emptyList()) || unsupported.any { data[it] != JsonPrimitive("") } ||
        data["assets"]?.let { it != JsonArray(emptyList()) } == true) return null
    val extras = data["extensions"] as? JsonObject ?: return null
    if (listOf("bound_note_entry_id", "sso_ref_entry_id", "passkey_bindings", "password_group_id").any {
            extras[it] != null && extras[it] != JsonNull && extras[it] != JsonPrimitive("")
        }) return null
    fun field(key: String) = data.getValue(key).jsonPrimitive.also { require(it.isString) }.content
    val now = System.currentTimeMillis()
    return VaultEntry(id = "nearby-" + getValue("id").jsonPrimitive.content,
        title = field("title"), username = field("username"), password = field("password_plain"),
        website = field("website"), notes = field("notes"), category = field("folder").ifBlank { "未分类" },
        isFavorite = extras["is_favorite"] == JsonPrimitive(true), appPackageName = field("app_package_name"),
        appName = field("app_name"), email = field("email"), phone = field("phone"), addressLine = field("address_line"),
        city = field("city"), state = field("state"), zipCode = field("zip_code"), country = field("country"),
        createdAtEpochMillis = now, updatedAtEpochMillis = now).takeIf { it.title.isNotBlank() && it.password.isNotEmpty() }
}
