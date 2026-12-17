package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.monicapass.kmp.ui.components.DesktopPageToolbar
import com.monicapass.kmp.ui.components.DesktopToolbarSearch
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PasswordSecurityIssue
import com.monicapass.kmp.domain.PasswordSecurityReport
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.PlatformBackHandler
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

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
                else selectedIssue?.let { securityIssueTitle(it) } ?: stringResource(Res.string.security_analysis)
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
                    modifier = Modifier.widthIn(max = if (desktopLayout) 220.dp else 148.dp).testTag("security_analysis_window_action"),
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
        SecurityCenterBody(
            report = report,
            selectedIssue = selectedIssue,
            onSelectIssue = { selectedIssue = it },
            query = query,
            onQueryChange = { query = it },
            candidates = candidates,
            findings = findings,
            onOpenEntry = onOpenEntry,
            desktopLayout = desktopLayout,
            overviewScroll = overviewScroll,
            detailScroll = detailScroll,
            modifier = Modifier.padding(padding),
        )
    }
}
