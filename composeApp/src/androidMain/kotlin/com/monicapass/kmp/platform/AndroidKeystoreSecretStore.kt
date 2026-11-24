package com.monicapass.kmp.platform

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.os.Build
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class AndroidKeystoreSecretStore(context: android.content.Context) : SecureSecretStore {
    private val applicationContext = context.applicationContext
    private val mutex = Mutex()
    // These are first resolved inside withContext(IO), never by MainActivity construction.
    private val keyStore by lazy { KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) } }
    private val preferences by lazy {
        applicationContext.getSharedPreferences("monica_keystore_secrets", android.content.Context.MODE_PRIVATE)
    }

    override suspend fun put(alias: String, secret: ByteArray) = withContext(Dispatchers.IO) {
        mutex.withLock {
            require(alias.isNotBlank()) { "Secret alias cannot be blank" }
            require(secret.size <= SecureSecretEnvelope.MAX_PLAINTEXT_BYTES) { "Secret exceeds size limit" }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, keyForWrite(alias))
            val encrypted = cipher.doFinal(secret)
            val payload = SecureSecretEnvelope.encode(cipher.iv, encrypted)
            // The value is only device-bound metadata; the vault remains protected by its own master password.
            check(preferences.edit().putString(alias, Base64.encodeToString(payload, Base64.NO_WRAP)).commit()) {
                "Could not persist the encrypted secret"
            }
        }
    }

    override suspend fun get(alias: String): ByteArray? = withContext(Dispatchers.IO) {
        mutex.withLock {
            require(alias.isNotBlank()) { "Secret alias cannot be blank" }
            val encoded = preferences.getString(alias, null) ?: return@withLock null
            require(encoded.length <= SecureSecretEnvelope.MAX_BASE64_CHARACTERS) { "Secret exceeds size limit" }
            val payload = SecureSecretEnvelope.decode(Base64.decode(encoded, Base64.NO_WRAP))
            // A missing or invalidated key is not permission to generate a replacement.
            val existingKey = keyStore.getKey(keyAlias(alias), null) as? SecretKey ?: return@withLock null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, existingKey, GCMParameterSpec(128, payload.nonce))
            cipher.doFinal(payload.ciphertext)
        }
    }

    override suspend fun <T> withSecret(alias: String, action: suspend (ByteArray?) -> T): T =
        withContext(Dispatchers.IO) { super<SecureSecretStore>.withSecret(alias, action) }

    override suspend fun contains(alias: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            preferences.contains(alias) && keyStore.containsAlias(keyAlias(alias))
        }
    }

    override suspend fun delete(alias: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            check(preferences.edit().remove(alias).commit()) { "Could not remove the encrypted secret" }
            listOf(keyAlias(alias), alias).forEach { candidate ->
                if (keyStore.containsAlias(candidate)) keyStore.deleteEntry(candidate)
            }
        }
    }

    private fun keyForWrite(alias: String): SecretKey {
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
