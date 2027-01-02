package com.monicapass.kmp.vault

data class EncryptedPayload(
    val nonce: ByteArray,
    val ciphertext: ByteArray,
)

interface VaultCrypto {
    val defaultKdfIterations: Int

    fun randomBytes(size: Int): ByteArray

    fun sha256(data: ByteArray): ByteArray

    /** Platforms without software credential crypto must not accept activated private material. */
    fun validatePasskeyMaterial(passkey: com.monicapass.kmp.domain.VaultPasskey) {
        require(!passkey.software && passkey.privateKeyPkcs8 == null) {
            "Software passkey validation is unavailable"
        }
    }

    fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): ByteArray

    fun deriveLocalKey(password: CharArray, salt: ByteArray): ByteArray

    fun hkdfSha256(secret: ByteArray, salt: ByteArray, info: ByteArray): ByteArray

    fun encrypt(key: ByteArray, plaintext: ByteArray, authenticatedData: ByteArray): EncryptedPayload

    @Throws(VaultAuthenticationException::class)
    fun decrypt(
        key: ByteArray,
        payload: EncryptedPayload,
        authenticatedData: ByteArray,
    ): ByteArray

    fun clear(bytes: ByteArray) {
        bytes.fill(0)
    }
}

class VaultAuthenticationException(cause: Throwable? = null) : Exception(cause)

class VaultLockedException : IllegalStateException("Vault is locked")

internal class PasskeyPasswordRejectedException : SecurityException("Password verification failed")
