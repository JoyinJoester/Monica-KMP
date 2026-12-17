package com.monicapass.kmp.ui.attachments

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.ui.components.MonicaLoadingIndicator
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.platform.LocalExternalAttachmentGateway
import kotlinx.coroutines.*
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private sealed interface AttachmentPreview {
    data object Loading : AttachmentPreview
    data object Unsupported : AttachmentPreview
    data class Failed(val limit: String? = null) : AttachmentPreview
    data class Picture(val bitmap: ImageBitmap) : AttachmentPreview
    data class Text(val value: String) : AttachmentPreview
    data class Pdf(val document: AttachmentPdfDocument) : AttachmentPreview
}

/** File bytes come exclusively from the host's saved-item scope; this component never writes a vault. */
@Composable
internal fun AttachmentPreviewDialog(
    file: VaultAttachment,
    ownerKey: String,
    unlocked: Boolean,
    read: suspend () -> ByteArray?,
    isCurrent: () -> Boolean,
    onSave: (suspend () -> Unit)?,
    onDismiss: () -> Unit,
    allowExternal: Boolean = true,
) {
    if (!unlocked || !isCurrent()) return
    key(ownerKey, file) {
        val latestRead by rememberUpdatedState(read)
        val latestCurrent by rememberUpdatedState(isCurrent)
        val latestUnlocked by rememberUpdatedState(unlocked)
        val latestSave by rememberUpdatedState(onSave)
        val latestDismiss by rememberUpdatedState(onDismiss)
        val external = LocalExternalAttachmentGateway.current
        val pdfRenderer = rememberAttachmentPdfRenderer()
        val scope = rememberCoroutineScope()
        var alive by remember { mutableStateOf(true) }
        var preview by remember { mutableStateOf<AttachmentPreview>(AttachmentPreview.Loading) }
        var actionBusy by remember { mutableStateOf(false) }
        var actionFailed by remember { mutableStateOf(false) }
        val current = { alive && latestUnlocked && latestCurrent() }
        DisposableEffect(Unit) { onDispose { alive = false } }

        fun openExternally() {
            if (!allowExternal || actionBusy || !current()) return
            scope.launch {
                actionBusy = true; actionFailed = false
                var bytes: ByteArray? = null
                try {
                    if (!current()) return@launch
                    bytes = latestRead() ?: error("Attachment unavailable")
                    currentCoroutineContext().ensureActive()
                    if (!current()) return@launch
                    require(bytes!!.size <= ATTACHMENT_PREVIEW_MAX_BYTES)
                    if (external.open(file.fileName, file.mimeType, bytes!!, current) && current()) latestDismiss()
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { if (current()) actionFailed = true }
                finally { bytes?.fill(0); actionBusy = false }
            }
        }

        val mime = file.mimeType.substringBefore(';').trim().lowercase()
        LaunchedEffect(ownerKey, file) {
            var bytes: ByteArray? = null
            var document: AttachmentPdfDocument? = null
            try {
                if (!current()) return@LaunchedEffect
                if (!mime.startsWith("image/") && !mime.startsWith("text/") && mime != "application/pdf") {
                    preview = AttachmentPreview.Unsupported
                    openExternally()
                    return@LaunchedEffect
                }
                val limit = if (mime.startsWith("text/")) ATTACHMENT_TEXT_PREVIEW_MAX_BYTES else ATTACHMENT_PREVIEW_MAX_BYTES
                if (file.sizeBytes > limit) {
                    preview = AttachmentPreview.Failed(if (mime.startsWith("text/")) "1 MiB" else "32 MiB")
                    return@LaunchedEffect
                }
                bytes = latestRead() ?: error("Attachment unavailable")
                currentCoroutineContext().ensureActive()
                if (!current()) return@LaunchedEffect
                if (bytes!!.size > limit) {
                    preview = AttachmentPreview.Failed(if (mime.startsWith("text/")) "1 MiB" else "32 MiB")
                    return@LaunchedEffect
                }
                val loaded = when {
                    mime.startsWith("image/") -> AttachmentPreview.Picture(
                        prepareAttachmentImagePreview(bytes!!) ?: error("Invalid image"))
                    mime.startsWith("text/") -> AttachmentPreview.Text(withContext(Dispatchers.Default) {
                        bytes!!.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF")
                    })
                    else -> AttachmentPreview.Pdf(pdfRenderer.open(bytes!!).also { document = it })
                }
                currentCoroutineContext().ensureActive()
                if (!current()) return@LaunchedEffect
                preview = loaded
                // PDFBox retains its input; the byte owner outlives rendering and resource close.
                if (document != null) awaitCancellation()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (current()) preview = AttachmentPreview.Failed() }
            finally {
                try { withContext(NonCancellable) { document?.close() } }
                finally { bytes?.fill(0) }
            }
        }

        // Subscribe before Dialog creates its separate composition and pass the current value across.
        val displayedPreview = preview
        val desktop = isDesktopUi
        val colors = MaterialTheme.colorScheme
        if (desktop) com.monicapass.kmp.ui.TrackDesktopModal()
        Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(
                Modifier
                    .then(if (desktop) Modifier.widthIn(max = 980.dp) else Modifier)
                    .fillMaxWidth(if (desktop) .90f else .95f)
                    .fillMaxHeight(.85f)
                    .then(if (desktop) com.monicapass.kmp.ui.desktop.rememberDesktopEntrance(Unit, modal = true) else Modifier)
                    .testTag("attachment_preview"),
                shape = if (desktop) DesktopExpressive.dialog else MaterialTheme.shapes.extraLarge,
                color = if (desktop) colors.surfaceContainerLowest else colors.surface,
                tonalElevation = if (desktop) 0.dp else 6.dp,
                shadowElevation = if (desktop) 16.dp else 0.dp,
            ) {
                Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = if (desktop) 18.dp else 12.dp, vertical = if (desktop) 12.dp else 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                file.fileName,
                                style = if (desktop) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                                fontWeight = if (desktop) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (desktop && file.mimeType.isNotBlank()) {
                                Text(
                                    file.mimeType,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (onSave != null) IconButton(enabled = !actionBusy, onClick = {
                            if (current()) scope.launch {
                                actionBusy = true; actionFailed = false
                                try { if (current()) latestSave?.invoke() }
                                catch (cancelled: CancellationException) { throw cancelled }
                                catch (_: Exception) { if (current()) actionFailed = true }
                                finally { actionBusy = false }
                            }
                        }, modifier = Modifier.testTag("attachment_preview_save")) {
                            Icon(Icons.Default.Download, stringResource(Res.string.attachment_save_to_device))
                        }
                        if (allowExternal) IconButton(onClick = { openExternally() }, enabled = !actionBusy, modifier = Modifier.testTag("attachment_preview_external")) {
                            Icon(Icons.Default.OpenInNew, stringResource(Res.string.attachment_open))
                        }
                        IconButton(onClick = onDismiss, modifier = Modifier.testTag("attachment_preview_close")) {
                            Icon(Icons.Default.Close, stringResource(Res.string.close))
                        }
                    }
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.24f))
                    if (actionBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (actionFailed) Text(stringResource(Res.string.attachment_error_io), Modifier.padding(12.dp), color = colors.error)
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        when (val value = displayedPreview) {
                            AttachmentPreview.Loading -> MonicaLoadingIndicator()
                            is AttachmentPreview.Picture -> Image(value.bitmap, file.fileName, Modifier.fillMaxSize().padding(if (desktop) 12.dp else 0.dp).testTag("attachment_preview_image"), contentScale = ContentScale.Fit)
                            is AttachmentPreview.Text -> {
                                val textScroll = rememberScrollState()
                                Box(Modifier.fillMaxSize().background(if (desktop) colors.surfaceContainerLow else colors.surfaceVariant)) {
                                    Box(Modifier.fillMaxSize().verticalScroll(textScroll).horizontalScroll(rememberScrollState()).padding(18.dp)) {
                                        Text(value.value, Modifier.testTag("attachment_preview_text"),
                                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = colors.onSurface)
                                    }
                                    if (desktop) DesktopContentScrollbar(textScroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                                }
                            }
                            is AttachmentPreview.Pdf -> PdfPreviewContent(value.document, current)
                            is AttachmentPreview.Failed -> Text(if (value.limit == null) stringResource(Res.string.attachment_error_io)
                                else stringResource(Res.string.attachment_error_too_large, value.limit), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.error)
                            AttachmentPreview.Unsupported -> Column(Modifier.padding(16.dp)) {
                                Text(stringResource(Res.string.attachment_preview_unsupported))
                                if (allowExternal) Text(stringResource(Res.string.attachment_preview_unsupported_hint), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PdfPreviewContent(document: AttachmentPdfDocument, isCurrent: () -> Boolean) {
    val desktop = isDesktopUi
    var page by remember(document) { mutableIntStateOf(0) }
    var bitmap by remember(document, page) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(document, page) { mutableStateOf(false) }
    val current by rememberUpdatedState(isCurrent)
    LaunchedEffect(document, page) {
        try {
            val rendered = document.render(page)
            currentCoroutineContext().ensureActive()
            if (current()) bitmap = rendered
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { if (current()) failed = true }
    }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (failed) Text(stringResource(Res.string.attachment_error_io), color = MaterialTheme.colorScheme.error)
            else bitmap?.let { Image(it, null, Modifier.fillMaxSize().testTag("attachment_preview_pdf_page"), contentScale = ContentScale.Fit) }
                ?: MonicaLoadingIndicator()
        }
        if (document.pageCount > 1) {
            if (desktop) HorizontalDivider(thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.24f))
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                if (desktop) {
                    FilledTonalButton(onClick = { if (page > 0) page-- }, enabled = page > 0, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.previous)) }
                    Surface(shape = androidx.compose.foundation.shape.CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Text("${page + 1} / ${document.pageCount}", Modifier.padding(horizontal = 12.dp, vertical = 4.dp).testTag("attachment_preview_pdf_position"), style = MaterialTheme.typography.labelMedium)
                    }
                    FilledTonalButton(onClick = { if (page + 1 < document.pageCount) page++ }, enabled = page + 1 < document.pageCount, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.next)) }
                } else {
                    TextButton(onClick = { if (page > 0) page-- }, enabled = page > 0) { Text(stringResource(Res.string.previous)) }
                    Text("${page + 1} / ${document.pageCount}", Modifier.testTag("attachment_preview_pdf_position"), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = { if (page + 1 < document.pageCount) page++ }, enabled = page + 1 < document.pageCount) { Text(stringResource(Res.string.next)) }
                }
            }
        }
    }
}
