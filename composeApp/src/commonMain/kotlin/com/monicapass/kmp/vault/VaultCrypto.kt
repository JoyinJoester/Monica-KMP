package com.monicapass.kmp.vault

data class EncryptedPayload(
    val nonce: ByteArray,
    val ciphertext: ByteArray,
)

interface VaultCrypto {
    val defaultKdfIterations: Int

    fun randomBytes(size: Int): ByteArray

    fun sha256(data: ByteArray): ByteArray

    fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): ByteArray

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
