package com.monicapass.kmp.ui.desktop

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.layout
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

/** Desktop pointer resizing, with limits that always leave room for the detail pane. */
fun desktopSplitWidth(requested: Dp, available: Dp): Dp = requested.coerceIn(280.dp, (available - 370.dp).coerceIn(280.dp, 620.dp))

@Composable
fun DesktopSplitHandle(width: Dp, availableWidth: Dp, onWidthChange: (Dp) -> Unit, modifier: Modifier = Modifier) {
    DesktopSplitGrip({ width }, { availableWidth }, onWidthChange, modifier)
}

@Composable
internal expect fun DesktopSplitGrip(width: () -> Dp, availableWidth: () -> Dp, onWidthChange: (Dp) -> Unit, modifier: Modifier = Modifier)

/** The first non-weighted child of a Row sees its full width. Only measurement and
 * pointer input need that exact value; the rest of the page uses breakpoints. */
internal class DesktopPaneWidth(
    private val requested: MutableState<Float?>,
    private val preferred: Dp?,
    private val reserve: Dp,
) {
    private var available = 0.dp

    private fun width(): Dp {
        val target = requested.value?.dp ?: preferred ?: (available * .40f).coerceIn(340.dp, 520.dp)
        return desktopSplitWidth(target, available)
    }

    val modifier = Modifier.layout { child, constraints ->
        available = (constraints.maxWidth.toDp() - reserve).coerceAtLeast(0.dp)
        val pixels = width().roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
        val pane = child.measure(constraints.copy(minWidth = pixels, maxWidth = pixels))
        layout(pane.width, pane.height) { pane.placeRelative(0, 0) }
    }

    @Composable
    fun Handle() {
        DesktopSplitGrip(::width, { available }, { requested.value = it.value })
    }
}

@Composable
internal fun rememberDesktopPaneWidth(preferred: Dp? = null, reserve: Dp = 0.dp): DesktopPaneWidth {
    val requested = rememberSaveable { mutableStateOf<Float?>(null) }
    return remember(preferred, reserve) { DesktopPaneWidth(requested, preferred, reserve) }
}

internal val LocalDesktopDetailOnly = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * Provided by the desktop app shell (`PasswordVaultScreen`) so nested master-detail screens
 * transition atomically with the outer shell navigation chrome instead of showing a split view
 * alongside a bottom bar or double-flipping across the dock-width gap.
 */
internal val LocalDesktopShellExpanded = androidx.compose.runtime.staticCompositionLocalOf<Boolean?> { null }

internal val hasDatabaseSidebar: Boolean
    @Composable get() = isDesktopUi && LocalDesktopShellExpanded.current == true

internal val DESKTOP_SHELL_EXPANDED_WIDTH = 900.dp
internal val DESKTOP_MASTER_DETAIL_MIN_WIDTH = 810.dp

internal fun isDesktopMasterDetailWide(availableWidth: Dp, shellExpanded: Boolean?): Boolean =
    isDesktopUi && availableWidth >= DESKTOP_MASTER_DETAIL_MIN_WIDTH && shellExpanded != false

internal val LocalDesktopSplitList = compositionLocalOf { false }

/** Keep the desktop list usable while a detail is open; compact/mobile navigation stays sequential. */
@Composable
fun DesktopMasterDetail(modifier: Modifier = Modifier, list: @Composable (Modifier) -> Unit,
    detail: (@Composable (Modifier) -> Unit)?, emptyDetail: (@Composable (Modifier) -> Unit)? = null,
    preferredListWidth: Dp? = null,
    listToolbar: (@Composable () -> Unit)? = null) {
    val currentList by rememberUpdatedState(list)
    val currentDetail by rememberUpdatedState(detail)
    val currentEmptyDetail by rememberUpdatedState(emptyDetail)
    val clickSequence = remember { DesktopImmediateClickSequence() }
    // Keep both panes in stable composition slots so crossing the breakpoint neither disposes
    // the list (e.g. Settings overview/search) nor resets a live editor's draft/attachments.
    val listContent = remember { movableContentOf { contentModifier: Modifier -> currentList(contentModifier) } }
    val detailContent = remember { movableContentOf { contentModifier: Modifier -> currentDetail?.invoke(contentModifier) } }
    val detailOnly = LocalDesktopDetailOnly.current
    val shellExpanded = LocalDesktopShellExpanded.current
    val hasDetail = detail != null
    val hasRightPane = hasDetail || emptyDetail != null
    // Each caller owns its saveable width; a note resize does not change a wallet pane.
    val pane = rememberDesktopPaneWidth(preferredListWidth)
    BoxWithConstraints(modifier.fillMaxSize()) {
        val viewportWidth = maxWidth
        val showSplit = !detailOnly && hasRightPane && isDesktopMasterDetailWide(viewportWidth, shellExpanded)
        val showList = showSplit || !hasDetail
        val showDetail = showSplit || hasDetail
        val colors = MaterialTheme.colorScheme
        Column(Modifier.fillMaxSize().background(colors.surface)) {
            if (showList) listToolbar?.invoke()
            Row(Modifier.weight(1f).fillMaxWidth()) {
                if (showList) {
                    val listPaneModifier = if (showSplit) pane.modifier.fillMaxHeight() else Modifier.fillMaxSize()
                    Box(listPaneModifier.background(colors.surface).clipToBounds().testTag("desktop_master_list")) {
                        // In a split view the list stays mounted after selection, so the first
                        // release can open details immediately and the second can still edit.
                        CompositionLocalProvider(
                            LocalDesktopSplitList provides showSplit,
                            LocalDesktopImmediateClickSequence provides clickSequence.takeIf { showSplit },
                        ) {
                            listContent(Modifier.fillMaxSize())
                        }
                    }
                }
                if (showSplit) {
                    pane.Handle()
                }
                if (showDetail) {
                    val detailBg = if (showSplit) colors.surfaceContainerLowest else colors.surface
                    Box(Modifier.weight(1f).fillMaxHeight().background(detailBg).clipToBounds().testTag("desktop_master_detail")) {
                        if (hasDetail) detailContent(Modifier.fillMaxSize())
                        else currentEmptyDetail?.invoke(Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}
