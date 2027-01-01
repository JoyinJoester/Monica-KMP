package com.monicapass.kmp.platform

import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.ProviderWorkspaceState.DesktopLoginRow
import com.monicapass.kmp.providers.keepass.KeePassPasswordRisks
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal class LocalCandidate(
    val title: String, val folder: String?, val site: String?, val account: String?,
    val browser: BrowserSelection? = null, val open: suspend () -> Unit,
)

internal fun maskedAccount(value: String): String? {
    val name = value.substringBefore('@').trim()
    if (value.isBlank()) return null
    if (name.length < 5 || name.any { it.isISOControl() || it.isSurrogate() || Character.getType(it) == Character.FORMAT.toInt() }) return "•••"
    return name.first() + "•••" + name.last()
}

/** The wire format contains only the counts displayed in the approval dialog. */
internal enum class ReportMetric(val field: String) {
    TOTAL("total"), WEAK("weak"), REUSED("reused"), DUPLICATES("possibleDuplicateAccounts"),
    HTTP("insecureHttp"), EXPIRED("expired"), DUE("expiresWithin30Days"), UNGROUPED("ungrouped"),
}

internal class AgentReport(val groups: Map<ReportMetric, List<DesktopLoginRow>>) {
    fun counts() = buildJsonObject {
        groups.forEach { (metric, rows) -> put(metric.field, rows.size) }
    }
}

internal fun analyzeAgentReport(
    rows: List<DesktopLoginRow>, local: List<VaultEntry>?, keepass: Boolean, now: Long,
    risks: KeePassPasswordRisks? = null,
): AgentReport {
    val accounts = rows.mapNotNull { row ->
        val site = row.websites.firstNotNullOfOrNull(::loginSite) ?: return@mapNotNull null
        if (row.username.isBlank()) return@mapNotNull null
        row to (site to row.username.trim())
    }
    val duplicates = accounts.groupBy({ it.second }, { it.first.id }).values.filter { it.size > 1 }.flatten().toSet()
    return AgentReport(buildMap {
        put(ReportMetric.TOTAL, rows)
        if (local != null) {
            val ids = rows.mapTo(hashSetOf()) { it.id }
            val findings = analyzePasswordSecurity(local.filter { it.id in ids }, now).findings.associate { it.entryId to it.issues }
            put(ReportMetric.WEAK, rows.filter { PasswordSecurityIssue.WEAK in findings[it.id].orEmpty() })
            put(ReportMetric.REUSED, rows.filter { PasswordSecurityIssue.REUSED in findings[it.id].orEmpty() })
        }
        if (risks != null) {
            put(ReportMetric.WEAK, rows.filter { it.id in risks.weak })
            put(ReportMetric.REUSED, rows.filter { it.id in risks.reused })
        }
        put(ReportMetric.DUPLICATES, rows.filter { it.id in duplicates })
        put(ReportMetric.HTTP, rows.filter { row -> row.websites.any { it.trim().startsWith("http://", true) } })
        if (keepass) {
            val soon = now + 30L * 86_400_000
            put(ReportMetric.EXPIRED, rows.filter { it.expiresAt != null && it.expiresAt <= now })
            put(ReportMetric.DUE, rows.filter { it.expiresAt != null && it.expiresAt > now && it.expiresAt <= soon })
        }
        put(ReportMetric.UNGROUPED, rows.filter { it.ungrouped })
    })
}
