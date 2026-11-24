package com.monicapass.kmp.platform

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.SecureRandom

@Serializable
data class DesktopWindowsDiagnosticResult(
    val dpapi: String,
    val windowsHello: String,
    val errorType: String? = null,
)

fun runDesktopWindowsDiagnostics(
    store: SecureSecretStore = WindowsDpapiSecretStore(),
    authenticator: BiometricAuthenticator = WindowsHelloAuthenticator(),
): DesktopWindowsDiagnosticResult {
    val alias = "monica.windows.diagnostic"
    val value = ByteArray(32).also(SecureRandom()::nextBytes)
    var errorType: String? = null
    val dpapi = try {
        runBlocking {
            store.delete(alias)
            store.put(alias, value)
            val restored = store.get(alias)
            try {
                if (restored?.contentEquals(value) == true) "Available" else "RoundTripFailed"
            } finally {
                restored?.fill(0)
                store.delete(alias)
            }
        }
    } catch (failure: Throwable) {
        errorType = failure::class.simpleName ?: "UnknownError"
        runCatching { runBlocking { store.delete(alias) } }
        "Unavailable"
    } finally {
        value.fill(0)
    }
    return DesktopWindowsDiagnosticResult(
        dpapi = dpapi,
        windowsHello = if (runCatching { runBlocking { authenticator.checkAvailability() } }.getOrDefault(false)) "Available" else "Unavailable",
        errorType = errorType,
    )
}

fun encodeDesktopWindowsDiagnostics(result: DesktopWindowsDiagnosticResult): String =
    Json.encodeToString(result)
