package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    Surface(color = colors.surface) {
        Column {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(Res.string.settings),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                        }
                    }
                },
                actions = {
                    DesktopTooltip(analysisLabel) {
                        IconButton(onClick = onSecurityAnalysis, enabled = enabled) {
                            Icon(
                                imageVector = MonicaIcons.Settings.shield,
                                contentDescription = analysisLabel,
                                tint = colors.primary,
                            )
                        }
                    }
                },
                windowInsets = WindowInsets(0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.surface,
                    titleContentColor = colors.onSurface,
                ),
            )
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                    .focusRequester(searchFocus),
                enabled = enabled,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium,
                shape = CircleShape,
                leadingIcon = {
                    Icon(
                        imageVector = MonicaIcons.Action.search,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = colors.onSurfaceVariant,
                    )
                },
                placeholder = {
                    Text(
                        text = stringResource(Res.string.settings_search_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                trailingIcon = if (query.isEmpty()) null else ({
                    IconButton(onClick = { onQueryChange(""); searchFocus.requestFocus() }, enabled = enabled) {
                        Icon(MonicaIcons.Action.clear, stringResource(Res.string.settings_search_clear))
                    }
                }),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = colors.surfaceContainerHigh,
                    focusedContainerColor = colors.surfaceContainerHigh,
                    unfocusedBorderColor = Color.Transparent,
                    focusedBorderColor = colors.primary.copy(alpha = 0.7f),
                ),
            )
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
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
    Surface(color = colors.surface) {
        Column {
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
                    if (showBack) {
                        DesktopTooltip(stringResource(Res.string.back)) {
                            IconButton(onClick = onBack) {
                                Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                            }
                        }
                    }
                },
                actions = {
                    actions()
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.padding(horizontal = 12.dp).size(20.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                },
                windowInsets = WindowInsets(0),
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.surface,
                    titleContentColor = colors.onSurface,
                ),
            )
            if (busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else {
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.22f))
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
