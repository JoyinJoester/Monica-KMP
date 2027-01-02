package com.monicapass.kmp.exchange

import com.monicapass.kmp.providers.bitwarden.BitwardenWireJson
import com.monicapass.kmp.send.JvmBitwardenCrypto as Crypto
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import kotlinx.serialization.json.*

private const val MAX_PLAIN = 8 * 1024 * 1024
private const val MAX_ENVELOPE = 12 * 1024 * 1024
private val envelopeKeys = setOf("encrypted", "passwordProtected", "salt", "kdfType", "kdfIterations", "kdfMemory",
    "kdfParallelism", "encKeyValidation_DO_NOT_EDIT", "data")

private fun exportKey(password: String, salt: String, type: Int, iterations: Int, memory: Int?, parallelism: Int?): Crypto.SymmetricKey {
    require(password.length in 1..4096 && salt.length in 16..128 && Base64.getDecoder().decode(salt).size in 8..64)
    // Export salts are case-sensitive Base64 text. Account email normalization does not apply.
    val master = when (type) {
        0 -> {
            require(iterations in 1..2_000_000 && memory == null && parallelism == null)
            Crypto.deriveMasterKeyPbkdf2(password, salt, iterations)
        }
        1 -> {
            require(memory != null && parallelism != null && iterations in 1..10 && memory in 8..128 &&
                parallelism in 1..8 && memory * iterations <= 512)
            Crypto.deriveMasterKeyArgon2(password, salt, iterations, memory, parallelism, normalizeAccountSalt = false)
        }
        else -> throw TransferBlocked(TransferIssue.ENCRYPTED)
    }
    return try { Crypto.stretchMasterKey(master) } finally { master.fill(0) }
}

internal actual fun protectBitwardenJson(plain: ByteArray, password: String): ByteArray {
    require(plain.size <= MAX_PLAIN)
    val salt = Base64.getEncoder().encodeToString(ByteArray(16).also(SecureRandom()::nextBytes))
    val iterations = 600_000
    val key = exportKey(password, salt, 0, iterations, null, null)
    return try {
        buildJsonObject {
            put("encrypted", true)
            put("passwordProtected", true)
            put("salt", salt)
            put("kdfType", 0)
            put("kdfIterations", iterations)
            put("kdfMemory", JsonNull)
            put("kdfParallelism", JsonNull)
            put("encKeyValidation_DO_NOT_EDIT", Crypto.encryptString(UUID.randomUUID().toString(), key))
            put("data", Crypto.encrypt(plain, key))
        }.toString().encodeToByteArray().also { require(it.size <= MAX_ENVELOPE) }
    } finally { key.clear() }
}

internal actual fun readBitwardenJson(bytes: ByteArray, password: String): JsonObject {
    require(bytes.size <= MAX_ENVELOPE)
    val root = BitwardenWireJson.parseObject(bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF"), MAX_ENVELOPE)
    if (root["encrypted"] != JsonPrimitive(true)) {
        require(bytes.size <= MAX_PLAIN && ("encrypted" !in root || root["encrypted"] == JsonPrimitive(false)))
        return root
    }
    require(root["passwordProtected"] == JsonPrimitive(true) && root.keys.all { it in envelopeKeys })
    fun number(name: String) = root[name]?.takeUnless { it == JsonNull }?.jsonPrimitive?.also { require(!it.isString) }?.int
    fun text(name: String) = root.getValue(name).jsonPrimitive.also { require(it.isString) }.content
    val key = exportKey(password, text("salt"), requireNotNull(number("kdfType")), requireNotNull(number("kdfIterations")),
        number("kdfMemory"), number("kdfParallelism"))
    try {
        val check = text("encKeyValidation_DO_NOT_EDIT")
        require(check.length <= 320)
        val validation = Crypto.decryptExport(check, key)
        try {
            val id = validation.decodeToString(throwOnInvalidSequence = true)
            require(UUID.fromString(id).toString().equals(id, true))
        } finally { validation.fill(0) }
        val plain = Crypto.decryptExport(text("data"), key)
        return try {
            require(plain.size <= MAX_PLAIN)
            BitwardenWireJson.parseObject(plain.decodeToString(throwOnInvalidSequence = true), MAX_PLAIN)
        } finally { plain.fill(0) }
    } finally { key.clear() }
}
