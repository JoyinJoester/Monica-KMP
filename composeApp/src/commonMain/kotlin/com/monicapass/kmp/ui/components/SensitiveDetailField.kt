package com.monicapass.kmp.ui.components

import com.monicapass.kmp.ui.components.MonicaDropdownMenu
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopPointerHand
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.monicaFastEffectsSpec
import kotlinx.coroutines.delay
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SensitiveDetailField(label: String, value: String, hidden: Boolean = false, copyValue: String = value,
    modifier: Modifier = Modifier, copyable: Boolean = true) {
    val clipboard = LocalSensitiveClipboard.current
    val scope = rememberCoroutineScope()
    var reveal by remember(label, copyValue) { mutableStateOf(false) }
    var copied by remember(label, copyValue) { mutableStateOf(false) }
    var menu by remember(label, copyValue) { mutableStateOf(false) }
    var large by remember(label, copyValue) { mutableStateOf(false) }
    var barcode by remember(label, copyValue) { mutableStateOf(false) }
    val fieldInteractions = remember { MutableInteractionSource() }
    val fieldHovered by fieldInteractions.collectIsHoveredAsState()
    val hoverBg by animateColorAsState(
        targetValue = if (isDesktopUi && fieldHovered) MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f) else Color.Transparent,
        animationSpec = monicaFastEffectsSpec(),
        label = "detail_field_hover_bg",
    )
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_400)
            copied = false
        }
    }
    val displayed = if (hidden && !reveal) "••••••••" else value
    val copy = {
        scope.launch { clipboard.copySensitive(copyValue) }
        copied = true
    }
    val revealLabel = stringResource(if (reveal) Res.string.migration_wallet_hide else Res.string.migration_wallet_show)
    val copyLabel = stringResource(Res.string.migration_wallet_copy)
    val moreLabel = stringResource(Res.string.field_action_more)
    val effectsSpec = monicaFastEffectsSpec<Float>()
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .hoverable(fieldInteractions)
            .background(hoverBg)
            .padding(horizontal = if (isDesktopUi) 8.dp else 0.dp, vertical = if (isDesktopUi) 4.dp else 0.dp)
            .animateContentSize(),
    ) {
        val separate = maxWidth < 240.dp || LocalDensity.current.fontScale > 1.25f
        val actions: @Composable () -> Unit = {
            FlowRow(horizontalArrangement = Arrangement.End) {
                if (hidden) DesktopTooltip(revealLabel) {
                    IconToggleButton(
                        checked = reveal,
                        onCheckedChange = { reveal = it },
                        modifier = Modifier.size(44.dp).desktopPointerHand(),
                    ) {
                        Icon(
                            if (reveal) MonicaIcons.Action.visibilityOff else MonicaIcons.Action.visibility,
                            revealLabel,
                            Modifier.size(20.dp),
                            tint = if (reveal) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (copyable) DesktopTooltip(if (copied) stringResource(Res.string.generator_copied) else copyLabel) {
                    IconButton(onClick = copy, Modifier.size(44.dp).desktopPointerHand()) {
                        AnimatedContent(
                            targetState = copied,
                            transitionSpec = { fadeIn(effectsSpec) togetherWith fadeOut(effectsSpec) },
                            label = "copy_icon_feedback",
                        ) { done ->
                            Icon(
                                if (done) MonicaIcons.Action.check else MonicaIcons.Action.copy,
                                copyLabel,
                                Modifier.size(20.dp),
                                tint = if (done) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                Box {
                    DesktopTooltip(moreLabel) {
                        IconButton(onClick = { menu = true }, Modifier.size(44.dp).desktopPointerHand()) {
                            Icon(MonicaIcons.Action.more, moreLabel, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    MonicaDropdownMenu(menu, { menu = false }) {
                        if (copyable) MonicaDropdownMenuItem(text = { Column { Text(stringResource(Res.string.migration_wallet_copy)); Text(displayed, style = MaterialTheme.typography.bodySmall) } }, onClick = { copy(); menu = false },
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
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!separate) actions()
            }
            Text(displayed, Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).testTag("sensitive_field_value").desktopPointerHand().clickable { menu = true }.padding(vertical = 6.dp),
                style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                fontFamily = if (hidden && !reveal) FontFamily.Monospace else null,
                maxLines = if (hidden && !reveal) 1 else Int.MAX_VALUE)
            if (separate) Box(Modifier.align(Alignment.End)) { actions() }
        }
    }
    if (large) AlertDialog(modifier = Modifier.testTag("sensitive_field_large"), onDismissRequest = { large = false }, title = { Text(label) },
        text = { SensitiveSelectionContainer { Text(copyValue, Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()).testTag("sensitive_large_text"),
            style = MaterialTheme.typography.displaySmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold), textAlign = TextAlign.Center) } },
        confirmButton = { TextButton(onClick = { large = false }) { Text(stringResource(Res.string.migration_wallet_close)) } },
        dismissButton = { if (copyable) TextButton(onClick = copy) { Text(stringResource(Res.string.migration_wallet_copy)) } })
    if (barcode) SensitiveFieldBarcodePage(label, copyValue) { barcode = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SensitiveFieldBarcodePage(label: String, value: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().testTag("sensitive_field_barcode"), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) { Icon(MonicaIcons.Action.clear, stringResource(Res.string.migration_wallet_close)) }
                    Text(stringResource(Res.string.migration_wallet_field_action_show_barcode), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(22.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(label, Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    SensitiveBarcodePreview(value, label)
                    TextButton(onClick = onDismiss, Modifier.align(Alignment.End)) { Text(stringResource(Res.string.migration_wallet_close)) }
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
                when {
                    bitmap != null -> Image(bitmap, label,
                        (if (format == "QR_CODE") Modifier.widthIn(max = 280.dp).fillMaxWidth().aspectRatio(1f)
                        else Modifier.fillMaxWidth().height(with(LocalDensity.current) { bitmap.height.toDp() }))
                            .testTag("${tagPrefix}_preview_$format"),
                        contentScale = if (format == "CODE_128") ContentScale.Inside else ContentScale.Fit,
                        filterQuality = FilterQuality.None)
                    rendered.loading -> MonicaExpressiveLoader(Modifier.padding(24.dp), contained = true, size = 48.dp)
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
