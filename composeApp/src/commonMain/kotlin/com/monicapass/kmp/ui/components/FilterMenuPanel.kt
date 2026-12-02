package com.monicapass.kmp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.password.FilterMenuPosition
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal val LocalFilterCellWidth = compositionLocalOf { Dp.Unspecified }

internal fun filterSectionLabel(id: String) = when (id) {
    "databases" -> Res.string.category_selection_menu_databases
    "folders" -> Res.string.category_selection_menu_folders
    else -> Res.string.category_selection_menu_quick_filters
}

@Composable
internal fun FilterMenuButton(count: Int, tag: String, open: () -> Unit) {
    val desktop = isDesktopUi
    val label = stringResource(if (desktop) Res.string.filter_title else Res.string.category)
    val button: @Composable () -> Unit = {
        IconButton(open, Modifier.testTag(tag)) {
            BadgedBox(badge = { if (count > 0) Badge { Text(count.toString()) } }) {
                Icon(if (desktop) MonicaIcons.Action.filter else MonicaIcons.Action.folder, label)
            }
        }
    }
    if (desktop) DesktopTooltip(label, content = button) else button()
}

@Composable
internal fun FilterMenuPanel(width: Dp, tag: String, order: List<String>, editing: Boolean,
    sectionPrefix: String, closeTag: String, dismiss: () -> Unit, content: @Composable ColumnScope.(String?) -> Unit) {
    val desktop = isDesktopUi
    var selected by remember { mutableStateOf("quick") }
    Popup(popupPositionProvider = FilterMenuPosition, onDismissRequest = dismiss, properties = PopupProperties(focusable = true)) {
        Surface(shape = RoundedCornerShape(if (desktop) 12.dp else 28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 8.dp) {
            Column(Modifier.width(if (desktop) width.coerceAtMost(368.dp) else width)
                .heightIn(max = if (desktop) 476.dp else 660.dp).testTag(tag)) {
                if (desktop) {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(if (editing) Res.string.ux_edit_layout else Res.string.filter_title),
                            Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        IconButton(dismiss, Modifier.size(34.dp).testTag(closeTag)) {
                            Icon(MonicaIcons.Action.clear, stringResource(Res.string.close), Modifier.size(18.dp))
                        }
                    }
                    if (!editing) FilterTabs(order, selected, sectionPrefix) { selected = it }
                }
                val tab = selected.takeIf { desktop && !editing }
                val inner = width.coerceAtMost(368.dp) - 32.dp
                val cell = when {
                    tab == null -> Dp.Unspecified
                    tab == "quick" && inner.value / LocalDensity.current.fontScale >= 260 -> (inner - 9.dp) / 2
                    else -> inner
                }
                key(tab) { CompositionLocalProvider(LocalFilterCellWidth provides cell) { content(tab) } }
            }
        }
    }
}

@Composable
private fun FilterTabs(order: List<String>, selected: String, prefix: String, select: (String) -> Unit) {
    val focus = remember(order) { order.map { FocusRequester() } }
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 8.dp)) {
        order.forEachIndexed { i, id ->
            val active = selected == id
            Column(Modifier.weight(1f).focusRequester(focus[i]).onPreviewKeyEvent { event ->
                val step = when (event.key) { Key.DirectionLeft -> -direction; Key.DirectionRight -> direction; else -> 0 }
                if (step == 0 || event.type != KeyEventType.KeyDown) false else {
                    val next = (i + step + order.size) % order.size
                    select(order[next]); focus[next].requestFocus(); true
                }
            }.selectable(active, role = Role.Tab) { select(id) }.testTag(prefix + id), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(filterSectionLabel(id)), Modifier.padding(horizontal = 2.dp, vertical = 7.dp),
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.labelMedium,
                    color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                Box(Modifier.fillMaxWidth().height(2.dp).background(if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant))
            }
        }
    }
}

@Composable
internal fun DesktopFilterOption(width: Dp, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit,
    label: @Composable () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    Row(modifier.width(width).clip(RoundedCornerShape(6.dp)).background(when {
        focused -> colors.secondaryContainer
        hovered -> colors.surfaceContainerHighest
        else -> androidx.compose.ui.graphics.Color.Transparent
    }).selectable(selected, interactions, null, enabled, onClick = onClick)
        .heightIn(min = 32.dp).padding(horizontal = 6.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            if (selected) Icon(MonicaIcons.Action.check, null, Modifier.size(16.dp), tint = colors.primary)
        }
        Spacer(Modifier.width(5.dp))
        CompositionLocalProvider(LocalContentColor provides if (enabled) colors.onSurface else colors.onSurface.copy(alpha = .38f)) {
            ProvideTextStyle(MaterialTheme.typography.bodySmall, label)
        }
    }
}

@Composable
internal fun DesktopFilterTools(edit: Boolean, newTag: String, editTag: String, clearTag: String,
    newFolder: () -> Unit, toggleEdit: () -> Unit, clear: () -> Unit) {
    HorizontalDivider()
    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(clear, Modifier.testTag(clearTag)) { Text(stringResource(Res.string.local_clear_filters)) }
        Spacer(Modifier.weight(1f))
        val create = stringResource(Res.string.providers_new_folder)
        DesktopTooltip(create) {
            IconButton(newFolder, Modifier.size(36.dp).testTag(newTag)) { Icon(MonicaIcons.Action.add, create, Modifier.size(18.dp)) }
        }
        val customize = stringResource(if (edit) Res.string.autofill_blacklist_dialog_done else Res.string.ux_edit_layout)
        DesktopTooltip(customize) {
            IconButton(toggleEdit, Modifier.size(36.dp).testTag(editTag)) {
                Icon(if (edit) MonicaIcons.Action.check else MonicaIcons.Action.edit, customize, Modifier.size(18.dp))
            }
        }
    }
}
