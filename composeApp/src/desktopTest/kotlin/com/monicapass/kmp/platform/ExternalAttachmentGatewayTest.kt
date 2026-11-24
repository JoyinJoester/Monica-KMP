package com.monicapass.kmp.platform

import java.io.File
import java.nio.file.Files
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.*
import org.junit.Test
import kotlin.test.*

class ExternalAttachmentGatewayTest {
    @Test fun desktopExecutableAndUnknownAttachmentsNeverReachTheShellOrCreatePlaintext() = runBlocking<Unit> {
        withDirectory { dir ->
            var launches = 0
            var opened: File? = null
            val gateway = LeasedExternalAttachmentGateway(dir, { file, _, _, _ -> opened = file; launches++; true },
                validateFile = ::requireViewableDesktopAttachment)
            try {
                gateway.updateSession(true, true)
                for (name in listOf("program.exe", "command.CMD", "shortcut.lnk", "script.bat", "script.js",
                    "script.ps1", "install.msi", "payload.dll", "link.url", "document.pdf.exe", "unknown.bin", "no-extension")) {
                    assertFailsWith<IllegalArgumentException>(name) {
                        gateway.open(name, "application/pdf", PAYLOAD) { true }
                    }
                    assertTrue(dir.listFiles().orEmpty().isEmpty(), name)
                }
                assertEquals(0, launches)
                assertTrue(gateway.open("document.PDF", "application/pdf", PAYLOAD) { true })
                assertEquals(1, launches)
            } finally {
                gateway.close()
                // A recursive walk races with the asynchronous lease-directory deletion.
                // Await the exact lease first, then retain the whole-fixture residue check.
                opened?.let { awaitRemoved(it) }
                assertTrue(dir.walkTopDown().none { it.isFile })
            }
        }
    }

    @Test fun exactFileBytesSurviveCallerWipeUntilExternalReturnThenAreRemoved() = runBlocking<Unit> {
        withDirectory { dir ->
            lateinit var opened: File
            val revoked = CopyOnWriteArrayList<File>()
            val gateway = LeasedExternalAttachmentGateway(dir, { file, name, mime, current ->
                assertTrue(current()); assertEquals("../original.txt", name); assertEquals("text/plain", mime)
                opened = file; assertContentEquals(PAYLOAD, file.readBytes()); true
            }, { revoked += it })
            try {
                gateway.updateSession(true, true)
                val caller = PAYLOAD.copyOf()
                assertTrue(gateway.open("../original.txt", "text/plain", caller) { true })
                caller.fill(0)
                assertContentEquals(PAYLOAD, opened.readBytes())
                assertTrue(opened.canonicalPath.startsWith(dir.canonicalPath + File.separator))
                gateway.updateSession(true, false)
                assertTrue(opened.exists())
                gateway.updateSession(true, true)
                awaitRemoved(opened)
                assertEquals(listOf(opened), revoked.toList())
                assertFalse(opened.parentFile.exists())
            } finally { gateway.close() }
        }
    }

    @Test fun lockAndParentReplacementBeforePlatformLaunchRejectAndRemovePreparedFile() = runBlocking<Unit> {
        for (lock in listOf(true, false)) withDirectory { dir ->
            val entered = CompletableDeferred<File>(); val release = CompletableDeferred<Unit>()
            var ownerCurrent = true
            var launched = false
            val gateway = LeasedExternalAttachmentGateway(dir, { file, _, _, current ->
                entered.complete(file); release.await(); current().also { launched = it }
            })
            try {
                gateway.updateSession(true, true)
                val pending = async { gateway.open("proof.txt", "text/plain", PAYLOAD) { ownerCurrent } }
                val file = withTimeout(10_000) { entered.await() }
                if (lock) gateway.updateSession(false, true) else ownerCurrent = false
                release.complete(Unit)
                assertFalse(pending.await()); assertFalse(launched); awaitRemoved(file)
            } finally { release.complete(Unit); gateway.close() }
        }
    }

