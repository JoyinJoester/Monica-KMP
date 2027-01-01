package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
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
    unhoverColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f),
    hoverColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
    thickness = 7.dp,
)

@Composable
internal actual fun DesktopSplitGrip(width: () -> Dp, availableWidth: () -> Dp, onWidthChange: (Dp) -> Unit, modifier: Modifier) {
    val density = LocalDensity.current
    val currentWidth = rememberUpdatedState(width)
    val currentAvailable = rememberUpdatedState(availableWidth)
    val change = rememberUpdatedState(onWidthChange)
    val interactions = remember { MutableInteractionSource() }
    val hover by interactions.collectIsHoveredAsState()
    var dragging by remember { mutableStateOf(false) }
    val highlight = desktopFeedback(if (dragging || hover) 1f else 0f)
    val colors = MaterialTheme.colorScheme
    Box(modifier.fillMaxHeight().width(10.dp).testTag("desktop_split_handle")
        .hoverable(interactions)
        .pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR)))
        .pointerInput(density) {
            // Several mouse events can arrive before Compose applies the next layout.
            var dragWidth = 0.dp
            detectHorizontalDragGestures(
                onDragStart = {
                    dragWidth = currentWidth.value()
                    dragging = true
                },
                onDragEnd = { dragging = false },
                onDragCancel = { dragging = false },
            ) { pointer, delta ->
                pointer.consume()
                dragWidth = desktopSplitWidth(dragWidth + with(density) { delta.toDp() }, currentAvailable.value())
                change.value(dragWidth)
            }
        }, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().drawBehind {
            val amount = highlight.value
            val lineWidth = (1f + amount * 2f).dp.toPx()
            val restingColor = colors.outlineVariant.copy(alpha = 0.34f)
            drawRect(
                lerp(restingColor, colors.primary, amount),
                Offset((size.width - lineWidth) / 2f, 0f),
                Size(lineWidth, size.height),
            )
            if (amount > 0.02f) {
                val pillWidth = 4.dp.toPx()
                val pillHeight = (36.dp.toPx() * amount).coerceAtMost(size.height)
                drawRoundRect(
                    color = colors.primary.copy(alpha = amount),
                    topLeft = Offset((size.width - pillWidth) / 2f, (size.height - pillHeight) / 2f),
                    size = Size(pillWidth, pillHeight),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(pillWidth / 2f),
                )
            }
        })
    }
}
