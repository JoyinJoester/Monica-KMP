package com.monicapass.kmp.ui.desktop

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.VerticalDragHandle
import androidx.compose.material3.VerticalDragHandleDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.monicaFastEffectsSpec
import kotlinx.coroutines.launch
import java.awt.Cursor

actual fun Modifier.desktopResizeCursor(horizontal: Boolean): Modifier = pointerHoverIcon(
    PointerIcon(Cursor.getPredefinedCursor(if (horizontal) Cursor.E_RESIZE_CURSOR else Cursor.N_RESIZE_CURSOR)),
)

actual fun Modifier.desktopPointerHand(enabled: Boolean): Modifier =
    if (enabled) pointerHoverIcon(PointerIcon.Hand) else this

actual fun Modifier.desktopHorizontalWheelScroll(scrollState: ScrollState): Modifier =
    pointerInput(scrollState) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                if (event.type == PointerEventType.Scroll && scrollState.maxValue > 0) {
                    val delta = event.changes.fold(0f) { acc, change ->
                        acc + if (change.scrollDelta.x != 0f) change.scrollDelta.x else change.scrollDelta.y
                    }
                    if (delta != 0f) {
                        val consumed = scrollState.dispatchRawDelta(delta * 56f)
                        if (consumed != 0f) event.changes.forEach { it.consume() }
                    }
                }
            }
        }
    }

actual fun Modifier.desktopHorizontalWheelScroll(listState: LazyListState): Modifier =
    pointerInput(listState) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                if (event.type == PointerEventType.Scroll && (listState.canScrollForward || listState.canScrollBackward)) {
                    val delta = event.changes.fold(0f) { acc, change ->
                        acc + if (change.scrollDelta.x != 0f) change.scrollDelta.x else change.scrollDelta.y
                    }
                    if (delta != 0f) {
                        val consumed = listState.dispatchRawDelta(delta * 56f)
                        if (consumed != 0f) event.changes.forEach { it.consume() }
                    }
                }
            }
        }
    }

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
    unhoverColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
    hoverColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
    shape = CircleShape,
)

@Composable
actual fun DesktopSplitHandle(
    width: Dp,
    availableWidth: Dp,
    onWidthChange: (Dp) -> Unit,
    modifier: Modifier,
    onResetWidth: (() -> Unit)?,
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val currentWidth = rememberUpdatedState(width)
    val currentAvailable = rememberUpdatedState(availableWidth)
    val change = rememberUpdatedState(onWidthChange)
    val reset = rememberUpdatedState(onResetWidth)
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    var dragging by remember { mutableStateOf(false) }
    var lastTapMillis by remember { mutableLongStateOf(-1L) }
    val colors = MaterialTheme.colorScheme
    val trackColor by animateColorAsState(
        targetValue = when {
            dragging -> colors.primary.copy(alpha = 0.45f)
            hovered -> colors.outlineVariant.copy(alpha = 0.85f)
            else -> colors.outlineVariant.copy(alpha = 0.40f)
        },
        animationSpec = monicaFastEffectsSpec(),
        label = "split_track_color",
    )
    val pillColor by animateColorAsState(
        targetValue = when {
            dragging -> colors.primary
            hovered -> colors.primary.copy(alpha = 0.82f)
            else -> colors.outlineVariant.copy(alpha = 0.9f)
        },
        animationSpec = monicaFastEffectsSpec(),
        label = "split_pill_color",
    )
    Box(
        modifier
            .fillMaxHeight()
            .width(10.dp)
            .testTag("desktop_split_handle")
            .hoverable(interactions)
            .pointerHoverIcon(PointerIcon(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR)))
            .pointerInput(density) {
                var activeDrag: DragInteraction.Start? = null
                detectHorizontalDragGestures(
                    onDragStart = {
                        dragging = true
                        val start = DragInteraction.Start()
                        activeDrag = start
                        scope.launch { interactions.emit(start) }
                    },
                    onDragEnd = {
                        dragging = false
                        activeDrag?.let { s -> scope.launch { interactions.emit(DragInteraction.Stop(s)) } }
                        activeDrag = null
                    },
                    onDragCancel = {
                        dragging = false
                        activeDrag?.let { s -> scope.launch { interactions.emit(DragInteraction.Cancel(s)) } }
                        activeDrag = null
                    },
                ) { pointer, delta ->
                    pointer.consume()
                    change.value(desktopSplitWidth(currentWidth.value + with(density) { delta.toDp() }, currentAvailable.value))
                }
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Final)
                        if (event.type == PointerEventType.Release && !dragging && reset.value != null) {
                            val now = event.changes.firstOrNull()?.uptimeMillis ?: System.currentTimeMillis()
                            if (lastTapMillis >= 0L && now - lastTapMillis in 0..420L) {
                                lastTapMillis = -1L
                                reset.value?.invoke()
                            } else {
                                lastTapMillis = now
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxHeight().width(1.dp).background(trackColor))
        VerticalDragHandle(
            sizes = VerticalDragHandleDefaults.sizes(
                size = DpSize(width = 4.dp, height = 40.dp),
                pressedSize = DpSize(width = 6.dp, height = 52.dp),
                draggedSize = DpSize(width = 6.dp, height = 52.dp),
            ),
            colors = VerticalDragHandleDefaults.colors(
                color = pillColor,
                pressedColor = colors.primary,
                draggedColor = colors.primary,
            ),
            interactionSource = interactions,
        )
    }
}
