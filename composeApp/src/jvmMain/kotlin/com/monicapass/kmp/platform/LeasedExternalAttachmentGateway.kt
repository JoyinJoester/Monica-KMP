package com.monicapass.kmp.platform

import com.monicapass.kmp.exchange.ExchangeReadLimits
import java.io.File
import kotlinx.coroutines.*

/** Joins writes before returning caller-owned bytes, then retains only a bounded external lease. */
internal class LeasedExternalAttachmentGateway(
    cacheDirectory: File,
    private val launchFile: suspend (File, String, String, () -> Boolean) -> Boolean,
    private val revokeFile: (File) -> Unit = {},
    private val retentionMillis: Long = 5 * 60_000L,
    private val validateFile: (String) -> Unit = {},
) : ExternalAttachmentGateway {
    private val files = ExternalAttachmentFiles(cacheDirectory)
    private val monitor = Any()
    private val cleanupJob = SupervisorJob()
    private val cleanupScope = CoroutineScope(cleanupJob + Dispatchers.IO)
    private var generation = 0L
    private var unlocked = false
    private var resumed = false
    private var closed = false
    private class Lease(val file: File, var leftApp: Boolean = false, var expiry: Job? = null)
    private val leases = mutableMapOf<File, Lease>()

    override suspend fun open(fileName: String, mimeType: String, bytes: ByteArray, isCurrent: () -> Boolean): Boolean {
        require(bytes.isNotEmpty() && bytes.size <= ExchangeReadLimits.ATTACHMENT)
        val expected = synchronized(monitor) { if (closed || !unlocked || !resumed) return false else generation }
        var file: File? = null
        var retained = false
        fun allowed() = synchronized(monitor) { !closed && unlocked && generation == expected } && isCurrent()
        try {
            currentCoroutineContext().ensureActive()
            if (!allowed()) return false
            validateFile(fileName)
            withContext(Dispatchers.IO) {
                currentCoroutineContext().ensureActive()
                file = files.create(fileName)
                file!!.outputStream().use { it.write(bytes); it.flush() }
            }
            currentCoroutineContext().ensureActive()
            if (!allowed()) return false
            val ready = checkNotNull(file)
            synchronized(monitor) {
                if (closed || !unlocked || generation != expected) return false
                leases[ready] = Lease(ready)
            }
            val launched = launchFile(ready, fileName, mimeType.ifBlank { "application/octet-stream" }) {
                allowed() && synchronized(monitor) { resumed && ready in leases }
            }
            currentCoroutineContext().ensureActive()
            if (!launched || !allowed()) return false
            synchronized(monitor) {
                val lease = leases[ready]
                if (lease != null && !closed && unlocked && generation == expected) {
                    lease.expiry = cleanupScope.launch {
                        delay(retentionMillis)
                        release(ready)
                    }
                    retained = true
                }
            }
            return retained
        } finally {
            if (!retained) file?.let { ready ->
                synchronized(monitor) { leases.remove(ready)?.expiry?.cancel() }
                withContext(NonCancellable + Dispatchers.IO) { discard(ready) }
            }
        }
    }

    override fun updateSession(unlocked: Boolean, resumed: Boolean) {
        val release = synchronized(monitor) {
            if (closed) return
            if (this.unlocked && !unlocked) generation++
            val returned = !this.resumed && resumed
            this.unlocked = unlocked
            this.resumed = resumed
            if (!resumed) leases.values.forEach { it.leftApp = true }
            leases.values.filter { !unlocked || (returned && it.leftApp) }.map { it.file }
        }
        release.forEach { release(it) }
    }

    override fun close() {
        val release = synchronized(monitor) {
            if (closed) return
            closed = true; generation++
            leases.keys.toList()
        }
        release.forEach { release(it) }
        cleanupJob.complete()
    }

    private fun release(file: File) {
        val lease = synchronized(monitor) { leases.remove(file) } ?: return
        lease.expiry?.cancel()
        cleanupScope.launch { discard(file) }
    }

    private fun discard(file: File) {
        runCatching { revokeFile(file) }
        // A Windows viewer may still have the file open. A future create also retries owned orphans.
        runCatching { files.release(file) }
    }
}
