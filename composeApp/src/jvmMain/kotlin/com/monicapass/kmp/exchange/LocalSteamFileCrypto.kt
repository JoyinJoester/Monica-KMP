package com.monicapass.kmp.exchange

import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

internal actual fun decryptLocalSteamMaFile(password: String, saltBase64: String, ivBase64: String, encryptedBase64: String): ByteArray {
    val salt = Base64.getDecoder().decode(saltBase64)
    val iv = Base64.getDecoder().decode(ivBase64)
    require(salt.isNotEmpty() && salt.size <= 1024 && iv.size == 16) { "Invalid SDA salt or IV" }
    val spec = PBEKeySpec(password.toCharArray(), salt, 50_000, 256)
    val key = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded } finally { spec.clearPassword() }
    return try {
        Cipher.getInstance("AES/CBC/PKCS5Padding").run {
            init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
            doFinal(Base64.getDecoder().decode(encryptedBase64.trim()))
        }
    } finally { key.fill(0); salt.fill(0); iv.fill(0) }
}
