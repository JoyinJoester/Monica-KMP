package com.monicapass.kmp.providers.backup

import com.monicapass.kmp.providers.JvmBackupPayloadStore
import com.monicapass.kmp.providers.webdav.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import java.net.URLClassLoader
import java.net.JarURLConnection
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.*

/** Kills only its own synthetic subprocess after durable uncertain PUT, then verifies in a new JVM. */
class AutomaticBackupProcessTest {
    @Test fun processDeathAfterServerAcceptedUploadRecoversWithoutAnotherPut() {
        val root = Files.createTempDirectory("monica-backup-process-").toFile()
        LoopbackDav().use { dav ->
            val uncertain = java.util.concurrent.atomic.AtomicBoolean(true)
            dav.responder = { request ->
                if (request.method == "PUT" && uncertain.get()) {
                    val path = request.rawPath
                    dav.files[path] = DavNode(request.body.copyOf(), "\"process\"")
                    DavReply(500)
                } else if (request.method == "GET" && uncertain.get() && dav.files.isNotEmpty()) DavReply(503)
                else null
            }
            fun start(mode: String): Process {
                val paths = mutableListOf<String>()
                var loader: ClassLoader? = javaClass.classLoader
                while (loader != null) {
                    if (loader is URLClassLoader) paths += loader.urLs.map { File(it.toURI()).absolutePath }
                    loader = loader.parent
                }
                // Java 9+ system loaders are not URLClassLoader. Enumerate visible runtime jars.
                val manifests = javaClass.classLoader.getResources("META-INF/MANIFEST.MF")
                while (manifests.hasMoreElements()) {
                    val connection = manifests.nextElement().openConnection()
                    if (connection is JarURLConnection) paths += File(connection.jarFileURL.toURI()).absolutePath
                }
                paths += listOf(AutomaticBackupProcessProbe::class.java, SecureVaultService::class.java, Unit::class.java)
                    .map { File(it.protectionDomain.codeSource.location.toURI()).absolutePath }
                paths += listOf("kotlinx.coroutines.BuildersKt", "kotlinx.serialization.json.Json", "kotlinx.serialization.Serializable",
                    "kotlinx.atomicfu.AtomicRef", "okhttp3.OkHttpClient", "okio.ByteString").map { name ->
                    File(Class.forName(name).protectionDomain.codeSource.location.toURI()).absolutePath
                }
                val java = File(System.getProperty("java.home"), "bin/${if (System.getProperty("os.name").startsWith("Windows")) "java.exe" else "java"}")
                return ProcessBuilder(java.absolutePath, "-Dfile.encoding=UTF-8", "-cp", paths.distinct().joinToString(File.pathSeparator),
                    AutomaticBackupProcessProbe::class.java.name, mode, root.absolutePath, dav.endpoint).redirectError(ProcessBuilder.Redirect.INHERIT).start()
            }
            var owned: Process? = null
            try {
                val first = start("hold"); owned = first
                val ready = CompletableFuture.supplyAsync { first.inputStream.bufferedReader().readLine() }.get(30, TimeUnit.SECONDS)
                assertEquals("PENDING", ready)
                first.destroyForcibly(); assertTrue(first.waitFor(15, TimeUnit.SECONDS)); assertFalse(first.isAlive)
                uncertain.set(false)
                val second = start("recover"); owned = second
                val recovered = CompletableFuture.supplyAsync { second.inputStream.bufferedReader().readLine() }.get(30, TimeUnit.SECONDS)
                assertEquals("COMPLETE", recovered)
                assertTrue(second.waitFor(15, TimeUnit.SECONDS)); assertEquals(0, second.exitValue())
                assertEquals(1, dav.requests.count { it.method == "PUT" })
                assertEquals(1, dav.files.size)
                println("SYNTHETIC_BACKUP_PROCESS first=${first.pid()} second=${second.pid()} recovered=true puts=1")
            } finally {
                owned?.let { if (it.isAlive) { it.destroyForcibly(); check(it.waitFor(15, TimeUnit.SECONDS)) } }
                check(root.name.startsWith("monica-backup-process-")); root.deleteRecursively()
            }
        }
    }
}

object AutomaticBackupProcessProbe {
    @JvmStatic fun main(args: Array<String>) { runBlocking {
        require(args.size == 3 && args[0] in setOf("hold", "recover"))
        val root = File(args[1]); require(root.name.startsWith("monica-backup-process-"))
        val vault = SecureVaultService(JvmFileVaultStorage(File(root, "vault.mkv")), JvmVaultCrypto(10_000))
        try {
            val service = AutomaticBackupService(vault, JvmBackupPayloadStore(File(root, "pending")), System::currentTimeMillis)
            if (args[0] == "hold") {
                check(vault.create("Synthetic process master") == VaultCreateResult.Success)
                service.configure(WebDavAccount(args[2], "", "", allowInsecureHttp = true), WebDavPath.Root, 1, 7)
                check(service.runDue().pending != null)
                println("PENDING"); System.out.flush()
                System.`in`.bufferedReader().readLine()
            } else {
                check(vault.unlock("Synthetic process master") == VaultOpenResult.Success)
                check(service.runDue(force = true).status == BackupStatus.COMPLETE)
                println("COMPLETE")
            }
        } finally { vault.close() }
    } }
}
