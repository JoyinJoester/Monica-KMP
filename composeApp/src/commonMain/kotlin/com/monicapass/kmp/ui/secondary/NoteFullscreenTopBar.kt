package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.MonicaExpressiveLoader
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Native FullScreenNoteTopBar and EditorModeCapsule geometry, within the app's status inset. */
@Composable
internal fun NoteFullscreenTopBar(previewMode: Boolean, onModeChange: (Boolean) -> Unit,
    canSave: Boolean, isSaving: Boolean, onExit: () -> Unit, onSave: () -> Unit) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().height(64.dp).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
            IconButton(onClick = onExit) { Icon(MonicaIcons.Navigation.back, stringResource(Res.string.migration_notes_legacy_ui_fullscreen_exit)) }
        }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Surface(Modifier.widthIn(max = 220.dp), shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = .7f), tonalElevation = 1.dp) {
                Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(false, true).forEach { preview ->
                        val selected = previewMode == preview
                        TextButton(onClick = { onModeChange(preview) }, shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.textButtonColors(containerColor = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)) {
                            Text(stringResource(if (preview) Res.string.migration_notes_note_mode_preview else Res.string.migration_notes_edit))
                        }
                    }
                }
            }
        }
        Surface(shape = RoundedCornerShape(18.dp), tonalElevation = 2.dp,
            color = if (canSave && !isSaving) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer) {
            IconButton(onClick = onSave, enabled = canSave && !isSaving) {
                if (isSaving) MonicaExpressiveLoader(size = 18.dp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else Icon(MonicaIcons.Action.check, stringResource(Res.string.migration_notes_save),
                    tint = if (canSave) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
