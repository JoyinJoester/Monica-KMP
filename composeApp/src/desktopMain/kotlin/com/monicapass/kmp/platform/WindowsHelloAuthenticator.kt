package com.monicapass.kmp.platform

import com.sun.jna.Platform
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.concurrent.TimeUnit

class WindowsHelloAuthenticator(
    private val powershellExecutable: String = "powershell.exe",
    private val processRunner: ((String, String) -> String)? = null,
) : BiometricAuthenticator {
    override val isAvailable: Boolean by lazy {
        Platform.isWindows() && execute("check", "") == "Available"
    }

    override suspend fun authenticate(reason: String): Boolean {
        if (!isAvailable) return false
        return execute("verify", reason) == "Verified"
    }

    private fun execute(operation: String, reason: String): String =
        processRunner?.invoke(operation, reason) ?: runWindowsRuntime(operation, reason)

    private fun runWindowsRuntime(operation: String, reason: String): String {
        val script = """
            __DOLLAR__ErrorActionPreference = 'Stop'
            Add-Type -AssemblyName System.Runtime.WindowsRuntime
            __DOLLAR__verifier = [Type]::GetType('Windows.Security.Credentials.UI.UserConsentVerifier, Windows.Security.Credentials.UI, ContentType=WindowsRuntime')
            if (__DOLLAR__null -eq __DOLLAR__verifier) { exit 2 }
            if ('__OPERATION__' -eq 'check') {
                __DOLLAR__operationResult = __DOLLAR__verifier::CheckAvailabilityAsync()
                __DOLLAR__resultType = [Windows.Security.Credentials.UI.UserConsentVerifierAvailability]
            } else {
                __DOLLAR__operationResult = __DOLLAR__verifier::RequestVerificationAsync(__DOLLAR__env:MONICA_HELLO_REASON)
                __DOLLAR__resultType = [Windows.Security.Credentials.UI.UserConsentVerificationResult]
            }
            __DOLLAR__asTask = [System.WindowsRuntimeSystemExtensions].GetMethods() |
                Where-Object { __DOLLAR___.Name -eq 'AsTask' -and __DOLLAR___.IsGenericMethod -and __DOLLAR___.GetParameters().Count -eq 1 } |
                Select-Object -First 1
            if (__DOLLAR__null -eq __DOLLAR__asTask) { exit 3 }
            __DOLLAR__task = __DOLLAR__asTask.MakeGenericMethod(__DOLLAR__resultType).Invoke(__DOLLAR__null, @(__DOLLAR__operationResult))
            __DOLLAR__task.Wait()
            __DOLLAR__task.Result.ToString()
        """.replace("__DOLLAR__", 36.toChar().toString()).replace("__OPERATION__", operation)
        val encodedScript = Base64.getEncoder().encodeToString(script.toByteArray(StandardCharsets.UTF_16LE))
        return try {
            val process = ProcessBuilder(
                powershellExecutable,
                "-NoProfile",
                "-NonInteractive",
                "-WindowStyle",
                "Hidden",
                "-EncodedCommand",
                encodedScript,
            ).redirectErrorStream(true).apply {
                environment()["MONICA_HELLO_REASON"] = reason.take(256)
            }.start()
            val output = ByteArrayOutputStream()
            process.inputStream.use { it.copyTo(output) }
            if (!process.waitFor(8, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return ""
            }
            if (process.exitValue() != 0) return ""
            output.toString(StandardCharsets.UTF_8).trim().lineSequence().lastOrNull().orEmpty()
        } catch (_: Throwable) {
            ""
        }
    }
}
