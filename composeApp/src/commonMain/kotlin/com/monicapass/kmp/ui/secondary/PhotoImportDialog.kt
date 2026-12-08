package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.MonicaSlider as Slider

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.VaultCardCropGeometry
import com.monicapass.kmp.platform.encodeImportedPhoto
import com.monicapass.kmp.presentation.PhotoImportSelection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

/** Wallet photos crop first; notes enter the same quality confirmation directly. */
@Composable
internal fun PhotoImportDialog(selection: PhotoImportSelection, cropFirst: Boolean,
    onDismiss: () -> Unit, onConfirm: suspend (Int, VaultCardCropGeometry?) -> Boolean) {
    var confirming by remember(selection) { mutableStateOf(!cropFirst) }
    var crop by remember(selection) { mutableStateOf<VaultCardCropGeometry?>(null) }
    var quality by remember(selection) { mutableIntStateOf(80) }
    var estimated by remember(selection, quality, crop) { mutableStateOf<Long?>(null) }
    var busy by remember(selection) { mutableStateOf(false) }
    var failed by remember(selection) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val photo = selection.photo
    if (!confirming) {
        WalletCardCropDialog(photo.preview, onDismiss, onSkip = { crop = null; confirming = true },
            onApply = { crop = it; confirming = true })
        return
    }
    LaunchedEffect(selection, quality, crop) {
        try {
            val bytes = encodeImportedPhoto(photo, quality, crop)
            try { estimated = bytes.size.toLong() } finally { bytes.fill(0) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { failed = true }
    }
    fun dismiss() { if (!busy) { if (cropFirst) confirming = false else onDismiss() } }
    AlertDialog(
        onDismissRequest = ::dismiss,
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        modifier = Modifier.testTag("photo_import_dialog"),
        title = { Text(stringResource(Res.string.photo_import_dialog_title)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = if (com.monicapass.kmp.ui.desktop.isDesktopUi) com.monicapass.kmp.ui.desktop.desktopCardBorder() else null,
                ) {
                    val region = crop
                    if (region == null) Image(photo.preview, stringResource(Res.string.view_image),
                        Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 260.dp), contentScale = ContentScale.Fit)
                    else Canvas(Modifier.fillMaxWidth().aspectRatio(region.width / region.height).clipToBounds()) { drawWalletCrop(photo.preview, region) }
                }
                Text(stringResource(Res.string.photo_import_dialog_original_size, photoSize(photo.originalSizeBytes)))
                estimated?.let { Text(stringResource(Res.string.photo_import_dialog_estimated_size, photoSize(it)), color = MaterialTheme.colorScheme.primary) }
                Text(stringResource(Res.string.photo_import_dialog_quality, quality), modifier = Modifier.testTag("photo_quality_label"))
                Slider(quality.toFloat(), { quality = ((it / 5).roundToInt() * 5).coerceIn(40, 100) },
                    enabled = !busy, valueRange = 40f..100f, steps = 11, modifier = Modifier.testTag("photo_quality"))
                Text(stringResource(Res.string.photo_import_dialog_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (failed) Text(stringResource(Res.string.photo_save_failed), color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("photo_import_error"))
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (!busy) { busy = true; failed = false; scope.launch {
                        try { if (!onConfirm(quality, crop)) failed = true }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { failed = true }
                        finally { busy = false }
                    } }
                },
                enabled = !busy && estimated != null,
                shape = androidx.compose.foundation.shape.CircleShape,
                modifier = Modifier.testTag("photo_import_confirm"),
            ) {
                if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                else Text(stringResource(Res.string.photo_import_dialog_confirm))
            }
        },
        dismissButton = { TextButton(::dismiss, enabled = !busy, modifier = Modifier.testTag("photo_import_cancel")) { Text(stringResource(Res.string.cancel)) } },
    )
}

internal fun photoSize(bytes: Long): String = if (bytes < 1024) "$bytes B" else if (bytes < 1024 * 1024) "${(bytes + 512) / 1024} KB" else "${((bytes * 10 / (1024 * 1024)).toDouble() / 10)} MB"
