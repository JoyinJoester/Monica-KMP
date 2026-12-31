package com.monicapass.kmp.ui.components

import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.vector.ImageVector
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.isDesktopUi
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

internal data class SensitiveFieldTile(
    val icon: ImageVector,
    val prominent: Boolean = false,
    val compactValue: Boolean = false,
)

/** The group reads from start to end in either layout direction. A revealed value stays accented. */
@Composable
private fun FieldAction(
    icon: ImageVector,
    label: String,
    first: Boolean,
    last: Boolean = false,
    active: Boolean = false,
    tile: SensitiveFieldTile? = null,
    onClick: () -> Unit,
) {
    if (tile != null) {
        val colors = MaterialTheme.colorScheme
        val accent = active || (tile.prominent && icon == MonicaIcons.Action.copy)
        DesktopTooltip(label) {
            FilledTonalIconButton(
                onClick = onClick,
                modifier = Modifier.size(if (tile.prominent) 38.dp else 34.dp),
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = when {
                        accent -> colors.primaryContainer
                        tile.prominent -> colors.surfaceContainerHighest
                        else -> colors.surface.copy(alpha = .55f)
                    },
                    contentColor = if (accent) colors.onPrimaryContainer else colors.onSurfaceVariant,
                ),
            ) { Icon(icon, label, Modifier.size(if (tile.prominent) 18.dp else 16.dp)) }
        }
    } else if (isDesktopUi) {
        val tint = if (icon == MonicaIcons.Action.copy) MaterialTheme.colorScheme.primary else null
        DesktopConnectedAction(ActionStripItem(icon, label, onClick, tint = tint), first, last, active, compact = true)
    } else DesktopTooltip(label) {
        IconButton(onClick, Modifier.size(44.dp)) {
            Icon(icon, label, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SensitiveDetailField(label: String, value: String, hidden: Boolean = false, copyValue: String = value,
    modifier: Modifier = Modifier, copyable: Boolean = true, showLabel: Boolean = true, maskedValue: String = "••••••••",
    trailingAction: ActionStripItem? = null, tile: SensitiveFieldTile? = null,
    maxValueLines: Int = if (tile == null) 4 else Int.MAX_VALUE, valueAtCopy: (() -> String)? = null) {
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    val desktop = isDesktopUi
    val colors = MaterialTheme.colorScheme
    val active = com.monicapass.kmp.ui.platform.LocalAppResumed.current && androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    var reveal by remember(label, copyValue, active) { mutableStateOf(false) }
    var menu by remember(label, copyValue) { mutableStateOf(false) }
    var large by remember(label, copyValue) { mutableStateOf(false) }
    var barcode by remember(label, copyValue) { mutableStateOf(false) }
    val hoverSource = remember { MutableInteractionSource() }
    val hovered by hoverSource.collectIsHoveredAsState()
    val displayed = if (hidden && !reveal) maskedValue else value
    val copy: () -> Unit = {
        val text = valueAtCopy?.invoke() ?: copyValue
        if (text.isNotEmpty()) scope.launch { clipboard.copySensitive(text) }
    }
    val rowBg = if (desktop && hovered) colors.surfaceContainerHigh.copy(alpha = 0.55f) else Color.Transparent
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .then(if (desktop && tile == null) Modifier.clip(RoundedCornerShape(12.dp)).background(rowBg).hoverable(hoverSource).padding(horizontal = 6.dp, vertical = 4.dp) else Modifier)
            .monicaContentSizeMotion(),
    ) {
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val separate = maxWidth < 240.dp || fontScale > 1.25f
        val actions: @Composable () -> Unit = {
            val spacing = when { tile != null -> 6.dp; desktop -> 2.dp; else -> 0.dp }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing, Alignment.End)) {
                if (hidden) {
                    val toggleLabel = stringResource(if (reveal) Res.string.migration_wallet_hide else Res.string.migration_wallet_show)
                    FieldAction(if (reveal) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                        toggleLabel, first = true, active = reveal, tile = tile) { reveal = !reveal }
                }
                if (copyable) {
                    FieldAction(MonicaIcons.Action.copy, stringResource(Res.string.migration_wallet_copy),
                        first = !hidden, tile = tile, onClick = copy)
                }
                Box {
                    FieldAction(MonicaIcons.Action.more, stringResource(Res.string.field_action_more),
                        first = !hidden && !copyable, last = trailingAction == null, active = menu, tile = tile) { menu = true }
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
                if (trailingAction != null) {
                    DesktopConnectedAction(trailingAction, first = false, last = true, compact = true)
                }
            }
        }
        val fieldValue: @Composable () -> Unit = {
            Text(displayed, Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).testTag("sensitive_field_value")
                .rowAction { menu = true }.padding(start = when { tile != null -> 0.dp; desktop -> 2.dp; else -> 6.dp }, top = 4.dp, bottom = 4.dp),
                style = when {
                    tile == null -> MaterialTheme.typography.bodyLarge
                    tile.prominent -> MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp, letterSpacing = .6.sp, textDirection = TextDirection.Ltr)
                    tile.compactValue -> MaterialTheme.typography.bodyMedium.copy(fontSize = 15.sp, letterSpacing = 0.sp, textDirection = TextDirection.Ltr)
                    else -> MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, textDirection = TextDirection.Ltr)
                },
                fontWeight = if (tile != null) FontWeight.SemiBold else FontWeight.Medium,
                color = colors.onSurface,
                fontFamily = if (hidden || tile != null) FontFamily.Monospace else null,
                maxLines = when { hidden && !reveal -> 1; desktop -> maxValueLines; else -> Int.MAX_VALUE },
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        if (tile != null) {
            // Icon buttons stay fixed in size. Only the space reserved for the label scales.
            val inline = when {
                !desktop -> tile.prominent && !separate && maxWidth >= 290.dp
                tile.prominent -> maxWidth >= 140.dp + 150.dp * fontScale
                else -> maxWidth >= 116.dp + 100.dp * fontScale
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(tile.icon, null, Modifier.size(16.dp), tint = colors.primary)
                    Text(label, Modifier.weight(1f), color = colors.onSurfaceVariant,
                        style = if (tile.prominent) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium)
                    if (inline) actions()
                }
                fieldValue()
                if (!inline) Box(Modifier.align(Alignment.End)) { actions() }
            }
        } else if (!separate && desktop && maxWidth >= 320.dp) {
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
    val desktop = isDesktopUi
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
