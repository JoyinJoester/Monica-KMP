import com.monicapass.kmp.mdbx.*
import uniffi.mdbx_ffi.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.nio.file.*
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.system.measureNanoTime
import kotlin.random.Random
import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer

// Synthetic-only benchmark. Final uses the real session and durable journal;
// baseline uses its frozen jar/DLL and its original session constructor.
object PerformanceProbe {
    const val password = "synthetic-benchmark-standard-kdf"
    private fun id() = UUID.randomUUID().toString()
    private fun out(kind: String, values: Map<String, JsonElement>) = println(JsonObject(mapOf("metric" to JsonPrimitive(kind)) + values))
    private fun io(): Long = Memory(48).use { buffer ->
        val lib = NativeLibrary.getInstance("kernel32")
        val handle = lib.getFunction("GetCurrentProcess").invokePointer(emptyArray<Any>())
        check(lib.getFunction("GetProcessIoCounters").invokeInt(arrayOf(handle, buffer)) != 0)
        buffer.getLong(32)
    }
    private fun peak(): Long = Memory(80).use { buffer ->
        buffer.clear(); buffer.setInt(0, 80)
        val handle = NativeLibrary.getInstance("kernel32").getFunction("GetCurrentProcess").invokePointer(emptyArray<Any>())
        check(NativeLibrary.getInstance("psapi").getFunction("GetProcessMemoryInfo").invokeInt(arrayOf(handle, buffer, 80)) != 0)
        buffer.getLong(8)
    }
    private fun stats(root: Path): Pair<Long, Int> = Files.walk(root).use { files ->
        val all = files.filter(Files::isRegularFile).toList()
        all.sumOf(Files::size) to all.count { p -> p.toString().endsWith(".mdbx") &&
            (p.parent?.fileName?.toString() == ".monica-mdbx-recovery" || p.parent?.parent?.fileName?.toString() == ".monica-mdbx-recovery") }
    }
    private fun allocated(root: Path): Long = Files.walk(root).use { paths ->
        val identities = mutableSetOf<String>(); var total = 0L
        val api = NativeLibrary.getInstance("kernel32")
        for (path in paths.filter(Files::isRegularFile).toList()) {
            // The benchmark uses a local NTFS fixture. Java's Win32 manifest
            // does not make direct JNA calls long-path aware automatically.
            val localPath = path.toAbsolutePath().normalize().toString()
            check(localPath.length > 2 && localPath[1] == ':')
            val windowsPath = "\\\\?\\" + localPath
            val handle = api.getFunction("CreateFileW").invokePointer(arrayOf(com.sun.jna.WString(windowsPath), 0x80, 7, null, 3, 0x00200000, null))
            check(Pointer.nativeValue(handle) != -1L) { "Allocation probe cannot open " + path + ": " + com.sun.jna.Native.getLastError() }
            try { Memory(24).use { identity ->
                check(api.getFunction("GetFileInformationByHandleEx").invokeInt(arrayOf(handle,18,identity,24)) != 0)
                if (identities.add(identity.getByteArray(0,24).contentToString())) Memory(24).use { standard ->
                    check(api.getFunction("GetFileInformationByHandleEx").invokeInt(arrayOf(handle,1,standard,24)) != 0)
                    total += standard.getLong(0)
                }
            } } finally { api.getFunction("CloseHandle").invokeInt(arrayOf(handle)) }
        }
        total
    }
    private fun session(path: Path, final: Boolean): NativeMdbxSession {
        if (final) return FinalPerformanceSession.make(path)
        val constructor = NativeMdbxSession::class.java.constructors.single { it.parameterCount == 3 }
        return constructor.newInstance(path, "synthetic-installation", Dispatchers.IO) as NativeMdbxSession
    }
    private suspend fun ack(s: NativeMdbxSession, r: NativeMdbxWriteReceipt, final: Boolean) {
        if (final) r.operationId?.let { s.acknowledgeOperation(it, r.proof!!, r.commitId) }
    }
    @JvmStatic fun main(args: Array<String>) = runBlocking {
        val final = args[0] != "baseline"; val scenario = args[1]; val root = Path.of(args[2]); Files.createDirectories(root)
        val path = root.resolve("vault.mdbx")
        if (scenario == "cold") {
            val started = System.nanoTime()
            MdbxNativeRuntime.ensureLoaded()
            val coldSession = session(path, final)
            try {
                val openMs = measureNanoTime { coldSession.open(password) } / 1e6
                out("cold-process", mapOf("pid" to JsonPrimitive(ProcessHandle.current().pid()),
                    "openMs" to JsonPrimitive(openMs), "loadAndOpenMs" to JsonPrimitive((System.nanoTime()-started)/1e6)))
            } finally { coldSession.close() }
            return@runBlocking
        }
        check(!Files.exists(path)); MdbxNativeRuntime.ensureLoaded()
        val count = when (scenario) { "dense" -> 10_000; "batch" -> 100; else -> 10 }
        val project = id(); val entries = List(count) { id() }; var asset: String? = null
        createVault(path.toString(), password, "synthetic-fixture").use { v ->
            v.executeWriteOperation(id(), "perf-fixture", listOf(MdbxWriteCommand.CreateProject(project, "Synthetic")))
            entries.chunked(100).forEach { batch -> v.executeWriteOperation(id(), "perf-fixture", batch.mapIndexed { i, entry ->
                MdbxWriteCommand.CreateEntry(entry, project, "login", "fixture-$i", "{\"password_plain\":\"synthetic\",\"unknown\":9007199254740993}") }) }
            if (scenario == "history") repeat(500) { i -> v.executeWriteOperation(id(), "perf-history", listOf(
                MdbxWriteCommand.UpdateEntry(entries[0], project, "login", "history-$i", "{\"password_plain\":\"synthetic\"}"))) }
            if (scenario in listOf("large", "attachment")) {
                asset = id(); val bytes = Random(73).nextBytes(64 * 1024 * 1024)
                try { v.createAttachmentWithExternalContent(id(), MdbxAttachmentCreateRequest(asset!!, project, entries[0], "synthetic.bin", null),
                    bytes, MdbxAttachmentContentLimits(256uL * 1024uL, bytes.size.toULong())) } finally { bytes.fill(0) }
            }
        }
        val cold = mutableListOf<Double>()
        repeat(3) { val s = session(path, final); try { cold += measureNanoTime { s.open(password) } / 1e6 } finally { s.close() } }
        val s = session(path, final)
        val phases = mutableMapOf<String, Long>()
        if (final) {
            // Existing diagnostic hook, identical on the frozen durable baseline.
            // Reflection only crosses Kotlin's internal-name mangling; it does
            // not bypass any write/recovery validation or durability boundary.
            val observer: (String, NativeMdbxOperationRecord) -> Unit = { phase, _ -> phases[phase] = System.nanoTime() }
            s.javaClass.methods.single { it.name.startsWith("setOperationBoundaryObserver") }.invoke(s, observer)
        }
        try {
            var revision = s.open(password)
            val projectionMs = measureNanoTime {
                var cursor: String? = null; var seen = 0
                do { val page = s.objects(project, revision, cursor); seen += page.items.size; cursor = page.cursor } while (cursor != null)
                check(seen == count)
            } / 1e6
            val beforeAllocated = allocated(root); val before = stats(root); val commits = mutableSetOf<String>(); val samples = mutableListOf<Double>(); val refresh = mutableListOf<Double>()
            val writeOnly = mutableListOf<Double>(); val maintenance = mutableListOf<Double>()
            val segments = mutableListOf<JsonElement>()
            val writes = io(); val repetitions = if (scenario == "attachment") 3 else 30
            repeat(repetitions) { i ->
                val commands = (if (scenario == "batch") entries else listOf(entries[0])).map { e ->
                    MdbxWriteCommand.UpdateEntry(e, project, "login", "save-$i", "{\"password_plain\":\"synthetic\",\"unknown\":9007199254740993}") }
                val bytes = if (scenario == "attachment") Random(90 + i).nextBytes(64 * 1024 * 1024) else null
                try {
                    samples += measureNanoTime {
                        val writeStart = System.nanoTime()
                        phases.clear()
                        val result = s.write(revision, commands, if (bytes == null) emptyList() else listOf(MdbxAttachmentBatchCommand.Replace(asset!!, bytes)))
                        writeOnly += (System.nanoTime() - writeStart) / 1e6
                        if (final) segments += JsonObject(mapOf(
                            "proofRecoveryAndPrepareMs" to JsonPrimitive((phases.getValue("PREPARED") - writeStart) / 1e6),
                            "executingJournalMs" to JsonPrimitive((phases.getValue("EXECUTING") - phases.getValue("PREPARED")) / 1e6),
                            "nativeTransactionMs" to JsonPrimitive((phases.getValue("NATIVE_COMMITTED") - phases.getValue("EXECUTING")) / 1e6),
                            "committedJournalMs" to JsonPrimitive((phases.getValue("COMMITTED") - phases.getValue("NATIVE_COMMITTED")) / 1e6)))
                        revision = result.revision; check(commits.add(result.commitId))
                        maintenance += measureNanoTime { ack(s, result, final) } / 1e6
                    } / 1e6
                    refresh += measureNanoTime { s.objects(project, revision) } / 1e6
                } finally { bytes?.fill(0) }
            }
            val written = io() - writes; val after = stats(root); val addedAllocation = allocated(root) - beforeAllocated
            val unchangedBefore = stats(root)
            val noOp = measureNanoTime {
                val unchanged = s.write(revision, listOf(MdbxWriteCommand.UpdateEntry(entries[0], project, "login", "save-${repetitions-1}",
                    "{\"password_plain\":\"synthetic\",\"unknown\":9007199254740993}")))
                ack(s, unchanged, final)
            } / 1e6
            val unchangedAfter = stats(root)
            out("session", mapOf("mode" to JsonPrimitive(args[0]), "scenario" to JsonPrimitive(scenario), "entries" to JsonPrimitive(count),
                "coldHandleMs" to JsonArray(cold.map(::JsonPrimitive)), "projectionMs" to JsonPrimitive(projectionMs),
                "saveMs" to JsonArray(samples.map(::JsonPrimitive)), "refreshMs" to JsonArray(refresh.map(::JsonPrimitive)),
                "durableWriteMs" to JsonArray(writeOnly.map(::JsonPrimitive)), "ackAndRetentionMs" to JsonArray(maintenance.map(::JsonPrimitive)),
                "writeSegments" to JsonArray(segments),
                "logicalBytesAdded" to JsonPrimitive(after.first - before.first), "uniqueAllocatedBytesAdded" to JsonPrimitive(addedAllocation), "processWriteBytes" to JsonPrimitive(written),
                "recoveryBackupsAdded" to JsonPrimitive(after.second - before.second), "distinctCommits" to JsonPrimitive(commits.size),
                "peakWorkingSetBytes" to JsonPrimitive(peak()), "noOpMs" to JsonPrimitive(noOp),
                "noOpBackupsAdded" to JsonPrimitive(unchangedAfter.second - unchangedBefore.second)))
        } finally { s.close() }
        // Independent component probe, not subtractions from session total.
        openVault(path.toString(), password, "synthetic-components").use { v ->
            val elapsed = mutableListOf<Double>()
            val component = root.resolve("backup-components"); Files.createDirectories(component)
            repeat(3) { i -> elapsed += measureNanoTime { v.createPcRecoveryBackup(component.resolve("$i.mdbx").toString()) } / 1e6 }
            out("standalone-recovery", mapOf("ms" to JsonArray(elapsed.map(::JsonPrimitive))))
            if (args[0] == "final") {
                val family = "f".repeat(64)
                val directory = component.resolve(".monica-mdbx-recovery").resolve(family)
                Files.createDirectories(directory)
                val checkpointMs = List(3) { measureNanoTime {
                    v.createPcRecoveryCheckpoint(directory.resolve("${id()}.mdbx").toString(), family)
                } / 1e6 }
                out("standalone-recovery-family", mapOf("ms" to JsonArray(checkpointMs.map(::JsonPrimitive))))
            }
            val transactions = mutableListOf<Double>()
            repeat(30) { i -> transactions += measureNanoTime {
                v.executeWriteOperation(id(), "synthetic-component", listOf(MdbxWriteCommand.UpdateEntry(entries[0], project,
                    "login", "component-$i", "{\"password_plain\":\"synthetic\",\"unknown\":9007199254740993}")))
            } / 1e6 }
            out("standalone-native-transaction", mapOf("ms" to JsonArray(transactions.map(::JsonPrimitive))))
        }
    }
}
object FinalPerformanceSession {
    private val key = SecretKeySpec(ByteArray(32) { (it + 51).toByte() }, "AES")
    private val cipher = object : NativeMdbxJournalCipher {
        override suspend fun seal(scope: String, plaintext: ByteArray): ByteArray {
            val c=Cipher.getInstance("AES/GCM/NoPadding"); c.init(Cipher.ENCRYPT_MODE,key); c.updateAAD(scope.toByteArray());return c.iv+c.doFinal(plaintext)
        }
        override suspend fun open(scope: String, ciphertext: ByteArray): ByteArray {
            val c=Cipher.getInstance("AES/GCM/NoPadding");c.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,ciphertext.copyOfRange(0,12)));c.updateAAD(scope.toByteArray());return c.doFinal(ciphertext,12,ciphertext.size-12)
        }
    }
    fun make(path: Path) = NativeMdbxSession(path,"synthetic-installation",journalFactory={NativeMdbxJournal(path.parent.resolve("journal").resolve(it),cipher)})
}
