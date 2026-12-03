package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal actual fun AdaptiveModalPanel(
    onDismissRequest: () -> Unit,
    modifier: Modifier,
    sheetState: SheetState,
    shape: Shape,
    containerColor: Color,
    tonalElevation: Dp,
    dragHandle: @Composable (() -> Unit)?,
    content: @Composable ColumnScope.() -> Unit,
) {
    TrackDesktopModal()
    Dialog(onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(12.dp).widthIn(max = 520.dp).fillMaxWidth().heightIn(max = 640.dp)
            .then(modifier).then(com.monicapass.kmp.ui.desktop.rememberDesktopEntrance(Unit, modal = true)),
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
