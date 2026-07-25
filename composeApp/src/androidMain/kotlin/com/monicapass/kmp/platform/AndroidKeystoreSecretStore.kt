package com.monicapass.kmp.platform

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.os.Build
import android.util.Base64
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class AndroidKeystoreSecretStore(context: android.content.Context) : SecureSecretStore {
    private val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    private val preferences = context.getSharedPreferences("monica_keystore_secrets", android.content.Context.MODE_PRIVATE)

    override suspend fun put(alias: String, secret: ByteArray) {
        require(alias.isNotBlank()) { "Secret alias cannot be blank" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key(alias))
        val encrypted = cipher.doFinal(secret)
        val payload = ByteBuffer.allocate(4 + cipher.iv.size + encrypted.size)
            .putInt(cipher.iv.size)
            .put(cipher.iv)
            .put(encrypted)
            .array()
        // The value is only device-bound metadata; the vault remains protected by its own master password.
        preferences.edit().putString(alias, Base64.encodeToString(payload, Base64.NO_WRAP)).apply()
    }

    override suspend fun get(alias: String): ByteArray? {
        val encoded = preferences.getString(alias, null) ?: return null
        val payload = Base64.decode(encoded, Base64.NO_WRAP)
        val buffer = ByteBuffer.wrap(payload)
        val iv = ByteArray(buffer.int).also(buffer::get)
        val ciphertext = ByteArray(buffer.remaining()).also(buffer::get)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(alias), GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }

    override suspend fun contains(alias: String): Boolean =
        preferences.contains(alias) && keyStore.containsAlias(keyAlias(alias))

    override suspend fun delete(alias: String) {
        preferences.edit().remove(alias).apply()
        listOf(keyAlias(alias), alias).forEach { candidate ->
            if (keyStore.containsAlias(candidate)) keyStore.deleteEntry(candidate)
        }
    }

    private fun key(alias: String): SecretKey {
        val effectiveAlias = keyAlias(alias)
        (keyStore.getKey(effectiveAlias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
                effectiveAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setUserAuthenticationRequired(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(
                30,
                KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL,
            )
        } else {
            @Suppress("DEPRECATION")
            builder.setUserAuthenticationValidityDurationSeconds(30)
        }
        generator.init(builder.build())
        return generator.generateKey()
    }

    private fun keyAlias(alias: String): String = "$alias.auth-v2"

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
