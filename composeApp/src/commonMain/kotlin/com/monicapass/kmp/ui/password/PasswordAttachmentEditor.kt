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
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val colors = MaterialTheme.colorScheme
    PasswordDetailSurface(stringResource(Res.string.attachment_section_title), actions = {
        val addLabel = stringResource(Res.string.add)
        com.monicapass.kmp.ui.desktop.DesktopTooltip(addLabel) {
            IconButton(onClick = onAdd, enabled = !adding, modifier = Modifier.testTag("password_attachment_add")) { Icon(MonicaIcons.Action.add, addLabel) }
        }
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
            val rowContent: @Composable () -> Unit = {
                Row(
                    Modifier.fillMaxWidth()
                        .then(if (desktop) Modifier.padding(horizontal = 14.dp, vertical = 10.dp) else Modifier)
                        .testTag("password_attachment_editor_${attachment.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    bitmap?.let { Image(it, attachment.fileName, Modifier.size(if (desktop) 52.dp else 64.dp)) }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(attachment.fileName, style = MaterialTheme.typography.bodyLarge)
                        Text("${attachment.sizeBytes} B", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                    }
                    val delLabel = stringResource(Res.string.delete)
                    com.monicapass.kmp.ui.desktop.DesktopTooltip(delLabel) {
                        IconButton(onClick = { pendingRemoval = attachment }, modifier = Modifier.testTag("password_attachment_delete_${attachment.id}")) {
                            Icon(MonicaIcons.Action.delete, delLabel, tint = colors.error)
                        }
                    }
                }
            }
            if (desktop) {
                Surface(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                    color = colors.surfaceContainer,
                    border = com.monicapass.kmp.ui.desktop.desktopCardBorder(),
                    modifier = Modifier.fillMaxWidth(),
                ) { rowContent() }
            } else {
                rowContent()
            }
        } }
        if (attachments.none { !it.isDeleted }) Text(stringResource(Res.string.migration_password_no_attachments), color = colors.onSurfaceVariant)
    }
    pendingRemoval?.let { attachment -> PasswordDestructiveDialog(
        stringResource(Res.string.delete), stringResource(Res.string.migration_password_attachment_draft_remove),
        stringResource(Res.string.delete), { pendingRemoval = null }, { onRemove(attachment.id); pendingRemoval = null },
    ) }
}
