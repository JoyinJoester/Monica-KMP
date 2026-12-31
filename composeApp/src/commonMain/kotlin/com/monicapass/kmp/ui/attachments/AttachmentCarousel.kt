package com.monicapass.kmp.ui.attachments

import com.monicapass.kmp.ui.desktop.DesktopMenuAction
import com.monicapass.kmp.ui.desktop.DesktopItemContextMenu
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.platform.ATTACHMENT_PREVIEW_MAX_BYTES
import com.monicapass.kmp.platform.prepareAttachmentImagePreview
import kotlinx.coroutines.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** Detail-only entry point. Reads cached local images; opening and saving belong to the scoped host. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AttachmentCarousel(
    attachments: List<VaultAttachment>,
    ownerKey: Any,
    unlocked: Boolean,
    readThumbnail: suspend (VaultAttachment) -> ByteArray?,
    isCurrent: () -> Boolean,
    onOpen: (VaultAttachment) -> Unit,
    modifier: Modifier = Modifier,
    displayNames: Map<String, String> = emptyMap(),
) {
    val activeAttachments = attachments.filterNot(VaultAttachment::isDeleted)
    if (activeAttachments.isEmpty() || !unlocked || !isCurrent()) return
    // A full saved-owner revision/capability is required, including for identical embedded snapshots.
    key(ownerKey, activeAttachments) {
        val state = rememberCarouselState { activeAttachments.size }
        val current = state.currentItem.coerceIn(activeAttachments.indices)
        val selected = activeAttachments[current]
        Column(modifier.fillMaxWidth().testTag("attachment_carousel"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(Res.string.attachments_section_title, activeAttachments.size), Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Surface(
                    shape = androidx.compose.foundation.shape.CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Text("${current + 1} / ${activeAttachments.size}", Modifier.padding(horizontal = 10.dp, vertical = 3.dp).testTag("attachment_carousel_position"),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            HorizontalMultiBrowseCarousel(
                state = state, preferredItemWidth = 260.dp,
                modifier = Modifier.fillMaxWidth().height(216.dp).testTag("attachment_carousel_track"),
                itemSpacing = 8.dp, minSmallItemWidth = 48.dp, maxSmallItemWidth = 72.dp,
            ) { index ->
                val file = activeAttachments[index]
                key(file) {
                    val name = displayNames[file.fileName] ?: file.fileName
                    val thumbnail = rememberAttachmentThumbnail(file, unlocked, isCurrent, readThumbnail)
                    val downloading = file.downloadState == VaultAttachment.DOWNLOAD_DOWNLOADING
                    val failed = file.downloadState == VaultAttachment.DOWNLOAD_FAILED
                    val pending = file.downloadState == VaultAttachment.DOWNLOAD_PENDING
                    val status = when {
                        downloading -> stringResource(Res.string.attachment_state_downloading)
                        failed -> stringResource(Res.string.attachment_state_failed)
                        pending -> stringResource(Res.string.attachment_state_pending)
                        else -> null
                    }
                    // Provider downloads are not implemented by this local saved-item capability.
                    val canOpen = file.source == VaultAttachment.SOURCE_LOCAL && !file.isDeleted && !downloading
                    val clipboard = LocalSensitiveClipboard.current
                    val scope = rememberCoroutineScope()
                    fun open() {
                        if (canOpen && unlocked && isCurrent()) onOpen(file)
                    }
                    val actions = if (!isDesktopUi) emptyList() else listOf(
                        DesktopMenuAction(stringResource(Res.string.attachment_open), MonicaIcons.Field.document,
                            enabled = canOpen, action = ::open),
                        DesktopMenuAction(stringResource(Res.string.copy) + " · " + name, MonicaIcons.Action.copy) {
                            scope.launch { clipboard.copySensitiveIfCurrent(name) { unlocked && isCurrent() } }
                        },
                    )
                    DesktopItemContextMenu(actions) {
                        Box(Modifier.fillMaxSize().maskClip(RoundedCornerShape(28.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .testTag("attachment_tile_${file.id}")
                            .semantics { contentDescription = if (status == null) name else "$name · $status" }
                            .clickable(enabled = canOpen, role = Role.Button, onClick = ::open),
                            contentAlignment = Alignment.Center) {
                            thumbnail?.let { Image(it, null, Modifier.fillMaxSize().testTag("attachment_thumbnail_${file.id}"), contentScale = ContentScale.Crop) }
                            if (thumbnail == null) Icon(when {
                                file.mimeType.startsWith("image/") -> Icons.Default.Image
                                file.mimeType == "application/pdf" -> Icons.Default.PictureAsPdf
                                else -> Icons.Default.Description
                            }, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                            if (downloading || failed || pending) Surface(Modifier.align(Alignment.BottomEnd).padding(16.dp),
                                shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                                    if (downloading) com.monicapass.kmp.ui.components.MonicaLoadingIndicator(Modifier.size(26.dp))
                                    else Icon(if (failed) Icons.Default.Refresh else Icons.Default.CloudDownload, null)
                                }
                            }
                        }
                    }
                }
            }
            // The selected filename stays outside the mask, including at large fonts and narrow widths.
            Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
                Text(displayNames[selected.fileName] ?: selected.fileName, Modifier.testTag("attachment_carousel_name"),
                    style = MaterialTheme.typography.bodyMedium)
                Text(attachmentSecondary(selected), Modifier.testTag("attachment_carousel_secondary"),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun rememberAttachmentThumbnail(file: VaultAttachment, unlocked: Boolean, isCurrent: () -> Boolean,
    read: suspend (VaultAttachment) -> ByteArray?): ImageBitmap? {
    val latestRead by rememberUpdatedState(read)
    val latestCurrent by rememberUpdatedState(isCurrent)
    val latestUnlocked by rememberUpdatedState(unlocked)
    var alive by remember { mutableStateOf(true) }
    var thumbnail by remember { mutableStateOf<ImageBitmap?>(null) }
    DisposableEffect(Unit) { onDispose { alive = false } }
    LaunchedEffect(file) {
        if (file.source != VaultAttachment.SOURCE_LOCAL || file.downloadState != VaultAttachment.DOWNLOAD_DOWNLOADED ||
            file.isDeleted || !file.mimeType.startsWith("image/") || file.sizeBytes !in 1..ATTACHMENT_PREVIEW_MAX_BYTES.toLong()) return@LaunchedEffect
        fun current() = alive && latestUnlocked && latestCurrent()
        var bytes: ByteArray? = null
        try {
            if (!current()) return@LaunchedEffect
            bytes = latestRead(file) ?: return@LaunchedEffect
            currentCoroutineContext().ensureActive()
            if (!current()) return@LaunchedEffect
            val bitmap = prepareAttachmentThumbnail(bytes!!)
            currentCoroutineContext().ensureActive()
            if (current()) thumbnail = bitmap
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { /* Opening the original retains the normal preview/error path. */ }
        finally { bytes?.fill(0) }
    }
    return thumbnail
}

/** Existing bounded first-frame decoder, with only a 768px thumbnail retained by the carousel. */
internal suspend fun prepareAttachmentThumbnail(bytes: ByteArray): ImageBitmap? = withContext(Dispatchers.Default) {
    val source = prepareAttachmentImagePreview(bytes) ?: return@withContext null
    currentCoroutineContext().ensureActive()
    val ratio = minOf(1f, 768f / maxOf(source.width, source.height))
    if (ratio == 1f) return@withContext source
    val size = IntSize((source.width * ratio).roundToInt().coerceAtLeast(1), (source.height * ratio).roundToInt().coerceAtLeast(1))
    ImageBitmap(size.width, size.height).also { bitmap ->
        Canvas(bitmap).drawImageRect(source, IntOffset.Zero, IntSize(source.width, source.height),
            IntOffset.Zero, size, Paint().apply { filterQuality = FilterQuality.Medium })
    }
}

@Composable
private fun attachmentSecondary(file: VaultAttachment): String {
    val source = when (file.source) {
        VaultAttachment.SOURCE_LOCAL -> stringResource(Res.string.attachment_source_local)
        VaultAttachment.SOURCE_BITWARDEN -> stringResource(Res.string.attachment_source_bitwarden)
        VaultAttachment.SOURCE_KEEPASS -> stringResource(Res.string.attachment_source_keepass)
        else -> file.source
    }
    val kb = file.sizeBytes / 1024 + if (file.sizeBytes % 1024 > 0) 1 else 0
    val size = when { file.sizeBytes <= 0 -> ""; kb >= 1024 -> "${kb / 1024} MB"; else -> "$kb KB" }
    return if (size.isBlank()) source else "$source · $size"
}
