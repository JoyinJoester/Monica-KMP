package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.isDesktopUi

/** Keep source operations distinct from item creation and details without hiding recovery actions. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NativeWorkspaceTools(title: String, content: @Composable () -> Unit) {
    if (!isDesktopUi) { FlowRow { content() }; return }
    Surface(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { content() }
        }
    }
}
