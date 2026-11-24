package com.monicapass.kmp.platform

/** The existing Android secret format: big-endian IV length, IV, then GCM ciphertext. */
internal object SecureSecretEnvelope {
    const val MAX_PLAINTEXT_BYTES = 64 * 1024
    const val NONCE_BYTES = 12
    const val TAG_BYTES = 16
    const val MAX_ENCODED_BYTES = 4 + NONCE_BYTES + MAX_PLAINTEXT_BYTES + TAG_BYTES
    const val MAX_BASE64_CHARACTERS = ((MAX_ENCODED_BYTES + 2) / 3) * 4

    data class Payload(val nonce: ByteArray, val ciphertext: ByteArray)

    fun encode(nonce: ByteArray, ciphertext: ByteArray): ByteArray {
        require(nonce.size == NONCE_BYTES) { "Invalid secret IV" }
        require(ciphertext.size in TAG_BYTES..MAX_PLAINTEXT_BYTES + TAG_BYTES) { "Invalid secret size" }
        return ByteArray(4 + nonce.size + ciphertext.size).also {
            it[3] = NONCE_BYTES.toByte()
            nonce.copyInto(it, destinationOffset = 4)
            ciphertext.copyInto(it, destinationOffset = 4 + nonce.size)
        }
    }

    fun decode(encoded: ByteArray): Payload {
        require(encoded.size in 4 + NONCE_BYTES + TAG_BYTES..MAX_ENCODED_BYTES) { "Invalid secret size" }
        // Check the complete header before allocating arrays. Do not trust a persisted length.
        require(encoded[0] == 0.toByte() && encoded[1] == 0.toByte() && encoded[2] == 0.toByte() &&
            encoded[3] == NONCE_BYTES.toByte()) { "Invalid secret IV" }
        return Payload(
            nonce = encoded.copyOfRange(4, 4 + NONCE_BYTES),
            ciphertext = encoded.copyOfRange(4 + NONCE_BYTES, encoded.size),
        )
    }
}
