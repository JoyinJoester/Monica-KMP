package com.monicapass.kmp.platform

import com.sun.jna.Platform
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Hello user consent and DPAPI storage are separate protection boundaries. */
class WindowsHelloAuthenticator(
    powershellExecutable: String = File(System.getenv("SystemRoot") ?: "C:\\Windows",
        "System32/WindowsPowerShell/v1.0/powershell.exe").absolutePath,
    private val processRunner: ((String, String) -> String)? = null,
    private val ownerWindow: () -> Long? = { null },
) : BiometricAuthenticator, AutoCloseable {
    private val runtime = WindowsHelloRuntime(powershellExecutable)
    private val closed = AtomicBoolean(false)
    @Volatile private var available = false
    override val kind: BiometricAuthenticationKind = BiometricAuthenticationKind.WINDOWS_HELLO
    // Production getters never wait on PowerShell/COM on the UI thread.
    override val isAvailable: Boolean get() = !closed.get() && Platform.isWindows() &&
        (processRunner?.let { runCatching { it("check", "") == "Available" }.getOrDefault(false) } ?: available)

    override suspend fun checkAvailability(): Boolean {
        if (closed.get() || !Platform.isWindows()) return false
        val result = processRunner?.let { runCatching { it("check", "") }.getOrDefault("") } ?: runtime.execute("check")
        available = !closed.get() && result == "Available"
        return available
    }

    override suspend fun authenticate(reason: String): Boolean {
        if (!checkAvailability() || closed.get()) return false
        val result = processRunner?.let { runner -> runCatching { runner("verify", reason) }.getOrDefault("") }
            ?: run {
                val hwnd = runCatching(ownerWindow).getOrNull()?.takeIf { it != 0L } ?: return false
                runtime.execute("verify", reason, hwnd)
            }
        return !closed.get() && result == "Verified"
    }

    override fun close() { if (closed.compareAndSet(false, true)) { available = false; runtime.close() } }
}
