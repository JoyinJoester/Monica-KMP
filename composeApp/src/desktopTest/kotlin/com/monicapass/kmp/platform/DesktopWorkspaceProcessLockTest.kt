package com.monicapass.kmp.platform

import java.io.BufferedReader
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import org.junit.Test
import kotlin.test.*

/** Real Java subprocesses exercise OS locks, without opening a native window or an application vault. */
class DesktopWorkspaceProcessLockTest {
    @Test fun anotherProcessIsRejectedAndAReleasedWorkspaceCanBeAcquiredAgain() = withDirectory { directory ->
        val original = byteArrayOf(31, 32, 33)
        val marker = directory.resolve("vault.mkv")
        Files.write(marker, original)
        start("hold", directory).use { owner ->
            assertEquals("ACQUIRED", owner.line())
            assertNull(DesktopWorkspaceInstance.acquire(directory.toFile()))
            start("attempt", directory).use { contender ->
                assertEquals("BUSY", contender.line())
                contender.assertExitedNormally()
            }
            owner.process.outputStream.bufferedWriter().apply { write("release\n"); flush() }
            assertEquals("RELEASED", owner.line())
            owner.assertExitedNormally()
            assertNotNull(DesktopWorkspaceInstance.acquire(directory.toFile())).close()
            assertContentEquals(original, Files.readAllBytes(marker))
        }
    }

    @Test fun operatingSystemReleasesTheLockAfterItsOwningProcessTerminates() = withDirectory { directory ->
        val marker = directory.resolve("vault.mkv")
        val original = byteArrayOf(41, 42, 43)
        Files.write(marker, original)
        start("hold", directory).use { owner ->
            assertEquals("ACQUIRED", owner.line())
            assertNull(DesktopWorkspaceInstance.acquire(directory.toFile()))
            owner.process.destroyForcibly()
            assertTrue(owner.process.waitFor(15, TimeUnit.SECONDS), "Synthetic lock owner must terminate")
            assertFalse(owner.process.isAlive, "Only a terminated owner permits the release check")
            // Windows process signaling and final handle cleanup need not complete together.
            // Preserve the existing 15-second bound and require actual production reacquisition.
            val started = System.nanoTime()
            val timeout = TimeUnit.SECONDS.toNanos(15)
            var acquired: DesktopWorkspaceInstance? = null
            var attempts = 0
            while (acquired == null && System.nanoTime() - started < timeout) {
                assertFalse(owner.process.isAlive, "Synthetic owner must remain terminated")
                attempts++
                acquired = DesktopWorkspaceInstance.acquire(directory.toFile())
                if (acquired == null) Thread.sleep(10)
            }
            println("SYNTHETIC_PROCESS_LOCK pid=${owner.process.pid()} terminated=${!owner.process.isAlive} " +
                "exit=${owner.process.exitValue()} attempts=$attempts elapsedMs=${TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)} acquired=${acquired != null}")
            assertNotNull(acquired, "OS lock must become available within the existing 15-second bound").close()
            assertFalse(owner.process.isAlive)
            assertContentEquals(original, Files.readAllBytes(marker))
        }
    }

    @Test fun independentDirectoriesRemainUsableWhileAnotherProcessOwnsItsWorkspace() = withDirectory { directory ->
        val independent = Files.createDirectory(directory.resolve("independent"))
        start("hold", directory).use { owner ->
            assertEquals("ACQUIRED", owner.line())
            val local = assertNotNull(DesktopWorkspaceInstance.acquire(independent.toFile()))
            try {
                assertNull(DesktopWorkspaceInstance.acquire(independent.toFile()))
                start("attempt", independent).use { contender ->
                    assertEquals("BUSY", contender.line())
                    contender.assertExitedNormally()
                }
            } finally { local.close() }
            start("attempt", independent).use { contender ->
                assertEquals("ACQUIRED_AND_RELEASED", contender.line())
                contender.assertExitedNormally()
            }
            assertNull(DesktopWorkspaceInstance.acquire(directory.toFile()))
        }
    }

    @Test fun hardLinkedLockAliasDoesNotReleaseTheLocalOwnersProcessLock() = withDirectory { directory ->
        val owner = assertNotNull(DesktopWorkspaceInstance.acquire(directory.toFile()))
        try {
            val alias = Files.createDirectory(directory.resolve("hard-link-alias"))
            Files.createLink(alias.resolve(".instance.lock"), directory.resolve(".instance.lock"))
            assertNull(DesktopWorkspaceInstance.acquire(alias.toFile()))
            start("attempt", directory).use { contender ->
                assertEquals("BUSY", contender.line())
                contender.assertExitedNormally()
            }
        } finally { owner.close(); owner.close() }
        start("attempt", directory).use { contender ->
            assertEquals("ACQUIRED_AND_RELEASED", contender.line())
            contender.assertExitedNormally()
        }
    }

    private fun start(mode: String, directory: Path): ManagedProcess {
        val executable = File(System.getProperty("java.home"), "bin/${if (System.getProperty("os.name").startsWith("Windows")) "java.exe" else "java"}")
        val classPath = listOf(DesktopWorkspaceProcessLockProbe::class.java, DesktopWorkspaceInstance::class.java, Unit::class.java)
            .map { type -> File(checkNotNull(type.protectionDomain.codeSource).location.toURI()).absolutePath }
            .distinct().joinToString(File.pathSeparator)
        return ManagedProcess(ProcessBuilder(executable.absolutePath, "-cp", classPath,
            DesktopWorkspaceProcessLockProbe::class.java.name, mode, directory.toString())
            .redirectError(ProcessBuilder.Redirect.INHERIT).start())
    }

    private class ManagedProcess(val process: Process) : AutoCloseable {
        private val output: BufferedReader = process.inputStream.bufferedReader()
        fun line(): String? = CompletableFuture.supplyAsync { output.readLine() }.get(15, TimeUnit.SECONDS)
        fun assertExitedNormally() {
            assertTrue(process.waitFor(15, TimeUnit.SECONDS), "Synthetic lock subprocess must exit")
            assertEquals(0, process.exitValue())
        }
        override fun close() {
            if (process.isAlive) {
                process.destroyForcibly()
                check(process.waitFor(15, TimeUnit.SECONDS))
            }
            output.close()
            process.outputStream.close()
        }
    }

    private fun withDirectory(block: (Path) -> Unit) {
        val directory = Files.createTempDirectory("monica-workspace-process-lock-")
        try { block(directory) } finally {
            check(directory.fileName.toString().startsWith("monica-workspace-process-lock-"))
            directory.toFile().deleteRecursively()
        }
    }
}

/** Minimal subprocess entrypoint needs only the production lock and Kotlin standard library. */
object DesktopWorkspaceProcessLockProbe {
    @JvmStatic fun main(args: Array<String>) {
        require(args.size == 2 && args[0] in setOf("hold", "attempt"))
        val directory = File(args[1])
        val instance = DesktopWorkspaceInstance.acquire(directory)
        if (instance == null) { println("BUSY"); return }
        try {
            if (args[0] == "attempt") println("ACQUIRED_AND_RELEASED")
            else {
                println("ACQUIRED")
                System.out.flush()
                check(System.`in`.bufferedReader().readLine() == "release")
            }
        } finally { instance.close() }
        if (args[0] == "hold") println("RELEASED")
    }
}
