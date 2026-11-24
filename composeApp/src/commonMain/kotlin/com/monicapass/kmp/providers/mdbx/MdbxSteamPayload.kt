package com.monicapass.kmp.providers.mdbx

import com.monicapass.kmp.exchange.SteamMaFileParser
import com.monicapass.kmp.exchange.SteamMaFilePayload
import kotlinx.serialization.json.*

/** Android SteamMdbxAccountStore wrapper, retaining the original vendor maFile. */
object MdbxSteamPayload {
    private val wrapperKeys = listOf("mafile_json", "maFileJson", "mafile", "maFile", "content", "raw_json", "rawJson")

    /** Patch each equivalent wrapper while retaining type, folder, unknown metadata and attachments. */
    fun sessionChange(detail: MdbxDetail, authenticated: com.monicapass.kmp.steam.SteamAuthenticatedSession): MdbxChange.Entry =
        accountChange(detail, authenticated, false)
    fun completeIdentity(detail: MdbxDetail, authenticated: com.monicapass.kmp.steam.SteamAuthenticatedSession): MdbxChange.Entry =
        accountChange(detail, authenticated, true)
    private fun accountChange(detail: MdbxDetail, authenticated: com.monicapass.kmp.steam.SteamAuthenticatedSession,
        completeIdentity: Boolean): MdbxChange.Entry {
        com.monicapass.kmp.steam.requireUnambiguousSteamJson(detail.payload)
        val original = decode(detail)
        val bytes = if (completeIdentity) com.monicapass.kmp.steam.SteamMaFileSessionUpdate.completeIdentity(original, authenticated, 1024 * 1024)
            else com.monicapass.kmp.steam.SteamMaFileSessionUpdate.encode(original, authenticated, 1024 * 1024)
        val updated = try { bytes.decodeToString() } finally { bytes.fill(0) }
        val root = Json.parseToJsonElement(detail.payload).jsonObject
        val wrappers = wrapperKeys.filter { key -> when (val value = root[key]) {
            is JsonPrimitive -> value.isString && value.content.isNotBlank()
            is JsonObject -> true
            else -> false
        } }
        val payload = if (wrappers.isEmpty()) updated else JsonObject(root.toMutableMap().apply {
            wrappers.forEach { key -> put(key, if (root[key] is JsonObject) Json.parseToJsonElement(updated) else JsonPrimitive(updated)) }
            if (completeIdentity) {
                listOf("steamid", "steam_id", "SteamID", "steam64", "steam_id64", "steamID64", "SteamID64")
                    .filter { it in this }.forEach { put(it, JsonPrimitive(authenticated.steamId)) }
                listOf("account_name", "accountName", "AccountName").filter { it in this }
                    .forEach { put(it, JsonPrimitive(authenticated.accountName)) }
                listOf("monica_local_steamid", "monicaLocalSteamId", "monica_missing_steamid", "monicaMissingSteamId").forEach(::remove)
            }
        }).toString()
        return MdbxChange.Entry(id = detail.item.id, folder = detail.item.folderId, type = detail.item.type,
            title = detail.item.title, payload = payload, tokenMetadata = detail.tokenMetadata)
    }
    fun encode(payload: SteamMaFilePayload, folder: String): String = buildJsonObject {
        put("kind", "steam_mafile"); put("mdbx_folder_id", folder)
        put("steamid", payload.steamId); put("account_name", payload.accountName)
        put("mafile_json", payload.rawJson)
    }.toString()

    fun decode(detail: MdbxDetail): SteamMaFilePayload {
        require(detail.item.type == "steam-mafile" && detail.item.schema == 1u && !detail.item.deleted)
        val root = Json.parseToJsonElement(detail.payload).jsonObject
        val embedded = wrapperKeys
            .mapNotNull { key -> when (val value = root[key]) {
                null, JsonNull -> null
                is JsonPrimitive -> { require(value.isString); value.content.takeIf(String::isNotBlank) }
                is JsonObject -> value.toString()
                else -> error("Unsupported maFile wrapper")
            } }
        require(embedded.map { Json.parseToJsonElement(it) }.distinct().size <= 1) { "Conflicting maFile wrappers" }
        val raw = embedded.firstOrNull() ?: detail.payload
        val identities = listOf("steamid", "steam_id", "SteamID", "steam64", "steam_id64", "steamID64", "SteamID64")
            .mapNotNull { key -> when (val value = root[key]) {
                null, JsonNull -> null
                is JsonPrimitive -> value.content.takeIf(String::isNotBlank)
                else -> error("Unsupported Steam identity")
            } }.distinct()
        require(identities.size <= 1) { "Conflicting wrapper identities" }
        val declared = identities.singleOrNull().orEmpty()
        val bytes = raw.encodeToByteArray()
        val parsed = try { SteamMaFileParser.parse(bytes, "native.maFile") } finally { bytes.fill(0) }
        require(declared.isBlank() || parsed.steamId.isBlank() || declared == parsed.steamId)
        // Older Android wrappers may carry the identity outside mafile_json. Keep
        // the original JSON intact; the next normal maFile export writes it back.
        val result = if (parsed.steamId.isBlank() && declared.isNotBlank()) {
            require(declared.matches(Regex("7656119[0-9]{10}")))
            parsed.copy(steamId = declared)
        } else parsed
        return if (detail.item.title.isNotBlank() && result.displayName == result.accountName)
            result.copy(displayName = detail.item.title) else result
    }
}
