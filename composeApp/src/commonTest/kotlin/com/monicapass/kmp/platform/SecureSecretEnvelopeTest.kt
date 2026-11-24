package com.monicapass.kmp.platform

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFailsWith

class SecureSecretEnvelopeTest {
    @Test
    fun existingBigEndianEnvelopeRemainsReadable() {
        val nonce = ByteArray(12) { it.toByte() }
        val encrypted = ByteArray(32) { (it + 32).toByte() }
        val existing = byteArrayOf(0, 0, 0, 12) + nonce + encrypted
        val decoded = SecureSecretEnvelope.decode(existing)
        assertContentEquals(nonce, decoded.nonce)
        assertContentEquals(encrypted, decoded.ciphertext)
        assertContentEquals(existing, SecureSecretEnvelope.encode(nonce, encrypted))
    }

    @Test
    fun attackerControlledLengthCannotAllocateAnArbitraryIv() {
        for (header in listOf(
            byteArrayOf(0x7f, 0xff.toByte(), 0xff.toByte(), 0xff.toByte()),
            byteArrayOf(0xff.toByte(), 0xff.toByte(), 0xff.toByte(), 0xff.toByte()),
            byteArrayOf(0, 0, 1, 12),
            byteArrayOf(0, 0, 0, 0),
        )) {
            assertFailsWith<IllegalArgumentException> {
                SecureSecretEnvelope.decode(header + ByteArray(28))
            }
        }
    }

    @Test
    fun truncatedAndOversizedEnvelopesAreRejectedBeforeDecrypting() {
        for (size in listOf(0, 3, 15, 31, SecureSecretEnvelope.MAX_ENCODED_BYTES + 1)) {
            assertFailsWith<IllegalArgumentException> {
                SecureSecretEnvelope.decode(ByteArray(size))
            }
        }
    }
}
