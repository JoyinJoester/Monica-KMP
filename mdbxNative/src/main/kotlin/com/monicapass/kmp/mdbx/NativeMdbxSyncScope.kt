package com.monicapass.kmp.mdbx

import java.io.File
import uniffi.mdbx_ffi.*

/** A short-lived, ciphertext-only operation surface; no JNI vault handle escapes to the transport. */
class NativeMdbxSyncScope internal constructor(private val vault: MdbxVault, private val authorize: () -> Unit) {
    @Volatile private var valid = true
    internal fun expire() { valid = false }
    private inline fun <T> use(f: MdbxVault.() -> T): T { check(valid); authorize(); return vault.f() }
    fun identifiers() = use { info().let { it.vaultId to it.deviceId } }
    fun hasUnresolvedConflicts() = use { listUnresolvedConflictSummaries(null, 1u, null).items.isNotEmpty() }
    fun incrementalSyncCheckpoint() = use { incrementalSyncCheckpoint() }
    fun createIncrementalSyncBootstrap(destination: String) = use { createIncrementalSyncBootstrap(destination) }
    fun exportIncrementalSyncSegment(destination: String, base: MdbxIncrementalSyncCheckpoint,
        resume: MdbxIncrementalSyncResume?, pageSize: UInt) = use {
        // The native no-clobber rename uses Win32 paths. Keep the original path in the checkpoint.
        val target = if (File.separatorChar == '\\') File(destination).toPath().windowsApiPath() else destination
        exportIncrementalSyncSegment(target, base, resume, pageSize)
    }
    fun inspectIncrementalSyncSegment(source: String) = use { inspectIncrementalSyncSegment(source) }
    fun applyIncrementalSyncSegment(source: String, expectedBase: MdbxIncrementalSyncCheckpoint, expectedResume: MdbxIncrementalSyncResume?) =
        use { applyIncrementalSyncSegment(source, expectedBase, expectedResume) }
    fun listExternalBlobReferences(cursor: String?, size: UInt) = use { listExternalBlobReferences(cursor, size) }
    fun hasExternalBlob(id: String, size: ULong) = use { hasExternalBlob(id, size) }
    fun readExternalBlobChunk(id: String, size: ULong, offset: ULong, max: UInt) = use { readExternalBlobChunk(id, size, offset, max) }
    fun writeExternalBlobChunk(id: String, size: ULong, offset: ULong, ciphertext: ByteArray, finalize: Boolean) =
        use { writeExternalBlobChunk(id, size, offset, ciphertext, finalize) }
    fun acquireExternalBlobLease(id: String, owner: String, time: Long, ttl: Long) = use { acquireExternalBlobLease(id, owner, time, ttl) }
    fun releaseExternalBlobLease(id: String, owner: String) = use { releaseExternalBlobLease(id, owner) }
    fun abortExternalBlobTransfer(id: String, owner: String) = use { abortExternalBlobTransfer(id, owner) }
}
