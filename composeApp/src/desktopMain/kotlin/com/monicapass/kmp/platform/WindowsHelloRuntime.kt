package com.monicapass.kmp.platform

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.GZIPOutputStream
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.*

/** The deadline covers startup, stdin, stdout and WinRT. No secrets enter this helper. */
internal class WindowsHelloRuntime(
    private val powershellExecutable: String = File(System.getenv("SystemRoot") ?: "C:\\Windows",
        "System32/WindowsPowerShell/v1.0/powershell.exe").absolutePath,
    private val processFactory: ((String) -> Process)? = null,
    private val checkDeadlineMillis: Long = 10_000,
    private val verifyDeadlineMillis: Long = 120_000,
) : AutoCloseable {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "monica-hello").apply { isDaemon = true } }
    private val timer = Executors.newSingleThreadScheduledExecutor { Thread(it, "monica-hello-deadline").apply { isDaemon = true } }
    private val closed = AtomicBoolean(false)
    private val busy = AtomicBoolean(false)
    private val active = AtomicReference<Process?>(null)
    private val pendingClose = AtomicReference<(() -> Unit)?>(null)

    suspend fun execute(operation: String, reason: String = "", hwnd: Long = 0): String = suspendCancellableCoroutine { continuation ->
        if (closed.get() || operation !in setOf("check", "verify") || reason.length > 256 || reason.any(Char::isISOControl) ||
            !busy.compareAndSet(false, true)) {
            continuation.resume("Unavailable"); return@suspendCancellableCoroutine
        }
        val terminal = AtomicBoolean(false)
        val processRef = AtomicReference<Process?>(null)
        val started = System.nanoTime()
        val deadline = TimeUnit.MILLISECONDS.toNanos(if (operation == "check") checkDeadlineMillis else verifyDeadlineMillis)
        fun stop() { processRef.get()?.let { runCatching { it.destroyForcibly() } } }
        fun complete(status: String) {
            if (terminal.compareAndSet(false, true) && continuation.isActive) continuation.resume(status)
        }
        val closeOperation = { complete("Unavailable"); stop() }
        pendingClose.set(closeOperation)
        val watchdog = try { timer.scheduleAtFixedRate({
            if (closed.get() || !continuation.isActive || System.nanoTime() - started >= deadline) {
                complete("Unavailable"); stop()
            }
        }, 0, 20, TimeUnit.MILLISECONDS) } catch (_: RejectedExecutionException) {
            pendingClose.compareAndSet(closeOperation, null); busy.set(false)
            continuation.resume("Unavailable"); return@suspendCancellableCoroutine
        }
        continuation.invokeOnCancellation { terminal.set(true); stop() }
        try { worker.execute work@ {
            var process: Process? = null
            var outcome = "Unavailable"
            try {
                if (closed.get() || terminal.get() || !continuation.isActive) return@work
                val script = checkNotNull(javaClass.getResourceAsStream("/windows/windows-hello.ps1")).use { it.readBytes() }
                val packed = ByteArrayOutputStream().also { output -> GZIPOutputStream(output).use { it.write(script) } }.toByteArray()
                val base64 = Base64.getEncoder().encodeToString(packed)
                val bootstrap = "& ([ScriptBlock]::Create([IO.StreamReader]::new([IO.Compression.GzipStream]::new([IO.MemoryStream]::new([Convert]::FromBase64String('$base64')),[IO.Compression.CompressionMode]::Decompress),[Text.Encoding]::UTF8).ReadToEnd()))"
                val encoded = Base64.getEncoder().encodeToString(bootstrap.toByteArray(StandardCharsets.UTF_16LE))
                check(encoded.length < 24_000)
                process = processFactory?.invoke(encoded) ?: ProcessBuilder(powershellExecutable, "-NoProfile", "-NonInteractive", "-NoLogo",
                    "-MTA", "-WindowStyle", "Hidden", "-EncodedCommand", encoded).redirectError(ProcessBuilder.Redirect.DISCARD).start()
                val owned = process
                processRef.set(owned); active.set(owned)
                if (closed.get() || terminal.get() || !continuation.isActive) { stop(); return@work }
                val id = UUID.randomUUID().toString()
                val request = buildJsonObject {
                    put("id", id); put("operation", operation); put("reason", reason)
                    put("hwnd", hwnd); put("pid", ProcessHandle.current().pid())
                }.toString().encodeToByteArray()
                try { owned.outputStream.use { it.write(request); it.write(10); it.flush() } } finally { request.fill(0) }
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(256)
                owned.inputStream.use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        check(output.size() + read <= 1024)
                        output.write(buffer, 0, read)
                    }
                }
                if (!owned.waitFor(100, TimeUnit.MILLISECONDS) || owned.exitValue() != 0) return@work
                val response = Json.parseToJsonElement(output.toString(StandardCharsets.UTF_8).trim()).jsonObject
                val status = response["status"]?.jsonPrimitive?.content
                val allowed = if (operation == "check") setOf("Available", "DeviceNotPresent", "NotConfiguredForUser", "DisabledByPolicy", "DeviceBusy", "Unavailable")
                    else setOf("Verified", "Canceled", "InvalidOwner", "Unavailable")
                outcome = if (response["id"]?.jsonPrimitive?.content == id && status in allowed) checkNotNull(status) else "Unavailable"
            } catch (_: Exception) { outcome = "Unavailable" }
            finally {
                watchdog.cancel(false)
                process?.let { owned -> if (owned.isAlive) runCatching { owned.destroyForcibly() }; active.compareAndSet(owned, null) }
                // Clear the completed worker's lease before resuming check -> verify.
                pendingClose.compareAndSet(closeOperation, null); busy.set(false); complete(outcome)
            }
        } } catch (_: RejectedExecutionException) {
            watchdog.cancel(false); pendingClose.compareAndSet(closeOperation, null); busy.set(false); complete("Unavailable")
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        pendingClose.getAndSet(null)?.invoke()
        active.get()?.let { runCatching { it.destroyForcibly() } }
        worker.shutdown(); timer.shutdown()
    }
}
