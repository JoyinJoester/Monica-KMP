package com.monicapass.kmp.ui.settings

import com.monicapass.kmp.ui.components.rowAction
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.monicapass.kmp.ui.components.connectedRowShape
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import com.monicapass.kmp.ui.components.MonicaSlider as Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.isDesktopUi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.generateCustomMaterialColorScheme
import com.monicapass.kmp.ui.icons.MonicaIcons
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private enum class SeedTarget {
    PRIMARY,
    SECONDARY,
    TERTIARY,
    NEUTRAL,
    NEUTRAL_VARIANT,
}

private data class SeedPalettePreset(
    val name: String,
    val colors: CustomColorSeeds,
)

private val BUILT_IN_PRESETS: List<SeedPalettePreset>
    @Composable get() = listOf(
    SeedPalettePreset(stringResource(Res.string.default_color_scheme), CustomColorSeeds()),
    SeedPalettePreset(
        stringResource(Res.string.ocean_blue_scheme),
        CustomColorSeeds(0xFF1565C0L, 0xFF0277BDL, 0xFF26C6DAL, 0xFF4F616EL, 0xFF4A6376L),
    ),
    SeedPalettePreset(
        stringResource(Res.string.sunset_orange_scheme),
        CustomColorSeeds(0xFFE65100L, 0xFFF57C00L, 0xFFFFA726L, 0xFF6B5D57L, 0xFF7A5F4DL),
    ),
    SeedPalettePreset(
        stringResource(Res.string.forest_green_scheme),
        CustomColorSeeds(0xFF1B5E20L, 0xFF2E7D32L, 0xFF388E3CL, 0xFF4E6350L, 0xFF506A56L),
    ),
    SeedPalettePreset(
        stringResource(Res.string.tech_purple_scheme),
        CustomColorSeeds(0xFF4A148CL, 0xFF6A1B9AL, 0xFF8E24AAL, 0xFF5E5870L, 0xFF655A7AL),
    ),
)

