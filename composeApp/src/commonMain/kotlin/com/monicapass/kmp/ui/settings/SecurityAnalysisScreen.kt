package com.monicapass.kmp.ui.settings

import com.monicapass.kmp.ui.components.ExpressiveEmblem
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.CircleShape
import com.monicapass.kmp.ui.monicaFastEffectsSpec
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.desktop.desktopPointerHand
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.components.ExpressiveShapeTokens
import com.monicapass.kmp.ui.components.ExpressiveEmptyState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.BorderStroke
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordSecurityFinding
import com.monicapass.kmp.domain.PasswordSecurityIssue
import com.monicapass.kmp.domain.PasswordSecurityReport
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.PlatformBackHandler
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar

/** Reactive, local analysis. Only the four checks supported by the analyzer are shown. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SecurityAnalysisScreen(
    report: PasswordSecurityReport,
    onBack: () -> Unit,
    onOpenEntry: (String) -> Unit,
    modifier: Modifier = Modifier,
    desktopLayout: Boolean = false,
    onWindowAction: (() -> Unit)? = null,
    windowActionLabel: String? = null,
    onLock: (() -> Unit)? = null,
) {
    var selectedIssue by remember { mutableStateOf<PasswordSecurityIssue?>(null) }
    val overviewScroll = rememberLazyListState()
    val detailScroll = remember(selectedIssue) { LazyListState() }
    fun back() { if (selectedIssue != null) selectedIssue = null else onBack() }
    PlatformBackHandler(true, ::back)
    Scaffold(
        modifier = modifier.fillMaxSize().testTag("security_analysis_screen"),
        contentWindowInsets = WindowInsets(0),
        topBar = {
            TopAppBar(
                title = { Text(if (desktopLayout) stringResource(Res.string.security_analysis) else selectedIssue?.let { issueTitle(it) } ?: stringResource(Res.string.security_analysis)) },
                navigationIcon = {
                    IconButton(onClick = ::back, modifier = Modifier.desktopPointerHand().testTag("security_analysis_back")) {
                        Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                    }
                },
                actions = {
                    if (onWindowAction != null) TextButton(onClick = onWindowAction, modifier = Modifier.testTag("security_analysis_window_action")) {
                        Text(windowActionLabel ?: stringResource(Res.string.desktop_tool_detach))
                    }
                    if (onLock != null) { val lockLabel = stringResource(Res.string.global_fill_lock); DesktopTooltip(lockLabel) { IconButton(onClick = onLock, modifier = Modifier.desktopPointerHand()) { Icon(Icons.Default.Lock, lockLabel) } } }
                },
            )
        },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            if (desktopLayout && maxWidth >= 800.dp && LocalDensity.current.fontScale <= 1.3f) {
                Row(Modifier.fillMaxSize().padding(16.dp).testTag("security_analysis_desktop_split"), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Surface(Modifier.width(320.dp).fillMaxHeight(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Box {
                            LazyColumn(state = overviewScroll, modifier = Modifier.fillMaxSize().testTag("security_analysis_categories"),
                                contentPadding = PaddingValues(12.dp, 12.dp, 24.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                item { SecurityOverviewHeader(report) }
                                item {
                                    FilterChip(selected = selectedIssue == null, onClick = { selectedIssue = null },
                                        label = { Text(stringResource(Res.string.desktop_analysis_all)) }, modifier = Modifier.testTag("security_analysis_all"))
                                }
                                items(PasswordSecurityIssue.entries, key = { it.name }) { type ->
                                    SecurityIssueRow(type, report.findings.count { type in it.issues }, selectedIssue == type) { selectedIssue = type }
                                }
                                item { Text(stringResource(Res.string.kmp_security_scope, report.totalPasswords), style = MaterialTheme.typography.bodySmall) }
                                item { Text(stringResource(Res.string.kmp_security_scope_description), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                            DesktopListScrollbar(overviewScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                    }
                    Surface(Modifier.weight(1f).fillMaxHeight(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Box {
                            val findings = report.findings.filter { selectedIssue == null || selectedIssue in it.issues }
                            LazyColumn(state = detailScroll, modifier = Modifier.fillMaxSize().testTag("security_analysis_list"),
                                contentPadding = PaddingValues(20.dp, 20.dp, 32.dp, 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                item {
                                    Text(selectedIssue?.let { issueTitle(it) } ?: stringResource(Res.string.desktop_analysis_all), style = MaterialTheme.typography.titleLarge)
                                    Text(selectedIssue?.let { issueDescription(it) } ?: stringResource(Res.string.desktop_analysis_live), Modifier.padding(top = 8.dp),
                                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(stringResource(Res.string.security_issue_simple_count_subtitle, findings.size), Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge)
                                }
                                if (findings.isEmpty()) item { ExpressiveEmptyState(icon = MonicaIcons.Action.check, title = stringResource(Res.string.kmp_security_category_empty), polygon = ExpressiveShapeTokens.Sunny, modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp)) }
                                items(findings, key = { it.entryId }) { finding -> SecurityDetailEntryRow(finding, onOpenEntry) }
                            }
                            DesktopListScrollbar(detailScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                    }
                }
            } else {
            LazyColumn(
                state = if (selectedIssue == null) overviewScroll else detailScroll,
                modifier = Modifier.widthIn(max = 840.dp).fillMaxSize().testTag("security_analysis_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val issue = selectedIssue
                if (issue == null) {
                    item { SecurityOverviewHeader(report) }
                    item {
                        Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(stringResource(Res.string.security_analysis_scope_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(stringResource(Res.string.kmp_security_scope, report.totalPasswords), style = MaterialTheme.typography.bodyMedium)
                                Text(stringResource(Res.string.kmp_security_scope_description), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    item {
                        Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                            Column(Modifier.fillMaxWidth().padding(8.dp)) {
                                PasswordSecurityIssue.entries.forEach { type ->
                                    SecurityIssueRow(type, report.findings.count { type in it.issues }) { selectedIssue = type }
                                }
                            }
                        }
                    }
                    item { SecurityRiskDistribution(report) }
                } else {
                    val findings = report.findings.filter { issue in it.issues }
                    item {
                        Text(issueDescription(issue), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(stringResource(Res.string.security_issue_simple_count_subtitle, findings.size), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
                    }
                    if (findings.isEmpty()) item {
                        ExpressiveEmptyState(icon = MonicaIcons.Action.check, title = stringResource(Res.string.kmp_security_category_empty), polygon = ExpressiveShapeTokens.Sunny, modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp))
                    }
                    items(findings, key = { it.entryId }) { finding -> SecurityDetailEntryRow(finding, onOpenEntry) }
                }
            }
            }
        }
    }
}

@Composable
private fun SecurityOverviewHeader(report: PasswordSecurityReport) {
    val colors = MaterialTheme.colorScheme
    val scoreColor = when { report.score >= 80 -> colors.primary; report.score >= 55 -> colors.tertiary; else -> colors.error }
    val scorePolygon = when { report.score >= 80 -> ExpressiveShapeTokens.Sunny; report.score >= 55 -> ExpressiveShapeTokens.Cookie9; else -> ExpressiveShapeTokens.SoftBurst }
    Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = colors.surfaceContainerHigh),
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.35f))) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(20.dp)) {
            val stacked = maxWidth < 420.dp || LocalDensity.current.fontScale > 1.2f
            val score: @Composable () -> Unit = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    ExpressiveEmblem(polygon = scorePolygon, activePolygon = scorePolygon, active = true, size = 56.dp,
                        containerColor = scoreColor.copy(alpha = 0.16f), contentColor = scoreColor) {
                        Icon(MonicaIcons.Field.security, null, Modifier.size(26.dp))
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (report.totalPasswords == 0) "—" else report.score.toString(), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, color = scoreColor, modifier = Modifier.testTag("security_analysis_score"))
                        Text(stringResource(Res.string.security_score_out_of_100), style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                    }
                }
            }
            val status: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(when {
                        report.totalPasswords == 0 -> Res.string.kmp_security_no_passwords
                        report.score >= 80 -> Res.string.security_score_good
                        report.score >= 55 -> Res.string.security_score_fair
                        else -> Res.string.security_score_needs_attention
                    }), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(if (report.findings.isEmpty()) stringResource(Res.string.security_no_accounts_need_attention)
                        else stringResource(Res.string.security_accounts_need_attention, report.findings.size),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            if (stacked) Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { score(); status() }
            else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Box(Modifier.weight(1f)) { score() }; Box(Modifier.weight(1f)) { status() }
            }
        }
    }
}

@Composable
private fun SecurityIssueRow(issue: PasswordSecurityIssue, count: Int, selected: Boolean? = null, onClick: () -> Unit) {
    val accent = if (count == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val bg by animateColorAsState(when { selected == true -> MaterialTheme.colorScheme.secondaryContainer; isDesktopUi && hovered -> MaterialTheme.colorScheme.surfaceContainerHigh; else -> Color.Transparent }, monicaFastEffectsSpec(), label = "sec_issue_bg")
    Surface(onClick = onClick, interactionSource = interactions, color = bg, shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth().desktopPointerHand().testTag("security_issue_${issue.name}").then(if (selected == null) Modifier else Modifier.semantics { this.selected = selected })) {
        Row(Modifier.heightIn(min = 72.dp).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(Modifier.size(40.dp), shape = RoundedCornerShape(12.dp), color = accent.copy(alpha = .12f)) {
                Box(contentAlignment = Alignment.Center) { Icon(issueIcon(issue), null, Modifier.size(22.dp), tint = accent) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(issueTitle(issue), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(issueDescription(issue), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(count.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SecurityRiskDistribution(report: PasswordSecurityReport) {
    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(Res.string.kmp_security_distribution), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            LinearProgressIndicator(progress = { if (report.totalPasswords == 0) 0f else report.findings.size.toFloat() / report.totalPasswords },
                modifier = Modifier.fillMaxWidth().height(10.dp).clip(CircleShape), color = MaterialTheme.colorScheme.error, trackColor = MaterialTheme.colorScheme.primaryContainer)
            Text(stringResource(Res.string.kmp_security_distribution_counts, report.findings.size, report.totalPasswords - report.findings.size), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SecurityDetailEntryRow(finding: PasswordSecurityFinding, onOpenEntry: (String) -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val bg by animateColorAsState(if (isDesktopUi && hovered) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainerLow, monicaFastEffectsSpec(), label = "sec_entry_bg")
    Card(onClick = { onOpenEntry(finding.entryId) }, interactionSource = interactions, shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = bg),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDesktopUi && hovered) 0.65f else 0.25f)),
        modifier = Modifier.fillMaxWidth().desktopPointerHand().testTag("security_entry_${finding.entryId}")) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(MonicaIcons.Field.key, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(finding.title.ifBlank { stringResource(Res.string.global_fill_unnamed) }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                // Separate labels wrap naturally with large text and long translations.
                finding.issues.forEach { Text(issueTitle(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun issueTitle(issue: PasswordSecurityIssue): String = stringResource(when (issue) {
    PasswordSecurityIssue.WEAK -> Res.string.kmp_security_weak
    PasswordSecurityIssue.REUSED -> Res.string.duplicate_passwords
    PasswordSecurityIssue.STALE -> Res.string.kmp_security_stale
    PasswordSecurityIssue.INSECURE_WEBSITE -> Res.string.kmp_security_http
})

@Composable
private fun issueDescription(issue: PasswordSecurityIssue): String = stringResource(when (issue) {
    PasswordSecurityIssue.WEAK -> Res.string.kmp_security_weak_description
    PasswordSecurityIssue.REUSED -> Res.string.kmp_security_reused_description
    PasswordSecurityIssue.STALE -> Res.string.kmp_security_stale_description
    PasswordSecurityIssue.INSECURE_WEBSITE -> Res.string.kmp_security_http_description
})

private fun issueIcon(issue: PasswordSecurityIssue): ImageVector = when (issue) {
    PasswordSecurityIssue.WEAK -> MonicaIcons.Field.key
    PasswordSecurityIssue.REUSED -> MonicaIcons.Action.copy
    PasswordSecurityIssue.STALE -> MonicaIcons.Action.history
    PasswordSecurityIssue.INSECURE_WEBSITE -> MonicaIcons.Field.website
}
