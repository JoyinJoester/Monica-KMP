package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.FullScreenDialog
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun NoteImageDialog(bitmap: ImageBitmap, onDismiss: () -> Unit) {
    var scale by remember(bitmap) { mutableFloatStateOf(1f) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    val transform = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(.5f, 5f)
        offset += pan
    }
    FullScreenDialog(onDismissRequest = onDismiss, darkBackground = true) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = .95f))
            .clickable { if (scale <= 1.05f) onDismiss() }, contentAlignment = Alignment.Center) {
            Image(bitmap, stringResource(Res.string.migration_notes_view_image),
                Modifier.fillMaxWidth().padding(16.dp).graphicsLayer {
                    scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y
                }.transformable(transform), contentScale = ContentScale.Fit)
            IconButton(onDismiss, Modifier.align(Alignment.TopEnd).padding(16.dp).size(48.dp)
                .background(MaterialTheme.colorScheme.surface.copy(alpha = .8f), RoundedCornerShape(24.dp))) {
                Icon(MonicaIcons.Action.clear, stringResource(Res.string.migration_notes_cancel))
            }
            if (scale > 1.05f) FilledTonalButton(onClick = { scale = 1f; offset = Offset.Zero },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp)) {
                Text(stringResource(Res.string.migration_notes_reset_zoom))
            }
        }
    }
}
