package com.monicapass.kmp.ui.desktop

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

actual val isDesktopUi: Boolean = false
internal actual fun Modifier.desktopCommandDispatcher(router: DesktopCommandRouter, enabled: Boolean): Modifier = this
actual fun Modifier.desktopListKeyboardNavigation(
    orderedIds: List<String>, activeId: String?, onActiveChange: (String) -> Unit, onOpen: (String) -> Unit,
    onSelectAll: (() -> Unit)?, onToggleSelection: ((String) -> Unit)?, onRangeSelection: ((String?, String) -> Unit)?,
    onEdit: ((String) -> Unit)?,
    columns: () -> Int, pageSize: () -> Int,
): Modifier = this

@Composable
actual fun DesktopTooltip(text: String, beside: Boolean, content: @Composable () -> Unit) { content() }
