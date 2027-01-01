package com.monicapass.kmp.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultColorScheme as Preset
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.isDark
import com.monicapass.kmp.ui.materialMotionEnabled
import com.monicapass.kmp.ui.rememberBasePalette
import com.monicapass.kmp.ui.theme.MonetPalette
import com.monicapass.kmp.ui.theme.tunePalette
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

private val classic = listOf(Preset.DEFAULT, Preset.OCEAN_BLUE, Preset.SUNSET_ORANGE, Preset.FOREST_GREEN,
    Preset.TECH_PURPLE, Preset.BLACK_MAMBA, Preset.GREY_STYLE)
private val catppuccin = listOf(Preset.CATPPUCCIN_LATTE, Preset.CATPPUCCIN_FRAPPE, Preset.CATPPUCCIN_MACCHIATO,
    Preset.CATPPUCCIN_MOCHA)
private val groups = listOf(
    Res.string.palette_classic to classic,
    Res.string.palette_monet to MonetPalette.entries.map { it.preset },
    Res.string.palette_catppuccin to catppuccin,
    Res.string.color_scheme_custom to listOf(Preset.CUSTOM),
)

@Composable
internal fun PaletteGallery(state: VaultAppState, editSeeds: () -> Unit) {
    val active = state.colorScheme
    val dark = state.themeMode.isDark()
    val motion = materialMotionEnabled()
    var editing by rememberSaveable(active) { mutableStateOf(false) }
    val saved = state.tuningFor(active)
    var draft by rememberSaveable(active, stateSaver = paletteTuningSaver) { mutableStateOf(saved) }

    BoxWithConstraints(Modifier.fillMaxWidth().testTag("palette_gallery").selectableGroup()) {
        val columns = if (maxWidth >= 620.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(stringResource(Res.string.palette_hint), style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            groups.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    row.forEach { (heading, presets) ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(stringResource(heading), Modifier.padding(start = 8.dp, bottom = 6.dp),
                                style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                            presets.forEachIndexed { index, preset ->
                                val base = rememberBasePalette(dark, preset, state.customColorSeeds, state.oledPureBlackEnabled)
                                val selected = preset == active
                                val tuning = if (selected && editing) draft else state.tuningFor(preset)
                                val colors = remember(base, tuning) { tunePalette(base, tuning) }
                                PaletteTile(preset, colors, selected, index == 0, index == presets.lastIndex, motion) {
                                    if (selected) {
                                        draft = saved
                                        editing = true
                                    } else {
                                        state.updateColorScheme(preset)
                                    }
                                }
                            }
                            if (Preset.CUSTOM in presets) {
                                TextButton(onClick = editSeeds) { Text(stringResource(Res.string.kmp_ui_seed_colors)) }
                            }
                        }
                    }
                }
            }
        }
    }
    if (editing) {
        val base = rememberBasePalette(dark, active, state.customColorSeeds, state.oledPureBlackEnabled)
        val preview = remember(base, draft) { tunePalette(base, draft) }
        MaterialTheme(colorScheme = preview) {
            PaletteEditor(active, base, saved, draft, onDraftChange = { draft = it },
                onSave = { state.updatePaletteTuning(it); editing = false }, onClose = { editing = false },
                editSeeds = if (active == Preset.CUSTOM) ({ editing = false; editSeeds() }) else null)
        }
    }
}

@Composable
private fun PaletteTile(preset: Preset, colors: ColorScheme, selected: Boolean, first: Boolean = false,
    last: Boolean = false, motion: Boolean = true, click: () -> Unit) {
    val theme = MaterialTheme.colorScheme
    val top = if (first) 24.dp else 5.dp
    val bottom = if (last) 24.dp else 5.dp
    val shape = RoundedCornerShape(top, top, bottom, bottom)
    val fill by animateColorAsState(if (selected) theme.secondaryContainer else theme.surfaceContainer,
        animationSpec = if (motion) tween(180) else snap(), label = "paletteRow")
    Surface(modifier = Modifier.fillMaxWidth().testTag("palette_$preset").clip(shape).selectable(selected, role = Role.RadioButton, onClick = click),
        shape = shape, color = fill, contentColor = if (selected) theme.onSecondaryContainer else theme.onSurface) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            PaletteGlyph(colors, selected, Modifier.size(44.dp), motion)
            Text(colorSchemeLabel(preset), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
            if (selected) {
                Surface(shape = androidx.compose.foundation.shape.CircleShape, color = theme.secondary,
                    contentColor = theme.onSecondary) {
                    Icon(MonicaIcons.Settings.tune, stringResource(Res.string.palette_adjust), Modifier.padding(8.dp).size(18.dp))
                }
            }
        }
    }
}
