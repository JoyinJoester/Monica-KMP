package com.monicapass.kmp.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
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
    val colors = MaterialTheme.colorScheme
    val closeLabel = stringResource(Res.string.close)
    Dialog(onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false, animateTransition = false)) {
        Surface(
            modifier = Modifier
                .padding(16.dp)
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .then(modifier)
                .then(com.monicapass.kmp.ui.desktop.rememberDesktopEntrance(Unit, modal = true)),
            shape = RoundedCornerShape(28.dp),
            color = containerColor,
            tonalElevation = tonalElevation,
            shadowElevation = 16.dp,
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.34f)),
        ) {
            Column(Modifier.testTag("desktop-modal-panel")) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp, end = 10.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DesktopTooltip(closeLabel) {
                        Surface(
                            shape = CircleShape,
                            color = colors.surfaceContainerHighest.copy(alpha = 0.65f),
                        ) {
                            IconButton(
                                onClick = onDismissRequest,
                                modifier = Modifier.size(32.dp).testTag("desktop-modal-close"),
                            ) {
                                Icon(
                                    MonicaIcons.Action.clear,
                                    closeLabel,
                                    Modifier.size(16.dp),
                                    tint = colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                Column(Modifier.weight(1f, fill = false), content = content)
            }
        }
    }
}
