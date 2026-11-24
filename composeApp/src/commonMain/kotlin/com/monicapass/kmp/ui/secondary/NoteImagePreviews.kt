package com.monicapass.kmp.ui.secondary

import androidx.compose.runtime.*
import androidx.compose.ui.graphics.ImageBitmap
import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.platform.prepareNoteImagePreview
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal class NotePhotoPreviews(val bitmaps: Map<String, ImageBitmap>, val failed: Set<String>)

/** Reads through the host's attachment scope, including an embedded parent's draft owner. */
@Composable
internal fun rememberNoteImagePreviews(ownerId: String, attachments: List<VaultAttachment>, unlocked: Boolean,
    read: suspend (String) -> ByteArray?): NotePhotoPreviews {
    val currentRead by rememberUpdatedState(read)
    val currentUnlocked by rememberUpdatedState(unlocked)
    val bitmaps = remember(ownerId, unlocked) { mutableStateMapOf<String, ImageBitmap>() }
    val failures = remember(ownerId, unlocked) { mutableStateMapOf<String, Boolean>() }
    val attachmentKeys = attachments.map { "${it.id}:${it.updatedAtEpochMillis}" }
    LaunchedEffect(ownerId, attachmentKeys, unlocked) {
        if (!unlocked) return@LaunchedEffect
        val ids = attachments.map(VaultAttachment::id).toSet()
        (bitmaps.keys - ids).forEach(bitmaps::remove)
        (failures.keys - ids).forEach(failures::remove)
        attachments.forEach { attachment ->
            if (attachment.id in bitmaps) return@forEach
            try {
                val bytes = currentRead(attachment.id)
                val bitmap = if (bytes == null) null else try {
                    currentCoroutineContext().ensureActive()
                    prepareNoteImagePreview(bytes)
                }
                    finally { bytes.fill(0) }
                currentCoroutineContext().ensureActive()
                if (!currentUnlocked) return@LaunchedEffect
                if (bitmap == null) failures[attachment.id] = true
                else { bitmaps[attachment.id] = bitmap; failures.remove(attachment.id) }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (currentUnlocked) failures[attachment.id] = true }
        }
    }
    // Observe publication here, before Scaffold's deferred content first reads its input.
    return NotePhotoPreviews(bitmaps.toMap(), failures.keys.toSet())
}
