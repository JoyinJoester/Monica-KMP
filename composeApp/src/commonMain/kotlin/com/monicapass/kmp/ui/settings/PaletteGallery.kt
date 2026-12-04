package com.monicapass.kmp.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.PaletteTuning
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultColorScheme
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.desktopPointerHand
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.platformDynamicColorScheme
import com.monicapass.kmp.ui.theme.MonetPalette
import com.monicapass.kmp.ui.theme.PalettePreviewTheme
import com.monicapass.kmp.ui.theme.baseMonicaPalette
import com.monicapass.kmp.ui.theme.tunePalette
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val classicPresets = listOf(
    VaultColorScheme.DEFAULT,
    VaultColorScheme.OCEAN_BLUE,
    VaultColorScheme.SUNSET_ORANGE,
    VaultColorScheme.FOREST_GREEN,
    VaultColorScheme.TECH_PURPLE,
    VaultColorScheme.BLACK_MAMBA,
    VaultColorScheme.GREY_STYLE,
)
private val monetPresets = MonetPalette.entries.map { it.preset }
private val catppuccinPresets = listOf(
    VaultColorScheme.CATPPUCCIN_LATTE,
    VaultColorScheme.CATPPUCCIN_FRAPPE,
    VaultColorScheme.CATPPUCCIN_MACCHIATO,
    VaultColorScheme.CATPPUCCIN_MOCHA,
)

@Composable
internal fun PaletteGalleryContent(
    state: VaultAppState,
    onEditCustomSeeds: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (state.themeMode) {
        VaultThemeMode.SYSTEM -> systemDark
        VaultThemeMode.LIGHT -> false
        VaultThemeMode.DARK -> true
    }
    val groups: List<Pair<StringResource, List<VaultColorScheme>>> = remember {
        listOf(
            Res.string.palette_classic to classicPresets,
            Res.string.palette_monet to monetPresets,
            Res.string.palette_catppuccin to catppuccinPresets,
            Res.string.color_scheme_custom to listOf(VaultColorScheme.CUSTOM),
        )
    }
    val active = state.colorScheme
    var edit by rememberSaveable { mutableStateOf<VaultColorScheme?>(null) }
    var draft by rememberSaveable(active, stateSaver = paletteTuningSaver) {
        mutableStateOf(state.paletteAdjustments[active] ?: PaletteTuning.Default)
    }
    var pendingSave by remember(active) { mutableStateOf<PaletteTuning?>(null) }
    val saved = state.paletteAdjustments[active] ?: PaletteTuning.Default
    LaunchedEffect(saved, pendingSave) { if (pendingSave == saved) pendingSave = null }
    val displayedTuning = if (edit == active) draft else pendingSave ?: saved
    val platformDynamic = platformDynamicColorScheme(dark)
    val activeBase = remember(active, dark, state.oledPureBlackEnabled, state.customColorSeeds, platformDynamic) {
        baseMonicaPalette(dark, active, state.customColorSeeds, state.oledPureBlackEnabled, platformDynamic)
    }
    val displayedColors = remember(activeBase, displayedTuning) { tunePalette(activeBase, displayedTuning) }
    val motion = !state.reduceAnimations

    PalettePreviewTheme(displayedColors, motion) {
        Column(
            modifier = modifier.fillMaxWidth().testTag("palette_gallery"),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                stringResource(Res.string.palette_hint),
                modifier = Modifier.padding(bottom = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            groups.forEach { (heading, presets) ->
                Text(
                    stringResource(heading),
                    modifier = Modifier.padding(start = 8.dp, top = 16.dp, bottom = 6.dp),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                presets.forEachIndexed { index, key ->
                    val base = remember(key, dark, state.oledPureBlackEnabled, state.customColorSeeds, platformDynamic) {
                        baseMonicaPalette(dark, key, state.customColorSeeds, state.oledPureBlackEnabled, platformDynamic)
                    }
                    val tuning = if (key == active) displayedTuning else state.paletteAdjustments[key] ?: PaletteTuning.Default
                    val colors = remember(base, tuning) { tunePalette(base, tuning) }
                    PaletteTile(
                        name = colorSchemeLabel(key),
                        colors = colors,
                        selected = key == active,
                        first = index == 0,
                        last = index == presets.lastIndex,
                        motion = motion,
                        testTag = "palette_tile_${key.name.lowercase()}",
                        onClick = {
                            if (key == active) {
                                draft = pendingSave ?: saved
                                edit = key
                            } else {
                                state.updateColorScheme(key)
                            }
                        },
                    )
                }
            }
        }
        edit?.takeIf { it == active }?.let { key ->
            val base = remember(key, dark, state.oledPureBlackEnabled, state.customColorSeeds, platformDynamic) {
                baseMonicaPalette(dark, key, state.customColorSeeds, state.oledPureBlackEnabled, platformDynamic)
            }
            PaletteEditor(
                preset = key,
                base = base,
                saved = saved,
                draft = draft,
                motion = motion,
                onDraftChange = { draft = it },
                onSave = {
                    pendingSave = it
                    state.updatePaletteTuning(key, it)
                    edit = null
                },
                onClose = { edit = null },
                editSeeds = if (key == VaultColorScheme.CUSTOM) ({ edit = null; onEditCustomSeeds() }) else null,
            )
        }
    }
}

@Composable
internal fun PaletteTile(
    name: String,
    colors: ColorScheme,
    selected: Boolean,
    first: Boolean = false,
    last: Boolean = false,
    motion: Boolean = true,
    testTag: String? = null,
    onClick: () -> Unit,
) {
    val theme = MaterialTheme.colorScheme
    val top = if (first) 24.dp else 5.dp
    val bottom = if (last) 24.dp else 5.dp
    val shape = RoundedCornerShape(top, top, bottom, bottom)
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val fill by animateColorAsState(
        when {
            selected -> theme.secondaryContainer
            isDesktopUi && hovered -> theme.surfaceContainerHigh
            else -> theme.surfaceContainer
        },
        animationSpec = if (motion) tween(180) else snap(),
        label = "palette_row_fill",
    )
    val adjustLabel = stringResource(Res.string.palette_adjust)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
            .clip(shape)
            .selectable(selected = selected, interactionSource = interactions, indication = null, role = Role.RadioButton, onClick = onClick)
            .desktopPointerHand(),
        shape = shape,
        color = fill,
        contentColor = if (selected) theme.onSecondaryContainer else theme.onSurface,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            PaletteGlyph(colors, selected, Modifier.size(44.dp), motion)
            Text(
                name,
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            )
            if (selected) {
                DesktopTooltip(adjustLabel) {
                    Surface(
                        shape = CircleShape,
                        color = theme.secondary,
                        contentColor = theme.onSecondary,
                        modifier = Modifier.testTag("palette_tile_tune"),
                    ) {
                        Icon(Icons.Filled.Tune, adjustLabel, Modifier.padding(8.dp).size(18.dp))
                    }
                }
            }
        }
    }
}