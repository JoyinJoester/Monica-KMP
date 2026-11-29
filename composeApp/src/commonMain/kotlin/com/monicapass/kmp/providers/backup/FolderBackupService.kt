package com.monicapass.kmp.providers.backup

import com.monicapass.kmp.providers.providerSha256
import com.monicapass.kmp.vault.SecureVaultService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

@Serializable data class FolderBackupTarget(val location: String, val label: String)
@Serializable data class FolderBackupWrap(val iterations: Int, val salt: String, val nonce: String, val ciphertext: String) {
    override fun toString() = "FolderBackupWrap(<redacted>)"
}
@Serializable data class FolderBackupVersion(val name: String, val hash: String, val revision: Long, val time: Long, val handle: String = "")
@Serializable data class FolderBackupConfig(
    val target: FolderBackupTarget? = null, val wrapping: FolderBackupWrap? = null, val installation: String = "", val owner: String = "",
    val enabled: Boolean = false, val onChange: Boolean = true, val hours: Int = 24, val keep: Int = 7,
    val pending: FolderBackupVersion? = null, val versions: List<FolderBackupVersion> = emptyList(),
    val status: BackupStatus = BackupStatus.IDLE, val nextAttempt: Long = 0,
) { override fun toString() = "FolderBackupConfig(<redacted>)" }

interface FolderBackupGateway {
    val available: Boolean
    suspend fun choose(): FolderBackupTarget?
    suspend fun installation(): String
    /** Only create a new child, never open an existing file for writing. */
    suspend fun create(target: FolderBackupTarget, name: String, bytes: ByteArray): String
    suspend fun find(target: FolderBackupTarget, name: String): String?
    suspend fun read(target: FolderBackupTarget, name: String, handle: String): ByteArray
    /** False means the original bytes/identity cannot be safely removed. */
    suspend fun prune(target: FolderBackupTarget, version: FolderBackupVersion): Boolean
}
object NoFolderBackupGateway : FolderBackupGateway {
    override val available = false
    override suspend fun choose(): FolderBackupTarget? = null
    override suspend fun installation(): String = error("Unavailable")
    override suspend fun create(target: FolderBackupTarget, name: String, bytes: ByteArray): String = error("Unavailable")
    override suspend fun find(target: FolderBackupTarget, name: String): String? = null
    override suspend fun read(target: FolderBackupTarget, name: String, handle: String): ByteArray = error("Unavailable")
    override suspend fun prune(target: FolderBackupTarget, version: FolderBackupVersion) = false
}

internal val folderBackupName = Regex("monica-auto-[0-9a-f]{32}-[0-9a-f]{32}\\.mkv")
internal const val FOLDER_BACKUP_LIMIT = 256 * 1024 * 1024

