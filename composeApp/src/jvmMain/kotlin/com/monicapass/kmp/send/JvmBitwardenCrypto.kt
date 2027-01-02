package com.monicapass.kmp.send

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.bouncycastle.crypto.digests.SHA256Digest
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.generators.PKCS5S2ParametersGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.bouncycastle.crypto.params.KeyParameter

internal object JvmBitwardenCrypto {
    data class SymmetricKey(
        val encKey: ByteArray,
        val macKey: ByteArray,
    ) {
        init {
            require(encKey.size == KEY_BYTES && macKey.size == KEY_BYTES) { "Bitwarden key must contain two 32-byte halves" }
        }

        fun copy(): SymmetricKey = SymmetricKey(encKey.copyOf(), macKey.copyOf())

        fun clear() {
            encKey.fill(0)
            macKey.fill(0)
        }
    }

    private data class ParsedCipher(
        val type: Int,
        val iv: ByteArray,
        val data: ByteArray,
        val mac: ByteArray?,
    )

    fun deriveMasterKeyPbkdf2(password: String, salt: String, iterations: Int): ByteArray {
        require(iterations in 1..5_000_000) { "Bitwarden PBKDF2 iteration count is invalid" }
        val passwordBytes = password.encodeToByteArray()
        val saltBytes = salt.encodeToByteArray()
        return try {
            pbkdf2Sha256(passwordBytes, saltBytes, iterations, KEY_BYTES)
        } finally {
            passwordBytes.fill(0)
            saltBytes.fill(0)
        }
    }

