package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import com.monicapass.kmp.ui.components.DesktopToolbarSearch
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.components.DesktopPageToolbar
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DesktopSettingsOverviewBar(
    query: String,
    onQueryChange: (String) -> Unit,
    searchFocus: FocusRequester,
    enabled: Boolean,
    busy: Boolean,
    onBack: (() -> Unit)?,
    onSecurityAnalysis: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val analysisLabel = stringResource(Res.string.security_analysis)
    Column {
        DesktopPageToolbar(
            tag = "settings-overview-toolbar",
            leading = { _, _ ->
                if (onBack != null) IconButton(onClick = onBack, modifier = Modifier.size(38.dp)) {
                    Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                }
                Text(stringResource(Res.string.settings), style = MaterialTheme.typography.titleMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            },
            search = { wide ->
                DesktopToolbarSearch(query, onQueryChange, stringResource(Res.string.settings_search_hint), wide,
                    focusRequester = searchFocus, enabled = enabled, registerShortcut = false,
                    searchTag = "settings-overview-search", clearLabel = stringResource(Res.string.settings_search_clear))
            },
            actions = { _, _ ->
                DesktopTooltip(analysisLabel) {
                    IconButton(onClick = onSecurityAnalysis, enabled = enabled, modifier = Modifier.size(38.dp)) {
                        Icon(MonicaIcons.Settings.shield, analysisLabel, tint = colors.primary)
                    }
                }
            },
        )
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DesktopSettingsDetailTopBar(
    title: String,
    busy: Boolean,
    onBack: () -> Unit,
    showBack: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainerLowest) {
        Column {
            TopAppBar(
                title = {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    if (showBack) {
                        DesktopTooltip(stringResource(Res.string.back)) {
                            IconButton(onClick = onBack) {
                                Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                            }
                        }
                    }
                },
                actions = actions,
                windowInsets = WindowInsets(0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.surfaceContainerLowest,
                    titleContentColor = colors.onSurface,
                ),
            )
            if (busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsTopBar(
    title: String,
    busy: Boolean,
    onBack: () -> Unit,
    showBack: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        navigationIcon = {
            if (showBack) IconButton(onClick = onBack) {
                Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
            }
        },
        actions = {
            actions()
            if (busy) CircularProgressIndicator(Modifier.padding(16.dp).size(22.dp), strokeWidth = 2.dp)
        },
        windowInsets = WindowInsets(0),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = if (com.monicapass.kmp.ui.desktop.isDesktopUi) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.surface,
        ),
    )
}
