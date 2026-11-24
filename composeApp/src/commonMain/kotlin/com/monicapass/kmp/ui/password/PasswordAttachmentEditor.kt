package com.monicapass.kmp.ui.password

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.platform.decodeImageBitmap
import com.monicapass.kmp.ui.icons.MonicaIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PasswordAttachmentEditor(
    attachments: List<VaultAttachment>, adding: Boolean, onAdd: () -> Unit,
    onRemove: (String) -> Unit, onLoadPreview: suspend (String) -> ByteArray?,
) {
    var pendingRemoval by remember { mutableStateOf<VaultAttachment?>(null) }
    PasswordDetailSurface(stringResource(Res.string.attachment_section_title), actions = {
        IconButton(onClick = onAdd, enabled = !adding, modifier = Modifier.testTag("password_attachment_add")) { Icon(MonicaIcons.Action.add, stringResource(Res.string.add)) }
    }) {
        if (adding) LinearProgressIndicator(Modifier.fillMaxWidth())
        attachments.filterNot(VaultAttachment::isDeleted).forEach { attachment -> key(attachment.id) {
            var bitmap by remember(attachment.id) { mutableStateOf<ImageBitmap?>(null) }
            LaunchedEffect(attachment.id) {
                if (!attachment.mimeType.startsWith("image/")) return@LaunchedEffect
                val bytes = onLoadPreview(attachment.id) ?: return@LaunchedEffect
                try { bitmap = withContext(Dispatchers.Default) { decodeImageBitmap(bytes) } }
                finally { bytes.fill(0) }
            }
            Row(Modifier.fillMaxWidth().testTag("password_attachment_editor_${attachment.id}"), verticalAlignment = Alignment.CenterVertically) {
                bitmap?.let { Image(it, attachment.fileName, Modifier.size(64.dp).padding(end = 12.dp)) }
                Column(Modifier.weight(1f)) {
                    Text(attachment.fileName, style = MaterialTheme.typography.bodyLarge)
                    Text("${attachment.sizeBytes} B", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { pendingRemoval = attachment }, modifier = Modifier.testTag("password_attachment_delete_${attachment.id}")) { Icon(MonicaIcons.Action.delete, stringResource(Res.string.delete)) }
            }
        } }
        if (attachments.none { !it.isDeleted }) Text(stringResource(Res.string.migration_password_no_attachments), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    pendingRemoval?.let { attachment -> PasswordDestructiveDialog(
        stringResource(Res.string.delete), stringResource(Res.string.migration_password_attachment_draft_remove),
        stringResource(Res.string.delete), { pendingRemoval = null }, { onRemove(attachment.id); pendingRemoval = null },
    ) }
}
