package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.ui.components.ExpressiveFilterChip
import com.monicapass.kmp.ui.components.connectedRowShape
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.CancellationException
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AgentReportPicker(
    agents: DesktopAgentConnections, prompt: DesktopAgentConnections.Prompt,
    choose: (DesktopAgentConnections.Decision.Report?) -> Unit,
) {
    var selected by remember { mutableStateOf(prompt.sources.singleOrNull()) }
    val colors = MaterialTheme.colorScheme
    Text(stringResource(Res.string.ai_health_report), style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        prompt.sources.forEach { library ->
            ExpressiveFilterChip(selected === library, onClick = {
                if (selected !== library) {
                    choose(null)
                    selected = library
                }
            }, enabled = library.current(), selectionRole = Role.RadioButton, label = { Text(library.displayName()) })
        }
    }
    val source = selected ?: return
    key(source) {
        var report by remember { mutableStateOf<AgentReport?>(null) }
        var failed by remember { mutableStateOf(false) }
        var expanded by remember { mutableStateOf<ReportMetric?>(null) }
        LaunchedEffect(source) {
            try {
                val preview = agents.report(prompt, source)
                if (selected === source) {
                    report = preview
                    choose(DesktopAgentConnections.Decision.Report(prompt, source, preview))
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
        }
        val groups = report?.groups
        when {
            failed || !source.current() -> Text(stringResource(Res.string.kmp_ui_operation_failed), color = colors.error)
            groups == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            else -> Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                groups.entries.forEachIndexed { index, (metric, items) ->
                    val open = expanded == metric
                    Surface(onClick = { expanded = if (open) null else metric }, enabled = items.isNotEmpty(),
                        shape = connectedRowShape(index == 0, index == groups.size - 1, outer = 18.dp),
                        modifier = Modifier.fillMaxWidth().testTag("agent-metric-$metric"),
                        color = if (open) colors.secondaryContainer else colors.surfaceContainerHigh) {
                        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(when (metric) {
                                ReportMetric.TOTAL -> Res.string.agent_rules_count
                                ReportMetric.WEAK -> Res.string.kmp_security_weak
                                ReportMetric.REUSED -> Res.string.duplicate_passwords
                                ReportMetric.DUPLICATES -> Res.string.ai_duplicates
                                ReportMetric.HTTP -> Res.string.kmp_security_http
                                ReportMetric.EXPIRED -> Res.string.wallet_expired
                                ReportMetric.DUE -> Res.string.ai_due
                                ReportMetric.UNGROUPED -> Res.string.filter_uncategorized
                            }, items.size), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            if (metric != ReportMetric.TOTAL) Text(items.size.toString(), style = MaterialTheme.typography.titleSmall)
                            if (items.isNotEmpty()) Icon(if (open) MonicaIcons.Action.expandLess else MonicaIcons.Action.expandMore,
                                null, Modifier.padding(start = 8.dp).size(18.dp))
                        }
                    }
                    if (open) {
                        var start by remember(metric) { mutableIntStateOf(0) }
                        Surface(color = colors.surface, shape = RoundedCornerShape(12.dp)) {
                            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(stringResource(Res.string.kmp_ui_this_device_only), style = MaterialTheme.typography.labelMedium,
                                    color = colors.tertiary)
                                if (metric == ReportMetric.UNGROUPED) Text(stringResource(Res.string.ai_group))
                                items.drop(start).take(10).forEach { row ->
                                    Text(listOfNotNull(row.title, maskedAccount(row.username), row.websites.firstNotNullOfOrNull(::loginSite))
                                        .joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                                }
                                FlowRow {
                                    if (start > 0) TextButton({ start -= 10 }) { Text(stringResource(Res.string.desktop_shortcut_previous_page)) }
                                    if (start + 10 < items.size) TextButton({ start += 10 }) { Text(stringResource(Res.string.desktop_shortcut_next_page)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