private val QUICK_SWATCHES = listOf(
    0xFF6650A4L,
    0xFF1565C0L,
    0xFFE65100L,
    0xFF1B5E20L,
    0xFF4A148CL,
    0xFF552583L,
    0xFFFDB927L,
    0xFF616161L,
    0xFF26C6DAL,
    0xFFFFA726L,
    0xFF388E3CL,
    0xFF8E24AAL,
)

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CustomColorSettingsScreen(
    state: VaultAppState,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var draft by remember(state.customColorSeeds) { mutableStateOf(state.customColorSeeds.normalized()) }
    var pickerTarget by remember { mutableStateOf<SeedTarget?>(null) }
    var pickerInitialArgb by remember { mutableStateOf<Long?>(null) }
    val systemDarkTheme = isSystemInDarkTheme()
    val previewDarkTheme = when (state.themeMode) {
        VaultThemeMode.SYSTEM -> systemDarkTheme
        VaultThemeMode.LIGHT -> false
        VaultThemeMode.DARK -> true
    }
    val previewScheme = remember(draft, previewDarkTheme) {
        generateCustomMaterialColorScheme(previewDarkTheme, draft)
    }

    fun currentSeed(target: SeedTarget): Long = when (target) {
        SeedTarget.PRIMARY -> draft.primary
        SeedTarget.SECONDARY -> draft.secondary
        SeedTarget.TERTIARY -> draft.tertiary
        SeedTarget.NEUTRAL -> draft.neutral
        SeedTarget.NEUTRAL_VARIANT -> draft.neutralVariant
    }

    fun applySeed(target: SeedTarget, argb: Long) {
        draft = when (target) {
            SeedTarget.PRIMARY -> draft.copy(primary = argb)
            SeedTarget.SECONDARY -> draft.copy(secondary = argb)
            SeedTarget.TERTIARY -> draft.copy(tertiary = argb)
            SeedTarget.NEUTRAL -> draft.copy(neutral = argb)
            SeedTarget.NEUTRAL_VARIANT -> draft.copy(neutralVariant = argb)
        }.normalized()
    }

    fun openPicker(target: SeedTarget) {
        pickerTarget = target
        pickerInitialArgb = currentSeed(target)
    }

    val desktop = isDesktopUi
    val bg = MaterialTheme.colorScheme.surface
    val scrollState = rememberScrollState()
    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = bg,
        contentWindowInsets = WindowInsets(0),
        topBar = {
            if (desktop) {
                DesktopSettingsDetailTopBar(
                    title = stringResource(Res.string.custom_color_scheme),
                    busy = false,
                    onBack = onNavigateBack,
                    showBack = true,
                    actions = {
                        TextButton(
                            onClick = { draft = CustomColorSeeds() },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                        ) {
                            Text(stringResource(Res.string.generator_custom_symbols_reset), maxLines = 1, softWrap = false)
                        }
                    },
                )
            } else {
                TopAppBar(
                    colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(containerColor = bg),
                    title = {
                        Text(
                            stringResource(Res.string.custom_color_scheme),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(MonicaIcons.Navigation.back, contentDescription = stringResource(Res.string.developer_settings_back))
                        }
                    },
                    actions = {
                        TextButton(onClick = { draft = CustomColorSeeds() }) {
                            Text(stringResource(Res.string.generator_custom_symbols_reset))
                        }
                    },
                )
            }
        },
    ) { paddingValues ->
        Box(Modifier.fillMaxSize().padding(paddingValues), contentAlignment = Alignment.TopCenter) {
            BoxWithConstraints(
                Modifier.widthIn(max = 940.dp).fillMaxSize()
                    .padding(horizontal = if (desktop) 24.dp else 16.dp),
            ) {
                val split = desktop && maxWidth >= 570.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
                val colors = MaterialTheme.colorScheme
                val seedEditor = @Composable {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(stringResource(Res.string.kmp_ui_seed_colors), Modifier.padding(bottom = 8.dp),
                            style = MaterialTheme.typography.titleSmall, color = colors.primary)
                        SeedTarget.entries.forEach { target ->
                            val label = when (target) {
                                SeedTarget.PRIMARY -> Res.string.kmp_ui_primary_color
                                SeedTarget.SECONDARY -> Res.string.kmp_ui_secondary_color
                                SeedTarget.TERTIARY -> Res.string.kmp_ui_tertiary_color
                                SeedTarget.NEUTRAL -> Res.string.neutral_color
                                SeedTarget.NEUTRAL_VARIANT -> Res.string.neutral_variant_color
                            }
                            SeedColorCard(stringResource(label), currentSeed(target), target) { openPicker(target) }
                        }
                    }
                }
                val preview = @Composable {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(stringResource(Res.string.qs_live_preview), style = MaterialTheme.typography.titleSmall,
                            color = colors.primary)
                        CustomPalettePreview(previewScheme, previewDarkTheme)
                        Button(
                            onClick = { state.updateCustomColorSeeds(draft) },
                            shapes = ButtonDefaults.shapes(),
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) {
                            Icon(MonicaIcons.Action.check, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(Res.string.apply_custom_colors))
                        }
                    }
                }
                Column(
                    Modifier.fillMaxSize().verticalScroll(scrollState).padding(top = 12.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(Res.string.kmp_ui_built_in_palettes), style = MaterialTheme.typography.titleSmall,
                        color = colors.primary)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        BUILT_IN_PRESETS.forEach { preset ->
                            val selected = draft == preset.colors
                            Surface(
                                modifier = Modifier.widthIn(min = 108.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)).weight(1f),
                                shape = RoundedCornerShape(if (selected) 22.dp else 14.dp),
                                color = if (selected) colors.secondaryContainer else colors.surfaceContainerLow,
                                contentColor = if (selected) colors.onSecondaryContainer else colors.onSurface,
                            ) {
                                Column(
                                    Modifier.selectable(selected, role = Role.RadioButton) { draft = preset.colors }
                                        .padding(horizontal = 6.dp, vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    SeedDots(preset.colors, selected)
                                    Text(preset.name, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                                }
                            }
                        }
                    }
                    if (split) {
                        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            Box(Modifier.weight(1f)) { seedEditor() }
                            Box(Modifier.weight(1f)) { preview() }
                        }
                    } else {
                        seedEditor()
                        preview()
                    }
                }
            }
            if (desktop) DesktopContentScrollbar(scrollState, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }

    val target = pickerTarget
    if (target != null) {
        val initialArgb = pickerInitialArgb ?: currentSeed(target)
        ColorPickerDialog(
            initialArgb = initialArgb,
            onColorChanged = { applySeed(target, it) },
            onColorSelected = {
                applySeed(target, it)
                pickerInitialArgb = null
                pickerTarget = null
            },
            onCancel = {
                pickerInitialArgb?.let { applySeed(target, it) }
                pickerInitialArgb = null
                pickerTarget = null
            },
        )
    }
}

