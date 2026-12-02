package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal actual fun AdaptiveModalPanel(
    onDismissRequest: () -> Unit,
    modifier: Modifier,
    sheetState: SheetState,
    shape: Shape,
    containerColor: Color,
    tonalElevation: Dp,
    dragHandle: @Composable (() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismissRequest, modifier = modifier, sheetState = sheetState,
        shape = shape, containerColor = containerColor, tonalElevation = tonalElevation, dragHandle = dragHandle, content = content)
}
