package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.awt.Cursor

actual fun Modifier.desktopResizeCursor(horizontal: Boolean): Modifier = pointerHoverIcon(
    PointerIcon(Cursor.getPredefinedCursor(if (horizontal) Cursor.E_RESIZE_CURSOR else Cursor.N_RESIZE_CURSOR)),
)

@Composable
actual fun DesktopListScrollbar(state: LazyListState, modifier: Modifier) {
    VerticalScrollbar(rememberScrollbarAdapter(state), modifier.width(10.dp).testTag("desktop_list_scrollbar"), style = materialScrollbarStyle())
}

@Composable
actual fun DesktopGridScrollbar(state: LazyGridState, modifier: Modifier) {
    VerticalScrollbar(rememberScrollbarAdapter(state), modifier.width(10.dp).testTag("desktop_grid_scrollbar"), style = materialScrollbarStyle())
}

@Composable
actual fun DesktopContentScrollbar(state: ScrollState, modifier: Modifier) {
    if (state.maxValue > 0) {
        VerticalScrollbar(rememberScrollbarAdapter(state), modifier.width(10.dp).testTag("desktop_content_scrollbar"), style = materialScrollbarStyle())
    }
}

@Composable
private fun materialScrollbarStyle() = LocalScrollbarStyle.current.copy(
    unhoverColor = MaterialTheme.colorScheme.outline,
    hoverColor = MaterialTheme.colorScheme.primary,
)

@Composable
actual fun DesktopSplitHandle(width: Dp, availableWidth: Dp, onWidthChange: (Dp) -> Unit, modifier: Modifier) {
    val density = LocalDensity.current
    val currentWidth = rememberUpdatedState(width)
    val currentAvailable = rememberUpdatedState(availableWidth)
    val change = rememberUpdatedState(onWidthChange)
    Box(modifier.fillMaxHeight().width(10.dp).testTag("desktop_split_handle")
        .pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR)))
        .pointerInput(density) {
            detectHorizontalDragGestures { pointer, delta ->
                pointer.consume()
                change.value(desktopSplitWidth(currentWidth.value + with(density) { delta.toDp() }, currentAvailable.value))
            }
        }, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxHeight().width(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
    }
}
