package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import java.io.File
import java.net.JarURLConnection
import java.net.URLClassLoader
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.*

/** Actual independent JVMs, state close/checkpoint and encrypted storage; no native window/input. */
class DesktopDraftRestartTest {
    @Test fun normalCloseCheckpointsCompleteDraftAndAnotherJvmRestoresWithoutChangingSavedNote() = checkRestart(crash = false)

    @Test fun completedCheckpointSurvivesOwningProcessTerminationWithoutSavingTheOriginalNote() = checkRestart(crash = true)

    private fun checkRestart(crash: Boolean) {
        val root = Files.createTempDirectory("monica-desktop-draft-restart-").toFile()
        val owned = mutableListOf<Process>()
        val readers = mutableMapOf<Process, java.io.BufferedReader>()
        fun start(mode: String): Process {
            val paths = mutableListOf<String>()
            var loader: ClassLoader? = javaClass.classLoader
            while (loader != null) {
                if (loader is URLClassLoader) paths += loader.urLs.map { File(it.toURI()).absolutePath }
                loader = loader.parent
            }
            val manifests = javaClass.classLoader.getResources("META-INF/MANIFEST.MF")
            while (manifests.hasMoreElements()) {
                val connection = manifests.nextElement().openConnection()
                if (connection is JarURLConnection) paths += File(connection.jarFileURL.toURI()).absolutePath
            }
            paths += listOf(DesktopDraftRestartProbe::class.java, VaultAppState::class.java, Unit::class.java)
                .map { File(it.protectionDomain.codeSource.location.toURI()).absolutePath }
            val executable = File(System.getProperty("java.home"), "bin/${if (System.getProperty("os.name").startsWith("Windows")) "java.exe" else "java"}")
            return ProcessBuilder(executable.absolutePath, "-Dfile.encoding=UTF-8", "-cp", paths.distinct().joinToString(File.pathSeparator),
                DesktopDraftRestartProbe::class.java.name, mode, root.absolutePath).redirectError(ProcessBuilder.Redirect.INHERIT).start().also {
                owned += it
                readers[it] = it.inputStream.bufferedReader()
            }
        }
        fun line(process: Process) = CompletableFuture.supplyAsync { readers.getValue(process).readLine() }.get(30, TimeUnit.SECONDS)
        fun exited(process: Process) {
            assertTrue(process.waitFor(15, TimeUnit.SECONDS), "Owned draft JVM must terminate normally")
            assertEquals(0, process.exitValue())
        }
        try {
            val first = start(if (crash) "checkpoint" else "close")
            assertEquals(if (crash) "CHECKPOINTED" else "CLOSED", line(first))
            val checkpoint = File(root, "vault.mkv").readBytes()
            assertFalse(checkpoint.decodeToString().contains("仅草稿"))
            if (crash) {
                first.destroyForcibly()
                assertTrue(first.waitFor(15, TimeUnit.SECONDS))
                assertFalse(first.isAlive)
            } else exited(first)
            val second = start("restore")
            assertEquals("RESTORED", line(second))
            exited(second)
            assertNotEquals(first.pid(), second.pid())
            assertContentEquals(checkpoint, File(root, "vault.mkv").readBytes(), "Cold read must not rewrite encrypted content")
            println("SYNTHETIC_DESKTOP_DRAFT first=${first.pid()} second=${second.pid()} checkpoint=true savedUnchanged=true " +
                "coldBytesUnchanged=true firstNormalExit=${!crash} secondNormalExit=true")
        } finally {
            owned.forEach { if (it.isAlive) { it.destroyForcibly(); check(it.waitFor(15, TimeUnit.SECONDS)) } }
            readers.forEach { (process, reader) ->
                try { reader.use { val remaining = it.readText(); if (remaining.isNotBlank()) println(remaining) } }
                catch (failure: java.io.IOException) { if (process.isAlive) throw failure }
            }
            check(root.name.startsWith("monica-desktop-draft-restart-"))
            root.deleteRecursively()
        }
    }
}

object DesktopDraftRestartProbe {
    private const val MASTER = "Synthetic desktop draft restart master"
    private val saved = VaultSecureItem("restart-note", VaultSecureItemType.NOTE, "原始笔记", createdAtEpochMillis = 1, updatedAtEpochMillis = 1,
        note = VaultNoteData("正式内容", isMarkdown = true))
    private val draft = VaultNoteDraft(saved.id, saved.copy(title = "草稿中文 😀", note = VaultNoteData(
        "仅草稿\n第二行\t末尾空格  ", tags = listOf("中文", "restart"), isMarkdown = true,
        customFields = listOf(VaultSecureField("隐藏字段", "synthetic-hidden-value", VaultSecureFieldType.HIDDEN)))))

    @JvmStatic fun main(args: Array<String>) { runBlocking {
        require(args.size == 2 && args[0] in setOf("checkpoint", "close", "restore"))
        val root = File(args[1]); require(root.isAbsolute && root.name.startsWith("monica-desktop-draft-restart-"))
        val vault = SecureVaultService(JvmFileVaultStorage(File(root, "vault.mkv")), JvmVaultCrypto(10_000), workerContext = Dispatchers.IO)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            if (args[0] == "restore") {
                check(vault.unlock(MASTER) == VaultOpenResult.Success)
                check(vault.getSecureItems().single() == saved)
                check(vault.getNoteDrafts().single() == draft)
                println("RESTORED")
            } else {
                check(vault.create(MASTER) == VaultCreateResult.Success)
                vault.saveSecureItem(saved, 1)
                vault.saveUiPreferences(VaultUiPreferences(defaultsVersion = 2, quickSetupCompleted = true, language = "en"))
                vault.lock()
                val state = VaultAppState(vault, scope, System::currentTimeMillis)
                state.initialize()
                withTimeout(20_000) { while (!state.isInitialized || state.isBusy || !state.vaultExists) delay(10) }
                state.unlock(MASTER)
                withTimeout(20_000) { while (!state.isUnlocked || state.isBusy) delay(10) }
                state.desktopWorkspace.enabled = true
                state.cacheNoteDraft(draft)
                if (args[0] == "close") {
                    val closed = CompletableDeferred<Unit>()
                    state.requestDesktopClose { closed.complete(Unit) }
                    withTimeout(15_000) { closed.await() }
                    check(!state.isUnlocked && !state.desktopCloseBlocked)
                    println("CLOSED")
                } else {
                    check(state.prepareDesktopClose())
                    check(vault.getSecureItems().single() == saved)
                    check(vault.getNoteDrafts().single() == draft)
                    println("CHECKPOINTED"); System.out.flush()
                    System.`in`.bufferedReader().readLine()
                }
            }
        } finally { scope.cancel(); vault.close() }
    } }
}
