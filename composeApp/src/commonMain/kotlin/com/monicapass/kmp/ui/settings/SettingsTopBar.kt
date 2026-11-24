package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun SettingsTopBar(
    title: String,
    isOverview: Boolean,
    busy: Boolean,
    onBack: () -> Unit,
    onSecurityAnalysis: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 0.dp) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 88.dp).padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!isOverview) {
                IconButton(onClick = onBack) {
                    Icon(MonicaIcons.Navigation.back, stringResource(Res.string.back))
                }
            }
            Text(
                text = title,
                modifier = Modifier.weight(1f).padding(start = if (isOverview) 12.dp else 0.dp),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
            )
            if (isOverview || busy) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (isOverview) {
                            IconButton(onClick = onSecurityAnalysis) {
                                Icon(MonicaIcons.Field.security, stringResource(Res.string.security_analysis))
                            }
                        }
                        if (busy) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
                    }
                }
            }
        }
    }
}
