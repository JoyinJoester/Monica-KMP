package com.monicapass.kmp.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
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
    sectionPrefix: String, closeTag: String, dismiss: () -> Unit, content: @Composable ColumnScope.(String?, String) -> Unit) {
    val desktop = isDesktopUi
    var selected by remember { mutableStateOf("quick") }
    var query by remember(selected, editing) { mutableStateOf("") }
    val searchFocus = remember { FocusRequester() }
    Popup(popupPositionProvider = FilterMenuPosition, onDismissRequest = dismiss, properties = PopupProperties(focusable = true)) {
        if (!desktop) {
            Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 8.dp) {
                Column(Modifier.width(width).heightIn(max = 660.dp).testTag(tag)) { content(null, "") }
            }
        } else BoxWithConstraints {
            val colors = MaterialTheme.colorScheme
            val panelWidth = 560.dp.coerceAtMost((maxWidth - 24.dp).coerceAtLeast(240.dp))
            val sideBySide = !editing && panelWidth / LocalDensity.current.fontScale >= 480.dp
            val railWidth = 144.dp
            val contentWidth = panelWidth - if (sideBySide) railWidth else 0.dp
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = colors.surfaceContainerHigh,
                shadowElevation = 12.dp,
                border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.34f)),
            ) {
                Column(Modifier.width(panelWidth).heightIn(max = (maxHeight - 24.dp).coerceIn(160.dp, 480.dp))
                    .testTag(tag).onPreviewKeyEvent { event ->
                        if (!editing && selected != "quick" && event.isCtrlPressed && event.key == Key.F && event.type == KeyEventType.KeyDown) {
                            searchFocus.requestFocus(); true
                        } else false
                    }) {
                    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(if (editing) Res.string.ux_edit_layout else Res.string.filter_title),
                            Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        DesktopTooltip(stringResource(Res.string.close)) {
                            IconButton(dismiss, Modifier.size(34.dp).testTag(closeTag)) {
                                Icon(MonicaIcons.Action.clear, stringResource(Res.string.close), Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                            }
                        }
                    }
                    HorizontalDivider(color = colors.outlineVariant.copy(alpha = .28f))
                    val body: @Composable ColumnScope.() -> Unit = {
                        if (!editing && selected != "quick") FilterSearch(query, { query = it }, searchFocus, "$tag-search")
                        val tab = selected.takeUnless { editing }
                        key(tab) {
                            CompositionLocalProvider(LocalFilterCellWidth provides (contentWidth - 32.dp)) { content(tab, query.trim()) }
                        }
                    }
                    if (sideBySide) Row(Modifier.weight(1f, fill = false).fillMaxWidth()
                        .background(colors.surfaceContainer).testTag("$tag-columns")) {
                        Column(Modifier.width(railWidth)
                            .verticalScroll(rememberScrollState())) {
                            FilterSections(order, selected, sectionPrefix, vertical = true) { selected = it }
                        }
                        Column(Modifier.weight(1f).background(colors.surfaceContainerHigh), content = body)
                    } else {
                        if (!editing) FilterSections(order, selected, sectionPrefix, vertical = false) { selected = it }
                        Column(Modifier.weight(1f, fill = false), content = body)
                    }
                }
            }
        }
    }
}

@Composable
private fun FilterSearch(query: String, change: (String) -> Unit, focus: FocusRequester, tag: String) {
    val label = stringResource(Res.string.search)
    val colors = MaterialTheme.colorScheme
    var focused by remember { mutableStateOf(false) }
    BasicTextField(
        query,
        change,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .focusRequester(focus)
            .onFocusChanged { focused = it.isFocused }
            .testTag(tag)
            .semantics { contentDescription = label },
        decorationBox = { field ->
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(colors.surfaceContainerHighest)
                    .border(
                        width = if (focused) 1.5.dp else 1.dp,
                        color = if (focused) colors.primary.copy(alpha = 0.78f) else colors.outlineVariant.copy(alpha = 0.28f),
                        shape = CircleShape,
                    )
                    .heightIn(min = 38.dp)
                    .padding(start = 12.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(MonicaIcons.Action.search, null, Modifier.size(16.dp), tint = if (focused) colors.primary else colors.onSurfaceVariant)
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) Text(label, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                    field()
                }
                if (query.isNotEmpty()) IconButton({ change(""); focus.requestFocus() }, Modifier.size(30.dp).testTag("$tag-clear")) {
                    Icon(MonicaIcons.Action.clear, stringResource(Res.string.clear_search), Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                } else Spacer(Modifier.width(4.dp))
            }
        },
    )
}

