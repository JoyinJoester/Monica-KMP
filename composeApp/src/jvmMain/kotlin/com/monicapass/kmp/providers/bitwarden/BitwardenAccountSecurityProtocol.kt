package com.monicapass.kmp.providers.bitwarden

import com.monicapass.kmp.send.*
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.json.*

internal class BitwardenAccountSecurityPrepared(val record: BitwardenAccountSecurityRecord, val method: String, val path: String, private var body: JsonObject?) {
    private val consumed = AtomicBoolean()
    fun consume(): JsonObject { check(consumed.compareAndSet(false, true)); return checkNotNull(body).also { body = null } }
    fun discard() { consumed.set(true); body = null }
    override fun toString() = "BitwardenAccountSecurityPrepared(<redacted>)"
}

/** Personal legacy user keys only. Changes wrap the exact original user key, never regenerate it. */
internal class BitwardenAccountSecurityProtocol(
    private val passwordAllowed: (String) -> Boolean = ::bitwardenPasswordStrong,
) {
    fun supports(account: BitwardenVaultAccount, profile: JsonObject): Boolean = runCatching { metadata(account, profile); true }.getOrDefault(false)
    private fun metadata(account: BitwardenVaultAccount, profile: JsonObject): String {
        val old = account.passwordVerification ?: unsupported()
        val stamp = string(profile, "securityStamp")?.takeIf { it.isNotBlank() } ?: unsupported()
        require(string(profile, "id") == account.accountId && string(profile, "email")?.trim()?.lowercase(java.util.Locale.ROOT) == account.email.trim().lowercase(java.util.Locale.ROOT))
        require(string(profile, "key") == old.keyEnvelope && old.keyEnvelope.startsWith("2."))
        val organizations = field(profile, "organizations") as? JsonArray ?: unsupported()
        if (organizations.isNotEmpty() || field(profile, "accountKeys") !in listOf(null, JsonNull) || field(profile, "usesKeyConnector") !in listOf(null, JsonNull, JsonPrimitive(false))) unsupported()
        val options = field(profile, "userDecryptionOptions")
        if (options != null && options != JsonNull) {
            val known = options as? JsonObject ?: unsupported()
            if (field(known, "hasMasterPassword") != JsonPrimitive(true)) unsupported()
            val unlock = field(known, "masterPasswordUnlock")
            if (unlock != null && unlock != JsonNull) {
                val it = unlock as? JsonObject ?: unsupported()
                if (string(it, "salt") != account.email.trim().lowercase(java.util.Locale.ROOT) || string(it, "masterKeyWrappedUserKey") != old.keyEnvelope || field(it, "containedKeyId") !in listOf(null, JsonNull)) unsupported()
                val kdf = field(it, "kdf") as? JsonObject ?: unsupported()
                val expected = old.settings()
                fun number(name: String): Int? {
                    val value = field(kdf, name) ?: return null
                    if (value == JsonNull) return null
                    val number = value as? JsonPrimitive ?: unsupported()
                    if (number.isString) unsupported()
                    return number.intOrNull ?: unsupported()
                }
                require(number("kdfType") == expected.type && number("iterations") == expected.iterations &&
                    number("memory") == expected.memoryMiB && number("parallelism") == expected.parallelism)
            }
        }
        return stamp
    }
    fun prepare(account: BitwardenVaultAccount, profile: JsonObject, binding: String, password: String, action: BitwardenAccountSecurityAction): BitwardenAccountSecurityPrepared {
        val stamp = metadata(account, profile)
        val old = checkNotNull(account.passwordVerification)
        require(password.isNotEmpty() && password.length <= 4096)
        val oldSettings = old.settings()
        val kind = when (action) {
            is BitwardenAccountSecurityAction.Password -> BitwardenAccountSecurityKind.PASSWORD
            is BitwardenAccountSecurityAction.Kdf -> BitwardenAccountSecurityKind.KDF
            is BitwardenAccountSecurityAction.Delete -> BitwardenAccountSecurityKind.DELETE
        }
        val nextPassword = if (action is BitwardenAccountSecurityAction.Password) {
            require(action.password == action.confirmation && action.password != password && action.password.length <= 4096 && passwordAllowed(action.password))
            action.password
        } else password
        if (action is BitwardenAccountSecurityAction.Delete) require(action.typedEmail.trim() == account.email)
        val nextSettings = (action as? BitwardenAccountSecurityAction.Kdf)?.settings ?: oldSettings
        if (action is BitwardenAccountSecurityAction.Kdf) validateNewKdf(nextSettings)
        val salt = account.email.trim().lowercase(java.util.Locale.ROOT)
        val oldMaster = derive(password, salt, oldSettings)
        val stretched = JvmBitwardenCrypto.stretchMasterKey(oldMaster)
        val expected = JvmBitwardenCrypto.decodeKey(account.vaultKeyBase64)
        var recovered: JvmBitwardenCrypto.SymmetricKey? = null
        var nextMaster: ByteArray? = null
        var nextStretched: JvmBitwardenCrypto.SymmetricKey? = null
        try {
            recovered = try { JvmBitwardenCrypto.decryptSymmetricKey(old.keyEnvelope, stretched) }
                catch (_: Exception) { throw BitwardenVaultException(BitwardenVaultError.AUTHENTICATION) }
            if (!(MessageDigest.isEqual(recovered.encKey, expected.encKey) and MessageDigest.isEqual(recovered.macKey, expected.macKey)))
                throw BitwardenVaultException(BitwardenVaultError.AUTHENTICATION)
            val proof = JvmBitwardenCrypto.deriveMasterPasswordHash(oldMaster, password)
            val changing = kind != BitwardenAccountSecurityKind.DELETE
            nextMaster = if (changing) derive(nextPassword, salt, nextSettings) else null
            nextStretched = nextMaster?.let(JvmBitwardenCrypto::stretchMasterKey)
            val raw = expected.encKey + expected.macKey
            val wrapper = try { if (changing) JvmBitwardenCrypto.encrypt(raw, checkNotNull(nextStretched)) else old.keyEnvelope } finally { raw.fill(0) }
            val nextProof = nextMaster?.let { JvmBitwardenCrypto.deriveMasterPasswordHash(it, nextPassword) }
            val next = BitwardenPasswordVerification(nextSettings.type, nextSettings.iterations, nextSettings.memoryMiB ?: old.memoryMb, nextSettings.parallelism ?: old.parallelism, wrapper)
            val body = when (kind) {
                BitwardenAccountSecurityKind.DELETE -> buildJsonObject { put("MasterPasswordHash", proof); put("otp", JsonNull) }
                else -> buildJsonObject {
                    put("masterPasswordHash", proof); put("key", wrapper); put("newMasterPasswordHash", nextProof!!)
                    if (kind == BitwardenAccountSecurityKind.PASSWORD) {
                        val hint = field(profile, "masterPasswordHint") ?: unsupported()
                        require(hint == JsonNull || hint is JsonPrimitive && hint.isString)
                        put("masterPasswordHint", hint)
                    }
                    put("authenticationData", buildJsonObject { put("salt", salt); put("kdf", nextSettings.wire()); put("masterPasswordAuthenticationHash", nextProof) })
                    put("unlockData", buildJsonObject { put("salt", salt); put("kdf", nextSettings.wire()); put("masterKeyWrappedUserKey", wrapper); put("containedKeyId", JsonNull) })
                }
            }
            val record = BitwardenAccountSecurityRecord(UUID.randomUUID().toString(), binding, kind, old, next, stamp)
            return BitwardenAccountSecurityPrepared(record, if (kind == BitwardenAccountSecurityKind.DELETE) "DELETE" else "POST",
                when (kind) { BitwardenAccountSecurityKind.PASSWORD -> "/accounts/password"; BitwardenAccountSecurityKind.KDF -> "/accounts/kdf"; BitwardenAccountSecurityKind.DELETE -> "/accounts" }, body)
        } catch (failure: BitwardenVaultException) { throw failure }
        catch (_: javax.crypto.BadPaddingException) { throw BitwardenVaultException(BitwardenVaultError.AUTHENTICATION) }
        finally { oldMaster.fill(0); stretched.clear(); expected.clear(); recovered?.clear(); nextMaster?.fill(0); nextStretched?.clear() }
    }

    private fun BitwardenPasswordVerification.settings() = BitwardenKdfSettings(kdf, iterations, if (kdf == 1) memoryMb else null, if (kdf == 1) parallelism else null)
    private fun validateNewKdf(kdf: BitwardenKdfSettings) {
        when (kdf.type) {
            0 -> require(kdf.iterations in 600_000..2_000_000 && kdf.memoryMiB == null && kdf.parallelism == null)
            1 -> require(kdf.iterations in 2..10 && kdf.memoryMiB in 16..64 && kdf.parallelism in 1..16)
            else -> unsupported()
        }
    }
    private fun derive(password: String, salt: String, kdf: BitwardenKdfSettings): ByteArray = when (kdf.type) {
        0 -> JvmBitwardenCrypto.deriveMasterKeyPbkdf2(password, salt, kdf.iterations)
        1 -> JvmBitwardenCrypto.deriveMasterKeyArgon2(password, salt, kdf.iterations, requireNotNull(kdf.memoryMiB), requireNotNull(kdf.parallelism))
        else -> unsupported()
    }
    private fun BitwardenKdfSettings.wire() = buildJsonObject {
        put("kdfType", type); put("iterations", iterations); put("memory", memoryMiB?.let(::JsonPrimitive) ?: JsonNull); put("parallelism", parallelism?.let(::JsonPrimitive) ?: JsonNull)
    }
    private fun field(source: JsonObject, name: String): JsonElement? {
        val matches = source.filterKeys { it.equals(name, true) }.values
        require(matches.size <= 1)
        return matches.singleOrNull()
    }
    private fun string(source: JsonObject, name: String) = field(source, name)?.let { if (it == JsonNull) null else (it as? JsonPrimitive)?.takeIf { it.isString }?.content ?: unsupported() }
    private fun unsupported(): Nothing = throw BitwardenVaultException(BitwardenVaultError.UNSUPPORTED)
}
