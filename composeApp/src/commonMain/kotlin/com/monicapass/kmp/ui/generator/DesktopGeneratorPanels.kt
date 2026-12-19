package com.monicapass.kmp.ui.generator

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.DesktopSplitHandle
import com.monicapass.kmp.ui.desktop.LocalDesktopShellExpanded
import com.monicapass.kmp.ui.desktop.desktopSplitWidth
import com.monicapass.kmp.ui.desktop.isDesktopMasterDetailWide

/** Measuring the same two trees preserves controls and focus without moving between lazy compositions. */
@Composable
internal fun DesktopGeneratorPanels(modifier: Modifier = Modifier,
    options: @Composable () -> Unit, result: @Composable () -> Unit) {
    val shellExpanded = LocalDesktopShellExpanded.current
    var requestedWidth by rememberSaveable { mutableStateOf<Float?>(null) }
    BoxWithConstraints(modifier.fillMaxSize()) {
        val available = maxWidth
        val wide = isDesktopMasterDetailWide(available, shellExpanded)
        val split = desktopSplitWidth(requestedWidth?.dp ?: (available * .46f).coerceIn(360.dp, 540.dp), available)
        val colors = MaterialTheme.colorScheme
        Layout(modifier = Modifier.fillMaxSize(), content = {
            Box(Modifier.background(colors.surface).clipToBounds().testTag("desktop_master_list")) { options() }
            Box(Modifier.background(if (wide) colors.surfaceContainerLowest else colors.surface).clipToBounds().testTag("desktop_master_detail")) { result() }
            if (wide) DesktopSplitHandle(split, available, { requestedWidth = it.value })
        }) { children, constraints ->
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            if (wide) {
                val listWidth = split.roundToPx()
                val handleWidth = 10.dp.roundToPx()
                val list = children[0].measure(Constraints.fixed(listWidth, height))
                val detail = children[1].measure(Constraints.fixed((width - listWidth - handleWidth).coerceAtLeast(0), height))
                val handle = children[2].measure(Constraints.fixed(handleWidth, height))
                layout(width, height) {
                    list.placeRelative(0, 0); handle.placeRelative(listWidth, 0); detail.placeRelative(listWidth + handleWidth, 0)
                }
            } else {
                val resultHeight = (400.dp * fontScale.coerceAtLeast(1f)).roundToPx().coerceAtMost((height * 0.56f).toInt())
                val list = children[0].measure(Constraints.fixed(width, (height - resultHeight).coerceAtLeast(0)))
                val detail = children[1].measure(Constraints.fixed(width, resultHeight))
                layout(width, height) { detail.placeRelative(0, 0); list.placeRelative(0, resultHeight) }
            }
        }
    }
}
