package com.monicapass.kmp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.window.PopupPositionProvider
import com.monicapass.kmp.ui.TrackDesktopModal
import com.monicapass.kmp.ui.desktop.rememberDesktopEntrance
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.password.FilterMenuPosition
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal val LocalFilterCellWidth = compositionLocalOf { Dp.Unspecified }
private val LocalFilterTiles = compositionLocalOf { false }

/** A filter belongs to the whole workspace, independent of the master-pane toolbar position. */
internal object DesktopFilterPosition : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection,
        popupContentSize: IntSize) = IntOffset(
        ((windowSize.width - popupContentSize.width) / 2).coerceAtLeast(0),
        ((windowSize.height - popupContentSize.height) / 2).coerceAtLeast(0),
    )
}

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
    if (desktop) TrackDesktopModal()
    Popup(popupPositionProvider = if (desktop) DesktopFilterPosition else FilterMenuPosition,
        onDismissRequest = dismiss, properties = PopupProperties(focusable = true)) {
        if (!desktop) {
            Surface(shape = RoundedCornerShape(28.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 8.dp) {
                Column(Modifier.width(width).heightIn(max = 660.dp).testTag(tag)) { content(null, "") }
            }
        } else BoxWithConstraints {
            val colors = MaterialTheme.colorScheme
            val panelWidth = 600.dp.coerceAtMost((maxWidth - 32.dp).coerceAtLeast(240.dp))
            val tiles = !editing && selected == "quick"
            val columns = if (tiles && panelWidth / LocalDensity.current.fontScale >= 360.dp) 2 else 1
            val cellWidth = (panelWidth - 40.dp - 8.dp * (columns - 1)) / columns
            Surface(
                modifier = rememberDesktopEntrance(tag, modal = true),
                shape = MaterialTheme.shapes.extraLarge,
                color = colors.surfaceContainer,
                shadowElevation = 16.dp,
            ) {
                Column(Modifier.width(panelWidth).heightIn(max = (maxHeight - 32.dp).coerceIn(160.dp, 620.dp))
                    .testTag(tag).onPreviewKeyEvent { event ->
                        if (!editing && selected != "quick" && event.isCtrlPressed && event.key == Key.F && event.type == KeyEventType.KeyDown) {
                            searchFocus.requestFocus(); true
                        } else false
                    }) {
                    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 14.dp, top = 16.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(if (editing) Res.string.ux_edit_layout else Res.string.filter_title),
                            Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        DesktopTooltip(stringResource(Res.string.close)) {
                            IconButton(dismiss, Modifier.size(40.dp).testTag(closeTag)) {
                                Icon(MonicaIcons.Action.clear, stringResource(Res.string.close), Modifier.size(20.dp), tint = colors.onSurfaceVariant)
                            }
                        }
                    }
                    if (!editing) FilterSections(order, selected, sectionPrefix, "$tag-sections") { selected = it }
                    Column(Modifier.weight(1f, fill = false)) {
                        if (!editing && selected != "quick") FilterSearch(query, { query = it }, searchFocus, "$tag-search")
                        val tab = selected.takeUnless { editing }
                        key(tab) {
                            CompositionLocalProvider(LocalFilterCellWidth provides cellWidth, LocalFilterTiles provides tiles) {
                                content(tab, query.trim())
                            }
                        }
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
            .padding(horizontal = 20.dp, vertical = 10.dp)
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
private fun FilterSections(order: List<String>, selected: String, prefix: String, tag: String, select: (String) -> Unit) {
    val focus = remember(order) { order.map { FocusRequester() } }
    val colors = MaterialTheme.colorScheme
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    Row(Modifier.fillMaxWidth().selectableGroup().padding(start = 20.dp, end = 20.dp, bottom = 12.dp)
        .height(IntrinsicSize.Min).testTag(tag), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
        order.forEachIndexed { i, id ->
            val active = selected == id
            ToggleButton(checked = active, onCheckedChange = { select(id) },
                colors = ToggleButtonDefaults.colors(containerColor = colors.surfaceContainerHighest,
                    contentColor = colors.onSurfaceVariant, checkedContainerColor = colors.primary,
                    checkedContentColor = colors.onPrimary),
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    order.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 12.dp),
                modifier = Modifier.weight(1f).fillMaxHeight().focusRequester(focus[i]).onPreviewKeyEvent { event ->
                val step = when (event.key) {
                    Key.DirectionLeft -> -direction
                    Key.DirectionRight -> direction
                    else -> 0
                }
                if (step == 0 || event.type != KeyEventType.KeyDown) false else {
                    val next = (i + step + order.size) % order.size
                    select(order[next]); focus[next].requestFocus(); true
                }
            }.semantics { role = Role.Tab; this.selected = active }.testTag(prefix + id)) {
                Text(
                    stringResource(if (id == "folders") Res.string.category else filterSectionLabel(id)),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                )
            }
        }
    }
}

internal fun filterTextMatches(label: String, query: String): Boolean = query.isBlank() || label.contains(query.trim(), ignoreCase = true)

@Composable
internal fun ColumnScope.FilterMenuList(spacing: Dp = 0.dp, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    Box(Modifier.weight(1f, fill = false)) {
        Column(Modifier.verticalScroll(scroll).padding(horizontal = if (isDesktopUi) 20.dp else 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(spacing), content = content)
        if (isDesktopUi) Box(Modifier.matchParentSize()) {
            DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
        }
    }
}

@Composable
internal fun DesktopFilterOption(width: Dp, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit,
    label: @Composable () -> Unit, role: Role = Role.Checkbox, leadingIcon: (@Composable () -> Unit)? = null) {
    val focusManager = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    val tiles = LocalFilterTiles.current
    FilledTonalToggleButton(checked = selected, onCheckedChange = { onClick() }, enabled = enabled,
        colors = FilledTonalToggleButtonDefaults.colors(containerColor = colors.surfaceContainerHigh,
            contentColor = colors.onSurfaceVariant, checkedContainerColor = colors.secondaryContainer,
            checkedContentColor = colors.onSecondaryContainer),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        modifier = modifier.width(width).heightIn(min = 48.dp).onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) false else when (event.key) {
            Key.DirectionDown -> focusManager.moveFocus(FocusDirection.Down)
            Key.DirectionUp -> focusManager.moveFocus(FocusDirection.Up)
            Key.DirectionLeft -> if (tiles) focusManager.moveFocus(FocusDirection.Left) else false
            Key.DirectionRight -> if (tiles) focusManager.moveFocus(FocusDirection.Right) else false
            else -> false
        }
    }.semantics {
        this.role = role
        this.selected = selected
        if (role == Role.Checkbox) toggleableState = if (selected) ToggleableState.On else ToggleableState.Off
        }) {
        if (leadingIcon != null) {
            Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) { leadingIcon() }
            Spacer(Modifier.width(10.dp))
        }
        Box(Modifier.weight(1f), contentAlignment = if (tiles && leadingIcon == null) Alignment.Center else Alignment.CenterStart) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge, label)
        }
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            if (selected) Icon(MonicaIcons.Action.check, null, Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun DesktopFilterTools(edit: Boolean, newTag: String, editTag: String, clearTag: String,
    newFolder: () -> Unit, toggleEdit: () -> Unit, clear: () -> Unit, done: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(clear, Modifier.weight(1f).wrapContentWidth(Alignment.Start).testTag(clearTag), contentPadding = PaddingValues(horizontal = 8.dp)) {
            Text(stringResource(Res.string.local_clear_filters), textAlign = TextAlign.Center)
        }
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
        FilledTonalButton(onClick = done, modifier = Modifier.testTag("$clearTag-done"), shapes = ButtonDefaults.shapes(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)) {
            Text(stringResource(Res.string.autofill_blacklist_dialog_done))
        }
    }
}
