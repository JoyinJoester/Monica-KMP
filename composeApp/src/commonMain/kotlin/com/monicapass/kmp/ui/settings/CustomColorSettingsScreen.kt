package com.monicapass.kmp.ui.settings

import com.monicapass.kmp.ui.components.rowAction
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import com.monicapass.kmp.ui.components.MonicaSlider as Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.ui.desktop.desktopCardBorder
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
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
                        TextButton(onClick = { draft = CustomColorSeeds() }) {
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
        Column(
            modifier = Modifier
                .then(if (desktop) Modifier.widthIn(max = 760.dp) else Modifier)
                .fillMaxSize()
                .padding(horizontal = if (desktop) 24.dp else 16.dp)
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Spacer(Modifier.height(4.dp))
            Card(
                shape = if (desktop) DesktopExpressive.pane else RoundedCornerShape(20.dp),
                border = if (desktop) desktopCardBorder() else null,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ),
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(Res.string.kmp_ui_set_the_primary_color_secondary_color_tertiary_color_neutral_color_and_neut),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        stringResource(Res.string.kmp_ui_preview_the_light_or_dark_material_palette_generated_from_each_seed_color),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Text(stringResource(Res.string.kmp_ui_built_in_palettes), style = MaterialTheme.typography.titleMedium)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BUILT_IN_PRESETS.forEach { preset ->
                    Surface(
                        modifier = Modifier.width(136.dp).rowAction { draft = preset.colors },
                        shape = RoundedCornerShape(16.dp),
                        border = if (desktop) desktopCardBorder() else null,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(preset.name, style = MaterialTheme.typography.labelMedium)
                            SeedDots(preset.colors, dotSize = 12)
                        }
                    }
                }
            }

            Text(stringResource(Res.string.kmp_ui_seed_colors), style = MaterialTheme.typography.titleMedium)
            SeedColorCard(stringResource(Res.string.kmp_ui_primary_color), draft.primary) { openPicker(SeedTarget.PRIMARY) }
            SeedColorCard(stringResource(Res.string.kmp_ui_secondary_color), draft.secondary) { openPicker(SeedTarget.SECONDARY) }
            SeedColorCard(stringResource(Res.string.kmp_ui_tertiary_color), draft.tertiary) { openPicker(SeedTarget.TERTIARY) }
            SeedColorCard(stringResource(Res.string.neutral_color), draft.neutral) { openPicker(SeedTarget.NEUTRAL) }
            SeedColorCard(stringResource(Res.string.neutral_variant_color), draft.neutralVariant) { openPicker(SeedTarget.NEUTRAL_VARIANT) }

            Text(stringResource(Res.string.qs_live_preview), style = MaterialTheme.typography.titleMedium)
            Text(
                if (previewDarkTheme) stringResource(Res.string.kmp_ui_currently_preview_in_dark_mode) else stringResource(Res.string.kmp_ui_currently_preview_in_light_mode),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            CustomPalettePreview(previewScheme)

            Button(
                onClick = { state.updateCustomColorSeeds(draft) },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 8.dp, bottom = 20.dp),
            ) {
                Text(stringResource(Res.string.apply_custom_colors))
            }
        }
        if (desktop) {
            DesktopContentScrollbar(
                state = scrollState,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            )
        }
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SeedColorCard(
    label: String,
    argb: Long,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().rowAction(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        border = if (isDesktopUi) desktopCardBorder() else null,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(32.dp).clip(CircleShape).background(Color(argb)))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyLarge)
                Text(
                    formatRgbHex(argb),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            FilledTonalButton(onClick = onClick, shapes = ButtonDefaults.shapes()) {
                Text(stringResource(Res.string.dedup_engine_select_short))
            }
        }
    }
}

@Composable
private fun SeedDots(seeds: CustomColorSeeds, dotSize: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(seeds.primary, seeds.secondary, seeds.tertiary, seeds.neutral, seeds.neutralVariant).forEach { argb ->
            Box(Modifier.size(dotSize.dp).clip(CircleShape).background(Color(argb)))
        }
    }
}

@Composable
private fun CustomPalettePreview(scheme: androidx.compose.material3.ColorScheme) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        tonalElevation = 3.dp,
        color = scheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    scheme.primary,
                    scheme.secondary,
                    scheme.tertiary,
                    scheme.surfaceContainerHighest,
                    scheme.error,
                ).forEach { color ->
                    Box(Modifier.size(18.dp).clip(CircleShape).background(color))
                }
            }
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

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    QUICK_SWATCHES.forEach { swatch ->
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(swatch))
                                .clickable { syncFromArgb(swatch) },
                        )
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
