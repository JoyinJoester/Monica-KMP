package com.monicapass.kmp.mdbx

import android.os.Debug
import android.os.Process
import android.os.StatFs
import android.system.Os
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.monicapass.kmp.providers.AndroidMdbxInstallationStore
import com.monicapass.kmp.providers.NativeMdbxJournalAccess
import com.monicapass.kmp.vault.*
import java.io.File
import java.nio.file.Files
import java.util.UUID
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import uniffi.mdbx_ffi.*
import kotlin.test.*
import kotlin.system.measureNanoTime

@RunWith(AndroidJUnit4::class)
class AndroidMdbxPerformanceDeviceTest {
    @Test fun boundedLargeAttachmentSmallFieldSaveMeasurement() = runBlocking<Unit> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val args = InstrumentationRegistry.getArguments()
        require(context.packageName == "com.monicapass.kmp.recoverytest")
        require(args.getString("recoveryFixture") == "true")
        require(args.getString("fixtureUserId") == (Process.myUid() / 100_000).toString())
        MdbxNativeRuntime.initialize(context)
        MdbxNativeRuntime.ensureLoaded()
        val root = MdbxNativeRuntime.privateFilesDirectory(context)
            .resolve("native-acceptance-20261129/performance-${UUID.randomUUID()}")
        Files.createDirectories(root)
        require(StatFs(root.toString()).availableBytes > 1024L * 1024 * 1024)
        val password = "Synthetic-MDBX-20261129!"
        val local = SecureVaultService(JvmFileVaultStorage(root.resolve("local.mkv").toFile()), JvmVaultCrypto(), workerContext=Dispatchers.IO)
        assertIs<VaultCreateResult.Success>(local.create(password))
        val access = NativeMdbxJournalAccess(local, root, AndroidMdbxInstallationStore(context))
        val path = root.resolve("vault.mdbx")
        val project = UUID.randomUUID().toString()
        val entry = UUID.randomUUID().toString()
        val attachment = UUID.randomUUID().toString()
        val content = ByteArray(64 * 1024 * 1024) { (it % 241).toByte() }
        createVault(path.toString(), password, "synthetic-benchmark").use { vault ->
            vault.executeWriteOperation(UUID.randomUUID().toString(), "fixture", listOf(
                MdbxWriteCommand.CreateProject(project, "Synthetic"),
                MdbxWriteCommand.CreateEntry(entry, project, "login", "Before", "{}"),
            ))
            vault.createAttachmentWithExternalContent(UUID.randomUUID().toString(),
                MdbxAttachmentCreateRequest(attachment, project, entry, "synthetic.bin", null), content,
                MdbxAttachmentContentLimits(256uL * 1024uL, content.size.toULong()))
        }
        content.fill(0)
        fun allocated(): Long {
            val seen = mutableSetOf<Pair<Long,Long>>()
            return root.toFile().walkTopDown().filter { it.isFile }.sumOf { file ->
                val s = Os.stat(file.path)
                if (seen.add(s.st_dev to s.st_ino)) s.st_blocks * 512L else 0L
            }
        }
        fun backups() = root.toFile().walkTopDown().count { it.name.endsWith(".backup.json") }
        fun writes() = File("/proc/self/io").readLines().first { it.startsWith("write_bytes:") }.substringAfter(':').trim().toLong()
        val session = NativeMdbxSession(path, access.deviceId(), journalFactory=access.journalFactory())
        try {
            var revision = session.open(password)
            val bytesBefore = allocated(); val writesBefore = writes(); val backupsBefore = backups()
            val times = mutableListOf<Double>(); val commits = mutableSetOf<String>()
            val sampledPss = mutableListOf<Long>()
            // The public AVD has limited shared free storage. Five samples bound
            // independent 64 MiB recovery copies; p95 is only the observed max.
            repeat(5) { i ->
                times += measureNanoTime {
                    val result = session.write(revision, listOf(MdbxWriteCommand.UpdateEntry(entry, project, "login", "Save-$i", "{}")))
                    revision = result.revision
                    assertTrue(commits.add(result.commitId))
                    session.acknowledgeOperation(requireNotNull(result.operationId), requireNotNull(result.proof), result.commitId)
                } / 1e6
                sampledPss += Debug.getPss()
            }
            val bytesAdded = allocated()-bytesBefore; val writeBytes = writes()-writesBefore; val count = backups()-backupsBefore
            assertEquals(5, count)
            val noOpMs = measureNanoTime {
                val result=session.write(revision,listOf(MdbxWriteCommand.UpdateEntry(entry,project,"login","Save-4","{}")))
                result.operationId?.let { session.acknowledgeOperation(it, requireNotNull(result.proof), result.commitId) }
            } / 1e6
            assertEquals(backupsBefore+count,backups())
            session.close()
            openVault(path.toString(),password,"synthetic-cold-check").use { vault ->
                assertEquals("Save-4",vault.getObjectSummary(entry)?.title)
                val restored=vault.readAttachmentContent(attachment,64uL*1024uL*1024uL)
                try { assertEquals(64*1024*1024,restored.size); assertTrue(restored.indices.all { restored[it]==(it%241).toByte() }) }
                finally { restored.fill(0) }
            }
            val result=JSONObject().put("attachmentBytes",64*1024*1024).put("saveMs",JSONArray(times))
                .put("uniqueAllocatedBytesAdded",bytesAdded).put("processWriteBytes",writeBytes)
                .put("recoveryBackupsAdded",count).put("distinctCommits",commits.size)
                .put("postSavePssKiB",JSONArray(sampledPss)).put("noOpMs",noOpMs).put("noOpBackupsAdded",0)
                .put("sourceColdRead",true).put("fixture",root.fileName.toString())
            instrumentation.sendStatus(0,android.os.Bundle().apply { putString("stream","ANDROID_MDBX_PERFORMANCE $result\n") })
        } finally { session.close(); local.close() }
    }
}
