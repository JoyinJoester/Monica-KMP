package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.*
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.*
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.generators.SCrypt
import org.bouncycastle.crypto.params.Argon2Parameters

private fun json(bytes: ByteArray) = Json.parseToJsonElement(bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")).jsonObject
private fun JsonObject.value(key: String) = get(key)?.jsonPrimitive?.contentOrNull.orEmpty()
private fun JsonObject.hex(key: String) = value(key).hexToByteArray()

private fun openGcm(key: ByteArray, params: JsonObject, bytes: ByteArray): ByteArray {
    val nonce = params.hex("nonce")
    val tag = params.hex("tag")
    require(nonce.size == 12 && tag.size == 16)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
    return cipher.doFinal(bytes + tag)
}

private fun aegisDatabase(root: JsonObject, password: String): JsonObject {
    require(root.value("version") == "1")
    val db = root.getValue("db")
    if (db is JsonObject) return db
    val header = root.getValue("header").jsonObject
    val slot = header.getValue("slots").jsonArray.first { it.jsonObject.value("type") == "1" }.jsonObject
    val secret = password.encodeToByteArray()
    val key = try { SCrypt.generate(secret, slot.hex("salt"), 32768, 8, 1, 32) } finally { secret.fill(0) }
    val master = try { openGcm(key, slot.getValue("key_params").jsonObject, slot.hex("key")) } finally { key.fill(0) }
    val plain = try {
        openGcm(master, header.getValue("params").jsonObject, Base64.getDecoder().decode(db.jsonPrimitive.content))
    } finally { master.fill(0) }
    return try { json(plain) } finally { plain.fill(0) }
}

private fun stratumDatabase(bytes: ByteArray, password: String, modern: Boolean): JsonObject {
    val offset = if (modern) 32 else 36
    val salt = bytes.copyOfRange(16, offset)
    val iv = bytes.copyOfRange(offset, offset + if (modern) 12 else 16)
    val key = if (modern) {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id).withSalt(salt)
            .withMemoryAsKB(65536).withParallelism(4).withIterations(3).build()
        val secret = password.encodeToByteArray()
        try {
            ByteArray(32).also { Argon2BytesGenerator().apply { init(params) }.generateBytes(secret, it) }
        } finally { secret.fill(0) }
    } else {
        val spec = PBEKeySpec(password.toCharArray(), salt, 64000, 256)
        try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded } finally { spec.clearPassword() }
    }
    val plain = try {
        val cipher = Cipher.getInstance(if (modern) "AES/GCM/NoPadding" else "AES/CBC/PKCS5Padding")
        val params = if (modern) GCMParameterSpec(128, iv) else IvParameterSpec(iv)
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), params)
        cipher.doFinal(bytes, offset + iv.size, bytes.size - offset - iv.size)
    } finally { key.fill(0) }
    return try { json(plain) } finally { plain.fill(0) }
}

internal actual fun readAuthenticatorFile(bytes: ByteArray, password: String, aegis: Boolean, now: Long): List<VaultSecureItem> {
    fun id() = UUID.randomUUID().toString()
    val entries = if (aegis) aegisDatabase(json(bytes), password).getValue("entries").jsonArray else {
        val header = bytes.decodeToString(endIndex = minOf(16, bytes.size))
        val db = when (header) {
            "AUTHENTICATORPRO", "AuthenticatorPro" -> stratumDatabase(bytes, password, header == "AUTHENTICATORPRO")
            else -> {
                val text = bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF").trimStart()
                if (!text.startsWith('{')) {
                    val uris = Regex("otpauth://[^\\s<>\"']+", RegexOption.IGNORE_CASE).findAll(text)
                        .map { it.value.replace("&amp;", "&") }.distinct().take(10001).toList()
                    require(uris.size in 1..10000)
                    return uris.map { uri ->
                        validateImportedOtpUri(uri)
                        (parseQrImport(uri, ::id, now) as QrImportPreview.Authenticator).item
                    }
                }
                json(bytes)
            }
        }
        db.getValue("Authenticators").jsonArray
    }
    require(entries.size in 1..10000)
    return entries.map { element ->
        val row = element.jsonObject
        val info = if (aegis) row.getValue("info").jsonObject else row
        fun field(name: String) = info.value(if (aegis) name.lowercase() else name)
        val type = when (field("Type").ifBlank { if (aegis) row.value("type") else "2" }.lowercase()) {
            "totp", "2" -> VaultOtpType.TOTP
            "hotp", "1" -> VaultOtpType.HOTP
            "steam", "4" -> VaultOtpType.STEAM
            else -> error("Unsupported authenticator")
        }
        val algorithm = if (aegis) info.value("algo").uppercase().ifEmpty { "SHA1" }
            else listOf("SHA1", "SHA256", "SHA512")[field("Algorithm").ifEmpty { "0" }.toInt()]
        val secret = importBase32Secret(field("Secret"))
        val steam = type == VaultOtpType.STEAM
        val key = if (steam) {
            val raw = JvmVaultOtpGenerator.decodeBase32(secret, strict = false)
            try { Base64.getEncoder().encodeToString(raw) } finally { raw.fill(0) }
        } else secret
        val data = VaultAuthenticatorData(secret = key, otpType = type, algorithm = algorithm,
            issuer = row.value(if (aegis) "issuer" else "Issuer").trim(),
            accountName = row.value(if (aegis) "name" else "Username").trim(),
            digits = if (steam) 5 else field("Digits").ifEmpty { "6" }.toInt(),
            period = field("Period").ifEmpty { "30" }.toInt(),
            counter = if (type == VaultOtpType.HOTP) field("Counter").toLong() else 0,
            steamSharedSecretBase64 = if (steam) key else "")
        require(data.algorithm in setOf("SHA1", "SHA256", "SHA512") && data.counter >= 0 &&
            data.period in 1..86400 && data.digits in numericOtpDigits)
        val title = listOf(data.issuer, data.accountName).filter(String::isNotBlank).joinToString(" - ")
        require(title.isNotBlank())
        VaultSecureItem(id(), VaultSecureItemType.AUTHENTICATOR, title, notes = row.value("note"), authenticator = data,
            createdAtEpochMillis = now, updatedAtEpochMillis = now)
    }
}
