package com.monicapass.kmp.providers.mdbx.sync

import com.monicapass.kmp.presentation.MemoryDav
import com.monicapass.kmp.providers.mdbx.MdbxSyncException
import com.monicapass.kmp.providers.mdbx.MdbxSyncStatus
import com.monicapass.kmp.providers.webdav.*
import java.nio.file.Files
import kotlinx.coroutines.*
import kotlin.test.*

internal open class DirectoryDav : MemoryDav() {
    val directories = mutableSetOf(WebDavPath.Root)
    override suspend fun list(directory: WebDavPath): List<WebDavEntry> {
        if (directory !in directories) throw WebDavException(WebDavErrorKind.NOT_FOUND, "Missing")
        return super.list(directory) + directories.filter { it != directory && it.parent == directory }.map { WebDavEntry(it, it.name, true) }
    }
    override suspend fun createDirectory(directory: WebDavPath) {
        check(directory.parent in directories && directory !in objects && directories.add(directory))
    }
    override suspend fun read(file: WebDavPath, maxBytes: Int): WebDavRead {
        check((objects[file]?.size ?: 0) <= maxBytes)
        return super.read(file, maxBytes)
    }
    override suspend fun create(file: WebDavPath, bytes: ByteArray): WebDavWriteResult {
        check(file.parent in directories && file !in directories); return super.create(file, bytes)
    }
    override suspend fun replace(file: WebDavPath, bytes: ByteArray, expected: WebDavRevision): WebDavWriteResult = error("Must not replace")
}

class MdbxWebDavTransportTest {
    @Test fun throttledReadsWaitForServerAndThrottledPutNeverReplaysOrImmediatelyProbes() = runBlocking<Unit> {
        LoopbackDav().use { dav ->
            val client = dav.client()
            val file = Files.createTempFile("dav-retry", ".part").toFile()
            try {
                dav.seed("/dav/source.mdbx", "fixture")
                for ((method, status) in listOf("PROPFIND" to 429, "GET" to 503)) {
                    val times = java.util.concurrent.CopyOnWriteArrayList<Long>()
                    dav.responder = { request ->
                        if (request.method == method) times.add(System.nanoTime())
                        if (times.size == 1) DavReply(status, headers = mapOf("Retry-After" to "2")) else null
                    }
                    val transport = MdbxWebDavTransport(client) {}
                    if (method == "GET") transport.readTo("source.mdbx", file) else transport.list(null)
                    assertEquals(2, times.size)
                    assertTrue(times.last() - times.first() >= 2_000_000_000L)
                }
                assertEquals("fixture", file.readText())
                dav.requests.clear()
                dav.responder = { if (it.method == "PUT") DavReply(503, headers = mapOf("Retry-After" to "60")) else null }
                val failure = assertFailsWith<UnconfirmedUpload> { MdbxWebDavTransport(client) {}.writeFrom("new.mdbx", file) }
                assertEquals(60_000L, failure.retryAfterMillis)
                assertEquals(listOf("PROPFIND", "PUT"), dav.requests.map { it.method })
            } finally { client.close(); file.delete() }
        }
    }

    @Test fun waitIsCancellableAndRetryRechecksAuthorizationAndStopsAfterOneAttempt() = runBlocking<Unit> {
        val dav = object : DirectoryDav() {
            var calls = 0
            var wait = 10L
            override suspend fun list(directory: WebDavPath): List<WebDavEntry> {
                calls++
                throw WebDavException(WebDavErrorKind.RATE_LIMITED, "limited", 429, wait)
            }
        }
        assertFailsWith<WebDavException> { MdbxWebDavTransport(dav) {}.list(null) }
        assertEquals(2, dav.calls)
        assertFailsWith<IllegalStateException> { MdbxWebDavTransport(dav) { check(dav.calls == 2) }.list(null) }
        assertEquals(3, dav.calls)
        dav.wait = 2_000
        val pending = launch(start = CoroutineStart.UNDISPATCHED) { MdbxWebDavTransport(dav) {}.list(null) }
        pending.cancelAndJoin()
        assertEquals(4, dav.calls)
    }

    @Test fun lostCreateReplyIsReadBackExactAndCollisionCannotOverwrite() = runBlocking {
        val dav = DirectoryDav().apply { uncertain = true }
        val transport = MdbxWebDavTransport(dav) {}
        val root = Files.createTempDirectory("mdbx-dav-proof")
        val file = root.resolve("a").toFile()
        file.writeBytes(byteArrayOf(5, 8, 13))
        transport.ensureDirectory("vaults/path")
        val key = "vaults/path/a.mdbx"
        assertEquals(3, transport.writeFrom(key, file).sizeBytes)
        transport.writeFrom(key, file); assertEquals(1, dav.creates)
        file.writeBytes(byteArrayOf(5, 8, 14))
        assertEquals(MdbxSyncStatus.CONFLICT, assertFailsWith<MdbxSyncException> { transport.writeFrom(key, file) }.status)
        file.writeBytes(byteArrayOf(5))
        assertEquals(MdbxSyncStatus.CONFLICT, assertFailsWith<MdbxSyncException> { transport.writeFrom(key, file) }.status)
        assertEquals(MdbxSyncStatus.CONFLICT, assertFailsWith<MdbxSyncException> { transport.writeFrom("vaults/path", file) }.status)
        assertFails { transport.writeFrom(key, file, MdbxRemoteWriteMode.REPLACE) }
        assertContentEquals(byteArrayOf(5, 8, 13), dav.objects[WebDavPath(key)])
        assertEquals(1, dav.creates); assertEquals(0, dav.replaces)
    }

    @Test fun listingRejectsForeignRowsAndAuthorizationRevocationPreventsPublishingResponse() = runBlocking {
        val wrong = MdbxWebDavTransport(object : DirectoryDav() {
            override suspend fun list(directory: WebDavPath) = listOf(WebDavEntry(WebDavPath("other/a"), "a", false))
        }) {}
        assertFails { wrong.list("mine") }
        var active = true
        val dav = object : DirectoryDav() {
            override suspend fun read(file: WebDavPath, maxBytes: Int) = super.read(file, maxBytes).also { active = false }
        }
        val path = WebDavPath("one"); dav.create(path, byteArrayOf(42))
        val dest = Files.createTempFile("mdbx-dav-gate", ".part").toFile()
        dest.writeBytes(byteArrayOf(2))
        assertFails { MdbxWebDavTransport(dav) { check(active) }.readTo(path.value, dest) }
        assertContentEquals(byteArrayOf(2), dest.readBytes())
    }
}
