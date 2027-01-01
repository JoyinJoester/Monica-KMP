package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.monicapass.kmp.domain.PaletteStyle
import com.monicapass.kmp.domain.PaletteTuning
import com.monicapass.kmp.presentation.VaultColorScheme as Preset
import com.monicapass.kmp.ui.components.MonicaSlider
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

internal val paletteTuningSaver = Saver<PaletteTuning, String>({ it.encode() }, { PaletteTuning.decode(it) })
private val GroupTop = RoundedCornerShape(24.dp, 24.dp, 5.dp, 5.dp)
private val GroupMiddle = RoundedCornerShape(5.dp)
private val GroupBottom = RoundedCornerShape(5.dp, 5.dp, 24.dp, 24.dp)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun PaletteEditor(
    preset: Preset,
    base: ColorScheme,
    saved: PaletteTuning,
    draft: PaletteTuning,
    onDraftChange: (PaletteTuning) -> Unit,
    onSave: (PaletteTuning) -> Unit,
    onClose: () -> Unit,
    editSeeds: (() -> Unit)?,
) {
    var pickerStart by rememberSaveable(preset, stateSaver = paletteTuningSaver) { mutableStateOf(draft) }
    var picker by rememberSaveable(preset) { mutableStateOf(false) }
    val preview = MaterialTheme.colorScheme
    val name = colorSchemeLabel(preset)
    val contrast = stringResource(Res.string.palette_contrast)
    val fill = MaterialTheme.colorScheme.surfaceContainerHigh
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(12.dp).widthIn(max = 540.dp).fillMaxWidth().testTag("palette_editor"),
            shape = RoundedCornerShape(32.dp), color = preview.surfaceContainerLow) {
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Surface(shape = RoundedCornerShape(26.dp), color = preview.background) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            PaletteGlyph(preview, true, Modifier.size(58.dp))
                            Column(Modifier.weight(1f)) {
                                Text(stringResource(Res.string.qs_live_preview), style = MaterialTheme.typography.labelLarge,
                                    color = preview.onSurfaceVariant)
                                Text(name, style = MaterialTheme.typography.headlineSmall, color = preview.onBackground)
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Surface(color = fill, shape = GroupTop) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(stringResource(Res.string.palette_style), style = MaterialTheme.typography.titleMedium)
                            PaletteStyleButtons(draft.style) { onDraftChange(draft.copy(style = it)) }
                        }
                    }
                    Surface(shape = GroupMiddle, color = fill) {
                        Row(Modifier.fillMaxWidth().testTag("palette_invert").toggleable(draft.invert, role = Role.Switch) { onDraftChange(draft.copy(invert = it)) }
                            .heightIn(min = 60.dp).padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(Res.string.palette_invert), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Switch(checked = draft.invert, onCheckedChange = null)
                        }
                    }
                    Surface(modifier = Modifier.testTag("palette_primary"), onClick = { pickerStart = draft; picker = true }, shape = GroupBottom, color = fill) {
                        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(Res.string.kmp_ui_primary_color), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Surface(shape = CircleShape, color = draft.primary?.let { Color(it) } ?: base.primary) { Spacer(Modifier.size(26.dp)) }
                            Icon(MonicaIcons.Navigation.forward, null, Modifier.size(18.dp))
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Surface(shape = RoundedCornerShape(24.dp), color = fill) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(MonicaIcons.Settings.contrast, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                                Text(contrast, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                                val badgeSize = with(LocalDensity.current) { 52.sp.toDp().coerceAtLeast(48.dp) }
                                Surface(modifier = Modifier.size(badgeSize), shape = MaterialShapes.Sunny.toShape(),
                                    color = MaterialTheme.colorScheme.secondaryContainer) {
                                    Box(contentAlignment = Alignment.Center) { Text(if (draft.contrast > 0) "+${draft.contrast}%" else "${draft.contrast}%",
                                        style = MaterialTheme.typography.labelLarge, maxLines = 1) }
                                }
                            }
                            MonicaSlider(
                                value = draft.contrast.toFloat(),
                                onValueChange = { onDraftChange(draft.copy(contrast = it.roundToInt())) },
                                valueRange = -100f..100f,
                                modifier = Modifier.fillMaxWidth().testTag("palette_contrast").semantics { contentDescription = contrast },
                            )
                        }
                    }
                    if (editSeeds != null) TextButton(onClick = editSeeds, enabled = draft == saved) { Text(stringResource(Res.string.kmp_ui_seed_colors)) }
                    Spacer(Modifier.height(8.dp))
                }
                Surface(modifier = Modifier.testTag("palette_editor_footer"), color = MaterialTheme.colorScheme.surfaceContainer) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalIconButton(modifier = Modifier.testTag("palette_reset"), onClick = { onDraftChange(PaletteTuning.Default) }) {
                            Icon(MonicaIcons.Action.refresh, stringResource(Res.string.reset_custom_colors))
                        }
                        Spacer(Modifier.weight(1f))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                            TextButton(modifier = Modifier.testTag("palette_cancel"), onClick = onClose) { Text(stringResource(Res.string.cancel)) }
                            Button(modifier = Modifier.testTag("palette_save"), onClick = { onSave(draft) }) { Text(stringResource(Res.string.save)) }
                        }
                    }
                }
            }
        }
    }
    if (picker) ColorPickerDialog(
        initialArgb = (pickerStart.primary ?: base.primary.toArgb()).toLong() and 0xFFFFFFFFL,
        onColorChanged = { onDraftChange(draft.copy(primary = it.toInt())) },
        onColorSelected = {
            onDraftChange(draft.copy(primary = it.toInt()))
            picker = false
        },
        onCancel = {
            onDraftChange(pickerStart)
            picker = false
        },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PaletteStyleButtons(selected: PaletteStyle, change: (PaletteStyle) -> Unit) {
    val labels = PaletteStyle.entries.associateWith { style ->
        stringResource(when (style) {
            PaletteStyle.ORIGINAL -> Res.string.palette_original
            PaletteStyle.SOFT -> Res.string.palette_soft
            PaletteStyle.VIVID -> Res.string.palette_vivid
            PaletteStyle.MONO -> Res.string.palette_mono
        })
    }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val textStyle = MaterialTheme.typography.labelLarge
    val labelWidth = remember(labels, measurer, textStyle) {
        labels.values.maxOf { measurer.measure(it, textStyle, softWrap = false).size.width }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val buttonWidth = with(density) { labelWidth.toDp() } + 16.dp
        val columns = if (density.fontScale < 1.3f && maxWidth >= buttonWidth * 4 + 9.dp) 4 else 2
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            PaletteStyle.entries.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    row.forEachIndexed { index, style ->
                        ToggleButton(checked = style == selected, onCheckedChange = { change(style) },
                            modifier = Modifier.weight(1f).testTag("palette_style_$style").heightIn(min = 48.dp).semantics { role = Role.RadioButton },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 5.dp),
                            shapes = when (index) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                row.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            }) {
                            Text(labels.getValue(style), style = textStyle)
                        }
                    }
                }
            }
        }
    }
}
