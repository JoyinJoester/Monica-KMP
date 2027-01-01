package com.monicapass.kmp.domain

enum class PasswordSecurityIssue {
    WEAK,
    REUSED,
    STALE,
    INSECURE_WEBSITE,
}

data class PasswordSecurityFinding(
    val entryId: String,
    val title: String,
    val issues: Set<PasswordSecurityIssue>,
    // Report-local ordinal only. Never derive a persistent identifier from a password.
    val reuseGroup: Int? = null,
)

data class PasswordSecurityReport(
    val totalPasswords: Int,
    val score: Int,
    val weakCount: Int,
    val reusedCount: Int,
    val staleCount: Int,
    val insecureWebsiteCount: Int,
    val findings: List<PasswordSecurityFinding>,
)

fun analyzePasswordSecurity(
    entries: List<VaultEntry>,
    nowEpochMillis: Long,
    staleAfterMillis: Long = 365L * 24 * 60 * 60 * 1_000,
): PasswordSecurityReport {
    require(staleAfterMillis > 0)
    val candidates = entries.filter {
        !it.isDeleted && !it.isArchived && it.loginType == VaultEntry.LOGIN_TYPE_PASSWORD
    }
    val reuseGroups = candidates
        .filter { it.password.isNotEmpty() }
        .groupBy(VaultEntry::password)
        .values
        .filter { it.size > 1 }
        .sortedByDescending { it.size }
        .let { groups ->
            buildMap<String, Int> {
                groups.forEachIndexed { index, group -> group.forEach { put(it.id, index + 1) } }
            }
        }
    val findings = candidates.mapNotNull { entry ->
        val issues = buildSet {
            if (isWeakPassword(entry.password)) add(PasswordSecurityIssue.WEAK)
            if (entry.id in reuseGroups) add(PasswordSecurityIssue.REUSED)
            if (
                entry.updatedAtEpochMillis > 0 &&
                nowEpochMillis - entry.updatedAtEpochMillis >= staleAfterMillis
            ) add(PasswordSecurityIssue.STALE)
            if (entry.allWebsites.any { it.trim().startsWith("http://", ignoreCase = true) }) {
                add(PasswordSecurityIssue.INSECURE_WEBSITE)
            }
        }
        issues.takeIf(Set<PasswordSecurityIssue>::isNotEmpty)?.let {
            PasswordSecurityFinding(entry.id, entry.title, it, reuseGroups[entry.id])
        }
    }.sortedWith(compareByDescending<PasswordSecurityFinding> { it.issues.size }.thenBy { it.title.lowercase() })
    val atRisk = findings.mapTo(mutableSetOf(), PasswordSecurityFinding::entryId).size
    val score = if (candidates.isEmpty()) 100 else ((candidates.size - atRisk) * 100 / candidates.size)
    return PasswordSecurityReport(
        totalPasswords = candidates.size,
        score = score,
        weakCount = findings.count { PasswordSecurityIssue.WEAK in it.issues },
        reusedCount = findings.count { PasswordSecurityIssue.REUSED in it.issues },
        staleCount = findings.count { PasswordSecurityIssue.STALE in it.issues },
        insecureWebsiteCount = findings.count { PasswordSecurityIssue.INSECURE_WEBSITE in it.issues },
        findings = findings,
    )
}

internal fun isWeakPassword(password: String): Boolean {
    if (password.length < 12) return true
    if (password.lowercase() in COMMON_PASSWORDS) return true
    val groups = listOf(
        password.any(Char::isLowerCase),
        password.any(Char::isUpperCase),
        password.any(Char::isDigit),
        password.any { !it.isLetterOrDigit() },
    ).count(Boolean::not).let { 4 - it }
    if (groups < 3) return true
    if (password.toSet().size <= 3) return true
    val normalized = password.lowercase()
    return SEQUENCES.any(normalized::contains)
}

private val COMMON_PASSWORDS = setOf(
    "123456789012",
    "password1234",
    "qwerty123456",
    "admin1234567",
    "letmein12345",
)

private val SEQUENCES = listOf("123456", "abcdef", "qwerty", "654321")
