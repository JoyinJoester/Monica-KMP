package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.desktop_drag_reorder
import org.jetbrains.compose.resources.stringResource

/** A dedicated mouse handle leaves text selection and editor controls independent of dragging. */
@Composable
internal fun DesktopEditorReorderableContent(
    modifier: Modifier = Modifier,
    handleModifier: Modifier? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (isDesktopUi && handleModifier != null) {
        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).then(handleModifier), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.DragHandle, stringResource(Res.string.desktop_drag_reorder),
                    Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Column(Modifier.weight(1f), content = content)
        }
    } else Column(modifier, content = content)
}
