package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun PhotoSourceDialog(cameraAvailable: Boolean, onDismiss: () -> Unit,
    onGallery: () -> Unit, onCamera: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        modifier = Modifier.testTag("photo_source_dialog"),
        icon = { Icon(MonicaIcons.Action.image, null) },
        title = { Text(stringResource(Res.string.section_photos)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(Res.string.note_image_source_title))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                FlowRow(Modifier.fillMaxWidth(), maxItemsInEachRow = if (maxWidth < 280.dp || LocalDensity.current.fontScale > 1.3f) 1 else 2,
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onGallery, Modifier.weight(1f).testTag("photo_source_gallery"), shape = androidx.compose.foundation.shape.CircleShape) {
                        Icon(MonicaIcons.Action.image, null); Spacer(Modifier.width(8.dp)); Text(stringResource(Res.string.gallery))
                    }
                    if (cameraAvailable) OutlinedButton(onCamera, Modifier.weight(1f).testTag("photo_source_camera"), shape = androidx.compose.foundation.shape.CircleShape) {
                        Icon(Icons.Default.PhotoCamera, null); Spacer(Modifier.width(8.dp)); Text(stringResource(Res.string.camera))
                    }
                }
            }
        } },
        confirmButton = {},
        dismissButton = { TextButton(onDismiss) { Text(stringResource(Res.string.cancel)) } },
    )
}