    fun deriveMasterKeyArgon2(
        password: String,
        salt: String,
        iterations: Int,
        memoryMb: Int,
        parallelism: Int,
        normalizeAccountSalt: Boolean = true,
    ): ByteArray {
        require(iterations in 1..20) { "Bitwarden Argon2 iteration count is invalid" }
        require(memoryMb in 8..512) { "Bitwarden Argon2 memory setting is unsupported: $memoryMb MB" }
        require(parallelism in 1..16) { "Bitwarden Argon2 parallelism is invalid" }
        val requestedBytes = memoryMb.toLong() * 1024L * 1024L
        require(requestedBytes <= Runtime.getRuntime().maxMemory() / 2L) {
            "Bitwarden Argon2 requires more memory than this runtime can safely provide"
        }
        val passwordBytes = password.encodeToByteArray()
        val saltBytes = (if (normalizeAccountSalt) salt.lowercase() else salt).encodeToByteArray()
        val saltHash = MessageDigest.getInstance("SHA-256").digest(saltBytes)
        val output = ByteArray(KEY_BYTES)
        return try {
            val parameters = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withSalt(saltHash)
                .withIterations(iterations)
                .withMemoryAsKB(Math.multiplyExact(memoryMb, 1024))
                .withParallelism(parallelism)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13)
                .build()
            Argon2BytesGenerator().apply { init(parameters) }.generateBytes(passwordBytes, output)
            output
        } catch (failure: Throwable) {
            output.fill(0)
            throw failure
        } finally {
            passwordBytes.fill(0)
            saltBytes.fill(0)
            saltHash.fill(0)
        }
    }

    fun deriveMasterPasswordHash(masterKey: ByteArray, password: String): String {
        val passwordBytes = password.encodeToByteArray()
        val hash = try {
            pbkdf2Sha256(masterKey, passwordBytes, 1, KEY_BYTES)
        } finally {
            passwordBytes.fill(0)
        }
        return try {
            Base64.getEncoder().encodeToString(hash)
        } finally {
            hash.fill(0)
        }
    }

    fun stretchMasterKey(masterKey: ByteArray): SymmetricKey = SymmetricKey(
        encKey = hkdfExpand(masterKey, "enc".encodeToByteArray(), KEY_BYTES),
        macKey = hkdfExpand(masterKey, "mac".encodeToByteArray(), KEY_BYTES),
    )

    fun deriveSendKey(keyMaterial: ByteArray): SymmetricKey {
        require(keyMaterial.size == SEND_KEY_BYTES) { "Bitwarden Send key material must be 16 bytes" }
        val fullKey = hkdf(
            seed = keyMaterial,
            salt = "bitwarden-send".encodeToByteArray(),
            info = "send".encodeToByteArray(),
            length = KEY_BYTES * 2,
        )
        return try {
            SymmetricKey(fullKey.copyOfRange(0, KEY_BYTES), fullKey.copyOfRange(KEY_BYTES, KEY_BYTES * 2))
        } finally {
            fullKey.fill(0)
        }
    }

    fun generateSendKeyMaterial(): ByteArray = ByteArray(SEND_KEY_BYTES).also(SecureRandom()::nextBytes)

    fun hashSendPassword(password: String, keyMaterial: ByteArray): String {
        val passwordBytes = password.encodeToByteArray()
        val hash = try {
            pbkdf2Sha256(passwordBytes, keyMaterial, 100_000, KEY_BYTES)
        } finally {
            passwordBytes.fill(0)
        }
        return try {
            Base64.getEncoder().encodeToString(hash)
        } finally {
            hash.fill(0)
        }
    }

    fun decryptSymmetricKey(encryptedKey: String, stretchedKey: SymmetricKey): SymmetricKey {
        val decrypted = decrypt(encryptedKey, stretchedKey)
        return try {
            require(decrypted.size == KEY_BYTES * 2) { "Bitwarden protected key has an invalid length" }
            SymmetricKey(
                decrypted.copyOfRange(0, KEY_BYTES),
                decrypted.copyOfRange(KEY_BYTES, KEY_BYTES * 2),
            )
        } finally {
            decrypted.fill(0)
        }
    }

    fun encodeKey(key: SymmetricKey): String {
        val bytes = key.encKey + key.macKey
        return try {
            Base64.getEncoder().encodeToString(bytes)
        } finally {
            bytes.fill(0)
        }
    }

    fun decodeKey(encoded: String): SymmetricKey {
        val bytes = Base64.getDecoder().decode(encoded)
        return try {
            require(bytes.size == KEY_BYTES * 2) { "Stored Bitwarden key has an invalid length" }
            SymmetricKey(bytes.copyOfRange(0, KEY_BYTES), bytes.copyOfRange(KEY_BYTES, KEY_BYTES * 2))
        } finally {
            bytes.fill(0)
        }
    }

    fun decrypt(cipherString: String, key: SymmetricKey): ByteArray = decrypt(parse(cipherString), key)

    fun decryptExport(cipherString: String, key: SymmetricKey): ByteArray {
        require(cipherString.startsWith("2.") && cipherString.count { it == '|' } == 2)
        return decrypt(parse(cipherString, 12 * 1024 * 1024), key)
    }

    private fun decrypt(parsed: ParsedCipher, key: SymmetricKey): ByteArray {
        try {
            parsed.mac?.let { expected ->
                val actual = computeMac(parsed.iv, parsed.data, key.macKey)
                try {
                    require(MessageDigest.isEqual(actual, expected)) { "Bitwarden cipher MAC verification failed" }
                } finally {
                    actual.fill(0)
                }
            }
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key.encKey, "AES"), IvParameterSpec(parsed.iv))
            return cipher.doFinal(parsed.data)
        } finally {
            parsed.iv.fill(0)
            parsed.data.fill(0)
            parsed.mac?.fill(0)
        }
    }

    fun decryptToString(cipherString: String?, key: SymmetricKey): String? {
        if (cipherString.isNullOrBlank()) return null
        val bytes = decrypt(cipherString, key)
        return try {
            bytes.toString(StandardCharsets.UTF_8)
        } finally {
            bytes.fill(0)
        }
    }

    fun encrypt(plaintext: ByteArray, key: SymmetricKey): String {
        val iv = ByteArray(IV_BYTES).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.encKey, "AES"), IvParameterSpec(iv))
        val encrypted = cipher.doFinal(plaintext)
        val mac = computeMac(iv, encrypted, key.macKey)
        return try {
            "2.${Base64.getEncoder().encodeToString(iv)}|${Base64.getEncoder().encodeToString(encrypted)}|${Base64.getEncoder().encodeToString(mac)}"
        } finally {
            iv.fill(0)
            encrypted.fill(0)
            mac.fill(0)
        }
    }

    fun encryptString(plaintext: String, key: SymmetricKey): String {
        val bytes = plaintext.encodeToByteArray()
        return try {
            encrypt(bytes, key)
        } finally {
            bytes.fill(0)
        }
    }

    fun encryptFile(plaintext: ByteArray, key: SymmetricKey): ByteArray {
        val iv = ByteArray(IV_BYTES).also(SecureRandom()::nextBytes)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key.encKey, "AES"), IvParameterSpec(iv))
        val encrypted = cipher.doFinal(plaintext)
        val mac = computeMac(iv, encrypted, key.macKey)
        return try {
            byteArrayOf(CIPHER_TYPE_AES_CBC_HMAC.toByte()) + iv + mac + encrypted
        } finally {
            iv.fill(0)
            encrypted.fill(0)
            mac.fill(0)
        }
    }

    private fun parse(cipherString: String, limit: Int = MAX_CIPHER_LENGTH): ParsedCipher {
        require(cipherString.isNotBlank() && cipherString.length <= limit) { "Bitwarden cipher string is invalid" }
        val dotIndex = cipherString.indexOf('.')
        val type = if (dotIndex < 0) 0 else cipherString.substring(0, dotIndex).toIntOrNull()
            ?: error("Bitwarden cipher type is invalid")
        val payload = if (dotIndex < 0) cipherString else cipherString.substring(dotIndex + 1)
        val parts = payload.split('|')
        return when (type) {
            0 -> {
                require(parts.size >= 2) { "Bitwarden AES-CBC cipher is incomplete" }
                ParsedCipher(type, decodePart(parts[0]), decodePart(parts[1], limit), null)
            }
            2 -> {
                require(parts.size >= 3) { "Bitwarden AES-CBC-HMAC cipher is incomplete" }
                ParsedCipher(type, decodePart(parts[0]), decodePart(parts[1], limit), decodePart(parts[2]))
            }
            else -> error("Unsupported Bitwarden cipher type: $type")
        }.also { parsed ->
            require(parsed.iv.size == IV_BYTES) { "Bitwarden cipher IV has an invalid length" }
            parsed.mac?.let { require(it.size == KEY_BYTES) { "Bitwarden cipher MAC has an invalid length" } }
        }
    }

    private const val CIPHER_TYPE_AES_CBC_HMAC = 2

    private fun decodePart(value: String, limit: Int = MAX_CIPHER_LENGTH): ByteArray {
        val normalized = value.trim().replace('-', '+').replace('_', '/')
        require(normalized.isNotBlank() && normalized.length <= limit) { "Bitwarden cipher part is invalid" }
        return Base64.getDecoder().decode(normalized + "=".repeat((4 - normalized.length % 4) % 4))
    }

    private fun computeMac(iv: ByteArray, data: ByteArray, key: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run {
        init(SecretKeySpec(key, "HmacSHA256"))
        update(iv)
        update(data)
        doFinal()
    }

    private fun pbkdf2Sha256(seed: ByteArray, salt: ByteArray, iterations: Int, length: Int): ByteArray {
        val generator = PKCS5S2ParametersGenerator(SHA256Digest())
        generator.init(seed, salt, iterations)
        return (generator.generateDerivedMacParameters(length * 8) as KeyParameter).key
    }

    private fun hkdf(seed: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val extract = Mac.getInstance("HmacSHA256")
        extract.init(SecretKeySpec(salt, "HmacSHA256"))
        val prk = extract.doFinal(seed)
        return try {
            hkdfExpand(prk, info, length)
        } finally {
            prk.fill(0)
        }
    }

    private fun hkdfExpand(prk: ByteArray, info: ByteArray, length: Int): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(prk, "HmacSHA256"))
        val output = ByteArray(length)
        var previous = ByteArray(0)
        var position = 0
        var counter = 1
        try {
            while (position < length) {
                mac.reset()
                mac.update(previous)
                mac.update(info)
                mac.update(counter.toByte())
                val next = mac.doFinal()
                previous.fill(0)
                previous = next
                val count = minOf(next.size, length - position)
                next.copyInto(output, position, 0, count)
                position += count
                counter++
            }
            return output
        } finally {
            previous.fill(0)
        }
    }

    private const val KEY_BYTES = 32
    private const val SEND_KEY_BYTES = 16
    private const val IV_BYTES = 16
    private const val MAX_CIPHER_LENGTH = 1024 * 1024
}
