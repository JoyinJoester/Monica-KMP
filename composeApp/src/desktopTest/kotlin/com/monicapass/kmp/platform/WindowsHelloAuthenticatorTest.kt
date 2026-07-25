package com.monicapass.kmp.platform

import kotlin.test.Test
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

        // The test runner is platform independent; availability still remains
        // Windows-gated, so non-Windows builds cannot accidentally claim Hello.
        if (isWindows()) {
            assertTrue(authenticator.isAvailable)
            kotlinx.coroutines.test.runTest { assertTrue(authenticator.authenticate("unlock")) }
            assertTrue(calls.any { it.first == "verify" && it.second == "unlock" })
        } else {
            assertFalse(authenticator.isAvailable)
        }
    }

    @Test
    fun `hello rejects unknown process output`() {
        val authenticator = WindowsHelloAuthenticator(processRunner = { _, _ -> "Unexpected" })
        if (isWindows()) {
            assertFalse(authenticator.isAvailable)
        } else {
            assertFalse(authenticator.isAvailable)
        }
    }

    private fun isWindows(): Boolean = System.getProperty("os.name").contains("Windows", ignoreCase = true)
}
