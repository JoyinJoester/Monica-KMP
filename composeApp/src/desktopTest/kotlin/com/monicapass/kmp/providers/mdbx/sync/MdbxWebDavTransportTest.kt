package com.monicapass.kmp.providers.mdbx.sync

import com.monicapass.kmp.presentation.MemoryDav
import com.monicapass.kmp.providers.webdav.*
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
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
        assertFails { transport.writeFrom(key, file) }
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
