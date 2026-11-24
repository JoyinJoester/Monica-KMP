package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopListScrollbar
import com.monicapass.kmp.ui.desktop.isDesktopUi

/** Android's dialog body, constrained by the dialog's available space, with a desktop scrollbar. */
@Composable
internal fun SteamDialogBody(
    modifier: Modifier = Modifier,
    maxHeight: Dp = 520.dp,
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(12.dp),
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    Box(modifier.fillMaxWidth().heightIn(max = maxHeight)) {
        Column(Modifier.fillMaxWidth().verticalScroll(scroll)
            .padding(end = if (isDesktopUi) 14.dp else 0.dp),
            verticalArrangement = verticalArrangement, horizontalAlignment = horizontalAlignment, content = content)
        Box(Modifier.matchParentSize()) {
            DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

@Composable
internal fun SteamDialogList(modifier: Modifier = Modifier, content: LazyListScope.() -> Unit) {
    val scroll = rememberLazyListState()
    Box(modifier.fillMaxWidth().heightIn(max = 360.dp)) {
        LazyColumn(Modifier.fillMaxWidth().padding(end = if (isDesktopUi) 14.dp else 0.dp),
            state = scroll, verticalArrangement = Arrangement.spacedBy(2.dp), content = content)
        Box(Modifier.matchParentSize()) {
            DesktopListScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

internal fun steamSelectionShape(index: Int, size: Int) = RoundedCornerShape(
    topStart = if (index == 0) 24.dp else 4.dp, topEnd = if (index == 0) 24.dp else 4.dp,
    bottomStart = if (index == size - 1) 24.dp else 4.dp, bottomEnd = if (index == size - 1) 24.dp else 4.dp,
)
