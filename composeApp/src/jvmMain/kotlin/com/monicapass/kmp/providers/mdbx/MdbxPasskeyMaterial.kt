package com.monicapass.kmp.providers.mdbx

import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.passkey.PortablePasskeyCrypto
import java.util.Base64
import com.monicapass.kmp.providers.StrictVaultJson
import kotlinx.serialization.json.*

internal actual fun portableMdbxKeyPair(record: VaultPasskey): Pair<String, String> {
    PortablePasskeyCrypto.validate(record)
    fun convert(value: String): String {
        val bytes = Base64.getUrlDecoder().decode(value)
        return try { Base64.getEncoder().encodeToString(bytes) } finally { bytes.fill(0) }
    }
    return convert(record.publicKey) to convert(requireNotNull(record.privateKeyPkcs8))
}

/** Never convert a device handle into exportable signing material. An independent item must already
 * carry Android's portable software form; verify the actual P-256 pair before permitting transfer. */
internal fun nativePortableCredential(payload: String, transfer: Boolean): String {
    val row = StrictVaultJson.parseObject(payload, 1024 * 1024)
    fun str(key: String): String = row.getValue(key).jsonPrimitive.also { require(it.isString) }.content
    require("schema" !in row && row["kind"] in setOf(null, JsonPrimitive("passkey")))
    val credential = normalizeCredential(str("credential_id"))
    if (!transfer) return credential
    val allowed = setOf("kind","credential_id","rp_id","rp_name","user_id","user_name","user_display_name","public_key_algorithm",
        "public_key","private_key_alias","transports","aaguid","sign_count","backup_eligible","backup_state","notes","passkey_mode",
        "key_status","created_at","last_used_at","use_count","icon_url","is_discoverable","is_user_verification_required","bound_password_entry_id")
    require(row.keys.all { it in allowed } && row["key_status"] == JsonPrimitive("portable") &&
        row["passkey_mode"] in setOf(JsonPrimitive("LEGACY"), JsonPrimitive(VaultPasskey.MODE_SOFTWARE_ES256)) &&
        row["backup_eligible"] == JsonPrimitive(true) && row["sign_count"] == JsonPrimitive(0) &&
        row["bound_password_entry_id"] in setOf(null, JsonNull, JsonPrimitive("")) && row["public_key_algorithm"] == JsonPrimitive(-7))
    fun encoded(key: String): String {
        val value = str(key); require(value.length in 1..4096)
        val bytes = Base64.getDecoder().decode(value)
        return try { Base64.getUrlEncoder().withoutPadding().encodeToString(bytes) } finally { bytes.fill(0) }
    }
    val key = VaultPasskey("native",credential,str("rp_id"),"",str("user_id"),"","", publicKey = encoded("public_key"),
        privateKeyReference = "", privateKeyPkcs8 = encoded("private_key_alias"), isBackupEligible = true,
        passkeyMode = VaultPasskey.MODE_SOFTWARE_ES256)
    require(key.rpId.isNotBlank()); PortablePasskeyCrypto.validate(key)
    return credential
}
