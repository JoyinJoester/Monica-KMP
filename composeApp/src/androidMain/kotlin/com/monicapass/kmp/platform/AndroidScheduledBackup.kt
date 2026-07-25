package com.monicapass.kmp.platform

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.ContextCompat
import androidx.core.app.ActivityCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkRequest
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.monicapass.kmp.sync.JvmRemoteTransportFactory
import com.monicapass.kmp.sync.OneDriveConnection
import com.monicapass.kmp.sync.RemoteObjectPath
import com.monicapass.kmp.sync.RemoteReadResult
import com.monicapass.kmp.sync.RemoteTransportException
import com.monicapass.kmp.sync.RemoteWriteCondition
import com.monicapass.kmp.sync.RemoteWriteResult
import com.monicapass.kmp.sync.WebDavConnection
import java.net.URI
import java.nio.ByteBuffer
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class AndroidScheduledBackupController(context: Context) : ScheduledBackupController {
    private val activity = context as? Activity
    private val appContext = context.applicationContext
    private val store = AndroidScheduledBackupConfigStore(appContext)
    private val workManager = WorkManager.getInstance(appContext)

    override val isAvailable: Boolean = true

    override suspend fun load(): ScheduledBackupSettings = store.load()?.toSettings()
        ?: ScheduledBackupSettings()

    override suspend fun configureWebDav(
        connection: WebDavConnection,
        intervalHours: Long,
        wifiOnly: Boolean,
    ) {
        requireHttps(connection.endpoint)
        require(connection.username.isNotBlank()) { "WebDAV username is required" }
        store.save(
            StoredScheduledBackup(
                enabled = true,
                provider = ScheduledBackupProvider.WEBDAV.name,
                endpoint = connection.endpoint.trim(),
                username = connection.username,
                password = connection.password,
                intervalHours = intervalHours.coerceIn(1, 168),
                wifiOnly = wifiOnly,
            ),
        )
        schedule(intervalHours, wifiOnly)
        requestNotificationPermission()
    }

    override suspend fun configureOneDrive(
        connection: OneDriveConnection,
        intervalHours: Long,
        wifiOnly: Boolean,
    ) {
        require(connection.accessToken.isNotBlank()) { "OneDrive access token is required" }
        store.save(
            StoredScheduledBackup(
                enabled = true,
                provider = ScheduledBackupProvider.ONEDRIVE.name,
                accessToken = connection.accessToken,
                intervalHours = intervalHours.coerceIn(1, 168),
                wifiOnly = wifiOnly,
            ),
        )
        schedule(intervalHours, wifiOnly)
        requestNotificationPermission()
    }

    override suspend fun runNow() {
        check(store.load()?.enabled == true) { "Scheduled backup is not configured" }
        val request = OneTimeWorkRequestBuilder<EncryptedBackupWorker>()
            .setConstraints(networkConstraints(store.load()?.wifiOnly == true))
            .setInputData(workDataOf(EncryptedBackupWorker.KEY_PERIODIC to false))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniqueWork(IMMEDIATE_WORK, ExistingWorkPolicy.KEEP, request)
    }

    override suspend fun disable() {
        workManager.cancelUniqueWork(PERIODIC_WORK)
        workManager.cancelUniqueWork(IMMEDIATE_WORK)
        store.clear()
    }

    private fun schedule(intervalHours: Long, wifiOnly: Boolean) {
        val request = PeriodicWorkRequestBuilder<EncryptedBackupWorker>(
            intervalHours.coerceIn(1, 168),
            TimeUnit.HOURS,
        )
            .setConstraints(networkConstraints(wifiOnly))
            .setInputData(workDataOf(EncryptedBackupWorker.KEY_PERIODIC to true))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        workManager.enqueueUniquePeriodicWork(
            PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    private fun requireHttps(endpoint: String) {
        val uri = runCatching { URI(endpoint.trim()) }.getOrNull()
        require(uri?.scheme.equals("https", ignoreCase = true) && !uri?.host.isNullOrBlank() && uri?.userInfo == null) {
            "WebDAV endpoint must be an HTTPS URL without embedded credentials"
        }
    }

    private fun networkConstraints(wifiOnly: Boolean): Constraints = Constraints.Builder()
        .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .build()

    private fun requestNotificationPermission() {
        val host = activity ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(host, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                host,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                NOTIFICATION_PERMISSION_REQUEST,
            )
        }
    }

    private companion object {
        const val PERIODIC_WORK = "monica_encrypted_backup_periodic_v1"
        const val IMMEDIATE_WORK = "monica_encrypted_backup_now_v1"
        const val NOTIFICATION_PERMISSION_REQUEST = 4202
    }
}

class EncryptedBackupWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val config = AndroidScheduledBackupConfigStore(applicationContext).load()
            ?.takeIf { it.enabled } ?: return Result.success()
        val periodic = inputData.getBoolean(KEY_PERIODIC, true)
        val vault = AndroidVaultRuntime.get(applicationContext)
        if (!vault.isUnlocked) {
            BackupNotifications.show(applicationContext, false, "保险库已锁定，未运行自动备份")
            return when (lockedBackupAction(periodic, runAttemptCount, MAX_RETRIES)) {
                LockedBackupAction.SKIP -> Result.success()
                LockedBackupAction.RETRY -> Result.retry()
            }
        }
        var encryptedBackup: ByteArray? = null
        return try {
            encryptedBackup = vault.exportEncryptedBackup()
            val transport = when (config.provider) {
                ScheduledBackupProvider.WEBDAV.name -> JvmRemoteTransportFactory().webDav(
                    WebDavConnection(config.endpoint, config.username, config.password),
                )
                ScheduledBackupProvider.ONEDRIVE.name -> JvmRemoteTransportFactory().oneDrive(
                    OneDriveConnection(config.accessToken),
                )
                else -> return Result.failure()
            }
            val condition = when (val existing = transport.read(BACKUP_PATH)) {
                RemoteReadResult.Missing -> RemoteWriteCondition.MustNotExist
                is RemoteReadResult.Found -> existing.value.metadata.etag
                    ?.let(RemoteWriteCondition::EtagMatches) ?: RemoteWriteCondition.Unconditional
                is RemoteReadResult.NotModified -> RemoteWriteCondition.Unconditional
            }
            when (transport.write(BACKUP_PATH, encryptedBackup, condition)) {
                is RemoteWriteResult.Written -> {
                    BackupNotifications.show(applicationContext, true, "加密备份已完成")
                    Result.success()
                }
                is RemoteWriteResult.Conflict -> {
                    BackupNotifications.show(applicationContext, false, "远端备份已变化，本次未覆盖")
                    if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
                }
            }
        } catch (failure: RemoteTransportException) {
            BackupNotifications.show(applicationContext, false, "加密备份暂时失败")
            if (failure.retryable && runAttemptCount < MAX_RETRIES) Result.retry() else Result.failure()
        } catch (_: Throwable) {
            BackupNotifications.show(applicationContext, false, "加密备份失败")
            Result.failure()
        } finally {
            encryptedBackup?.fill(0)
        }
    }

    companion object {
        const val KEY_PERIODIC = "periodic"
        private const val MAX_RETRIES = 3
        private val BACKUP_PATH = RemoteObjectPath("monica/backup.mkv")
    }
}

