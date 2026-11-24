package com.monicapass.kmp.providers.backup

import com.monicapass.kmp.providers.providerSha256
import com.monicapass.kmp.providers.webdav.*
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

@Serializable
data class BackupVersion(val path: String, val sha256: String, val etag: String?)

@Serializable
data class PendingBackup(val id: String, val path: String, val sha256: String, val attempts: Int = 0)

/** Stored inside the authenticated vault; never UI properties or a log. */
@Serializable
data class AutomaticBackupConfig(
    val enabled: Boolean = false,
    val account: WebDavAccount? = null,
    val directory: String = "",
    val owner: String = "",
    val intervalHours: Int = 24,
    val keepCount: Int = 7,
    val nextAttemptAt: Long = 0,
    val lastCompletedAt: Long? = null,
    val pending: PendingBackup? = null,
    val versions: List<BackupVersion> = emptyList(),
    val status: BackupStatus = BackupStatus.IDLE,
    val failures: Int = 0,
) { override fun toString() = "AutomaticBackupConfig(<redacted>)" }

@Serializable
enum class BackupStatus { IDLE, COMPLETE, RETRY, REVIEW, CONFLICT, AUTHENTICATION, FAILED, RETENTION }

/** The contents are already an encrypted vault bundle; the key and credentials stay in the vault. */
interface BackupPayloadStore {
    /** Native cloud ciphertext recovery must not evict scheduling or Steam payloads. */
    val cloudRecovery: BackupPayloadStore get() = this
    /** Retained Steam recovery/history has a separate bounded budget on supported platforms. */
    val steamReplacement: BackupPayloadStore get() = this
    val available: Boolean
    val maintenance: BackupPayloadStore get() = this
    suspend fun create(id: String, encryptedBundle: ByteArray)
    suspend fun read(id: String): ByteArray
    suspend fun remove(id: String)
}

object UnavailableBackupPayloadStore : BackupPayloadStore {
    override val available = false
    override suspend fun create(id: String, encryptedBundle: ByteArray) = error("Backup storage unavailable")
    override suspend fun read(id: String): ByteArray = error("Backup storage unavailable")
    override suspend fun remove(id: String) = Unit
}

