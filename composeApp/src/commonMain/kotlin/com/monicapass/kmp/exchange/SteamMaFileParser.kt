package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.decodeSteamSharedSecret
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
        val raw = bytes.decodeToString(throwOnInvalidSequence = true).trim()
        require(raw.startsWith('{')) {
            "当前 Windows 版本仅支持未加密 maFile；加密文件需要 manifest.json 和密码"
        }
        val root = json.parseToJsonElement(raw).jsonObject
        require(root["Session"] == null || root["session"] == null || root["Session"] == root["session"]) {
            "Conflicting Steam session metadata"
        }
        val session = root.objectAny("Session", "session")
        fun shared(vararg keys: String): String? {
            val top = root.stringAny(*keys)
            val nested = session?.stringAny(*keys)
            require(top == null || nested == null || top == nested) { "Conflicting Steam field aliases" }
            return top ?: nested
        }
        val localId = root.stringAny("monica_local_steamid", "monicaLocalSteamId")
        require(localId == null || localId.matches(Regex("monica-missing-steamid-[0-9a-f]{16,64}"))) { "Invalid local Steam identity" }
        val realId = shared("steamid", "steam_id", "SteamID", "steam64", "steam_id64", "steamID64", "SteamID64", "sbeamid")
            ?: Regex("""(?<!\d)(7656119\d{10})(?!\d)""").find(fileName)?.value
        require(realId == null || localId == null) { "Conflicting real and local Steam identities" }
        val steamId = realId ?: localId ?: ""
        val accountName = shared("account_name", "accountName", "AccountName")
            ?: steamId.ifBlank { fileName.substringBeforeLast('.').ifBlank { "Steam" } }
        val sharedSecret = root.stringAny("shared_secret", "sharedSecret")
            ?: error("maFile 缺少 shared_secret")
        require(sharedSecret.isNotBlank()) { "maFile 的 shared_secret 为空" }
        require(runCatching { decodeSteamSharedSecret(sharedSecret) }.isSuccess) {
            "maFile 的 shared_secret 必须是有效的 20 字节 Base64 密钥"
        }

        return SteamMaFilePayload(
            steamId = steamId,
            accountName = accountName,
            displayName = root.stringAny("monica_display_name", "monicaDisplayName") ?: accountName,
            deviceId = shared("device_id", "deviceId", "DeviceID")
                ?: "",
            serialNumber = root.stringAny("serial_number", "serialNumber", "SerialNumber") ?: "",
            sharedSecretBase64 = sharedSecret.filterNot(Char::isWhitespace),
            identitySecret = root.stringAny("identity_secret", "identitySecret") ?: "",
            revocationCode = root.stringAny("revocation_code", "revocationCode") ?: "",
            tokenGid = root.stringAny("token_gid", "tokenGid") ?: "",
            accessToken = shared("access_token", "accessToken", "AccessToken", "oauth_token", "OAuthToken")
                ?: "",
            refreshToken = shared("refresh_token", "refreshToken", "RefreshToken")
                ?: "",
            steamLoginSecure = shared("steamLoginSecure", "steam_login_secure", "SteamLoginSecure")
                ?: "",
            sessionId = shared("sessionid", "sessionId", "SessionID")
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
        require(keys.all { this[it] == null || this[it] is JsonPrimitive }) { "Unreadable Steam field" }
        val values = keys.mapNotNull { key -> this[key].stringOrNull() }.distinct()
        require(values.size <= 1) { "Conflicting Steam field aliases" }
        return values.singleOrNull()
    }

    private fun JsonElement?.stringOrNull(): String? =
        (this as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotBlank)
}