@Composable
private fun FilterSections(order: List<String>, selected: String, prefix: String, vertical: Boolean, select: (String) -> Unit) {
    val focus = remember(order) { order.map { FocusRequester() } }
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    val items: @Composable (Modifier) -> Unit = { itemModifier ->
        order.forEachIndexed { i, id ->
            val active = selected == id
            val interactions = remember { MutableInteractionSource() }
            val hovered by interactions.collectIsHoveredAsState()
            val focused by interactions.collectIsFocusedAsState()
            val colors = MaterialTheme.colorScheme
            Box(itemModifier.focusRequester(focus[i]).onPreviewKeyEvent { event ->
                val step = when (event.key) {
                    Key.DirectionUp -> if (vertical) -1 else 0
                    Key.DirectionDown -> if (vertical) 1 else 0
                    Key.DirectionLeft -> -direction
                    Key.DirectionRight -> direction
                    else -> 0
                }
                if (step == 0 || event.type != KeyEventType.KeyDown) false else {
                    val next = (i + step + order.size) % order.size
                    select(order[next]); focus[next].requestFocus(); true
                }
            }.clip(RoundedCornerShape(14.dp)).background(when {
                active || focused -> colors.secondaryContainer
                hovered -> colors.surfaceContainerHighest
                else -> Color.Transparent
            }).selectable(active, interactions, null, role = Role.Tab) { select(id) }.testTag(prefix + id)
                .padding(horizontal = 12.dp, vertical = 10.dp), contentAlignment = if (vertical) Alignment.CenterStart else Alignment.Center) {
                Text(
                    stringResource(filterSectionLabel(id)),
                    textAlign = if (vertical) TextAlign.Start else TextAlign.Center,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active || focused) colors.onSecondaryContainer else colors.onSurfaceVariant,
                )
            }
        }
    }
    if (vertical) Column(Modifier.selectableGroup().padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { items(Modifier.fillMaxWidth()) }
    else Row(Modifier.fillMaxWidth().selectableGroup().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) { items(Modifier.weight(1f)) }
}

internal fun filterTextMatches(label: String, query: String): Boolean = query.isBlank() || label.contains(query.trim(), ignoreCase = true)

@Composable
internal fun ColumnScope.FilterMenuList(spacing: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Box(Modifier.weight(1f, fill = false)) {
        Column(Modifier.verticalScroll(scroll).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(spacing), content = content)
        if (isDesktopUi) Box(Modifier.matchParentSize()) {
            DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

@Composable
internal fun DesktopFilterOption(width: Dp, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit,
    label: @Composable () -> Unit, role: Role = Role.Checkbox) {
    val focusManager = LocalFocusManager.current
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val colors = MaterialTheme.colorScheme
    Row(modifier.width(width).clip(RoundedCornerShape(12.dp)).background(when {
        focused -> colors.secondaryContainer
        selected -> colors.secondaryContainer.copy(alpha = 0.45f)
        hovered -> colors.surfaceContainerHighest
        else -> Color.Transparent
    }).onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) false else when (event.key) {
            Key.DirectionDown -> focusManager.moveFocus(FocusDirection.Down)
            Key.DirectionUp -> focusManager.moveFocus(FocusDirection.Up)
            else -> false
        }
    }.selectable(selected, interactions, null, enabled, role = role, onClick = onClick)
        .semantics { if (role == Role.Checkbox) toggleableState = if (selected) ToggleableState.On else ToggleableState.Off }
        .heightIn(min = 36.dp).padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            if (role == Role.RadioButton) RadioButton(selected, null, Modifier.size(18.dp), enabled = enabled)
            else Checkbox(selected, null, Modifier.size(18.dp), enabled = enabled)
        }
        Spacer(Modifier.width(10.dp))
        CompositionLocalProvider(LocalContentColor provides when {
            !enabled -> colors.onSurface.copy(alpha = .38f)
            selected || focused -> colors.onSecondaryContainer
            else -> colors.onSurface
        }) {
            ProvideTextStyle(MaterialTheme.typography.bodyMedium, label)
        }
    }
}

@Composable
internal fun DesktopFilterTools(edit: Boolean, newTag: String, editTag: String, clearTag: String,
    newFolder: () -> Unit, toggleEdit: () -> Unit, clear: () -> Unit) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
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
