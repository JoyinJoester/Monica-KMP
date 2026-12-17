package com.monicapass.kmp.ui.components

import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.platform.decodeImageBitmap
import com.monicapass.kmp.platform.renderBarcodePng
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.platform.LocalSensitiveClipboard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** Original DetailField layout, including narrow-column actions and protected values. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SensitiveDetailField(label: String, value: String, hidden: Boolean = false, copyValue: String = value,
    modifier: Modifier = Modifier, copyable: Boolean = true, showLabel: Boolean = true, maskedValue: String = "••••••••") {
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val colors = MaterialTheme.colorScheme
    val active = com.monicapass.kmp.ui.platform.LocalAppResumed.current && androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    var reveal by remember(label, copyValue, active) { mutableStateOf(false) }
    var menu by remember(label, copyValue) { mutableStateOf(false) }
    var large by remember(label, copyValue) { mutableStateOf(false) }
    var barcode by remember(label, copyValue) { mutableStateOf(false) }
    val hoverSource = remember { MutableInteractionSource() }
    val hovered by hoverSource.collectIsHoveredAsState()
    val displayed = if (hidden && !reveal) maskedValue else value
    val copy = { scope.launch { clipboard.copySensitive(copyValue) }; Unit }
    val sizeMotion = if (com.monicapass.kmp.ui.materialMotionEnabled()) Modifier.animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec()) else Modifier
    val rowBg = if (desktop && hovered) colors.surfaceContainerHigh.copy(alpha = 0.55f) else Color.Transparent
    val iconSize = if (desktop) 18.dp else 20.dp
    val buttonSize = if (desktop) 38.dp else 44.dp
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .then(if (desktop) Modifier.clip(RoundedCornerShape(12.dp)).background(rowBg).hoverable(hoverSource).padding(horizontal = 6.dp, vertical = 4.dp) else Modifier)
            .then(sizeMotion),
    ) {
        val separate = maxWidth < 240.dp || LocalDensity.current.fontScale > 1.25f
        val actions: @Composable () -> Unit = {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(if (desktop) 2.dp else 0.dp, Alignment.End)) {
                if (hidden) {
                    val toggleLabel = stringResource(if (reveal) Res.string.migration_wallet_hide else Res.string.migration_wallet_show)
                    com.monicapass.kmp.ui.desktop.DesktopTooltip(toggleLabel) {
                        IconButton(onClick = { reveal = !reveal }, Modifier.size(buttonSize)) {
                            Icon(if (reveal) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                                toggleLabel, Modifier.size(iconSize), tint = colors.onSurfaceVariant)
                        }
                    }
                }
                if (copyable) {
                    val copyLabel = stringResource(Res.string.migration_wallet_copy)
                    com.monicapass.kmp.ui.desktop.DesktopTooltip(copyLabel) {
                        IconButton(onClick = copy, Modifier.size(buttonSize)) {
                            Icon(MonicaIcons.Action.copy, copyLabel, Modifier.size(iconSize), tint = colors.onSurfaceVariant)
                        }
                    }
                }
                Box {
                    val moreLabel = stringResource(Res.string.field_action_more)
                    com.monicapass.kmp.ui.desktop.DesktopTooltip(moreLabel) {
                        IconButton(onClick = { menu = true }, Modifier.size(buttonSize)) {
                            Icon(MonicaIcons.Action.more, moreLabel, Modifier.size(iconSize), tint = colors.onSurfaceVariant)
                        }
                    }
                    MonicaDropdownMenu(menu, { menu = false }) {
                        if (copyable) MonicaDropdownMenuItem(text = { Column { Text(stringResource(Res.string.migration_wallet_copy)); Text(displayed, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) } }, onClick = { copy(); menu = false },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.copy, null) })
                        if (hidden) MonicaDropdownMenuItem(text = { Text(stringResource(if (reveal) Res.string.migration_wallet_hide else Res.string.migration_wallet_show)) }, onClick = { reveal = !reveal; menu = false },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.visibility, null) })
                        MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.field_action_show_large)) }, onClick = { large = true; menu = false },
                            leadingIcon = { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.TextFields, null) })
                        MonicaDropdownMenuItem(text = { Text(stringResource(Res.string.migration_wallet_field_action_show_barcode)) }, onClick = { barcode = true; menu = false },
                            leadingIcon = { androidx.compose.material3.Icon(com.monicapass.kmp.ui.icons.MonicaIcons.Action.scan, null) })
                    }
                }
            }
        }
        val fieldValue: @Composable () -> Unit = {
            Text(displayed, Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).testTag("sensitive_field_value")
                .rowAction { menu = true }.padding(start = if (desktop) 2.dp else 6.dp, top = 4.dp, bottom = 4.dp),
                style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                color = colors.onSurface,
                fontFamily = if (hidden) FontFamily.Monospace else null,
                maxLines = when { hidden && !reveal -> 1; desktop -> 4; else -> Int.MAX_VALUE },
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        if (!separate && desktop && maxWidth >= 320.dp) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (showLabel) {
                        Text(label, Modifier.padding(start = 2.dp), style = MaterialTheme.typography.labelMedium,
                            color = colors.onSurfaceVariant)
                    }
                    fieldValue()
                }
                actions()
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (showLabel || !separate) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (showLabel) Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        else Spacer(Modifier.weight(1f))
                        if (!separate) actions()
                    }
                }
                fieldValue()
                if (separate) Box(Modifier.align(Alignment.End)) { actions() }
            }
        }
    }
    if (large) AlertDialog(
        modifier = Modifier.testTag("sensitive_field_large"),
        shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
        onDismissRequest = { large = false },
        title = { Text(label) },
        text = {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = colors.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                SensitiveSelectionContainer {
                    Text(
                        copyValue,
                        Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()).padding(16.dp).testTag("sensitive_large_text"),
                        style = MaterialTheme.typography.displaySmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        },
        confirmButton = {
            if (desktop) FilledTonalButton(onClick = { large = false }, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.migration_wallet_close)) }
            else TextButton(onClick = { large = false }) { Text(stringResource(Res.string.migration_wallet_close)) }
        },
        dismissButton = {
            if (copyable) {
                TextButton(onClick = copy) { Text(stringResource(Res.string.migration_wallet_copy)) }
            }
        },
    )
    if (barcode) SensitiveFieldBarcodePage(label, copyValue) { barcode = false }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SensitiveFieldBarcodePage(label: String, value: String, onDismiss: () -> Unit) {
    val desktop = com.monicapass.kmp.ui.desktop.isDesktopUi
    val colors = MaterialTheme.colorScheme
    if (desktop) com.monicapass.kmp.ui.TrackDesktopModal()
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        if (desktop) {
            Surface(
                Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth(0.92f)
                    .heightIn(max = 680.dp)
                    .then(com.monicapass.kmp.ui.desktop.rememberDesktopEntrance(Unit, modal = true))
                    .testTag("sensitive_field_barcode"),
                shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
                color = colors.surfaceContainerLow,
                shadowElevation = 16.dp,
            ) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(Res.string.migration_wallet_field_action_show_barcode), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        IconButton(onClick = onDismiss) { Icon(MonicaIcons.Action.clear, stringResource(Res.string.migration_wallet_close)) }
                    }
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(label, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                        SensitiveBarcodePreview(value, label)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        FilledTonalButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { Text(stringResource(Res.string.migration_wallet_close)) }
                    }
                }
            }
        } else {
            Surface(Modifier.fillMaxSize().testTag("sensitive_field_barcode"), color = colors.surface) {
                Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onDismiss) { Icon(MonicaIcons.Action.clear, stringResource(Res.string.migration_wallet_close)) }
                        Text(stringResource(Res.string.migration_wallet_field_action_show_barcode), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(label, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium, color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
                        SensitiveBarcodePreview(value, label)
                        TextButton(onClick = onDismiss, Modifier.align(Alignment.End)) { Text(stringResource(Res.string.migration_wallet_close)) }
                    }
                }
            }
        }
    }
}

