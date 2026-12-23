package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.isDesktopUi

internal val LocalModalDepth = staticCompositionLocalOf<MutableIntState?> { null }

@Composable
internal fun ModalWorkspace(content: @Composable (Modifier) -> Unit) {
    if (!isDesktopUi) { content(Modifier); return }
    val depth = remember { mutableIntStateOf(0) }
    CompositionLocalProvider(LocalModalDepth provides depth) {
        content(if (depth.intValue > 0) Modifier.blur(8.dp) else Modifier)
    }
}

/** Register modal ownership separately from platform presentation so nested dialogs restore blur correctly. */
@Composable
internal fun TrackDesktopModal() {
    val depth = LocalModalDepth.current
    DisposableEffect(depth) {
        if (depth != null) depth.intValue++
        onDispose { if (depth != null) depth.intValue-- }
    }
}

/** Android sheet options are accepted here; only the Android implementation renders a sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal expect fun AdaptiveModalPanel(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    shape: Shape = BottomSheetDefaults.ExpandedShape,
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    tonalElevation: Dp = 0.dp,
    dragHandle: @Composable (() -> Unit)? = { BottomSheetDefaults.DragHandle() },
    content: @Composable ColumnScope.() -> Unit,
)