@Composable
private fun SeedColorCard(label: String, argb: Long, target: SeedTarget, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = connectedRowShape(first = target == SeedTarget.PRIMARY, last = target == SeedTarget.NEUTRAL_VARIANT),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Row(
            Modifier.rowAction(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(36.dp).clip(CircleShape).background(Color(argb)))
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleSmall)
                Text(formatRgbHex(argb), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(MonicaIcons.Action.edit, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SeedDots(seeds: CustomColorSeeds, selected: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(seeds.primary, seeds.secondary, seeds.tertiary, seeds.neutral, seeds.neutralVariant).forEachIndexed { index, argb ->
            val color = Color(argb)
            Box(Modifier.size(if (index == 0) 18.dp else 12.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
                if (selected && index == 0) {
                    Icon(MonicaIcons.Action.check, null, Modifier.size(14.dp), tint = if (color.luminance() > .18f) Color.Black else Color.White)
                }
            }
        }
    }
}

@Composable
private fun CustomPalettePreview(scheme: androidx.compose.material3.ColorScheme, dark: Boolean) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        tonalElevation = 3.dp,
        color = scheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(if (dark) Res.string.kmp_ui_currently_preview_in_dark_mode else Res.string.kmp_ui_currently_preview_in_light_mode),
                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
            )
            Surface(shape = RoundedCornerShape(18.dp), color = scheme.surfaceContainerHigh) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(scheme.primary))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(Res.string.kmp_ui_vault_item),
                        color = scheme.onSurface,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(shape = RoundedCornerShape(10.dp), color = scheme.primary) {
                        Text(
                            "A",
                            color = scheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
            Surface(shape = RoundedCornerShape(18.dp), color = scheme.surfaceContainerLow) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(stringResource(Res.string.kmp_ui_surface_outline_and_action_colors), color = scheme.onSurface, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(scheme.outlineVariant))
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PreviewLabel(stringResource(Res.string.kmp_ui_primary_action), scheme.primary, scheme.onPrimary, Modifier.weight(1f))
                        PreviewLabel(
                            stringResource(Res.string.kmp_ui_secondary_label),
                            scheme.secondaryContainer,
                            scheme.onSecondaryContainer,
                            Modifier.weight(1f),
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Surface(shape = RoundedCornerShape(12.dp), color = scheme.tertiaryContainer) {
                        Text(
                            stringResource(Res.string.kmp_ui_tertiary_container),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                            color = scheme.onTertiaryContainer,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewLabel(
    text: String,
    background: Color,
    foreground: Color,
    modifier: Modifier,
) {
    Surface(modifier = modifier, shape = RoundedCornerShape(10.dp), color = background) {
        Text(
            text,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            color = foreground,
            style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ColorPickerDialog(
    initialArgb: Long,
    onColorChanged: (Long) -> Unit,
    onColorSelected: (Long) -> Unit,
    onCancel: () -> Unit,
) {
    val initialHsv = remember(initialArgb) { argbToHsv(initialArgb) }
    var hue by remember(initialArgb) { mutableStateOf(initialHsv.hue) }
    var saturation by remember(initialArgb) { mutableStateOf(initialHsv.saturation) }
    var value by remember(initialArgb) { mutableStateOf(initialHsv.value) }
    var hexText by remember(initialArgb) { mutableStateOf(formatRgbHex(initialArgb)) }
    var hexError by remember(initialArgb) { mutableStateOf(false) }

    fun currentArgb(): Long = hsvToArgb(hue, saturation, value)

    fun syncFromArgb(argb: Long) {
        val hsv = argbToHsv(argb)
        hue = hsv.hue
        saturation = hsv.saturation
        value = hsv.value
        hexText = formatRgbHex(argb)
        hexError = false
        onColorChanged(argb)
    }

    fun syncFromSliders() {
        val argb = currentArgb()
        hexText = formatRgbHex(argb)
        hexError = false
        onColorChanged(argb)
    }

    AlertDialog(
        onDismissRequest = onCancel,
        shape = DesktopExpressive.dialog,
        containerColor = if (isDesktopUi) MaterialTheme.colorScheme.surfaceContainerHigh else AlertDialogDefaults.containerColor,
        title = { Text(stringResource(Res.string.select_color)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(currentArgb()),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {}

                Text(stringResource(Res.string.kmp_ui_quick_swatch), style = MaterialTheme.typography.bodyMedium)
                FlowRow(
                    modifier = Modifier.fillMaxWidth().selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    QUICK_SWATCHES.forEach { swatch ->
                        val selected = currentArgb() == swatch
                        Box(
                            Modifier.size(40.dp).clip(CircleShape)
                                .background(if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent)
                                .semantics { contentDescription = formatRgbHex(swatch) }
                                .selectable(selected, role = Role.RadioButton) { syncFromArgb(swatch) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(Modifier.size(32.dp).background(Color(swatch), CircleShape))
                        }
                    }
                }

                Text(stringResource(Res.string.kmp_ui_hexadecimal_color), style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = hexText,
                    onValueChange = { input ->
                        hexText = normalizeHexInput(input)
                        val parsed = parseRgbHexOrNull(hexText)
                        if (parsed != null) {
                            syncFromArgb(parsed)
                        } else {
                            hexError = hexText.length == 7
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                    isError = hexError,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (hexError) {
                    Text(stringResource(Res.string.kmp_ui_please_enter_the_color_in_rrggbb_format), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                Text(stringResource(Res.string.kmp_ui_hue_value, hue.toInt()))
                Slider(
                    value = hue,
                    onValueChange = {
                        hue = it
                        syncFromSliders()
                    },
                    valueRange = 0f..360f,
                )
                Text(stringResource(Res.string.kmp_ui_saturation_value, (saturation * 100).toInt()))
                Slider(
                    value = saturation,
                    onValueChange = {
                        saturation = it
                        syncFromSliders()
                    },
                    valueRange = 0f..1f,
                )
                Text(stringResource(Res.string.kmp_ui_brightness_value, (value * 100).toInt()))
                Slider(
                    value = value,
                    onValueChange = {
                        value = it
                        syncFromSliders()
                    },
                    valueRange = 0f..1f,
                )
            }
        },
        confirmButton = {
            Button(onClick = { onColorSelected(currentArgb()) }, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(Res.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(stringResource(Res.string.attachment_move_dialog_cancel)) }
        },
    )
}