@Serializable
internal data class StoredScheduledBackup(
    val enabled: Boolean,
    val provider: String,
    val endpoint: String = "",
    val username: String = "",
    val password: String = "",
    val accessToken: String = "",
    val intervalHours: Long = 24,
    val wifiOnly: Boolean = false,
) {
    fun toSettings(): ScheduledBackupSettings = ScheduledBackupSettings(
        enabled = enabled,
        provider = runCatching { ScheduledBackupProvider.valueOf(provider) }.getOrNull(),
        intervalHours = intervalHours,
        wifiOnly = wifiOnly,
    )
}

internal class AndroidScheduledBackupConfigStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }

    fun load(): StoredScheduledBackup? {
        val encoded = preferences.getString(CONFIG, null) ?: return null
        return runCatching {
            val payload = Base64.decode(encoded, Base64.NO_WRAP)
            val buffer = ByteBuffer.wrap(payload)
            val ivSize = buffer.int
            require(ivSize in 12..32 && buffer.remaining() > ivSize)
            val iv = ByteArray(ivSize).also(buffer::get)
            val ciphertext = ByteArray(buffer.remaining()).also(buffer::get)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            json.decodeFromString<StoredScheduledBackup>(cipher.doFinal(ciphertext).decodeToString())
        }.getOrNull()
    }

    fun save(config: StoredScheduledBackup) {
        val plaintext = json.encodeToString(config).encodeToByteArray()
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val ciphertext = cipher.doFinal(plaintext)
            val payload = ByteBuffer.allocate(4 + cipher.iv.size + ciphertext.size)
                .putInt(cipher.iv.size).put(cipher.iv).put(ciphertext).array()
            preferences.edit().putString(CONFIG, Base64.encodeToString(payload, Base64.NO_WRAP)).apply()
        } finally {
            plaintext.fill(0)
        }
    }

    fun clear() {
        preferences.edit().remove(CONFIG).apply()
    }

    private fun key(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setUserAuthenticationRequired(false)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val PREFERENCES = "monica_scheduled_backup_v1"
        const val CONFIG = "encrypted_config"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "monica.scheduled.backup.config.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}

private object BackupNotifications {
    private const val CHANNEL = "encrypted_backup_status"
    private const val NOTIFICATION_ID = 4201

    fun show(context: Context, success: Boolean, message: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "加密备份", NotificationManager.IMPORTANCE_LOW),
            )
        }
        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }
            .setSmallIcon(if (success) android.R.drawable.stat_sys_upload_done else android.R.drawable.stat_notify_error)
            .setContentTitle("Monica KMP")
            .setContentText(message)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }
}
