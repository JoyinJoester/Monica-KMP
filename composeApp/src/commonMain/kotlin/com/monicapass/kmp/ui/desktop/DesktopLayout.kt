package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
expect fun DesktopListScrollbar(state: LazyListState, modifier: Modifier = Modifier)

@Composable
expect fun DesktopGridScrollbar(state: LazyGridState, modifier: Modifier = Modifier)

@Composable
expect fun DesktopContentScrollbar(state: ScrollState, modifier: Modifier = Modifier)

/** Directional mouse feedback for document and preview split dividers. */
expect fun Modifier.desktopResizeCursor(horizontal: Boolean): Modifier

/** Pointer hand affordance for desktop clickable controls; no-op on mobile. */
expect fun Modifier.desktopPointerHand(enabled: Boolean = true): Modifier

/** Maps vertical mouse wheel movement to horizontal scrolling on chip/filter strips. */
expect fun Modifier.desktopHorizontalWheelScroll(scrollState: ScrollState): Modifier
expect fun Modifier.desktopHorizontalWheelScroll(listState: LazyListState): Modifier

/** Desktop pointer resizing, with limits that always leave room for the detail pane. */
fun desktopSplitWidth(requested: Dp, available: Dp): Dp = requested.coerceIn(280.dp, (available - 370.dp).coerceIn(280.dp, 620.dp))

@Composable
expect fun DesktopSplitHandle(
    width: Dp,
    availableWidth: Dp,
    onWidthChange: (Dp) -> Unit,
    modifier: Modifier = Modifier,
    onResetWidth: (() -> Unit)? = null,
)

/** Keep the desktop list usable while a detail is open; compact/mobile navigation stays sequential. */
@Composable
fun DesktopMasterDetail(modifier: Modifier = Modifier, list: @Composable (Modifier) -> Unit,
    detail: (@Composable (Modifier) -> Unit)?, emptyDetail: (@Composable (Modifier) -> Unit)? = null) {
    val currentDetail by rememberUpdatedState(detail)
    val detailContent = remember { movableContentOf { contentModifier: Modifier -> currentDetail?.invoke(contentModifier) } }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val viewportWidth = maxWidth
        var requestedWidth by rememberSaveable { mutableStateOf<Float?>(null) }
        if (isDesktopUi && maxWidth >= 900.dp && (detail != null || emptyDetail != null)) {
            val initialWidth = (viewportWidth * .40f).coerceIn(340.dp, 520.dp)
            val splitWidth = desktopSplitWidth(requestedWidth?.dp ?: initialWidth, viewportWidth)
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.width(splitWidth).fillMaxHeight().testTag("desktop_master_list")) {
                    list(Modifier.fillMaxSize())
                }
                DesktopSplitHandle(splitWidth, viewportWidth, { requestedWidth = it.value }, onResetWidth = { requestedWidth = null })
                Box(Modifier.weight(1f).fillMaxHeight().testTag("desktop_master_detail")) {
                    if (detail != null) detailContent(Modifier.fillMaxSize())
                    else emptyDetail?.invoke(Modifier.fillMaxSize())
                }
            }
        } else if (detail != null) {
            Box(Modifier.fillMaxSize().testTag("desktop_master_detail")) { detailContent(Modifier.fillMaxSize()) }
        } else {
            Box(Modifier.fillMaxSize().testTag("desktop_master_list")) { list(Modifier.fillMaxSize()) }
        }
    }
}
