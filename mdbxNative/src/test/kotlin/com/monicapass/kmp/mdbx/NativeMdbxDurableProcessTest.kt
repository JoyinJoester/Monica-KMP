package com.monicapass.kmp.mdbx

import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import uniffi.mdbx_ffi.*
import kotlin.test.*

class NativeMdbxDurableProcessTest {
    @Test fun realNativeCrashWindowsRecoverWithoutReplayOrPartialAttachment() = runBlocking {
        for (action in listOf("create", "edit", "snapshot")) for (phase in listOf("PREPARED", "EXECUTING", "NATIVE_COMMITTED", "COMMITTED", "ACKED", "CLEANUP")) {
            val root = Files.createTempDirectory("mdbx-durable-$action-$phase-")
            val project = UUID.randomUUID().toString(); val entry = UUID.randomUUID().toString(); val asset = UUID.randomUUID().toString()
            Files.write(root.resolve("ids.txt"), listOf(project, entry, asset, UUID.randomUUID().toString()))
            val session = journaledSession(root.resolve("vault.mdbx"), "synthetic-installation")
            try {
                val receipt = session.write(session.create(DurableProcessProbe.PASSWORD), listOf(
                    MdbxWriteCommand.CreateProject(project, "fixture"),
                    MdbxWriteCommand.CreateEntry(entry, project, "login", "before", "{\"future\":9007199254740993}")),
                    listOf(MdbxAttachmentBatchCommand.Create(asset, project, entry, "fixture.bin", null, byteArrayOf(1, 2, 3))))
                session.acknowledgeOperation(receipt.operationId!!, receipt.proof!!, receipt.commitId)
            } finally { session.close() }
            assertEquals(23, start("execute", root, action, phase).first, "$action/$phase must halt in the actual boundary")
            val (exit, output) = start("recover", root, action, phase)
            assertEquals(0, exit, "$action/$phase: $output")
            assertTrue(output.contains("RECOVERED"))
        }
    }

    private fun start(mode: String, root: Path, action: String, phase: String): Pair<Int, String> {
        val java = File(System.getProperty("java.home"), "bin/${if (System.getProperty("os.name").startsWith("Windows")) "java.exe" else "java"}")
        val types = listOf(DurableProcessProbe::class.java, NativeMdbxSession::class.java, Unit::class.java,
            CoroutineScope::class.java, Json::class.java, kotlinx.serialization.Serializable::class.java,
            com.sun.jna.Native::class.java, com.sun.jna.platform.win32.Kernel32::class.java)
        val paths = types.map { File(it.protectionDomain.codeSource.location.toURI()).absolutePath }.toMutableList()
        // Gradle's resources directory is separate from its Kotlin class directory.
        val resource = MdbxNativeRuntime::class.java.getResource("/monica-native/${MdbxNativePlatform.detect()!!.resourceId}/mdbx_ffi.sha256")!!
        if (resource.protocol == "file") paths += Path.of(resource.toURI()).parent.parent.parent.toString()
        val cp = paths.distinct().joinToString(File.pathSeparator)
        val process = ProcessBuilder(java.path, "-Xmx384m", "-Djava.io.tmpdir=${System.getProperty("java.io.tmpdir")}",
            "-cp", cp, DurableProcessProbe::class.java.name, mode, root.toString(), action, phase).redirectErrorStream(true).start()
        try {
            check(process.waitFor(40, TimeUnit.SECONDS)) { "Synthetic child timed out" }
            return process.exitValue() to process.inputStream.bufferedReader().readText()
        } finally { if (process.isAlive) process.destroyForcibly() }
    }
}

object DurableProcessProbe {
    const val PASSWORD = "synthetic-native-process-master"
    @JvmStatic fun main(args: Array<String>) = runBlocking {
        val root = Path.of(args[1]); val action = args[2]; val phase = args[3]
        val (project, entry, asset, created) = Files.readAllLines(root.resolve("ids.txt"))
        val session = NativeMdbxSession(root.resolve("vault.mdbx"), "synthetic-installation", journalFactory = { source ->
            val journalPath = root.resolve(".synthetic-journal").resolve(source)
            NativeMdbxJournal(journalPath, JournalFixtureCipher).also { journal ->
                if (args[0] == "execute") journal.cleanupBoundaryObserver = { boundary, record ->
                    if (boundary == "ACKED" && phase == "CLEANUP") {
                        // Inject an owned leftover temp marker before the real cleanup
                        // deletes it. The child then halts between the two actual deletes.
                        Files.write(journalPath.resolve("${record.id}.next"), byteArrayOf(1))
                    }
                    if (boundary == phase) {
                        if (phase == "CLEANUP") check(!Files.exists(journalPath.resolve("${record.id}.next")))
                        Runtime.getRuntime().halt(23)
                    }
                }
            }
        })
        try {
            val revision = session.open(PASSWORD)
            if (args[0] == "execute") {
                session.operationBoundaryObserver = { boundary, _ -> if (phase == boundary) Runtime.getRuntime().halt(23) }
                val receipt = when (action) {
                    "create" -> session.write(revision, listOf(MdbxWriteCommand.CreateEntry(created, project, "login", "created-once", "{}")))
                    "edit" -> session.write(revision, listOf(MdbxWriteCommand.UpdateEntry(entry, project, "login", "after", "{\"future\":9007199254740993}")),
                        listOf(MdbxAttachmentBatchCommand.Replace(asset, byteArrayOf(4, 5, 6, 7))))
                    "snapshot" -> session.changeSnapshot(revision, NativeMdbxSnapshotAction.CREATE, "crash-checkpoint")
                    else -> error("fixture action")
                }
                session.acknowledgeOperation(receipt.operationId!!, receipt.proof!!, receipt.commitId)
                error("requested boundary was not reached")
            } else {
                val committed = phase !in listOf("PREPARED", "EXECUTING")
                val pending = session.pendingOperations()
                when (phase) {
                    "PREPARED" -> check(pending.single().status == NativeMdbxOperationStatus.NOT_APPLIED)
                    "EXECUTING" -> check(pending.single().status == NativeMdbxOperationStatus.UNKNOWN)
                    "ACKED", "CLEANUP" -> check(pending.isEmpty())
                    else -> check(pending.single().status == NativeMdbxOperationStatus.COMMITTED)
                }
                val objects = session.objects(project, revision).items
                check(objects.count { it.id == created } == if (action == "create" && committed) 1 else 0)
                val detail = session.reveal(entry, revision)
                check(detail.item.title == if (action == "edit" && committed) "after" else "before")
                val bytes = session.attachment(revision, detail.attachments.single())
                check(bytes.contentEquals(if (action == "edit" && committed) byteArrayOf(4,5,6,7) else byteArrayOf(1,2,3)))
                bytes.fill(0)
                check(session.snapshots(revision).items.size == if (action == "snapshot" && committed) 1 else 0)
                val before = session.history(revision).items.map { it.id }
                session.pendingOperations()
                check(session.history(revision).items.map { it.id } == before)
                pending.filter { it.status == NativeMdbxOperationStatus.COMMITTED }.forEach { session.acknowledgeOperation(it.id, it.proof, it.commitId) }
                check(Files.list(root.resolve(".monica-mdbx-recovery")).use { paths -> paths.filter { it.toString().endsWith(".mdbx") }.count() } >= 2)
                println("RECOVERED $action $phase")
            }
        } finally { session.close() }
    }
}
