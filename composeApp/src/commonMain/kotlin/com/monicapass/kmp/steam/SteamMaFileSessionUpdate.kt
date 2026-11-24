package com.monicapass.kmp.steam

import com.monicapass.kmp.exchange.SteamMaFileParser
import com.monicapass.kmp.exchange.SteamMaFilePayload
import kotlinx.serialization.json.*

/** Refresh only session credentials; native account metadata and vendor fields stay intact. */
object SteamMaFileSessionUpdate {
    /** Explicit identity completion only. Existing real identities cannot be reassigned here. */
    fun completeIdentity(original: SteamMaFilePayload, authenticated: SteamAuthenticatedSession, maxBytes: Int): ByteArray {
        require(original.steamId.isBlank() || original.steamId.matches(Regex("monica-missing-steamid-[0-9a-f]{16,64}")))
        require(authenticated.steamId.matches(Regex("7656119[0-9]{10}")) && authenticated.accountName.isNotBlank())
        requireUnambiguousSteamJson(original.rawJson)
        val originalBytes = original.rawJson.encodeToByteArray()
        val parsed = try { SteamMaFileParser.parse(originalBytes, "native.maFile") } finally { originalBytes.fill(0) }
        require(parsed.steamId == original.steamId)
        val root = Json.parseToJsonElement(original.rawJson).jsonObject.toMutableMap()
        val nested = (root["Session"] ?: root["session"])?.jsonObject?.toMutableMap() ?: mutableMapOf()
        val idKeys = listOf("steamid", "steam_id", "SteamID", "steam64", "steam_id64", "steamID64", "SteamID64", "sbeamid")
        val nameKeys = listOf("account_name", "accountName", "AccountName")
        listOf(root, nested).forEach { fields ->
            listOf("monica_local_steamid", "monicaLocalSteamId", "monica_missing_steamid", "monicaMissingSteamId").forEach(fields::remove)
            idKeys.filter { it in fields }.forEach { fields[it] = JsonPrimitive(authenticated.steamId) }
            nameKeys.filter { it in fields }.forEach { fields[it] = JsonPrimitive(authenticated.accountName) }
        }
        root["steamid"] = JsonPrimitive(authenticated.steamId)
        root["account_name"] = JsonPrimitive(authenticated.accountName)
        if ("session" in root) root["session"] = JsonObject(nested)
        if ("Session" in root) root["Session"] = JsonObject(nested)
        return encode(original.copy(steamId=authenticated.steamId, accountName=authenticated.accountName,
            refreshToken=authenticated.refreshToken.ifBlank { original.refreshToken }, rawJson=JsonObject(root).toString()), authenticated, maxBytes)
    }

    fun encode(original: SteamMaFilePayload, authenticated: SteamAuthenticatedSession, maxBytes: Int): ByteArray {
        require(original.steamId.matches(Regex("7656119[0-9]{10}")) && original.steamId == authenticated.steamId)
        require(authenticated.accessToken.isNotBlank())
        requireUnambiguousSteamJson(original.rawJson)
        val originalBytes = original.rawJson.encodeToByteArray()
        val parsed = try { SteamMaFileParser.parse(originalBytes, "native.maFile") } finally { originalBytes.fill(0) }
        require(parsed.steamId.isBlank() || parsed.steamId == original.steamId)
        val root = Json.parseToJsonElement(original.rawJson).jsonObject.toMutableMap()
        val nested = (root["Session"] ?: root["session"])?.let { require(it is JsonObject); it.toMutableMap() }
            ?: mutableMapOf()
        if (listOf("account_name", "accountName", "AccountName").none { it in root || it in nested })
            root["account_name"] = JsonPrimitive(original.accountName)
        fun patch(aliases: List<String>, top: String, session: String, value: String) {
            aliases.forEach { key ->
                if (key in root) root[key] = JsonPrimitive(value)
                if (key in nested) nested[key] = JsonPrimitive(value)
            }
            root[top] = JsonPrimitive(value)
            nested[session] = JsonPrimitive(value)
        }
        patch(listOf("steamid", "steam_id", "SteamID", "steam64", "steam_id64", "steamID64", "SteamID64", "sbeamid"),
            "steamid", "SteamID", original.steamId)
        patch(listOf("access_token", "accessToken", "AccessToken", "oauth_token", "OAuthToken"),
            "access_token", "AccessToken", authenticated.accessToken)
        patch(listOf("refresh_token", "refreshToken", "RefreshToken"), "refresh_token", "RefreshToken",
            authenticated.refreshToken.ifBlank { original.refreshToken })
        patch(listOf("steamLoginSecure", "steam_login_secure", "SteamLoginSecure"),
            "steamLoginSecure", "SteamLoginSecure", authenticated.steamLoginSecure)
        // Keep both aliases when present, including their unknown properties.
        if ("session" in root) root["session"] = JsonObject(nested)
        root["Session"] = JsonObject(nested)
        val bytes = JsonObject(root).toString().encodeToByteArray()
        try {
            require(bytes.size in 1..maxBytes)
            val verified = SteamMaFileParser.parse(bytes, "native.maFile")
            require(verified.steamId == original.steamId && verified.accessToken == authenticated.accessToken &&
                verified.refreshToken == authenticated.refreshToken.ifBlank { original.refreshToken } &&
                verified.steamLoginSecure == authenticated.steamLoginSecure)
            require(verified.sharedSecretBase64 == original.sharedSecretBase64 && verified.identitySecret == original.identitySecret &&
                verified.deviceId == original.deviceId && verified.sessionId == original.sessionId &&
                verified.accountName == original.accountName && verified.revocationCode == original.revocationCode)
            return bytes
        } catch (error: Throwable) { bytes.fill(0); throw error }
    }
}
