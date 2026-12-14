package com.monicapass.kmp.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.text.style.TextOverflow
import com.monicapass.kmp.ui.components.DesktopPageToolbar
import com.monicapass.kmp.ui.components.DesktopToolbarSearch
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordSecurityFinding
import com.monicapass.kmp.domain.PasswordSecurityIssue
import com.monicapass.kmp.domain.PasswordSecurityReport
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopHeroContainer
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.providers.NativeSearchField
import com.monicapass.kmp.ui.platform.PlatformBackHandler
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected

/** Reactive, local analysis. Only the four checks supported by the analyzer are shown. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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
    var query by remember(selectedIssue) { mutableStateOf("") }
    val candidates = remember(report, selectedIssue) {
        report.findings.filter { selectedIssue == null || selectedIssue in it.issues }
    }
    val findings = remember(candidates, query, selectedIssue) {
        val term = query.trim()
        val hits = candidates.filter { it.title.contains(term, ignoreCase = true) }
        if (selectedIssue != PasswordSecurityIssue.REUSED || term.isEmpty()) hits else {
            val groups = hits.mapNotNullTo(mutableSetOf()) { it.reuseGroup }
            candidates.filter { it.reuseGroup in groups || (it.reuseGroup == null && it in hits) }
        }
    }
    val overviewScroll = rememberLazyListState()
    val detailScroll = remember(selectedIssue) { LazyListState() }
    val desktop = desktopLayout || isDesktopUi
    fun LazyListScope.searchField() {
        if (desktop) return
        if (candidates.isNotEmpty() || query.isNotEmpty()) item {
            NativeSearchField(query, { query = it.take(256) }, stringResource(Res.string.search), tag = "security_search")
        }
    }
    fun back() { if (selectedIssue != null) selectedIssue = null else onBack() }
    PlatformBackHandler(true, ::back)
    val colors = MaterialTheme.colorScheme
    val pageBg = colors.surface
    Scaffold(
        modifier = modifier.fillMaxSize().testTag("security_analysis_screen"),
        containerColor = pageBg,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            val title = if (desktopLayout) stringResource(Res.string.security_analysis)
                else selectedIssue?.let { issueTitle(it) } ?: stringResource(Res.string.security_analysis)
            val navigation: @Composable () -> Unit = {
                DesktopTooltip(stringResource(Res.string.back)) {
                    IconButton(onClick = ::back, modifier = Modifier.testTag("security_analysis_back")) {
                        Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                    }
                }
            }
            val actions: @Composable RowScope.() -> Unit = {
                if (onWindowAction != null) FilledTonalButton(
                    onClick = onWindowAction, shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.widthIn(max = 148.dp).testTag("security_analysis_window_action"),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Text(windowActionLabel ?: stringResource(Res.string.desktop_tool_detach), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (onLock != null) DesktopTooltip(stringResource(Res.string.global_fill_lock)) {
                    IconButton(onClick = onLock) { Icon(Icons.Default.Lock, stringResource(Res.string.global_fill_lock)) }
                }
            }
            if (desktop) DesktopPageToolbar(
                leading = { compact, _ ->
                    navigation()
                    if (!compact) Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                search = { wide ->
                    DesktopToolbarSearch(query, { query = it }, stringResource(Res.string.search), wide,
                        searchTag = "security_search", limit = 256)
                },
                actions = { _, _ -> actions() },
            ) else TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = pageBg),
                windowInsets = WindowInsets(0),
                title = { Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Medium) },
                navigationIcon = navigation,
                actions = actions,
            )
        },
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.TopCenter) {
            if (desktopLayout && maxWidth >= 800.dp && LocalDensity.current.fontScale <= 1.3f) {
                Row(Modifier.fillMaxSize().padding(16.dp).testTag("security_analysis_desktop_split"), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Surface(
                        Modifier.width(336.dp).fillMaxHeight(),
                        shape = DesktopExpressive.pane,
                        color = colors.surfaceContainerLow,
                    ) {
                        Box {
                            LazyColumn(state = overviewScroll, modifier = Modifier.fillMaxSize().testTag("security_analysis_categories"),
                                contentPadding = PaddingValues(14.dp, 14.dp, 24.dp, 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                item { SecurityOverviewHeader(report) }
                                item {
                                    FilterChip(selected = selectedIssue == null, onClick = { selectedIssue = null },
                                        border = null, label = { Text(stringResource(Res.string.desktop_analysis_all)) }, modifier = Modifier.testTag("security_analysis_all"))
                                }
                                items(PasswordSecurityIssue.entries, key = { it.name }) { type ->
                                    SecurityIssueRow(type, report.findings.count { type in it.issues }, selectedIssue == type) { selectedIssue = type }
                                }
                                item { Text(stringResource(Res.string.kmp_security_scope, report.totalPasswords), style = MaterialTheme.typography.bodySmall) }
                                item { Text(stringResource(Res.string.kmp_security_scope_description), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant) }
                            }
                            DesktopListScrollbar(overviewScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                    }
                    Surface(
                        Modifier.weight(1f).fillMaxHeight(),
                        shape = DesktopExpressive.pane,
                        color = colors.surfaceContainerLow,
                    ) {
                        Box {
                            LazyColumn(state = detailScroll, modifier = Modifier.fillMaxSize().testTag("security_analysis_list"),
                                contentPadding = PaddingValues(22.dp, 20.dp, 32.dp, 22.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                item {
                                    Text(selectedIssue?.let { issueTitle(it) } ?: stringResource(Res.string.desktop_analysis_all), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                                    Text(selectedIssue?.let { issueDescription(it) } ?: stringResource(Res.string.desktop_analysis_live), Modifier.padding(top = 6.dp),
                                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                                    Surface(
                                        modifier = Modifier.padding(top = 12.dp),
                                        shape = CircleShape,
                                        color = colors.surfaceContainerHigh,
                                    ) {
                                        Text(
                                            stringResource(Res.string.security_issue_simple_count_subtitle, findings.size),
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colors.onSurfaceVariant,
                                        )
                                    }
                                }
                                searchField()
                                if (findings.isEmpty()) item {
                                    SecondarySettingsEmpty(
                                        text = stringResource(if (query.isBlank()) Res.string.kmp_security_category_empty else Res.string.no_results),
                                        icon = MonicaIcons.Field.security,
                                        emphasized = true,
                                    )
                                }
                                securityRows(findings, selectedIssue, onOpenEntry)
                            }
                            DesktopListScrollbar(detailScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                        }
                    }
                }
            } else {
            val activeListState = if (selectedIssue == null) overviewScroll else detailScroll
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                state = activeListState,
                modifier = Modifier.widthIn(max = 840.dp).fillMaxSize().testTag("security_analysis_list"),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val issue = selectedIssue
                if (issue == null) {
                    item { SecurityOverviewHeader(report) }
                    item {
                        Card(
                            shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(stringResource(Res.string.security_analysis_scope_title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(stringResource(Res.string.kmp_security_scope, report.totalPasswords), style = MaterialTheme.typography.bodyMedium)
                                Text(stringResource(Res.string.kmp_security_scope_description), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    item {
                        Card(
                            shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(8.dp)) {
                                PasswordSecurityIssue.entries.forEach { type ->
                                    SecurityIssueRow(type, report.findings.count { type in it.issues }) { selectedIssue = type }
                                }
                            }
                        }
                    }
                    item { SecurityRiskDistribution(report) }
                } else {
                    item {
                        Text(issueDescription(issue), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(stringResource(Res.string.security_issue_simple_count_subtitle, findings.size), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
                    }
                    searchField()
                    if (findings.isEmpty()) item {
                        SecondarySettingsEmpty(
                            text = stringResource(if (query.isBlank()) Res.string.kmp_security_category_empty else Res.string.no_results),
                            icon = MonicaIcons.Field.security,
                            emphasized = true,
                        )
                    }
                    securityRows(findings, selectedIssue, onOpenEntry)
                }
            }
            if (desktop) {
                DesktopListScrollbar(activeListState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
            }
            }
        }
    }
}

private fun LazyListScope.securityRows(
    findings: List<PasswordSecurityFinding>,
    issue: PasswordSecurityIssue?,
    onOpenEntry: (String) -> Unit,
) {
    if (issue != PasswordSecurityIssue.REUSED) {
        items(findings, key = { it.entryId }) { SecurityDetailEntryRow(it, onOpenEntry) }
        return
    }
    val groups = findings.groupBy { it.reuseGroup }
    groups.keys.filterNotNull().sorted().forEach { number ->
        val members = groups.getValue(number)
        item {
            Text(
                stringResource(Res.string.security_reuse_group, number, members.size),
                modifier = Modifier.padding(top = 6.dp).testTag("security_reuse_group_$number"),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
            )
        }
        items(members, key = { it.entryId }) { SecurityDetailEntryRow(it, onOpenEntry) }
    }
    items(groups[null].orEmpty(), key = { it.entryId }) { SecurityDetailEntryRow(it, onOpenEntry) }
}

@Composable
private fun SecurityOverviewHeader(report: PasswordSecurityReport) {
    val colors = MaterialTheme.colorScheme
    val desktop = isDesktopUi
    val scoreColor = when { report.score >= 80 -> colors.primary; report.score >= 55 -> colors.tertiary; else -> colors.error }
    val innerContent: @Composable () -> Unit = {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(20.dp)) {
            val stacked = maxWidth < 420.dp || LocalDensity.current.fontScale > 1.2f
            val score: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (report.totalPasswords == 0) "—" else report.score.toString(), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold, color = scoreColor, modifier = Modifier.testTag("security_analysis_score"))
                    Text(stringResource(Res.string.security_score_out_of_100), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }
            val status: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(when {
                        report.totalPasswords == 0 -> Res.string.kmp_security_no_passwords
                        report.score >= 80 -> Res.string.security_score_good
                        report.score >= 55 -> Res.string.security_score_fair
                        else -> Res.string.security_score_needs_attention
                    }), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                    Text(if (report.findings.isEmpty()) stringResource(Res.string.security_no_accounts_need_attention)
                        else stringResource(Res.string.security_accounts_need_attention, report.findings.size),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                }
            }
            if (stacked) Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { score(); status() }
            else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                Box(Modifier.weight(1f)) { score() }; Box(Modifier.weight(1f)) { status() }
            }
        }
    }
    if (desktop) {
        Box(Modifier.fillMaxWidth().desktopHeroContainer(DesktopExpressive.pane)) { innerContent() }
    } else {
        Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant.copy(alpha = .22f))) {
            innerContent()
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SecurityIssueRow(issue: PasswordSecurityIssue, count: Int, selected: Boolean? = null, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val accent = if (count == 0) colors.primary else colors.error
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val motion = desktopMotionEnabled()
    val targetColor = when {
        selected == true -> colors.secondaryContainer
        isDesktopUi && hovered -> colors.surfaceContainerHigh
        else -> Color.Transparent
    }
    val animatedColor by animateColorAsState(
        targetValue = targetColor,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "security_issue_row_bg",
    )
    Surface(
        onClick = onClick,
        color = if (motion) animatedColor else targetColor,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .hoverable(interactionSource)
            .testTag("security_issue_${issue.name}")
            .then(if (selected == null) Modifier else Modifier.semantics { this.selected = selected }),
    ) {
        Row(Modifier.heightIn(min = 72.dp).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(Modifier.size(40.dp), shape = RoundedCornerShape(12.dp), color = accent.copy(alpha = .12f)) {
                Box(contentAlignment = Alignment.Center) { Icon(issueIcon(issue), null, Modifier.size(22.dp), tint = accent) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(issueTitle(issue), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(issueDescription(issue), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            Text(count.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun SecurityRiskDistribution(report: PasswordSecurityReport) {
    Card(
        shape = if (isDesktopUi) DesktopExpressive.pane else RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(stringResource(Res.string.kmp_security_distribution), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            LinearProgressIndicator(progress = { if (report.totalPasswords == 0) 0f else report.findings.size.toFloat() / report.totalPasswords },
                modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.error, trackColor = MaterialTheme.colorScheme.primaryContainer)
            Text(stringResource(Res.string.kmp_security_distribution_counts, report.findings.size, report.totalPasswords - report.findings.size), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SecurityDetailEntryRow(finding: PasswordSecurityFinding, onOpenEntry: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val desktop = isDesktopUi
    val interactionSource = remember { MutableInteractionSource() }
    val hovered by interactionSource.collectIsHoveredAsState()
    val motion = desktopMotionEnabled()
    val targetBg = when {
        desktop && hovered -> colors.surfaceContainerHigh
        desktop -> colors.surfaceContainerLowest
        else -> colors.surfaceContainerLow
    }
    val animatedBg by animateColorAsState(
        targetValue = targetBg,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "security_entry_row_bg",
    )
    Card(
        onClick = { onOpenEntry(finding.entryId) },
        shape = RoundedCornerShape(if (desktop) 18.dp else 20.dp),
        colors = CardDefaults.cardColors(containerColor = if (motion) animatedBg else targetBg),
        modifier = Modifier.fillMaxWidth().hoverable(interactionSource).testTag("security_entry_${finding.entryId}"),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(
                modifier = Modifier.size(38.dp),
                shape = RoundedCornerShape(12.dp),
                color = colors.surfaceContainerHigh,
                contentColor = colors.primary,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(MonicaIcons.Field.key, null, modifier = Modifier.size(19.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(finding.title.ifBlank { stringResource(Res.string.global_fill_unnamed) }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                // Separate labels wrap naturally with large text and long translations.
                finding.issues.forEach { Text(issueTitle(it), style = MaterialTheme.typography.bodySmall, color = colors.error) }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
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
