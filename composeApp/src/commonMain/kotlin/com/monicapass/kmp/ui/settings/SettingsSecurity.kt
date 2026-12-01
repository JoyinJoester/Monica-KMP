package com.monicapass.kmp.ui.settings

import org.jetbrains.compose.resources.stringResource
import monica_kmp.composeapp.generated.resources.*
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
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons

/** The overview and deep links share this single owner of the capture-protection preference. */
@Composable
internal fun SettingsScreenshotProtectionContent(state: VaultAppState) {
    SettingsControlGroup({
        SettingsDetailItem(
            icon = MonicaIcons.Field.security,
            title = stringResource(Res.string.screenshot_protection),
            subtitle = stringResource(if (state.screenshotProtectionEnabled) Res.string.screenshot_protection_enabled else Res.string.screenshot_protection_disabled),
            onClick = { state.updateScreenshotProtectionEnabled(!state.screenshotProtectionEnabled) },
            checked = state.screenshotProtectionEnabled,
            onCheckedChange = state::updateScreenshotProtectionEnabled,
        )
    })
}

@Composable
internal fun PasswordSecuritySection(report: PasswordSecurityReport, onOpenDetails: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(stringResource(Res.string.kmp_ui_password_security), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(Res.string.kmp_ui_value_passwords, report.totalPasswords),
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
            stringResource(Res.string.kmp_ui_weak_value_reused_value_outdated_value_insecure_websites_value, report.weakCount, report.reusedCount, report.staleCount, report.insecureWebsiteCount),
            style = MaterialTheme.typography.bodyMedium,
        )
        report.findings.take(5).forEach { finding ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(finding.title.ifBlank { stringResource(Res.string.kmp_ui_unnamed) }, modifier = Modifier.weight(1f))
                Text(
                    finding.issues.map { issue ->
                        when (issue) {
                            PasswordSecurityIssue.WEAK -> stringResource(Res.string.password_strength_weak)
                            PasswordSecurityIssue.REUSED -> stringResource(Res.string.duplicate_short)
                            PasswordSecurityIssue.STALE -> stringResource(Res.string.kmp_ui_outdated)
                            PasswordSecurityIssue.INSECURE_WEBSITE -> "HTTP"
                        }
                    }.joinToString(" · "),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        if (report.findings.size > 5) {
            TextButton(onClick = onOpenDetails) { Text(stringResource(Res.string.kmp_ui_view_all_value_items, report.findings.size)) }
        }
    }
}
