package com.monicapass.kmp.vault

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
        if (passkey.passkeyMode == com.monicapass.kmp.domain.VaultPasskey.MODE_SOFTWARE_ES256) {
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
