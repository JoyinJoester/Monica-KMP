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

/** Independent native copies preserve the entire payload, including unknown fields and extensions. */
internal fun nativePortableCredential(payload: String, transfer: Boolean): String {
    val row = StrictVaultJson.parseObject(payload, 1024 * 1024)
    fun str(key: String): String = row.getValue(key).jsonPrimitive.also { require(it.isString) }.content
    require("schema" !in row && row["kind"] in setOf(null, JsonPrimitive("passkey")))
    val credential = normalizeCredential(str("credential_id"))
    if (!transfer) return credential
    require(row["key_status"] == JsonPrimitive("portable") &&
        row["passkey_mode"] in setOf(JsonPrimitive("LEGACY"), JsonPrimitive(VaultPasskey.MODE_SOFTWARE_ES256), JsonPrimitive(VaultPasskey.MODE_SOFTWARE)) &&
        row["backup_eligible"] == JsonPrimitive(true) && row["sign_count"] == JsonPrimitive(0) &&
        row["bound_password_entry_id"] in setOf(null, JsonNull, JsonPrimitive("")))
    val alg = row.getValue("public_key_algorithm").jsonPrimitive.also { require(!it.isString) }.int
    val key = VaultPasskey("native", credential, str("rp_id"), "", str("user_id"), "", "",
        publicKeyAlgorithm = alg, publicKey = str("public_key"), privateKeyReference = "", isBackupEligible = true)
    require(key.rpId.isNotBlank())
    importMdbxKeyPair(key, str("private_key_alias"))
    return credential
}

internal actual fun importMdbxKeyPair(record: VaultPasskey, privateValue: String): VaultPasskey {
    fun encoded(value: String): String {
        require(value.length in 1..16384)
        val bytes = Base64.getDecoder().decode(value)
        return try {
            require(Base64.getEncoder().encodeToString(bytes) == value)
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        } finally { bytes.fill(0) }
    }
    return record.copy(publicKey = encoded(record.publicKey), privateKeyReference = "",
        privateKeyPkcs8 = encoded(privateValue), passkeyMode = VaultPasskey.softwareMode(record.publicKeyAlgorithm),
        syncStatus = "NONE").also { PortablePasskeyCrypto.validate(it) }
}
