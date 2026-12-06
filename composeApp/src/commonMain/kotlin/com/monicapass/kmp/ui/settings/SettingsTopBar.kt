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
                Modifier.padding(start = 20.dp, top = 18.dp, bottom = 8.dp),
                style = MaterialTheme.typography.displaySmall,
                color = colors.primary,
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
) {
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val colors = MaterialTheme.colorScheme
    val backLabel = stringResource(Res.string.back)
    Surface(color = if (desktop) colors.surfaceContainerLow else colors.surface, tonalElevation = 0.dp) {
        Column {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (desktop) 64.dp else 88.dp)
                    .padding(horizontal = if (desktop) 16.dp else 12.dp, vertical = if (desktop) 10.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DesktopTooltip(backLabel) {
                    IconButton(onClick = onBack) {
                        Icon(MonicaIcons.Navigation.back, backLabel)
                    }
                }
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.headlineMedium,
                    color = if (desktop) colors.primary else colors.onSurface,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (busy) {
                    Surface(shape = CircleShape, color = colors.surfaceContainerHigh) {
                        CircularProgressIndicator(Modifier.padding(horizontal = 14.dp, vertical = 10.dp).size(22.dp), strokeWidth = 2.dp)
                    }
                }
            }
        }
    }
}
