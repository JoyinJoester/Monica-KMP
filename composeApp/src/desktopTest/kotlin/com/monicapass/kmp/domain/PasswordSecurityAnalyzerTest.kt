package com.monicapass.kmp.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PasswordSecurityAnalyzerTest {
    @Test
    fun reportFindsWeakReusedStaleAndInsecureEntriesWithoutSecretValues() {
        val now = 2_000_000_000_000L
        val entries = listOf(
            VaultEntry(
                id = "weak",
                title = "Weak",
                username = "weak-user",
                password = "password1234",
                website = "http://example.com",
                updatedAtEpochMillis = now - 400L * 24 * 60 * 60 * 1_000,
            ),
            VaultEntry(
                id = "reused",
                title = "Reused",
                username = "reused-user",
                password = "same-secret-value",
                website = "https://example.com",
                updatedAtEpochMillis = now,
            ),
            VaultEntry(
                id = "reused-2",
                title = "Reused 2",
                username = "reused-user-2",
                password = "same-secret-value",
                website = "https://example.com",
                updatedAtEpochMillis = now,
            ),
        )

        val report = analyzePasswordSecurity(entries, now)
        assertEquals(3, report.totalPasswords)
        assertTrue(report.weakCount >= 1)
        assertEquals(2, report.reusedCount)
        assertEquals(1, report.staleCount)
        assertEquals(1, report.insecureWebsiteCount)
        assertTrue(report.findings.any { it.title == "Weak" })
        assertFalse(report.findings.toString().contains("same-secret-value"))
    }
}
