package com.monicapass.kmp.platform

import java.nio.file.Files
import org.junit.Test
import kotlin.test.*

class DesktopWorkspaceInstanceTest {
    @Test fun secondInstanceCannotOpenSameWorkspaceUntilOwnerReleases() {
        val directory = Files.createTempDirectory("monica-desktop-instance-")
        try {
            val original = directory.resolve("vault.mkv")
            val originalBytes = byteArrayOf(10, 20, 30)
            Files.write(original, originalBytes)
            val owner = assertNotNull(DesktopWorkspaceInstance.acquire(directory.toFile()))
            try {
                assertNull(DesktopWorkspaceInstance.acquire(directory.toFile()))
                val restored = java.util.concurrent.CountDownLatch(1)
                DesktopWorkspaceInstance.listenForShow(directory.toFile(), restored::countDown).use {
                    assertTrue(DesktopWorkspaceInstance.requestShow(directory.toFile()))
                    assertTrue(restored.await(2, java.util.concurrent.TimeUnit.SECONDS))
                }
                assertContentEquals(originalBytes, Files.readAllBytes(original))
            } finally { owner.close() }
            assertNotNull(DesktopWorkspaceInstance.acquire(directory.toFile())).close()
            assertContentEquals(originalBytes, Files.readAllBytes(original))
        } finally {
            check(directory.fileName.toString().startsWith("monica-desktop-instance-"))
            directory.toFile().deleteRecursively()
        }
    }
}
