package com.monicapass.kmp.platform

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WindowsHelloAuthenticatorTest {
    @Test
    fun `hello accepts only the exact available and verified results`() {
        val calls = mutableListOf<Pair<String, String>>()
        val authenticator = WindowsHelloAuthenticator(processRunner = { operation, reason ->
            calls += operation to reason
            if (operation == "check") "Available" else "Verified"
        })

        try {
            // The compatibility fake bypasses native ownership/COM. This checks
            // only strict result parsing, not a real Windows Hello prompt.
            if (isWindows()) {
                assertTrue(authenticator.isAvailable)
                kotlinx.coroutines.test.runTest {
                    assertTrue(authenticator.checkAvailability())
                    assertTrue(authenticator.authenticate("unlock"))
                }
                assertTrue(calls.any { it.first == "verify" && it.second == "unlock" })
            } else {
                assertFalse(authenticator.isAvailable)
            }
        } finally { authenticator.close() }
    }

    @Test
    fun `hello rejects unknown process output`() {
        val authenticator = WindowsHelloAuthenticator(processRunner = { _, _ -> "Unexpected" })
        try {
            assertFalse(authenticator.isAvailable)
            kotlinx.coroutines.test.runTest {
                assertFalse(authenticator.checkAvailability())
                assertFalse(authenticator.authenticate("unlock"))
            }
        } finally { authenticator.close() }
    }

    @Test
    fun productionAvailabilityGetterIsCachedAndDoesNotStartANativeHelper() {
        var ownerCalls = 0
        val authenticator = WindowsHelloAuthenticator(
            powershellExecutable = "monica-nonexistent-helper-must-not-launch.exe",
            ownerWindow = { ownerCalls++; null },
        )
        try {
            repeat(10) { assertFalse(authenticator.isAvailable) }
            assertEquals(BiometricAuthenticationKind.WINDOWS_HELLO, authenticator.kind)
            assertEquals(0, ownerCalls)
        } finally { authenticator.close() }
    }

    @Test
    fun canceledUnknownAndWhitespaceVerificationResultsNeverAuthenticate() {
        for (status in listOf("Canceled", "InvalidOwner", "Unavailable", "Available", "Unknown", "Verified\n", "verified")) {
            val authenticator = WindowsHelloAuthenticator(processRunner = { operation, _ ->
                if (operation == "check") "Available" else status
            })
            try { kotlinx.coroutines.test.runTest { assertFalse(authenticator.authenticate("synthetic reason")) } }
            finally { authenticator.close() }
        }
    }

    @Test
    fun failedAvailabilityNeverRequestsVerification() {
        val operations = mutableListOf<String>()
        val authenticator = WindowsHelloAuthenticator(processRunner = { operation, _ ->
            operations += operation
            if (operation == "check") "NotConfiguredForUser" else "Verified"
        })
        try {
            kotlinx.coroutines.test.runTest { assertFalse(authenticator.authenticate("synthetic reason")) }
            assertFalse("verify" in operations)
        } finally { authenticator.close() }
    }

    @Test
    fun closingDuringAvailabilityDiscoveryRejectsItsLateAvailableResult() {
        lateinit var authenticator: WindowsHelloAuthenticator
        authenticator = WindowsHelloAuthenticator(processRunner = { _, _ -> authenticator.close(); "Available" })
        try {
            kotlinx.coroutines.test.runTest { assertFalse(authenticator.checkAvailability()) }
            assertFalse(authenticator.isAvailable)
        } finally { authenticator.close() }
    }

    @Test
    fun closedAuthenticatorDoesNotCallEitherRunnerOrOwner() {
        var runnerCalls = 0
        var ownerCalls = 0
        val authenticator = WindowsHelloAuthenticator(
            processRunner = { _, _ -> runnerCalls++; "Available" },
            ownerWindow = { ownerCalls++; 123L },
        )
        authenticator.close()
        assertFalse(authenticator.isAvailable)
        kotlinx.coroutines.test.runTest {
            assertFalse(authenticator.checkAvailability())
            assertFalse(authenticator.authenticate("synthetic reason"))
        }
        assertEquals(0, runnerCalls)
        assertEquals(0, ownerCalls)
        authenticator.close()
    }

    private fun isWindows(): Boolean = System.getProperty("os.name").contains("Windows", ignoreCase = true)
}
