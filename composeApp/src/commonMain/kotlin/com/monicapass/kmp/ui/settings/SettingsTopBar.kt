package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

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
            Text(
                stringResource(Res.string.settings),
                Modifier.padding(start = 20.dp, top = 16.dp, bottom = 6.dp),
                style = MaterialTheme.typography.headlineMedium,
                color = colors.onSurface,
                fontWeight = FontWeight.Bold,
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.weight(1f).focusRequester(searchFocus),
                    enabled = enabled,
                    singleLine = true,
                    shape = CircleShape,
                    leadingIcon = { Icon(MonicaIcons.Action.search, null) },
                    placeholder = { Text(stringResource(Res.string.settings_search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingIcon = if (query.isEmpty()) null else ({
                        IconButton(onClick = { onQueryChange(""); searchFocus.requestFocus() }, enabled = enabled) {
                            Icon(MonicaIcons.Action.clear, stringResource(Res.string.settings_search_clear))
                        }
                    }),
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = colors.surfaceContainerHigh,
                        focusedContainerColor = colors.surfaceContainerHigh,
                        unfocusedBorderColor = Color.Transparent,
                        focusedBorderColor = colors.primary,
                    ),
                )
                DesktopTooltip(analysisLabel) {
                    FilledTonalIconButton(onClick = onSecurityAnalysis, enabled = enabled, modifier = Modifier.size(48.dp)) {
                        Icon(MonicaIcons.Field.security, analysisLabel)
                    }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun SettingsTopBar(
    title: String,
    busy: Boolean,
    onBack: () -> Unit,
    showBack: Boolean = true,
) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            if (showBack) IconButton(onClick = onBack) {
                Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
            }
        },
        actions = {
            if (busy) CircularProgressIndicator(Modifier.padding(16.dp).size(22.dp), strokeWidth = 2.dp)
        },
        windowInsets = WindowInsets(0),
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = if (com.monicapass.kmp.ui.desktop.isDesktopUi) MaterialTheme.colorScheme.surfaceContainerLowest else MaterialTheme.colorScheme.surface,
        ),
    )
}
