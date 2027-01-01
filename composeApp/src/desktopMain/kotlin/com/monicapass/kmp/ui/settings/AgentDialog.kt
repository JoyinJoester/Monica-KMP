package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.ui.components.monicaContentSizeMotion
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.rememberDesktopEntrance

/** Keep decisions reachable while permission lists and translated descriptions grow. */
@Composable
internal fun AgentDialog(
    tag: String,
    width: Dp,
    onDismissRequest: () -> Unit,
    title: @Composable () -> Unit,
    text: @Composable ColumnScope.() -> Unit,
    dismissButton: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
) {
    Dialog(onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val colors = MaterialTheme.colorScheme
        val scroll = rememberScrollState()
        BoxWithConstraints(Modifier.padding(12.dp).widthIn(max = width).fillMaxWidth()) {
            val scale = LocalDensity.current.fontScale
            val inset = if (maxWidth < 420.dp * scale) 16.dp else 24.dp
            val scrollTitle = maxHeight < 440.dp * scale
            Surface(
                modifier = Modifier.fillMaxWidth().heightIn(max = 820.dp)
                    .then(rememberDesktopEntrance(tag, modal = true)).testTag(tag),
                color = colors.surfaceContainerLow,
                shape = RoundedCornerShape(32.dp),
                border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .38f)),
                shadowElevation = 14.dp,
            ) {
                Column {
                    if (!scrollTitle) Box(Modifier.padding(start = inset, end = inset, top = inset, bottom = 14.dp)) { title() }
                    Box(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(horizontal = inset)
                            .monicaContentSizeMotion(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (scrollTitle) Box(Modifier.padding(top = inset)) { title() }
                            text()
                        }
                        DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).padding(end = 3.dp)
                            .matchParentSize().wrapContentWidth(Alignment.End))
                    }
                    if (scroll.maxValue > 0) HorizontalDivider(color = colors.outlineVariant.copy(alpha = .55f))
                    FlowRow(Modifier.fillMaxWidth().padding(horizontal = inset, vertical = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(4.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                        dismissButton()
                        confirmButton()
                    }
                }
            }
        }
    }
}
