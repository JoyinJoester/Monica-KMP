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

    @Test fun groupsLargestReuseFirstAndDropsResolvedGroupsWithoutRetainingSecrets() {
        fun row(id: String, value: String) = VaultEntry(id, id, "", value)
        val entries = listOf(row("a", "first-fixture"), row("b", "second-fixture"), row("c", "first-fixture"),
            row("d", "second-fixture"), row("e", "second-fixture"), row("f", ""), row("g", ""),
            row("h", "first-fixture").copy(isArchived = true), row("i", "first-fixture").copy(isDeleted = true))
        val report = analyzePasswordSecurity(entries, 0)
        val groups = report.findings.groupBy({ it.reuseGroup }, { it.entryId })
        assertEquals(listOf("b", "d", "e"), groups[1])
        assertEquals(listOf("a", "c"), groups[2])
        assertEquals(listOf("f", "g"), groups[null])
        assertFalse(report.toString().contains("fixture"))
        val changed = analyzePasswordSecurity(entries.drop(1), 0)
        assertEquals(3, changed.reusedCount)
        assertEquals(null, changed.findings.single { it.entryId == "c" }.reuseGroup)
    }
}
