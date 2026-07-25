package com.monicapass.kmp.passkey

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Signature
import java.security.spec.ECGenParameterSpec

object AndroidPasskeyKeyStore {
    private const val provider = "AndroidKeyStore"
    private const val aliasPrefix = "monica.passkey.v1."

    fun aliasFor(credentialId: String): String = aliasPrefix + credentialId
        .replace("[^A-Za-z0-9._-]".toRegex(), "_")
        .take(180)

    fun create(alias: String): KeyPair {
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, provider)
        generator.initialize(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_SIGN,
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .setUserAuthenticationRequired(false)
                .build(),
        )
        return generator.generateKeyPair()
    }

    fun contains(alias: String): Boolean = load().containsAlias(alias)

    fun delete(alias: String) {
        load().takeIf { it.containsAlias(alias) }?.deleteEntry(alias)
    }

    fun sign(alias: String, payload: ByteArray): ByteArray {
        val entry = load().getEntry(alias, null) as? KeyStore.PrivateKeyEntry
            ?: error("Passkey key is missing")
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initSign(entry.privateKey)
        signature.update(payload)
        return signature.sign()
    }

    private fun load(): KeyStore = KeyStore.getInstance(provider).also { it.load(null) }
}
