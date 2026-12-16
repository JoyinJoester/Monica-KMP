package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.passkey.PasskeyWebAuthn
import com.monicapass.kmp.passkey.PortablePasskeyCrypto
import java.util.Base64
import kotlinx.serialization.json.*

/** Android archive material is PKCS#8/SPKI, never an OS key alias. Unknown assets stay encrypted verbatim. */
internal fun decodeAndroidPortablePasskey(raw: JsonObject, passwordIds: Map<Long, String>, now: Long): VaultPasskey? {
    fun text(key: String) = (raw[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
    fun long(key: String, default: Long = 0) = raw[key]?.takeUnless { it == JsonNull }?.jsonPrimitive?.long ?: default
    fun flag(key: String, default: Boolean): Boolean {
        val value = raw[key]?.takeUnless { it == JsonNull } ?: return default
        require(value is JsonPrimitive && !value.isString && value.booleanOrNull != null) { "Invalid Android Passkey flag" }
        return value.boolean
    }
    val material = text("privateKeyAlias")
    val alg = (raw["publicKeyAlgorithm"] as? JsonPrimitive)?.takeUnless { it.isString }?.intOrNull ?: return null
    if (alg !in VaultPasskey.SOFTWARE_ALGORITHMS || material.length !in 1..16384 ||
        !material.matches(Regex("[A-Za-z0-9+/_-]+={0,2}"))) return null
    val probe = runCatching { Base64.getDecoder().decode(material) }.getOrElse {
        runCatching { Base64.getUrlDecoder().decode(material) }.getOrNull() ?: return null
    }
    val appearsDer = try { probe.size in 32..12288 && probe.first().toInt() == 0x30 } finally { probe.fill(0) }
    if (!appearsDer) return null
    fun canonicalKey(value: String): String {
        require(value.length in 1..16384)
        val bytes = runCatching { Base64.getDecoder().decode(value) }.getOrElse { Base64.getUrlDecoder().decode(value) }
        return try { Base64.getUrlEncoder().withoutPadding().encodeToString(bytes) } finally { bytes.fill(0) }
    }
    val credentialId = PasskeyWebAuthn.normalizeCredentialId(text("credentialId"))
    val eligible = flag("backupEligible", true)
    val backedUp = flag("backupState", false)
    require(eligible || !backedUp)
    val boundId = raw["boundPasswordId"]?.takeUnless { it == JsonNull }?.jsonPrimitive?.long
    val record = VaultPasskey("android-passkey:$credentialId", credentialId, text("rpId"), text("rpName"),
        PasskeyWebAuthn.normalizeCredentialId(text("userId")), text("userName"), text("userDisplayName"),
        publicKey = canonicalKey(text("publicKey")), privateKeyReference = "", privateKeyPkcs8 = canonicalKey(material),
        publicKeyAlgorithm = alg, passkeyMode = VaultPasskey.softwareMode(alg), isBackupEligible = eligible, isBackedUp = backedUp,
        signCount = long("signCount"), fido2Extensions = raw["fido2Extensions"]?.takeUnless { it == JsonNull },
        createdAtEpochMillis = long("createdAt", now), lastUsedAtEpochMillis = long("lastUsedAt", now),
        useCount = long("useCount").also { require(it in 0..Int.MAX_VALUE.toLong()) }.toInt(),
        isDiscoverable = flag("isDiscoverable", true), isUserVerificationRequired = flag("isUserVerificationRequired", true),
        transports = text("transports").ifBlank { "internal" }.split(','), aaguid = text("aaguid"), notes = text("notes"),
        iconUrl = text("iconUrl").takeIf { it.isNotBlank() }, boundPasswordId = boundId?.let { passwordIds[it] ?: throw TransferBlocked(TransferIssue.BINDING) },
        legacyBoundPasswordId = boundId, androidBackupMetadata = JsonObject(raw - "privateKeyAlias"))
    record.normalized(now)
    PortablePasskeyCrypto.validate(record)
    return record
}

internal fun encodeAndroidPortablePasskey(record: VaultPasskey, passwordIds: Map<String, Long>): JsonObject {
    require(record.software && record.signCount == 0L && record.keepassDatabaseId == null && record.bitwardenVaultId == null && record.mdbxDatabaseId == null)
    PortablePasskeyCrypto.validate(record)
    fun standard(value: String): String {
        val bytes = Base64.getUrlDecoder().decode(value)
        return try { Base64.getEncoder().encodeToString(bytes) } finally { bytes.fill(0) }
    }
    return JsonObject(record.androidBackupMetadata.orEmpty() + buildJsonObject {
        put("credentialId", record.credentialId); put("rpId", record.rpId); put("rpName", record.rpName)
        put("userId", record.userId); put("userName", record.userName); put("userDisplayName", record.userDisplayName)
        put("publicKeyAlgorithm", record.publicKeyAlgorithm); put("publicKey", standard(record.publicKey)); put("privateKeyAlias", standard(checkNotNull(record.privateKeyPkcs8)))
        record.fido2Extensions?.let { put("fido2Extensions", it) }
        put("createdAt", record.createdAtEpochMillis); put("lastUsedAt", record.lastUsedAtEpochMillis); put("useCount", record.useCount)
        put("isDiscoverable", record.isDiscoverable); put("isUserVerificationRequired", record.isUserVerificationRequired)
        put("transports", record.transports.joinToString(",")); put("aaguid", record.aaguid); put("signCount", record.signCount)
        if (record.hasBackupFlag("backupEligible")) put("backupEligible", record.isBackupEligible)
        if (record.hasBackupFlag("backupState") || record.isBackedUp) put("backupState", record.isBackedUp)
        put("iconUrl", record.iconUrl?.let(::JsonPrimitive) ?: JsonNull); put("notes", record.notes)
        put("boundPasswordId", record.boundPasswordId?.let { JsonPrimitive(passwordIds[it] ?: error("Missing Passkey owner in export")) }
            ?: JsonNull)
        put("passkeyMode", "LEGACY")
    })
}