class FolderBackupService(private val vault: SecureVaultService, private val files: FolderBackupGateway, private val now: () -> Long) {
    val available get() = files.available
    private val mutex = Mutex()
    suspend fun load() = vault.folderBackupInfo().first
    suspend fun choose() = files.choose()
    suspend fun configure(target: FolderBackupTarget, password: String, hours: Int, keep: Int, change: Boolean) = mutex.withLock {
        require(hours in 1..168 && keep in 1..30 && password.length >= 8)
        val session = vault.sessionGeneration; val old = load(); check(old.pending == null)
        val install = files.installation(); val wrapping = vault.createFolderBackupWrap(password, session)
        val same = old.target == target && old.installation == install
        val base = if (same) old else FolderBackupConfig(owner = vault.createEntryId(), installation = install)
        vault.saveFolderBackupConfig(old, base.copy(target = target, wrapping = wrapping, enabled = true, hours = hours,
            keep = keep, onChange = change, nextAttempt = 0, status = BackupStatus.IDLE), session)
    }
    suspend fun disable() = mutex.withLock {
        val g = vault.sessionGeneration; val old = load(); vault.saveFolderBackupConfig(old, old.copy(enabled = false), g)
    }
    /** User-approved reset of local intent only. Never deletes or overwrites an unverified child. */
    suspend fun leaveUnverified() = mutex.withLock {
        val g = vault.sessionGeneration; val old = load(); check(old.pending != null && old.status == BackupStatus.REVIEW)
        vault.saveFolderBackupConfig(old, old.copy(pending = null, enabled = false, status = BackupStatus.IDLE), g)
    }
    suspend fun runDue(force: Boolean = false) = mutex.withLock {
        val g = vault.sessionGeneration; val (old, revision) = vault.folderBackupInfo(); var cfg = old
        val target = cfg.target ?: return@withLock cfg
        if (!cfg.enabled && !(force && cfg.pending != null)) return@withLock cfg
        val last = cfg.versions.lastOrNull()
        val changed = cfg.onChange && revision != last?.revision
        if (!force && (now() < cfg.nextAttempt || cfg.pending?.let { cfg.status == BackupStatus.REVIEW } == true ||
                cfg.pending == null && last != null && !changed && now() - last.time < cfg.hours * 3_600_000L)) return@withLock cfg
        check(cfg.installation == files.installation()) { "Configure this installation before writing backups" }
        suspend fun guard() { currentCoroutineContext().ensureActive(); if (!vault.isUnlocked || vault.sessionGeneration != g) throw CancellationException("Backup session revoked") }
        suspend fun save(next: FolderBackupConfig) { guard(); vault.saveFolderBackupConfig(cfg, next, g); cfg = next }
        try {
            val pending = cfg.pending
            if (pending == null && cfg.status == BackupStatus.RETENTION && cfg.versions.size > cfg.keep) {
                // Stop creating new versions until old files are gone or can be retired safely.
                val stale = cfg.versions.dropLast(cfg.keep)
                for (item in stale) {
                    guard()
                    if (item.name.startsWith("monica-auto-${cfg.owner}-") && folderBackupName.matches(item.name) &&
                        files.prune(target, item)) save(cfg.copy(versions = cfg.versions - item))
                }
                if (cfg.versions.size > cfg.keep) {
                    save(cfg.copy(nextAttempt = now() + 3_600_000)); return@withLock cfg
                }
            }
            val ready = if (pending == null) {
                val (sourceRevision, bytes) = vault.exportFolderBackup(cfg, g)
                try {
                    val name = "monica-auto-${cfg.owner}-${vault.createEntryId()}.mkv"
                    require(folderBackupName.matches(name))
                    val planned = FolderBackupVersion(name, providerSha256(bytes), sourceRevision, now())
                    save(cfg.copy(pending = planned))
                    guard(); planned.copy(handle = files.create(target, name, bytes))
                } finally { bytes.fill(0) }
            } else {
                guard(); val handle = files.find(target, pending.name)
                if (handle == null) { save(cfg.copy(status = BackupStatus.REVIEW)); return@withLock cfg }
                pending.copy(handle = handle)
            }
            guard(); val observed = files.read(target, ready.name, ready.handle)
            try { check(providerSha256(observed) == ready.hash) } finally { observed.fill(0) }
            save(cfg.copy(versions = cfg.versions + ready, pending = null, status = BackupStatus.COMPLETE, nextAttempt = 0))
            for (oldVersion in cfg.versions.dropLast(cfg.keep)) {
                guard()
                if (!oldVersion.name.startsWith("monica-auto-${cfg.owner}-") || !folderBackupName.matches(oldVersion.name) ||
                    !files.prune(target, oldVersion)) {
                    save(cfg.copy(status = BackupStatus.RETENTION)); continue
                }
                save(cfg.copy(versions = cfg.versions - oldVersion))
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { save(cfg.copy(status = if (cfg.pending != null) BackupStatus.REVIEW else BackupStatus.RETRY, nextAttempt = now() + 60_000)) }
        cfg
    }
    suspend fun reviewedBytes(item: FolderBackupVersion): ByteArray = mutex.withLock {
        val cfg = load(); check(item in cfg.versions && cfg.installation == files.installation())
        val bytes = files.read(checkNotNull(cfg.target), item.name, item.handle)
        try { check(providerSha256(bytes) == item.hash); bytes } catch (f: Throwable) { bytes.fill(0); throw f }
    }
}
