package com.monicapass.kmp.vault

import org.bouncycastle.crypto.params.HKDFParameters
import org.bouncycastle.crypto.params.Argon2Parameters
import org.bouncycastle.crypto.generators.HKDFBytesGenerator
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.digests.SHA256Digest
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.security.MessageDigest
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class JvmVaultCrypto(
    override val defaultKdfIterations: Int = 600_000,
    private val secureRandom: SecureRandom = SecureRandom(),
) : VaultCrypto {
    init {
        require(defaultKdfIterations in 10_000..10_000_000)
    }

    override fun randomBytes(size: Int): ByteArray = ByteArray(size).also(secureRandom::nextBytes)

    override fun sha256(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(data)

    override fun validatePasskeyMaterial(passkey: com.monicapass.kmp.domain.VaultPasskey) {
        if (passkey.software) {
            com.monicapass.kmp.passkey.PortablePasskeyCrypto.validate(passkey)
        } else require(passkey.privateKeyPkcs8 == null) { "Private material must use an explicit software mode" }
    }

    override fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        require(salt.size >= 16)
        require(iterations in 10_000..10_000_000)
        val spec = PBEKeySpec(password, salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    // Bound the Argon2 working set across vault services in this process.
    override fun deriveLocalKey(password: CharArray, salt: ByteArray): ByteArray = synchronized(argonLock) {
        require(salt.size == 16)
        val parameters = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withMemoryAsKB(LocalVaultKdf.MEMORY_KIB)
            .withIterations(LocalVaultKdf.PASSES)
            .withParallelism(LocalVaultKdf.LANES)
            .withSalt(salt)
            .build()
        val input = org.bouncycastle.crypto.PasswordConverter.UTF8.convert(password)
        val root = ByteArray(32)
        try {
            Argon2BytesGenerator().apply { init(parameters) }.generateBytes(input, root)
            hkdfSha256(root, salt, LocalVaultKdf.info())
        } finally {
            clear(input)
            clear(root)
            parameters.clear()
        }
    }

    override fun hkdfSha256(secret: ByteArray, salt: ByteArray, info: ByteArray): ByteArray {
        val generator = HKDFBytesGenerator(SHA256Digest())
        generator.init(HKDFParameters(secret, salt, info))
        return ByteArray(32).also { generator.generateBytes(it, 0, it.size) }
    }

    private companion object {
        val argonLock = Any()
    }

    override fun encrypt(
        key: ByteArray,
        plaintext: ByteArray,
        authenticatedData: ByteArray,
    ): EncryptedPayload {
        require(key.size == 32)
        val nonce = randomBytes(12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
        cipher.updateAAD(authenticatedData)
        return EncryptedPayload(nonce, cipher.doFinal(plaintext))
    }

    override fun decrypt(
        key: ByteArray,
        payload: EncryptedPayload,
        authenticatedData: ByteArray,
    ): ByteArray {
        require(key.size == 32)
        if (payload.nonce.size != 12) throw VaultAuthenticationException()
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(key, "AES"),
                GCMParameterSpec(128, payload.nonce),
            )
            cipher.updateAAD(authenticatedData)
            cipher.doFinal(payload.ciphertext)
        } catch (failure: AEADBadTagException) {
            throw VaultAuthenticationException(failure)
        } catch (failure: GeneralSecurityException) {
            throw VaultAuthenticationException(failure)
        }
    }
}
