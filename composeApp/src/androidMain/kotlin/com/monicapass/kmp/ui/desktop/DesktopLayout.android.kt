package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp

actual fun Modifier.desktopResizeCursor(horizontal: Boolean): Modifier = this
actual fun Modifier.desktopPointerHand(enabled: Boolean): Modifier = this
actual fun Modifier.desktopHorizontalWheelScroll(scrollState: ScrollState): Modifier = this
actual fun Modifier.desktopHorizontalWheelScroll(listState: LazyListState): Modifier = this

@Composable actual fun DesktopListScrollbar(state: LazyListState, modifier: Modifier) = Unit
@Composable actual fun DesktopGridScrollbar(state: LazyGridState, modifier: Modifier) = Unit
@Composable actual fun DesktopContentScrollbar(state: ScrollState, modifier: Modifier) = Unit

@Composable
actual fun DesktopSplitHandle(width: Dp, availableWidth: Dp, onWidthChange: (Dp) -> Unit, modifier: Modifier, onResetWidth: (() -> Unit)?) {
    VerticalDivider(modifier)
}