/** One exact operation survives restart. A new snapshot never substitutes for a pending upload. */
class AutomaticBackupService(
    private val vault: SecureVaultService,
    private val payloads: BackupPayloadStore,
    private val now: () -> Long,
    private val clientFactory: (WebDavAccount) -> WebDavClient = ::createWebDavClient,
) {
    val available get() = payloads.available
    private val mutex = Mutex()
    suspend fun load(): AutomaticBackupConfig = vault.getAutomaticBackupConfig()

    suspend fun configure(account: WebDavAccount, directory: WebDavPath, intervalHours: Int, keepCount: Int) = mutex.withLock {
        require(available && intervalHours in 1..168 && keepCount in 1..30)
        val generation = vault.sessionGeneration
        val old = load()
        check(old.pending == null) { "Verify the pending backup before changing its destination" }
        val sameDestination = old.account == account && old.directory == directory.value && old.owner.isNotBlank()
        val config = if (sameDestination) old.copy(enabled = true, intervalHours = intervalHours, keepCount = keepCount,
            nextAttemptAt = 0, status = BackupStatus.IDLE, failures = 0)
        else AutomaticBackupConfig(true, account, directory.value, vault.createEntryId(), intervalHours, keepCount)
        vault.saveAutomaticBackupConfig(config, generation)
    }

    suspend fun disable() = mutex.withLock {
        val generation = vault.sessionGeneration
        val old = load()
        // Preserve the original destination and intent even when scheduling is disabled.
        vault.saveAutomaticBackupConfig(old.copy(enabled = false), generation)
    }

    suspend fun runDue(force: Boolean = false): AutomaticBackupConfig = mutex.withLock {
        val generation = vault.sessionGeneration
        var config = load()
        if (!available || (!config.enabled && !(force && config.pending != null)) ||
            (!force && now() < config.nextAttemptAt)) return@withLock config
        fun guard() {
            if (!vault.isUnlocked || generation != vault.sessionGeneration) throw CancellationException("Backup session revoked")
        }
        suspend fun save(value: AutomaticBackupConfig) {
            currentCoroutineContext().ensureActive(); guard()
            vault.saveAutomaticBackupConfig(value, generation)
            currentCoroutineContext().ensureActive(); guard()
            config = value
        }
        val account = config.account ?: return@withLock config
        val client = clientFactory(account)
        try {
            if (config.pending == null) {
                if (config.status in setOf(BackupStatus.REVIEW, BackupStatus.CONFLICT, BackupStatus.AUTHENTICATION) && !force)
                    return@withLock config
                require(config.versions.size < 64) { "Review retained versions before creating more" }
                guard()
                val id = vault.createEntryId()
                val path = WebDavPath(config.directory).child("monica-auto-${config.owner}-$id.mkv-backup")
                val bytes = vault.exportEncryptedBackup(omitAutomaticBackupState = true)
                try {
                    require(bytes.size <= WebDavClient.DEFAULT_MAX_FILE_BYTES)
                    val sha = providerSha256(bytes)
                    guard(); payloads.create(id, bytes); guard()
                    save(config.copy(pending = PendingBackup(id, path.value, sha), status = BackupStatus.IDLE))
                } finally { bytes.fill(0) }
            }
            val pending = checkNotNull(config.pending)
            val path = WebDavPath(pending.path)
            require(path.parent.value == config.directory && path.name == "monica-auto-${config.owner}-${pending.id}.mkv-backup")
            guard()
            val observed = readOrMissing(client, path)
            guard()
            if (observed != null) {
                try {
                    if (providerSha256(observed.bytes) != pending.sha256) {
                        save(config.copy(status = BackupStatus.CONFLICT, nextAttemptAt = Long.MAX_VALUE))
                        return@withLock config
                    }
                    complete(config, observed.revision, ::save)
                } finally { observed.bytes.fill(0) }
            } else {
                if (pending.attempts >= MAX_ATTEMPTS || config.status == BackupStatus.CONFLICT) {
                    save(config.copy(status = BackupStatus.REVIEW, nextAttemptAt = Long.MAX_VALUE))
                    return@withLock config
                }
                val bytes = payloads.read(pending.id)
                try {
                    require(providerSha256(bytes) == pending.sha256) { "Pending backup changed" }
                    // Persist attempt before issuing PUT: crash/cancellation cannot erase uncertainty.
                    save(config.copy(pending = pending.copy(attempts = pending.attempts + 1)))
                    guard(); currentCoroutineContext().ensureActive()
                    val result = client.create(path, bytes)
                    guard()
                    // Written/Conflict/Uncertain all require the same exact read-back proof.
                    val verified = readOrMissing(client, path)
                    guard()
                    if (verified != null) try {
                        if (providerSha256(verified.bytes) == pending.sha256) complete(config, verified.revision, ::save)
                        else save(config.copy(status = BackupStatus.CONFLICT, nextAttemptAt = Long.MAX_VALUE))
                    } finally { verified.bytes.fill(0) }
                    else if (result == WebDavWriteResult.Conflict)
                        save(config.copy(status = BackupStatus.CONFLICT, nextAttemptAt = Long.MAX_VALUE))
                    else save(retry(config))
                } finally { bytes.fill(0) }
            }
            if (config.pending == null) {
                guard()
                payloads.remove(pending.id)
                prune(config, client, ::guard, ::save)
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (failure: WebDavException) {
            guard()
            val status = when (failure.kind) {
                WebDavErrorKind.AUTH_REQUIRED, WebDavErrorKind.CERTIFICATE_UNTRUSTED -> BackupStatus.AUTHENTICATION
                WebDavErrorKind.CONFLICT -> BackupStatus.CONFLICT
                WebDavErrorKind.NETWORK, WebDavErrorKind.RATE_LIMITED -> BackupStatus.RETRY
                else -> BackupStatus.REVIEW
            }
            val value = if (status == BackupStatus.RETRY) retry(config, failure.retryAfterMillis) else
                config.copy(status = status, nextAttemptAt = Long.MAX_VALUE)
            save(value)
        } catch (_: Exception) {
            guard(); save(config.copy(status = BackupStatus.REVIEW, nextAttemptAt = Long.MAX_VALUE))
        } finally { client.close() }
        config
    }

    private suspend fun complete(config: AutomaticBackupConfig, revision: WebDavRevision, save: suspend (AutomaticBackupConfig) -> Unit) {
        val pending = checkNotNull(config.pending)
        val at = now()
        save(config.copy(pending = null, status = BackupStatus.COMPLETE, lastCompletedAt = at,
            nextAttemptAt = at + config.intervalHours * 3_600_000L, failures = 0,
            versions = config.versions.filterNot { it.path == pending.path } + BackupVersion(pending.path, pending.sha256, revision.etag)))
    }

    private suspend fun prune(initial: AutomaticBackupConfig, client: WebDavClient, guard: () -> Unit,
        save: suspend (AutomaticBackupConfig) -> Unit) {
        var config = initial
        for (version in config.versions.take((config.versions.size - config.keepCount).coerceAtLeast(0))) {
            val path = WebDavPath(version.path)
            require(path.parent.value == config.directory && path.name.startsWith("monica-auto-${config.owner}-") && path.name.endsWith(".mkv-backup"))
            guard()
            val read = readOrMissing(client, path)
            guard()
            val safe = if (read == null) true else try {
                if (providerSha256(read.bytes) != version.sha256 || !read.revision.canReplace || read.revision.etag != version.etag) false
                else {
                    guard(); currentCoroutineContext().ensureActive()
                    when (client.remove(path, read.revision)) {
                        is WebDavWriteResult.Written -> true
                        else -> false
                    }
                }
            } finally { read.bytes.fill(0) }
            guard()
            if (!safe) { save(config.copy(status = BackupStatus.RETENTION)); return }
            config = config.copy(versions = config.versions.filterNot { it.path == version.path })
            save(config)
        }
    }

    private fun retry(config: AutomaticBackupConfig, retryAfter: Long? = null): AutomaticBackupConfig {
        val attempts = config.pending?.attempts ?: 0
        return if (attempts >= MAX_ATTEMPTS || config.failures + 1 >= MAX_ATTEMPTS)
            config.copy(status = BackupStatus.REVIEW, nextAttemptAt = Long.MAX_VALUE, failures = config.failures + 1)
        else config.copy(status = BackupStatus.RETRY, failures = config.failures + 1, nextAttemptAt = now() +
            maxOf((60_000L shl attempts.coerceIn(0, 3)), (retryAfter ?: 0).coerceIn(0, 86_400_000L)))
    }

    private suspend fun readOrMissing(client: WebDavClient, path: WebDavPath): WebDavRead? = try { client.read(path) }
    catch (error: WebDavException) { if (error.kind == WebDavErrorKind.NOT_FOUND) null else throw error }

    private companion object { const val MAX_ATTEMPTS = 3 }
}
