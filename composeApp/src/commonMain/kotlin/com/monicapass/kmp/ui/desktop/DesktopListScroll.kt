package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState

internal fun LazyListState.keyboardPageSize() = (layoutInfo.visibleItemsInfo.size - 1).coerceAtLeast(1)

/** Keep the current viewport stable until the cursor reaches an edge. */
private suspend fun ScrollableState.revealEdge(start: Int, end: Int, size: Int, offset: Int, reduced: Boolean) {
    val distance = when {
        offset < start -> offset - start
        offset + size > end && size < end - start -> offset + size - end
        else -> return
    }.toFloat()
    if (reduced) scrollBy(distance) else animateScrollBy(distance)
}

internal suspend fun LazyListState.revealKeyboardItem(index: Int, reduced: Boolean) {
    val layout = layoutInfo
    if (index !in 0 until layout.totalItemsCount) return
    val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
    if (item != null) revealEdge(layout.viewportStartOffset, layout.viewportEndOffset, item.size, item.offset, reduced)
    else if (reduced) scrollToItem(index) else animateScrollToItem(index)
}

internal suspend fun LazyGridState.revealKeyboardItem(index: Int, reduced: Boolean) {
    val layout = layoutInfo
    if (index !in 0 until layout.totalItemsCount) return
    val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
    if (item != null) revealEdge(layout.viewportStartOffset, layout.viewportEndOffset, item.size.height, item.offset.y, reduced)
    else if (reduced) scrollToItem(index) else animateScrollToItem(index)
}
