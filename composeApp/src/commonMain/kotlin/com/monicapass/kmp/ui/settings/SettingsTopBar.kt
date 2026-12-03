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
import com.monicapass.kmp.ui.components.MonicaExpressiveLoader
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopPointerHand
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
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    val backLabel = stringResource(Res.string.back)
                    DesktopTooltip(backLabel) {
                        IconButton(onClick = onBack, modifier = Modifier.desktopPointerHand()) {
                            Icon(MonicaIcons.Navigation.back, backLabel)
                        }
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
                    FilledTonalIconButton(onClick = onSecurityAnalysis, enabled = enabled, modifier = Modifier.size(48.dp).desktopPointerHand(enabled)) {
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
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 88.dp).padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val backLabel = stringResource(Res.string.back)
            DesktopTooltip(backLabel) {
                IconButton(onClick = onBack, modifier = Modifier.desktopPointerHand()) {
                    Icon(MonicaIcons.Navigation.back, backLabel)
                }
            }
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            if (busy) {
                MonicaExpressiveLoader(contained = true, size = 40.dp)
            }
        }
    }
}