private data class SensitiveBarcodeRender(val bitmap: ImageBitmap? = null, val loading: Boolean = false, val tooWide: Boolean = false)

/** Shared inline/full-page code presentation; a linear barcode is never shrunk below its modules. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SensitiveBarcodePreview(value: String, label: String, modifier: Modifier = Modifier, tagPrefix: String = "field_barcode") {
    var format by remember(value) { mutableStateOf("QR_CODE") }
    var availableWidth by remember { mutableStateOf(0) }
    var rendered by remember(value, format, availableWidth) { mutableStateOf(SensitiveBarcodeRender(loading = true)) }
    LaunchedEffect(value, format, availableWidth) {
        if (availableWidth <= 0) return@LaunchedEffect
        rendered = withContext(Dispatchers.Default) {
            runCatching {
                val linear = format == "CODE_128"
                if (linear) require(value.isNotEmpty() && value.length <= 80 && value.all { it.code in 0x20..0x7E })
                val bytes = renderBarcodePng(value, format, if (linear) availableWidth.coerceIn(128, 2048) else 768)
                val image = try { decodeImageBitmap(bytes) } finally { bytes.fill(0) }
                if (linear && image != null && image.width > availableWidth) SensitiveBarcodeRender(tooWide = true)
                else SensitiveBarcodeRender(bitmap = image)
            }.getOrElse { failure -> if (failure is CancellationException) throw failure else SensitiveBarcodeRender() }
        }
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            listOf("QR_CODE", "CODE_128").forEachIndexed { index, option ->
                SegmentedButton(format == option, onClick = { format = option }, modifier = Modifier.testTag("${tagPrefix}_format_$option"), shape = SegmentedButtonDefaults.itemShape(index, 2)) {
                    Text(stringResource(if (option == "QR_CODE") Res.string.migration_wallet_field_barcode_format_qr else Res.string.migration_wallet_field_barcode_format_linear))
                }
            }
        }
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = Color.White) {
            Box(Modifier.padding(20.dp).fillMaxWidth().onSizeChanged { availableWidth = it.width }, contentAlignment = Alignment.Center) {
                val bitmap = rendered.bitmap
                val qrSize = Modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(1f)
                when {
                    bitmap != null -> Image(bitmap, label,
                        (if (format == "QR_CODE") qrSize
                        else Modifier.fillMaxWidth().height(with(LocalDensity.current) { bitmap.height.toDp() }))
                            .testTag("${tagPrefix}_preview_$format"),
                        contentScale = if (format == "CODE_128") ContentScale.Inside else ContentScale.Fit,
                        filterQuality = FilterQuality.None)
                    rendered.loading -> Box(if (format == "QR_CODE") qrSize else Modifier, contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(Modifier.padding(24.dp))
                    }
                    else -> Text(stringResource(when {
                        rendered.tooWide -> Res.string.field_barcode_linear_too_wide
                        format == "CODE_128" -> Res.string.migration_wallet_field_barcode_linear_failed
                        else -> Res.string.migration_wallet_field_action_barcode_failed
                    }), Modifier.testTag("${tagPrefix}_error"), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
