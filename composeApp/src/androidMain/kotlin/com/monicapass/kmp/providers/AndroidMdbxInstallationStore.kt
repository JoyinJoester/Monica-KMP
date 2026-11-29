package com.monicapass.kmp.providers

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.monicapass.kmp.platform.SecureSecretStore
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Only a random installation identifier, never credentials or an unlock key.
 * The operation journal remains protected by the unlocked local vault. Reusing
 * biometric credential storage here would require fresh device authentication
 * on every native open, including password-only profiles without a screen lock. */
class AndroidMdbxInstallationStore(context: Context) : SecureSecretStore {
    private val app = context.applicationContext
    private val prefs get() = app.getSharedPreferences("monica_mdbx_installation", Context.MODE_PRIVATE)
    private fun keys() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private fun requireAlias(alias: String) = require(alias == IDENTITY)

    override suspend fun put(alias: String, secret: ByteArray): Unit = withContext(Dispatchers.IO) { mutex.withLock {
        requireAlias(alias)
        require(secret.size == 36 && UUID.fromString(secret.toString(Charsets.US_ASCII)).toString() == secret.toString(Charsets.US_ASCII))
        val store = keys()
        val key = (store.getKey(KEY, null) as? SecretKey) ?: run {
            check(!prefs.contains(IDENTITY)) { "Existing installation identity key is unavailable" }
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true).setUserAuthenticationRequired(false).build())
            }.generateKey()
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key); updateAAD(IDENTITY.toByteArray()) }
        val encrypted = cipher.iv + cipher.doFinal(secret)
        try { check(prefs.edit().putString(IDENTITY, Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit()) }
        finally { encrypted.fill(0) }
    } }
    override suspend fun get(alias: String): ByteArray? = withContext(Dispatchers.IO) { mutex.withLock {
        requireAlias(alias)
        val value = prefs.getString(IDENTITY, null) ?: return@withLock null
        require(value.length <= 128)
        val bytes = Base64.decode(value, Base64.NO_WRAP)
        try {
            require(bytes.size == 12 + 36 + 16)
            val key = checkNotNull(keys().getKey(KEY, null) as? SecretKey) { "Existing installation identity key is unavailable" }
            Cipher.getInstance("AES/GCM/NoPadding").run {
                init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes.copyOfRange(0,12)))
                updateAAD(IDENTITY.toByteArray()); doFinal(bytes,12,bytes.size-12)
            }
        } finally { bytes.fill(0) }
    } }
    override suspend fun contains(alias: String): Boolean = withContext(Dispatchers.IO) { mutex.withLock {
        requireAlias(alias); prefs.contains(IDENTITY) && keys().containsAlias(KEY)
    } }
    override suspend fun delete(alias: String): Unit = withContext(Dispatchers.IO) { mutex.withLock {
        requireAlias(alias)
        check(prefs.edit().remove(IDENTITY).commit())
        keys().deleteEntry(KEY)
    } }
    private companion object {
        const val IDENTITY = "mdbx-native-installation-v1"
        const val KEY = "monica.mdbx.installation-metadata-v1"
        val mutex = Mutex()
    }
}
