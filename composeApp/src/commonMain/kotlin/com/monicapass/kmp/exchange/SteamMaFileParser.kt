package com.monicapass.kmp.exchange

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

data class SteamMaFilePayload(
    val steamId: String,
    val accountName: String,
    val displayName: String,
    val deviceId: String,
    val serialNumber: String,
    val sharedSecretBase64: String,
    val identitySecret: String,
    val revocationCode: String,
    val tokenGid: String,
    val accessToken: String,
    val refreshToken: String,
    val steamLoginSecure: String,
    val sessionId: String,
    val fingerprint: String,
    val rawJson: String,
)

object SteamMaFileParser {
    private const val MAX_FILE_BYTES = 2 * 1024 * 1024
    private val json = Json { ignoreUnknownKeys = true }

    fun parse(bytes: ByteArray, fileName: String): SteamMaFilePayload {
        require(bytes.isNotEmpty()) { "maFile 为空" }
        require(bytes.size <= MAX_FILE_BYTES) { "maFile 超过 2 MB 限制" }
        val raw = bytes.decodeToString().trim()
        require(raw.startsWith('{')) {
            "当前 Windows 版本仅支持未加密 maFile；加密文件需要 manifest.json 和密码"
        }
        val root = json.parseToJsonElement(raw).jsonObject
        val session = root.objectAny("Session", "session")
        val steamId = root.stringAny("steamid", "steam_id", "SteamID", "SteamID64")
            ?: session?.stringAny("SteamID", "steamid", "steam_id")
            ?: Regex("""(?<!\d)(7656119\d{10})(?!\d)""").find(fileName)?.value
            ?: ""
        val accountName = root.stringAny("account_name", "accountName", "AccountName")
            ?: session?.stringAny("AccountName", "account_name")
            ?: steamId.ifBlank { fileName.substringBeforeLast('.').ifBlank { "Steam" } }
        val sharedSecret = root.stringAny("shared_secret", "sharedSecret")
            ?: error("maFile 缺少 shared_secret")
        require(sharedSecret.isNotBlank()) { "maFile 的 shared_secret 为空" }

        return SteamMaFilePayload(
            steamId = steamId,
            accountName = accountName,
            displayName = root.stringAny("monica_display_name", "monicaDisplayName") ?: accountName,
            deviceId = root.stringAny("device_id", "deviceId")
                ?: session?.stringAny("DeviceID", "device_id", "deviceId")
                ?: "",
            serialNumber = root.stringAny("serial_number", "serialNumber", "SerialNumber") ?: "",
            sharedSecretBase64 = sharedSecret.filterNot(Char::isWhitespace),
            identitySecret = root.stringAny("identity_secret", "identitySecret") ?: "",
            revocationCode = root.stringAny("revocation_code", "revocationCode") ?: "",
            tokenGid = root.stringAny("token_gid", "tokenGid") ?: "",
            accessToken = root.stringAny("access_token", "accessToken", "AccessToken")
                ?: session?.stringAny("AccessToken", "access_token", "accessToken")
                ?: "",
            refreshToken = root.stringAny("refresh_token", "refreshToken", "RefreshToken")
                ?: session?.stringAny("RefreshToken", "refresh_token", "refreshToken")
                ?: "",
            steamLoginSecure = root.stringAny("steamLoginSecure", "steam_login_secure", "SteamLoginSecure")
                ?: session?.stringAny("SteamLoginSecure", "steamLoginSecure", "steam_login_secure")
                ?: "",
            sessionId = root.stringAny("sessionid", "sessionId", "SessionID")
                ?: session?.stringAny("SessionID", "sessionid", "sessionId")
                ?: "",
            fingerprint = root.stringAny("fingerprint", "steam_fingerprint") ?: "",
            rawJson = raw,
        )
    }

    private fun JsonObject.objectAny(vararg keys: String): JsonObject? {
        keys.forEach { key -> (this[key] as? JsonObject)?.let { return it } }
        return null
    }

    private fun JsonObject.stringAny(vararg keys: String): String? {
        keys.forEach { key ->
            val value = this[key].stringOrNull()
            if (!value.isNullOrBlank()) return value
        }
        return null
    }

    private fun JsonElement?.stringOrNull(): String? =
        (this as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank)
}
