package com.monicapass.kmp.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monicapass.kmp.domain.PaletteStyle
import com.monicapass.kmp.domain.PaletteTuning
import com.monicapass.kmp.presentation.VaultColorScheme
import com.monicapass.kmp.ui.components.ExpressiveShapeTokens
import com.monicapass.kmp.ui.ReferenceModalBottomSheet
import com.monicapass.kmp.ui.components.RoundedPolygonShape
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopPointerHand
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import kotlin.math.roundToInt

internal val paletteTuningSaver = Saver<PaletteTuning, String>({ it.encode() }, { PaletteTuning.decode(it) })
private val GroupTop = RoundedCornerShape(24.dp, 24.dp, 5.dp, 5.dp)
private val GroupMiddle = RoundedCornerShape(5.dp)
private val GroupBottom = RoundedCornerShape(5.dp, 5.dp, 24.dp, 24.dp)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PaletteEditor(
    preset: VaultColorScheme,
    base: ColorScheme,
    saved: PaletteTuning,
    draft: PaletteTuning,
    motion: Boolean,
    onDraftChange: (PaletteTuning) -> Unit,
    onSave: (PaletteTuning) -> Unit,
    onClose: () -> Unit,
    editSeeds: (() -> Unit)?,
) {
    var pickerStart by rememberSaveable(preset, stateSaver = paletteTuningSaver) { mutableStateOf(draft) }
    var picker by rememberSaveable(preset) { mutableStateOf(false) }
    val preview = MaterialTheme.colorScheme
    val name = colorSchemeLabel(preset)
    val contrastLabel = stringResource(Res.string.palette_contrast)
    val fill = preview.surfaceContainerHigh
    val sunnyShape = remember { RoundedPolygonShape(ExpressiveShapeTokens.Sunny) }

    ReferenceModalBottomSheet(
        onDismissRequest = onClose,
        modifier = Modifier.testTag("palette_editor"),
        containerColor = preview.surfaceContainerLow,
    ) {
        Column(Modifier.fillMaxWidth().widthIn(max = 600.dp)) {
            Column(
                Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Surface(shape = RoundedCornerShape(26.dp), color = preview.background) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        PaletteGlyph(preview, selected = true, modifier = Modifier.size(58.dp), motion = motion)
                        Column(Modifier.weight(1f)) {
                            Text(
                                stringResource(Res.string.password_card_preview_title),
                                style = MaterialTheme.typography.labelLarge,
                                color = preview.onSurfaceVariant,
                            )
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
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .toggleable(value = draft.invert, role = Role.Switch) { onDraftChange(draft.copy(invert = it)) }
                            .desktopPointerHand()
                            .heightIn(min = 60.dp)
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(Res.string.palette_invert), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Switch(checked = draft.invert, onCheckedChange = null)
                    }
                }
                Surface(
                    onClick = { pickerStart = draft; picker = true },
                    shape = GroupBottom,
                    color = fill,
                    modifier = Modifier.desktopPointerHand(),
                ) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(stringResource(Res.string.primary_color), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Surface(shape = CircleShape, color = draft.primary?.let { Color(it) } ?: base.primary) {
                            Spacer(Modifier.size(26.dp))
                        }
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(18.dp))
                    }
                }
                Spacer(Modifier.height(8.dp))
                Surface(shape = RoundedCornerShape(24.dp), color = fill) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.Contrast, null, Modifier.size(20.dp), tint = preview.primary)
                            Text(contrastLabel, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            val badgeSize = with(LocalDensity.current) { 52.sp.toDp().coerceAtLeast(48.dp) }
                            Surface(
                                modifier = Modifier.size(badgeSize).testTag("palette_contrast_badge"),
                                shape = sunnyShape,
                                color = preview.secondaryContainer,
                                contentColor = preview.onSecondaryContainer,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        if (draft.contrast > 0) "+${draft.contrast}%" else "${draft.contrast}%",
                                        style = MaterialTheme.typography.labelLarge,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        Slider(
                            value = draft.contrast.toFloat(),
                            onValueChange = { onDraftChange(draft.copy(contrast = it.roundToInt())) },
                            valueRange = -100f..100f,
                            modifier = Modifier.fillMaxWidth().desktopPointerHand().semantics { contentDescription = contrastLabel },
                        )
                    }
                }
                if (editSeeds != null) {
                    TextButton(
                        onClick = editSeeds,
                        enabled = draft == saved,
                        modifier = Modifier.desktopPointerHand(draft == saved),
                    ) {
                        Text(stringResource(Res.string.seed_colors))
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Surface(modifier = Modifier.testTag("palette_editor_footer"), color = preview.surfaceContainer) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val resetLabel = stringResource(Res.string.reset_custom_colors)
                    DesktopTooltip(resetLabel) {
                        FilledTonalIconButton(
                            onClick = { onDraftChange(PaletteTuning.Default) },
                            modifier = Modifier.desktopPointerHand().testTag("palette_editor_reset"),
                        ) {
                            Icon(Icons.Filled.RestartAlt, resetLabel)
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        TextButton(onClick = onClose, modifier = Modifier.desktopPointerHand()) {
                            Text(stringResource(Res.string.cancel))
                        }
                        Button(onClick = { onSave(draft) }, modifier = Modifier.desktopPointerHand().testTag("palette_editor_save")) {
                            Text(stringResource(Res.string.save))
                        }
                    }
                }
            }
        }
    }
    if (picker) {
        val initialArgb = (pickerStart.primary ?: base.primary.toArgb()).toLong() and 0xFFFFFFFFL
        ColorPickerDialog(
            initialArgb = initialArgb,
            onColorChanged = { onDraftChange(draft.copy(primary = it.toInt())) },
            onColorSelected = { onDraftChange(draft.copy(primary = it.toInt())); picker = false },
            onCancel = { onDraftChange(pickerStart); picker = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PaletteStyleButtons(selected: PaletteStyle, change: (PaletteStyle) -> Unit) {
    val labels = PaletteStyle.entries.associateWith { style ->
        stringResource(
            when (style) {
                PaletteStyle.ORIGINAL -> Res.string.palette_original
                PaletteStyle.SOFT -> Res.string.palette_soft
                PaletteStyle.VIVID -> Res.string.palette_vivid
                PaletteStyle.MONO -> Res.string.palette_mono
            },
        )
    }
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val textStyle = MaterialTheme.typography.labelLarge
    val labelWidth = remember(labels, measurer, textStyle) {
        labels.values.maxOf { measurer.measure(it, textStyle, softWrap = false).size.width }
    }
    BoxWithConstraints(Modifier.fillMaxWidth().selectableGroup()) {
        val buttonWidth = with(density) { labelWidth.toDp() } + 24.dp
        val columns = if (density.fontScale < 1.3f && maxWidth >= buttonWidth * 4 + 9.dp) 4 else 2
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            PaletteStyle.entries.chunked(columns).forEach { row ->
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    row.forEachIndexed { index, style ->
                        SegmentedButton(
                            selected = style == selected,
                            onClick = { change(style) },
                            shape = SegmentedButtonDefaults.itemShape(index, row.size),
                            modifier = Modifier.desktopPointerHand().testTag("palette_style_${style.name.lowercase()}"),
                        ) {
                            Text(labels.getValue(style), style = textStyle, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}