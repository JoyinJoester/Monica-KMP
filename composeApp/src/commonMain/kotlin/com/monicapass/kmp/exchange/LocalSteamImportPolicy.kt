package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.*
import kotlinx.serialization.json.*
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** Conservative local import policy. Unknown metadata is never silently replaced. */
internal object LocalSteamImportPolicy {
    const val MAX_BYTES = 2 * 1024 * 1024
    private val json = Json
    private val rootKeys = setOf(
        "steamid", "steam_id", "SteamID", "steam64", "steam_id64", "steamID64", "SteamID64", "sbeamid",
        "monica_local_steamid", "monicaLocalSteamId", "monica_missing_steamid", "monicaMissingSteamId",
        "account_name", "accountName", "AccountName", "monica_display_name", "monicaDisplayName",
        "shared_secret", "sharedSecret", "identity_secret", "identitySecret", "device_id", "deviceId", "DeviceID",
        "serial_number", "serialNumber", "SerialNumber", "revocation_code", "revocationCode", "token_gid", "tokenGid",
        "access_token", "accessToken", "AccessToken", "oauth_token", "OAuthToken", "refresh_token", "refreshToken", "RefreshToken",
        "steamLoginSecure", "steam_login_secure", "SteamLoginSecure", "sessionid", "sessionId", "SessionID",
        "fingerprint", "steam_fingerprint",
    )
    // Only aliases that the parser actually reads from Session may be replaced there.
    private val sessionKeys = setOf(
        "steamid", "steam_id", "SteamID", "steam64", "steam_id64", "steamID64", "SteamID64", "sbeamid",
        "account_name", "accountName", "AccountName", "device_id", "deviceId", "DeviceID",
        "access_token", "accessToken", "AccessToken", "oauth_token", "OAuthToken", "refresh_token", "refreshToken", "RefreshToken",
        "steamLoginSecure", "steam_login_secure", "SteamLoginSecure", "sessionid", "sessionId", "SessionID",
    )

    @OptIn(ExperimentalEncodingApi::class)
    fun canonicalSecret(value: String): String {
        val bytes = decodeSteamSharedSecret(value)
        return try { Base64.encode(bytes) } finally { bytes.fill(0) }
    }

    fun resolve(payload: SteamMaFilePayload, sha256: (ByteArray) -> ByteArray): SteamMaFilePayload {
        val secret = canonicalSecret(payload.sharedSecretBase64)
        val root = objectFrom(payload.rawJson)
        val id = payload.steamId.ifBlank {
            require(root["monica_missing_steamid"]?.jsonPrimitive?.booleanOrNull == true ||
                root["monicaMissingSteamId"]?.jsonPrimitive?.booleanOrNull == true) {
                "Steam identity is missing; use a maFile with an explicit local code-only marker"
            }
            val material = listOf(payload.accountName, secret, payload.identitySecret, payload.tokenGid, payload.revocationCode)
                .joinToString("|").encodeToByteArray()
            val digest = try { sha256(material) } finally { material.fill(0) }
            try { "monica-missing-steamid-" + digest.joinToString("") { it.toUByte().toString(16).padStart(2, '0') }.take(24) }
            finally { digest.fill(0) }
        }
        val number = id.toLongOrNull()
        require((number != null && number in 76561197960265728L..76561202255233023L) ||
            id.matches(Regex("monica-missing-steamid-[0-9a-f]{16,64}"))) { "Invalid Steam account identity" }
        return payload.copy(steamId = id, sharedSecretBase64 = secret)
    }

    fun source(payload: SteamMaFilePayload): String = canonical(withKnown(unknown(objectFrom(payload.rawJson)), payload)).toString().also {
        require(it.encodeToByteArray().size <= MAX_BYTES) { "Canonical Steam source exceeds 2 MiB" }
    }

    fun mergeRaw(existing: String, incoming: SteamMaFilePayload): String {
        val old = if (existing.isBlank()) JsonObject(emptyMap()) else unknown(objectFrom(existing))
        val merged = mergeUnknown(old, unknown(objectFrom(incoming.rawJson))) as JsonObject
        return canonical(withKnown(merged, incoming)).toString().also {
            require(it.encodeToByteArray().size <= MAX_BYTES) { "Merged Steam metadata exceeds 2 MiB" }
        }
    }

    fun local(item: VaultSecureItem): Boolean = isLocalSteamItem(item)

    fun legacyMatches(data: VaultAuthenticatorData, payload: SteamMaFilePayload): Boolean = data.steamId.isBlank() &&
        data.accountName == payload.accountName &&
        runCatching { canonicalSecret(data.steamSharedSecretBase64.ifBlank { data.secret.removePrefix("steam://") }) == payload.sharedSecretBase64 }.getOrDefault(false) &&
        data.steamIdentitySecret == payload.identitySecret && data.steamTokenGid == payload.tokenGid && data.steamRevocationCode == payload.revocationCode

