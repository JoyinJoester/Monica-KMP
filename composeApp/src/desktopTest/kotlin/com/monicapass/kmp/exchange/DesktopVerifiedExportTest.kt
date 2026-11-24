package com.monicapass.kmp.exchange

import java.nio.file.Files
import java.nio.file.FileAlreadyExistsException
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class DesktopVerifiedExportTest {
    @Test fun authenticationFailureDoesNotCreateOutputAndPartialOutputIsRemoved() = runBlocking {
        val dir = Files.createTempDirectory("monica-verified-export-")
        try {
            val target=dir.resolve("received.bin")
            assertFalse(DesktopExportFileWriter().writeVerified(target, {}) { false })
            assertFalse(Files.exists(target))
            assertFalse(DesktopExportFileWriter().writeVerified(target, {}) { open ->
                open().use { it.write(byteArrayOf(1,2,3)) }; false
            })
            Files.list(dir).use { assertEquals(0, it.count()) }
        } finally { Files.deleteIfExists(dir) }
    }
    @Test fun successfulStreamPublishesCompleteBytesAndRacingTargetIsPreserved() = runBlocking {
        val dir = Files.createTempDirectory("monica-verified-export-")
        try {
            val target=dir.resolve("received.bin")
            val bytes=ByteArray(150_000) { (it % 251).toByte() }
            assertTrue(DesktopExportFileWriter().writeVerified(target, {}) { open -> open().use { it.write(bytes) }; true })
            assertContentEquals(bytes,Files.readAllBytes(target))
            assertFailsWith<FileAlreadyExistsException> { DesktopExportFileWriter().writeVerified(target, {}) { error("Must not open") } }
            Files.delete(target)
            val writer=DesktopExportFileWriter(beforePublish={ Files.write(target, byteArrayOf(9)) })
            assertFailsWith<FileAlreadyExistsException> { writer.writeVerified(target,{}) { open -> open().use { it.write(bytes) }; true } }
            assertContentEquals(byteArrayOf(9),Files.readAllBytes(target))
            Files.list(dir).use { assertEquals(1,it.count()) }
            Files.delete(target)
        } finally { Files.deleteIfExists(dir) }
    }
}
