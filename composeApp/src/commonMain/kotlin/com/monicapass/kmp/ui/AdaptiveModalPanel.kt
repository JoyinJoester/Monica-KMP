package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private val LocalModalDepth = staticCompositionLocalOf<MutableIntState?> { null }

@Composable
internal fun ModalWorkspace(content: @Composable (Modifier) -> Unit) {
    if (!isDesktopUi) { content(Modifier); return }
    val depth = remember { mutableIntStateOf(0) }
    CompositionLocalProvider(LocalModalDepth provides depth) {
        content(if (depth.intValue > 0) Modifier.blur(7.dp) else Modifier)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AdaptiveModalPanel(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(),
    shape: Shape = BottomSheetDefaults.ExpandedShape,
    containerColor: Color = BottomSheetDefaults.ContainerColor,
    tonalElevation: Dp = 0.dp,
    dragHandle: @Composable (() -> Unit)? = { BottomSheetDefaults.DragHandle() },
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!isDesktopUi) {
        ModalBottomSheet(onDismissRequest = onDismissRequest, modifier = modifier, sheetState = sheetState,
            shape = shape, containerColor = containerColor, tonalElevation = tonalElevation, dragHandle = dragHandle, content = content)
        return
    }
    val depth = LocalModalDepth.current
    DisposableEffect(depth) {
        if (depth != null) depth.intValue++
        onDispose { if (depth != null) depth.intValue-- }
    }
    Dialog(onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(12.dp).widthIn(max = 520.dp).fillMaxWidth().heightIn(max = 640.dp)
            .then(modifier),
            shape = RoundedCornerShape(14.dp), color = containerColor, tonalElevation = tonalElevation) {
            Column(Modifier.testTag("desktop-modal-panel")) {
                IconButton(onDismissRequest, Modifier.align(Alignment.End).padding(end = 4.dp).size(36.dp).testTag("desktop-modal-close")) {
                    Icon(MonicaIcons.Action.clear, stringResource(Res.string.close), Modifier.size(16.dp))
                }
                Column(Modifier.weight(1f, fill = false), content = content)
            }
        }
    }
}
