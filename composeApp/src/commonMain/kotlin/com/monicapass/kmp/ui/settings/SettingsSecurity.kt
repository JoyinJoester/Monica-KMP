package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordSecurityIssue
import com.monicapass.kmp.domain.PasswordSecurityReport
import monica_kmp.composeapp.generated.resources.*

@Composable
internal fun PasswordSecuritySection(report: PasswordSecurityReport, onOpenDetails: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text("密码安全", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${report.totalPasswords} 个密码",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                "${report.score}",
                style = MaterialTheme.typography.headlineSmall,
                color = if (report.score >= 80) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
            )
        }
        Text(
            "弱密码 ${report.weakCount} · 重复使用 ${report.reusedCount} · 长期未更新 ${report.staleCount} · 非安全网站 ${report.insecureWebsiteCount}",
            style = MaterialTheme.typography.bodyMedium,
        )
        report.findings.take(5).forEach { finding ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(finding.title.ifBlank { "未命名" }, modifier = Modifier.weight(1f))
                Text(
                    finding.issues.joinToString(" · ") { issue ->
                        when (issue) {
                            PasswordSecurityIssue.WEAK -> "弱"
                            PasswordSecurityIssue.REUSED -> "重复"
                            PasswordSecurityIssue.STALE -> "过期"
                            PasswordSecurityIssue.INSECURE_WEBSITE -> "HTTP"
                        }
                    },
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        if (report.findings.size > 5) {
            TextButton(onClick = onOpenDetails) { Text("查看全部 ${report.findings.size} 项") }
        }
    }
}
