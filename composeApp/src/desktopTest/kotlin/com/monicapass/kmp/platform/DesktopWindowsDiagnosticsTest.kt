package com.monicapass.kmp.platform

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DesktopWindowsDiagnosticsTest {
    @Test
    fun `diagnostics verifies secret round trip and reports biometric capability`() {
        val result = runDesktopWindowsDiagnostics(MemoryStore(), AvailableAuthenticator)

        assertEquals("Available", result.dpapi)
        assertEquals("Available", result.windowsHello)
        assertNull(result.errorType)
    }

    private class MemoryStore : SecureSecretStore {
        private val values = mutableMapOf<String, ByteArray>()
        override suspend fun put(alias: String, secret: ByteArray) { values[alias] = secret.copyOf() }
        override suspend fun get(alias: String): ByteArray? = values[alias]?.copyOf()
        override suspend fun contains(alias: String): Boolean = alias in values
        override suspend fun delete(alias: String) { values.remove(alias)?.fill(0) }
    }

    private object AvailableAuthenticator : BiometricAuthenticator {
        override val isAvailable: Boolean = true
        override suspend fun authenticate(reason: String): Boolean = true
    }
}