    fun credentials(payload: SteamMaFilePayload) = VaultAuthenticatorData(
        secret = "steam://${payload.sharedSecretBase64}", issuer = "Steam", accountName = payload.accountName.ifBlank { payload.steamId },
        period = 30, digits = 5, otpType = VaultOtpType.STEAM, link = "https://store.steampowered.com",
        associatedApp = "com.valvesoftware.android.steam.community", steamFingerprint = payload.fingerprint,
        steamId = payload.steamId, steamDeviceId = payload.deviceId, steamSerialNumber = payload.serialNumber,
        steamSharedSecretBase64 = payload.sharedSecretBase64, steamRevocationCode = payload.revocationCode,
        steamIdentitySecret = payload.identitySecret, steamTokenGid = payload.tokenGid, steamAccessToken = payload.accessToken,
        steamRefreshToken = payload.refreshToken, steamLoginSecure = payload.steamLoginSecure, steamSessionId = payload.sessionId,
    )

    /** Project only source-owned material; the caller preserves all remaining local properties. */
    fun projection(data: VaultAuthenticatorData): List<String> = listOf(
        canonicalSecret(data.secret.removePrefix("steam://")),
        canonicalSecret(data.steamSharedSecretBase64.ifBlank { data.secret.removePrefix("steam://") }),
        data.accountName, data.steamId, data.steamDeviceId, data.steamSerialNumber, data.steamRevocationCode,
        data.steamIdentitySecret, data.steamTokenGid, data.steamAccessToken, data.steamRefreshToken,
        data.steamLoginSecure, data.steamSessionId, data.steamFingerprint,
    )

    fun apply(data: VaultAuthenticatorData, payload: SteamMaFilePayload, raw: String, source: String) = data.copy(
        secret = "steam://${payload.sharedSecretBase64}", accountName = payload.accountName.ifBlank { payload.steamId },
        steamId = payload.steamId, steamDeviceId = payload.deviceId, steamSerialNumber = payload.serialNumber,
        steamSharedSecretBase64 = payload.sharedSecretBase64, steamRevocationCode = payload.revocationCode,
        steamIdentitySecret = payload.identitySecret, steamTokenGid = payload.tokenGid, steamAccessToken = payload.accessToken,
        steamRefreshToken = payload.refreshToken, steamLoginSecure = payload.steamLoginSecure, steamSessionId = payload.sessionId,
        steamFingerprint = payload.fingerprint, steamRawJson = raw, steamImportSourceJson = source,
    )

    private fun objectFrom(raw: String): JsonObject {
        require(raw.encodeToByteArray().size <= MAX_BYTES) { "Steam metadata exceeds 2 MiB" }
        return json.parseToJsonElement(raw).jsonObject
    }

    private fun unknown(root: JsonObject): JsonObject {
        require(root["Session"] == null || root["session"] == null || root["Session"] == root["session"]) { "Conflicting Steam session metadata" }
        val session = root["Session"] ?: root["session"]
        require(session == null || session is JsonObject) { "Unreadable Steam session metadata" }
        val result = root.filterKeys { it !in rootKeys && it != "Session" && it != "session" }.toMutableMap()
        (session as? JsonObject)?.filterKeys { it !in sessionKeys }?.takeIf { it.isNotEmpty() }?.let { result["Session"] = JsonObject(it) }
        return JsonObject(result)
    }

    private fun withKnown(unknown: JsonObject, p: SteamMaFilePayload): JsonObject = JsonObject(unknown.toMutableMap().apply {
        fun putText(key: String, value: String) { if (value.isNotEmpty()) put(key, JsonPrimitive(value)) }
        if (p.steamId.startsWith("monica-missing-steamid-")) {
            put("monica_missing_steamid", JsonPrimitive(true)); putText("monica_local_steamid", p.steamId)
        } else putText("steamid", p.steamId)
        putText("account_name", p.accountName); putText("monica_display_name", p.displayName)
        putText("shared_secret", p.sharedSecretBase64); putText("device_id", p.deviceId); putText("serial_number", p.serialNumber)
        putText("identity_secret", p.identitySecret); putText("revocation_code", p.revocationCode); putText("token_gid", p.tokenGid)
        putText("access_token", p.accessToken); putText("refresh_token", p.refreshToken); putText("steamLoginSecure", p.steamLoginSecure)
        putText("sessionid", p.sessionId); putText("fingerprint", p.fingerprint)
    })

    private fun mergeUnknown(old: JsonElement, fresh: JsonElement): JsonElement {
        if (old == fresh) return old
        require(old is JsonObject && fresh is JsonObject) { "Conflicting unknown Steam metadata; existing account was preserved" }
        return JsonObject(old.toMutableMap().apply {
            fresh.forEach { (key, value) -> put(key, get(key)?.let { mergeUnknown(it, value) } ?: value) }
        })
    }

    private fun canonical(element: JsonElement): JsonElement = when (element) {
        is JsonObject -> JsonObject(element.entries.sortedBy { it.key }.associate { it.key to canonical(it.value) })
        is JsonArray -> JsonArray(element.map(::canonical))
        else -> element
    }
}
