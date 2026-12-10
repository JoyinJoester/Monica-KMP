package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.RotateLeft
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Same source-coordinate geometry as Android; original image bytes stay encrypted. */
internal fun DrawScope.drawWalletCrop(bitmap: ImageBitmap, region: VaultCardCropGeometry,
    left: Float = 0f, top: Float = 0f, frameWidth: Float = size.width) {
    val factor = frameWidth / region.width.coerceAtLeast(.001f)
    val (rotatedWidth, rotatedHeight) = region.sourceSize(bitmap.width, bitmap.height)
    withTransform({
        translate(left - region.left * factor, top - region.top * factor)
        scale(factor, factor, Offset.Zero)
        if (region.flipHorizontal) { translate(rotatedWidth.toFloat(), 0f); scale(-1f, 1f, Offset.Zero) }
        if (region.flipVertical) { translate(0f, rotatedHeight.toFloat()); scale(1f, -1f, Offset.Zero) }
        when (region.quarterTurns.mod(4)) {
            1 -> { translate(bitmap.height.toFloat(), 0f); rotate(90f, Offset.Zero) }
            2 -> { translate(bitmap.width.toFloat(), bitmap.height.toFloat()); rotate(180f, Offset.Zero) }
            3 -> { translate(0f, bitmap.width.toFloat()); rotate(270f, Offset.Zero) }
        }
    }) { drawImage(bitmap) }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun WalletCardCropDialog(source: ImageBitmap, onDismiss: () -> Unit, onSkip: (() -> Unit)? = null,
    onApply: (VaultCardCropGeometry) -> Unit) {
    var region by remember(source) { mutableStateOf(VaultCardCropGeometry.centered(source.width, source.height)) }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val current by rememberUpdatedState(region)
    val frameWidth = minOf(viewport.width * .9f, viewport.height * .8f * WALLET_CARD_ASPECT_RATIO)
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val colors = MaterialTheme.colorScheme
    Dialog(onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(modifier = Modifier.testTag("photo_crop"), topBar = {
            Column(Modifier.fillMaxWidth()) {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = if (desktop) colors.surfaceContainerLow else colors.surface),
                    title = {
                        Text(
                            stringResource(if (onSkip == null) Res.string.migration_wallet_card_face_crop_title else Res.string.photo_crop_title),
                            style = if (desktop) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                            fontWeight = if (desktop) androidx.compose.ui.text.font.FontWeight.SemiBold else androidx.compose.ui.text.font.FontWeight.Normal,
                        )
                    },
                    navigationIcon = { IconButton(onDismiss) { Icon(MonicaIcons.Action.clear, stringResource(Res.string.migration_wallet_cancel)) } },
                )
                if (desktop) HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
            }
        },
            bottomBar = { Surface(color = colors.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth()) {
                    if (desktop) HorizontalDivider(thickness = 1.dp, color = colors.outlineVariant.copy(alpha = 0.24f))
                    Column(Modifier.fillMaxWidth().padding(horizontal = if (desktop) 24.dp else 12.dp, vertical = if (desktop) 14.dp else 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Column(Modifier.then(if (desktop) Modifier.widthIn(max = 720.dp) else Modifier).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                FilledTonalIconButton(onClick = { region = region.rotated(source.width, source.height, false) }) { Icon(Icons.Default.RotateLeft, stringResource(Res.string.migration_wallet_card_face_rotate_left)) }
                                FilledTonalIconButton(onClick = { region = region.rotated(source.width, source.height, true) }) { Icon(Icons.Default.RotateRight, stringResource(Res.string.migration_wallet_card_face_rotate_right)) }
                                FilledTonalIconToggleButton(region.flipHorizontal, { region = region.flipped(source.width, source.height, true) }) { Icon(Icons.Default.Flip, stringResource(Res.string.migration_wallet_card_face_flip_horizontal)) }
                                FilledTonalIconToggleButton(region.flipVertical, { region = region.flipped(source.width, source.height, false) }) { Icon(Icons.Default.Flip, stringResource(Res.string.migration_wallet_card_face_flip_vertical), Modifier.rotate(90f)) }
                                FilledTonalIconButton(onClick = { region = VaultCardCropGeometry.centered(source.width, source.height) }) { Icon(Icons.Default.RestartAlt, stringResource(Res.string.migration_wallet_card_face_crop_reset)) }
                            }
                            Text(stringResource(Res.string.migration_wallet_card_face_crop_rotation_hint), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            if (desktop) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                                    if (onSkip != null) FilledTonalButton(onClick = onSkip, shapes = ButtonDefaults.shapes(), modifier = Modifier.testTag("photo_crop_skip")) { Text(stringResource(Res.string.photo_crop_skip)) }
                                    Button(onClick = { onApply(region) }, enabled = frameWidth > 0f, shapes = ButtonDefaults.shapes(), modifier = Modifier.heightIn(min = 44.dp).testTag("photo_crop_apply")) { Text(stringResource(if (onSkip == null) Res.string.migration_wallet_card_face_crop_apply else Res.string.photo_crop_continue)) }
                                }
                            } else {
                                if (onSkip != null) FilledTonalButton(onClick = onSkip, modifier = Modifier.fillMaxWidth().testTag("photo_crop_skip")) { Text(stringResource(Res.string.photo_crop_skip)) }
                                Button(onClick = { onApply(region) }, enabled = frameWidth > 0f, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("photo_crop_apply")) { Text(stringResource(if (onSkip == null) Res.string.migration_wallet_card_face_crop_apply else Res.string.photo_crop_continue)) }
                            }
                        }
                    }
                }
            } }) { padding ->
            Canvas(Modifier.fillMaxSize().padding(padding).clipToBounds().onSizeChanged { viewport = it }
                .pointerInput(source, frameWidth) {
                    detectTransformGestures { _, pan, zoom, _ -> if (frameWidth > 0f) {
                        val factor = current.width / frameWidth
                        region = current.transform(source.width, source.height, zoom, pan.x * factor, pan.y * factor)
                    } }
                }) {
                drawRect(Color.Black)
                if (frameWidth > 0f) {
                    val height = frameWidth / WALLET_CARD_ASPECT_RATIO
                    val left = (size.width - frameWidth) / 2
                    val top = (size.height - height) / 2
                    drawWalletCrop(source, region, left, top, frameWidth)
                    val radius = CornerRadius(height * .06f)
                    val mask = Path().apply {
                        fillType = PathFillType.EvenOdd
                        addRect(Rect(Offset.Zero, size))
                        addRoundRect(RoundRect(Rect(left, top, left + frameWidth, top + height), radius))
                    }
                    drawPath(mask, Color.Black.copy(alpha = .65f))
                    drawRoundRect(Color.White, Offset(left, top), Size(frameWidth, height), radius, style = Stroke(2.dp.toPx()))
                }
            }
        }
    }
}
