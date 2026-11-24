package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultOtpType
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.decodeSteamSharedSecret
import kotlinx.serialization.json.*

/** The Android maFile/SDA format, including preservation of vendor extension fields. */
object LocalSteamFileCodec {
    private const val MAX_FILE_BYTES = 2 * 1024 * 1024
    private val json = Json { ignoreUnknownKeys = true }

    fun decode(bytes: ByteArray, fileName: String, manifestBytes: ByteArray? = null, password: String = ""): SteamMaFilePayload {
        require(bytes.isNotEmpty() && bytes.size <= MAX_FILE_BYTES) { "maFile must be between 1 byte and 2 MiB" }
        val text = bytes.decodeToString(throwOnInvalidSequence = true).trim()
        if (text.startsWith('{')) return SteamMaFileParser.parse(bytes, fileName)
        require(password.isNotEmpty()) { "Encrypted maFile requires a password" }
        require(manifestBytes != null && manifestBytes.isNotEmpty() && manifestBytes.size <= MAX_FILE_BYTES) {
            "Encrypted maFile requires manifest.json (maximum 2 MiB)"
        }
        val manifest = json.parseToJsonElement(manifestBytes.decodeToString(throwOnInvalidSequence = true)).jsonObject
        val name = fileName.substringAfterLast('/').substringAfterLast('\\')
        val entries = (manifest["entries"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val matching = entries.filter { it.text("filename", "Filename") == name }
        require(matching.size == 1) { "manifest.json must contain exactly one matching maFile filename" }
        val entry = matching.single()
        val salt = requireNotNull(entry.text("encryption_salt", "Salt", "salt")) { "Manifest is missing encryption_salt" }
        val iv = requireNotNull(entry.text("encryption_iv", "IV", "iv")) { "Manifest is missing encryption_iv" }
        val plain = decryptLocalSteamMaFile(password, salt, iv, text)
        return try { SteamMaFileParser.parse(plain, fileName) } finally { plain.fill(0) }
    }

    fun encode(item: VaultSecureItem): ByteArray {
        val data = requireNotNull(item.authenticator?.takeIf { it.otpType == VaultOtpType.STEAM })
        val secret = data.steamSharedSecretBase64.ifBlank { data.secret.removePrefix("steam://") }.trim()
        decodeSteamSharedSecret(secret).fill(0)
        val root = if (data.steamRawJson.isBlank()) mutableMapOf() else {
            // Do not silently replace unreadable imported metadata with a partial backup.
            json.parseToJsonElement(data.steamRawJson).jsonObject.toMutableMap()
        }
        fun put(key: String, value: String) {
            if (value.isNotBlank()) root[key] = JsonPrimitive(value.trim())
        }
        val realId = data.steamId.matches(Regex("[0-9]{17}")) && data.steamId.startsWith("7656119")
        listOf("monica_missing_steamid", "monicaMissingSteamId", "monica_local_steamid", "monicaLocalSteamId").forEach(root::remove)
        if (realId) put("steamid", data.steamId) else {
            listOf("steamid", "steam_id", "SteamID", "steam64", "steam_id64", "steamID64", "SteamID64", "sbeamid").forEach(root::remove)
            root["monica_missing_steamid"] = JsonPrimitive(true)
            put("monica_local_steamid", data.steamId)
        }
        put("account_name", data.accountName.ifBlank { item.title })
        root.remove("monica_display_name")
        if (item.title != data.accountName && item.title != data.steamId) put("monica_display_name", item.title)
        put("device_id", data.steamDeviceId)
        put("serial_number", data.steamSerialNumber)
        put("shared_secret", secret)
        put("identity_secret", data.steamIdentitySecret)
        put("revocation_code", data.steamRevocationCode)
        put("token_gid", data.steamTokenGid)
        if (realId) {
            put("access_token", data.steamAccessToken)
            put("refresh_token", data.steamRefreshToken)
            put("steamLoginSecure", data.steamLoginSecure)
        } else listOf("access_token", "accessToken", "AccessToken", "oauth_token", "OAuthToken", "refresh_token", "refreshToken", "RefreshToken", "steamLoginSecure", "steam_login_secure", "SteamLoginSecure").forEach(root::remove)
        require(root["Session"] == null || root["session"] == null || root["Session"] == root["session"]) {
            "Conflicting Session and session fields must be resolved before maFile export"
        }
        val session = ((root["Session"] ?: root["session"]) as? JsonObject)?.toMutableMap() ?: mutableMapOf()
        fun sessionPut(key: String, value: String) { if (value.isNotBlank()) session[key] = JsonPrimitive(value.trim()) }
        if (realId) {
            sessionPut("SteamID", data.steamId)
            sessionPut("AccessToken", data.steamAccessToken)
            sessionPut("OAuthToken", data.steamAccessToken)
            sessionPut("RefreshToken", data.steamRefreshToken)
            sessionPut("SteamLoginSecure", data.steamLoginSecure.ifBlank {
                data.steamAccessToken.takeIf(String::isNotBlank)?.let { "${data.steamId}||$it" }.orEmpty()
            })
        } else listOf("SteamID", "steamid", "steam_id", "AccessToken", "access_token", "OAuthToken", "oauth_token", "RefreshToken", "refresh_token", "SteamLoginSecure", "steamLoginSecure").forEach(session::remove)
        sessionPut("AccountName", data.accountName.ifBlank { item.title })
        sessionPut("DeviceID", data.steamDeviceId)
        sessionPut("SessionID", data.steamSessionId)
        // Collapse the alias, so removed tokens cannot remain in a second lower-case session.
        root.remove("session")
        if (session.isNotEmpty()) root["Session"] = JsonObject(session) else root.remove("Session")
        val result = JsonObject(root).toString().encodeToByteArray()
        require(result.size <= MAX_FILE_BYTES) { "maFile exceeds 2 MiB" }
        return result
    }

    fun fileName(item: VaultSecureItem): String = item.title.filter { it.isLetterOrDigit() || it == '_' || it == '-' }
        .ifBlank { "steam" }.take(120) + ".maFile"

    private fun JsonObject.text(vararg keys: String): String? = keys.firstNotNullOfOrNull {
        (this[it] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank)
    }
}

internal expect fun decryptLocalSteamMaFile(password: String, saltBase64: String, ivBase64: String, encryptedBase64: String): ByteArray
