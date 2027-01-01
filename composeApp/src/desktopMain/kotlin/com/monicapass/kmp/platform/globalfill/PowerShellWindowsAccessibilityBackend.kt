package com.monicapass.kmp.platform.globalfill

import com.sun.jna.Pointer
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinBase.FILETIME
import com.sun.jna.platform.win32.WinUser.GUITHREADINFO
import com.sun.jna.ptr.IntByReference
import java.io.File
import java.io.ByteArrayOutputStream
import java.io.BufferedReader
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPOutputStream
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.*

/** Static helper code in the package; requests and secrets travel only through anonymous stdin. */
internal class PowerShellWindowsAccessibilityBackend(
    private val processFactory: ((String) -> Process)? = null,
    private val deadlineNanos: Long = DEADLINE_NANOS,
) : WindowsAccessibilityBackend {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "monica-windows-uia").apply { isDaemon = true } }
    private val timer = Executors.newSingleThreadScheduledExecutor { Thread(it, "monica-windows-uia-deadline").apply { isDaemon = true } }
    private val active = AtomicReference<Process?>(null)
    private val activeTerminal = AtomicReference<AtomicReference<String?>?>(null)
    @Volatile private var closed = false
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun execute(request: JsonObject, secrets: (() -> ByteArray?)?, isCurrent: () -> Boolean): JsonObject =
        suspendCancellableCoroutine { continuation ->
            if (closed || !System.getProperty("os.name").startsWith("Windows")) {
                continuation.resume(status("unsupported")); return@suspendCancellableCoroutine
            }
            // Snapshot native identity immediately, before helper startup can allow the
            // user to switch to another external application. Process fakes bypass this.
            val metadataRequest = if (request["mode"]?.jsonPrimitive?.content == "capture" && processFactory == null) {
                val snapshot = runCatching { captureNativeIdentity() }.getOrNull()
                if (snapshot == null) { continuation.resume(status("unsupported")); return@suspendCancellableCoroutine }
                JsonObject(request + snapshot)
            } else request
            val terminal = AtomicReference<String?>(null)
            val secretsIssued = AtomicBoolean(false)
            val processRef = AtomicReference<Process?>(null)
            val started = System.nanoTime()
            val timeout = if (request["mode"]?.jsonPrimitive?.content == "autoType") deadlineNanos + 2_000_000_000L else deadlineNanos
            val watchdog = try { timer.scheduleAtFixedRate({
                val reason = when {
                    !continuation.isActive -> "cancelled"
                    closed -> "cancelled"
                    !runCatching(isCurrent).getOrDefault(false) -> "revoked"
                    System.nanoTime() - started >= timeout -> "timeout"
                    else -> null
                }
                if (reason != null && terminal.compareAndSet(null, reason)) processRef.get()?.destroyForcibly()
            }, 0, 20, TimeUnit.MILLISECONDS) } catch (_: RejectedExecutionException) {
                continuation.resume(status("cancelled")); return@suspendCancellableCoroutine
            }
            continuation.invokeOnCancellation { terminal.compareAndSet(null, "cancelled"); processRef.get()?.destroyForcibly() }
            try { worker.execute {
                var process: Process? = null
                var outcome = status("failed")
                try {
                    if (!isCurrent() || terminal.get() != null) outcome = status(terminal.get() ?: "revoked")
                    else {
                        val helper = File(System.getenv("SystemRoot") ?: "C:\\Windows", "System32/WindowsPowerShell/v1.0/powershell.exe")
                        val script = checkNotNull(javaClass.getResourceAsStream("/windows/globalfill-uia.ps1"))
                            .use { it.readBytes().toString(StandardCharsets.UTF_8) }
                        // Compress only trusted static helper source so the Windows command-line
                        // length limit cannot force script/credential material into temporary files.
                        val compressed = ByteArrayOutputStream().also { output -> GZIPOutputStream(output).use { it.write(script.encodeToByteArray()) } }.toByteArray()
                        val packed = Base64.getEncoder().encodeToString(compressed)
                        val bootstrap = "& ([ScriptBlock]::Create([IO.StreamReader]::new([IO.Compression.GzipStream]::new([IO.MemoryStream]::new([Convert]::FromBase64String('$packed')),[IO.Compression.CompressionMode]::Decompress),[Text.Encoding]::UTF8).ReadToEnd()))"
                        val encoded = Base64.getEncoder().encodeToString(bootstrap.toByteArray(StandardCharsets.UTF_16LE))
                        check(encoded.length < 24_000)
                        process = processFactory?.invoke(encoded) ?: ProcessBuilder(helper.absolutePath, "-NoProfile", "-NonInteractive", "-NoLogo", "-MTA", "-WindowStyle", "Hidden",
                            "-ExecutionPolicy", "Bypass", "-EncodedCommand", encoded)
                            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
                        processRef.set(process)
                        active.set(process)
                        activeTerminal.set(terminal)
                        if (terminal.get() != null || !isCurrent()) process.destroyForcibly()
                        val output = process.inputStream.bufferedReader(StandardCharsets.UTF_8)
                        val input = process.outputStream
                        val metadata = metadataRequest.toString().encodeToByteArray()
                        try { input.write(metadata); input.write(10); input.flush() } finally { metadata.fill(0) }
                        val first = readResponse(readBoundedLine(output))
                        if (first.code() == "ready") {
                            val bytes = if (terminal.get() == null && isCurrent()) secrets?.invoke() else null
                            if (bytes == null) { process.destroyForcibly(); outcome = status(terminal.get() ?: "revoked") }
                            else {
                                try {
                                    if (!isCurrent() || terminal.get() != null) { process.destroyForcibly(); outcome = status(terminal.get() ?: "revoked") }
                                    else {
                                        // Anonymous pipe delivery can succeed before an IO error is
                                        // observed. From this point, a missing acknowledgement is uncertain.
                                        secretsIssued.set(true)
                                        input.write(bytes); input.write(10); input.flush(); input.close()
                                        outcome = readResponse(readBoundedLine(output))
                                    }
                                } finally { bytes.fill(0) }
                            }
                        } else { outcome = first; input.close() }
                        process.waitFor(100, TimeUnit.MILLISECONDS)
                    }
                } catch (_: Exception) { outcome = if (secretsIssued.get()) uncertain(outcome) else status(terminal.get() ?: "failed") }
                finally {
                    watchdog.cancel(false)
                    process?.let { owned -> if (owned.isAlive) owned.destroyForcibly(); active.compareAndSet(owned, null) }
                    activeTerminal.compareAndSet(terminal, null)
                }
                terminal.get()?.let { outcome = if (secretsIssued.get()) uncertain(outcome) else status(it) }
                if (secretsIssued.get() && (outcome.code() in setOf("failed", "timeout", "cancelled") ||
                    outcome.flag("attempted") && outcome.code() !in setOf("filled", "partial"))) outcome = uncertain(outcome)
                if (continuation.isActive) continuation.resume(outcome)
            } } catch (_: RejectedExecutionException) {
                watchdog.cancel(false)
                if (continuation.isActive) continuation.resume(status("cancelled"))
            }
        }

    private fun readResponse(line: String?): JsonObject {
        if (line == null || line.length > 16 * 1024) return status("failed")
        return runCatching { json.parseToJsonElement(line) as JsonObject }.getOrElse { status("failed") }
    }
    private fun captureNativeIdentity(): JsonObject? {
        val hwnd = User32.INSTANCE.GetForegroundWindow() ?: return null
        val pid = IntByReference()
        val thread = User32.INSTANCE.GetWindowThreadProcessId(hwnd, pid)
        if (thread == 0 || pid.value <= 0) return null
        val gui = GUITHREADINFO()
        gui.cbSize = gui.size()
        val focusedHandle = if (User32.INSTANCE.GetGUIThreadInfo(thread, gui)) Pointer.nativeValue(gui.hwndFocus?.pointer) else 0L
        val handle = Kernel32.INSTANCE.OpenProcess(0x1000, false, pid.value) ?: return null
        try {
            val created = FILETIME()
            if (!Kernel32.INSTANCE.GetProcessTimes(handle, created, FILETIME(), FILETIME(), FILETIME())) return null
            val ticks = (created.dwHighDateTime.toLong() shl 32) or (created.dwLowDateTime.toLong() and 0xffff_ffffL)
            return buildJsonObject {
                put("captureHwnd", Pointer.nativeValue(hwnd.pointer).toString())
                put("capturePid", pid.value); put("captureStartedTicks", ticks.toString())
                put("captureFocusHwnd", focusedHandle.toString())
            }
        } finally { Kernel32.INSTANCE.CloseHandle(handle) }
    }
    private fun readBoundedLine(reader: BufferedReader): String? {
        val value = StringBuilder()
        while (value.length <= 16 * 1024) {
            val next = reader.read()
            if (next < 0) return value.takeIf { it.isNotEmpty() }?.toString()
            if (next == 10) return value.toString().removeSuffix("\r")
            value.append(next.toChar())
        }
        return null
    }
    override fun cancel() { activeTerminal.get()?.compareAndSet(null, "cancelled"); active.getAndSet(null)?.destroyForcibly() }
    override fun close() { closed = true; cancel(); worker.shutdown(); timer.shutdown() }
    private fun status(code: String) = buildJsonObject { put("status", code) }
    private fun uncertain(confirmed: JsonObject) = buildJsonObject {
        put("status", "partial"); put("uncertain", true)
        put("fieldsWritten", confirmed["fieldsWritten"]?.jsonPrimitive?.intOrNull?.coerceIn(0, 2) ?: 0)
        put("charactersWritten", confirmed["charactersWritten"]?.jsonPrimitive?.intOrNull?.coerceIn(0, 4096) ?: 0)
        put("usedKeyboard", confirmed.flag("usedKeyboard"))
    }
    private companion object { const val DEADLINE_NANOS = 3_000_000_000L }
}