    @Test fun cancellationAndMissingHandlerRemovePlaintextWithoutChangingCallerBuffer() = runBlocking<Unit> {
        for (cancel in listOf(true, false)) withDirectory { dir ->
            val entered = CompletableDeferred<File>()
            val gateway = LeasedExternalAttachmentGateway(dir, { file, _, _, _ ->
                entered.complete(file)
                if (cancel) awaitCancellation() else error("Synthetic missing handler")
            })
            try {
                gateway.updateSession(true, true)
                val bytes = PAYLOAD.copyOf()
                val pending = async { runCatching { gateway.open("proof.txt", "text/plain", bytes) { true } } }
                val file = withTimeout(10_000) { entered.await() }
                if (cancel) { pending.cancelAndJoin(); assertTrue(pending.isCancelled) }
                else assertTrue(pending.await().isFailure)
                awaitRemoved(file); assertContentEquals(PAYLOAD, bytes)
            } finally { gateway.close() }
        }
    }

    @Test fun expiredAndClosedLeasesAreRevokedAndLockedGatewayCannotLaunch() = runBlocking<Unit> {
        withDirectory { dir ->
            val opened = CopyOnWriteArrayList<File>()
            val gateway = LeasedExternalAttachmentGateway(dir, { file, _, _, current ->
                assertTrue(current()); opened += file; true
            }, retentionMillis = 100)
            try {
                assertFalse(gateway.open("proof.txt", "text/plain", PAYLOAD) { true })
                assertTrue(opened.isEmpty())
                gateway.updateSession(true, true)
                assertTrue(gateway.open("proof.txt", "text/plain", PAYLOAD) { true })
                awaitRemoved(opened.single())
                assertTrue(gateway.open("proof.txt", "text/plain", PAYLOAD) { true })
                gateway.close(); awaitRemoved(opened.last())
                gateway.updateSession(true, true)
                assertFalse(gateway.open("proof.txt", "text/plain", PAYLOAD) { true })
                assertEquals(2, opened.size)
            } finally { gateway.close() }
        }
    }

    @Test fun orphanCleanupPreservesUnknownPathsAndAnotherInstancesActiveLease() {
        val dir = Files.createTempDirectory("monica-external-test-").toFile()
        try {
            val first = ExternalAttachmentFiles(dir)
            val active = first.create("x.txt").also { it.writeBytes(PAYLOAD) }
            val unknown = File(active.parentFile.parentFile, "keep-user-file.txt").also { it.writeText("retain") }
            val second = ExternalAttachmentFiles(dir)
            second.removeOrphans()
            assertContentEquals(PAYLOAD, active.readBytes()); assertEquals("retain", unknown.readText())
            first.release(active); second.removeOrphans()
            assertFalse(active.exists()); assertEquals("retain", unknown.readText())
        } finally { check(dir.name.startsWith("monica-external-test-")); dir.deleteRecursively() }
    }

    @Test fun orphanCleanupRespectsAFileLockOutsideItsProcessRegistry() {
        val dir = Files.createTempDirectory("monica-external-test-").toFile()
        try {
            val lease = File(dir, "external-attachments/12345678-1234-1234-1234-123456789abc").also { assertTrue(it.mkdirs()) }
            val content = File(lease, "content.txt").also { it.writeBytes(PAYLOAD) }
            val marker = File(lease, "lease.lock")
            val files = ExternalAttachmentFiles(dir)
            FileChannel.open(marker.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use { channel ->
                val lock = channel.lock()
                try { files.removeOrphans(); assertContentEquals(PAYLOAD, content.readBytes()) }
                finally { lock.release() }
            }
            files.removeOrphans()
            assertFalse(content.exists()); assertFalse(lease.exists())
        } finally { check(dir.name.startsWith("monica-external-test-")); dir.deleteRecursively() }
    }

    private suspend fun awaitRemoved(file: File) = withTimeout(10_000) { while (file.exists() || file.parentFile.exists()) delay(10) }
    private suspend fun withDirectory(block: suspend (File) -> Unit) {
        val dir = Files.createTempDirectory("monica-external-test-").toFile()
        try { block(dir) } finally { check(dir.name.startsWith("monica-external-test-")); dir.deleteRecursively() }
    }
    private companion object { val PAYLOAD = "Synthetic external attachment\nExact bytes".encodeToByteArray() }
}
