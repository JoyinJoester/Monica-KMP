package com.monicapass.kmp.providers.mdbx.sync

import com.monicapass.kmp.providers.providerSha256
import com.monicapass.kmp.providers.webdav.*
import java.io.File
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/** Only immutable objects. No replace, move or delete is exposed to the coordinator. */
internal class MdbxWebDavTransport(private val client: WebDavClient, private val authorize: suspend () -> Unit) : MdbxRemoteTransport {
    private var transferred = 0L
    private var calls = 0
    private suspend fun guard() { currentCoroutineContext().ensureActive(); authorize(); check(++calls <= 30_000) }
    // Keep long waits outside the native sync lease. Never replay a mutation here.
    private suspend fun <T> readOnceMoreIfThrottled(request: suspend () -> T): T {
        guard()
        try { return request() } catch (e: WebDavException) {
            val wait = e.retryAfterMillis ?: throw e
            if ((e.httpStatus != 429 && e.httpStatus != 503) || wait !in 1L..5_000L) throw e
            delay(wait)
            guard()
            return request()
        }
    }
    private fun checked(text: String): WebDavPath {
        require(text.length in 1..2048); return WebDavPath(MdbxRemoteSyncPaths.normalizePath(text))
    }
    private fun consume(n: Long) { require(n in 0..WebDavClient.DEFAULT_MAX_FILE_BYTES.toLong()); transferred += n; require(transferred <= 512L * 1024 * 1024) }
    override suspend fun testConnection() { list(null) }
    override suspend fun list(path: String?): List<MdbxRemoteObject> {
        val dir = path?.takeIf(String::isNotEmpty)?.let(::checked) ?: WebDavPath.Root
        val rows = readOnceMoreIfThrottled { client.list(dir) }; guard(); require(rows.size <= 10_000)
        return rows.map { require(it.path.parent == dir && it.path.name == it.name && it.path != dir)
            MdbxRemoteObject(it.path.value, it.directory, it.sizeBytes, it.etag, it.modifiedAtEpochMillis)
        }.also { require(it.map { row -> row.path }.toSet().size == it.size) }
    }
    override suspend fun stat(path: String): MdbxRemoteObject? {
        val file = checked(path); return try { list(file.parent.value).singleOrNull { it.path == file.value } }
        catch (e: WebDavException) { if (e.kind == WebDavErrorKind.NOT_FOUND) null else throw e }
    }
    override suspend fun ensureDirectory(path: String) {
        var dir = WebDavPath.Root
        for (part in checked(path).value.split('/')) {
            dir = dir.child(part); val current = stat(dir.value)
            if (current == null) {
                guard(); try { client.createDirectory(dir); guard() } catch (e: WebDavException) {
                    if ((e.kind != WebDavErrorKind.CONFLICT && e.httpStatus != 405) || stat(dir.value)?.isDirectory != true) throw e
                }
            } else require(current.isDirectory)
        }
    }
    override suspend fun readTo(path: String, destination: File) {
        val file = checked(path)
        val max = if (file.name.endsWith(".mdbxsync")) 32 * 1024 * 1024 else WebDavClient.DEFAULT_MAX_FILE_BYTES
        val read = readOnceMoreIfThrottled { client.read(file, max) }
        try { guard(); consume(read.bytes.size.toLong()); require(read.revision.sha256 == providerSha256(read.bytes))
            destination.outputStream().use { it.write(read.bytes); it.fd.sync() }
        } finally { read.bytes.fill(0) }
    }
    override suspend fun writeFrom(path: String, source: File, mode: MdbxRemoteWriteMode, expectedVersion: String?): MdbxRemoteObject {
        require(mode == MdbxRemoteWriteMode.CREATE_ONLY && expectedVersion == null)
        val f = checked(path); guard(); val size = source.length(); consume(size)
        val bytes = source.readBytes(); require(bytes.size.toLong() == size)
        try {
            val digest = providerSha256(bytes)
            if (stat(f.value) == null) {
                guard()
                val result = client.create(f, bytes)
                if (result is WebDavWriteResult.Uncertain && (result.httpStatus == 429 || result.httpStatus == 503)) {
                    throw WebDavException(result.reason, "WebDAV upload throttled", result.httpStatus, result.retryAfterMillis)
                }
            }
            val read = readOnceMoreIfThrottled { client.read(f, size.toInt().coerceAtLeast(1)) }
            try { guard(); consume(read.bytes.size.toLong()); require(read.bytes.size == bytes.size &&
                read.revision.sha256 == digest && providerSha256(read.bytes) == digest)
            } finally { read.bytes.fill(0) }
            return MdbxRemoteObject(f.value, false, size, read.revision.etag)
        } finally { bytes.fill(0) }
    }
}
