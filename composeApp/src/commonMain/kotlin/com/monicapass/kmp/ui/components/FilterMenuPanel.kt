package com.monicapass.kmp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.monicapass.kmp.ui.TrackDesktopModal
import com.monicapass.kmp.ui.desktop.DesktopContentScrollbar
import com.monicapass.kmp.ui.desktop.DesktopTooltip
import com.monicapass.kmp.ui.desktop.isDesktopUi
import com.monicapass.kmp.ui.desktop.rememberDesktopEntrance
import com.monicapass.kmp.ui.icons.MonicaIcons
import com.monicapass.kmp.ui.password.FilterMenuPosition
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

internal enum class DesktopFilterPresentation { CHIP, ROW }

internal data class DesktopFilterLayout(
    val presentation: DesktopFilterPresentation,
    val narrowStack: Boolean,
    val cell: Modifier? = null,
)

internal val LocalFilterLayout = compositionLocalOf<DesktopFilterLayout?> { null }

/** A filter belongs to the whole workspace, independent of the master-pane toolbar position. */
internal object DesktopFilterPosition : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ) = IntOffset(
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
    val icon: @Composable () -> Unit = {
        BadgedBox(badge = { if (count > 0) Badge { Text(count.toString()) } }) {
            Icon(if (desktop) MonicaIcons.Action.filter else MonicaIcons.Action.folder, label)
        }
    }
    if (desktop) DesktopTooltip(label) {
        val colors = MaterialTheme.colorScheme
        FilledTonalIconButton(
            onClick = open,
            modifier = Modifier.testTag(tag),
            shape = if (count > 0) CircleShape else RoundedCornerShape(14.dp),
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = if (count > 0) colors.primaryContainer else colors.surfaceContainerHigh,
                contentColor = if (count > 0) colors.onPrimaryContainer else colors.onSurfaceVariant,
            ),
            content = icon,
        )
    } else IconButton(open, Modifier.testTag(tag), content = icon)
}

@Composable
internal fun FilterMenuPanel(
    width: Dp,
    tag: String,
    order: List<String>,
    editing: Boolean,
    sectionPrefix: String,
    closeTag: String,
    dismiss: () -> Unit,
    initialSection: String = if ("quick" in order) "quick" else order.firstOrNull().orEmpty(),
    activeCount: Int = 0,
    activeSections: Set<String> = emptySet(),
    onSectionChanged: (String) -> Unit = {},
    headerActions: @Composable RowScope.() -> Unit = {},
    searchTrailing: (@Composable RowScope.(String) -> Unit)? = null,
    footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.(String?, String) -> Unit,
) {
    val desktop = isDesktopUi
    var selected by remember(order) {
        mutableStateOf(initialSection.takeIf { it in order } ?: order.firstOrNull().orEmpty())
    }
    var query by remember(selected, editing) { mutableStateOf("") }
    val searchFocus = remember { FocusRequester() }
    if (desktop) TrackDesktopModal()
    Popup(
        popupPositionProvider = if (desktop) DesktopFilterPosition else FilterMenuPosition,
        onDismissRequest = dismiss,
        properties = PopupProperties(focusable = true),
    ) {
        if (!desktop) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shadowElevation = 8.dp,
            ) {
                Column(Modifier.width(width).heightIn(max = 660.dp).testTag(tag)) { content(null, "") }
            }
        } else BoxWithConstraints {
            val colors = MaterialTheme.colorScheme
            val panelWidth = 540.dp.coerceAtMost((maxWidth - 32.dp).coerceAtLeast(240.dp))
            val maxPanelHeight = (maxHeight - 32.dp).coerceIn(160.dp, 600.dp)
            val narrowStack = panelWidth / LocalDensity.current.fontScale < 360.dp
            val presentation = if (!editing && selected == "quick") {
                DesktopFilterPresentation.CHIP
            } else {
                DesktopFilterPresentation.ROW
            }
            val filterLayout = DesktopFilterLayout(presentation, narrowStack)
            Surface(
                modifier = rememberDesktopEntrance(tag, modal = true),
                shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.dialog,
                color = colors.surfaceContainerLow,
                shadowElevation = 20.dp,
            ) {
                Column(
                    Modifier
                        .width(panelWidth)
                        .heightIn(max = maxPanelHeight)
                        .testTag(tag)
                        .onPreviewKeyEvent { event ->
                            if (!editing && selected != "quick" && event.isCtrlPressed && event.key == Key.F && event.type == KeyEventType.KeyDown) {
                                searchFocus.requestFocus(); true
                            } else false
                        },
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 14.dp, top = 12.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            MonicaMorphingMedallion(
                                icon = if (editing) MonicaIcons.Action.edit else MonicaIcons.Action.filter,
                                active = activeCount > 0,
                                containerColor = if (activeCount > 0) colors.primary else colors.primaryContainer,
                                contentColor = if (activeCount > 0) colors.onPrimary else colors.onPrimaryContainer,
                                size = 36.dp, iconSize = 19.dp, rotationDegrees = 0f,
                            )
                            Text(
                                stringResource(if (editing) Res.string.ux_edit_layout else Res.string.filter_title),
                                modifier = Modifier.weight(1f, fill = false),
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.onSurface,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!editing && activeCount > 0) {
                                Surface(
                                    shape = CircleShape,
                                    color = colors.primaryContainer,
                                    contentColor = colors.onPrimaryContainer,
                                    modifier = Modifier.testTag("$tag-active-count"),
                                ) {
                                    Text(
                                        activeCount.toString(),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
                        }
                        headerActions()
                        FilterActionIconButton(
                            icon = MonicaIcons.Action.clear,
                            label = stringResource(Res.string.close),
                            tag = closeTag,
                            onClick = dismiss,
                            size = 36.dp,
                            tonal = false,
                        )
                    }
                    if (!editing && order.size > 1) {
                        FilterSections(order, selected, activeSections, sectionPrefix, "$tag-sections") { next ->
                            selected = next
                            onSectionChanged(next)
                        }
                    }
                    Column(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                        if (!editing && selected != "quick") {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 20.dp, end = 20.dp, top = 2.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                FilterSearch(query, { query = it }, searchFocus, "$tag-search", Modifier.weight(1f))
                                searchTrailing?.invoke(this, selected)
                            }
                        }
                        val tab = selected.takeUnless { editing }
                        key(tab) {
                            CompositionLocalProvider(LocalFilterLayout provides filterLayout) {
                                content(tab, query.trim())
                            }
                        }
                    }
                    footer?.invoke()
                }
            }
        }
    }
}

@Composable
internal fun FilterActionIconButton(
    icon: ImageVector,
    label: String,
    tag: String,
    onClick: () -> Unit,
    active: Boolean = false,
    enabled: Boolean = true,
    size: Dp = 38.dp,
    tonal: Boolean = true,
) {
    val buttonModifier = Modifier.size(size).testTag(tag).semantics { selected = active }
    DesktopTooltip(label) {
        if (tonal) {
            FilledTonalIconButton(onClick, buttonModifier, enabled = enabled) {
                Icon(icon, label, Modifier.size(18.dp))
            }
        } else {
            IconButton(onClick, buttonModifier, enabled = enabled) {
                Icon(icon, label, Modifier.size(18.dp))
            }
        }
    }
}

@Composable
internal fun FilterSearch(
    query: String,
    change: (String) -> Unit,
    focus: FocusRequester,
    tag: String,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    TextField(
        value = query,
        onValueChange = change,
        modifier = modifier.focusRequester(focus).testTag(tag),
        singleLine = true,
        shape = MaterialTheme.shapes.extraLarge,
        placeholder = { Text(stringResource(Res.string.search)) },
        leadingIcon = { Icon(MonicaIcons.Action.search, null) },
        trailingIcon = if (query.isEmpty()) null else ({
            IconButton({ change(""); focus.requestFocus() }, Modifier.testTag("$tag-clear")) {
                Icon(MonicaIcons.Action.clear, stringResource(Res.string.clear_search))
            }
        }),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = colors.surfaceContainerHigh,
            unfocusedContainerColor = colors.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

@Composable
private fun FilterSections(
    order: List<String>,
    selected: String,
    activeSections: Set<String>,
    prefix: String,
    tag: String,
    select: (String) -> Unit,
) {
    val focus = remember(order) { order.map { FocusRequester() } }
    val colors = MaterialTheme.colorScheme
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Ltr) 1 else -1
    Row(
        Modifier
            .fillMaxWidth()
            .selectableGroup()
            .padding(start = 20.dp, end = 20.dp, bottom = 12.dp)
            .height(IntrinsicSize.Min)
            .testTag(tag),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        order.forEachIndexed { i, id ->
            val active = selected == id
            val hasFilter = id in activeSections
            ToggleButton(
                checked = active,
                onCheckedChange = { select(id) },
                colors = ToggleButtonDefaults.colors(
                    containerColor = colors.surfaceContainerHigh,
                    contentColor = colors.onSurfaceVariant,
                    checkedContainerColor = colors.secondaryContainer,
                    checkedContentColor = colors.onSecondaryContainer,
                ),
                shapes = when (i) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    order.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .heightIn(min = 38.dp)
                    .focusRequester(focus[i])
                    .onPreviewKeyEvent { event ->
                        val step = when (event.key) {
                            Key.DirectionLeft -> -direction
                            Key.DirectionRight -> direction
                            else -> 0
                        }
                        if (step == 0 || event.type != KeyEventType.KeyDown) false else {
                            val next = (i + step + order.size) % order.size
                            select(order[next]); focus[next].requestFocus(); true
                        }
                    }
                    .semantics { role = Role.Tab; this.selected = active }
                    .testTag(prefix + id),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        stringResource(if (id == "folders") Res.string.category else filterSectionLabel(id)),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (hasFilter) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(colors.primary),
                        )
                    }
                }
            }
        }
    }
}

internal fun filterTextMatches(label: String, query: String): Boolean =
    query.isBlank() || label.contains(query.trim(), ignoreCase = true)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FilterOptionGrid(content: @Composable () -> Unit) {
    val layout = LocalFilterLayout.current ?: return content()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val available = maxWidth / LocalDensity.current.fontScale
        val columns = when {
            available >= 450.dp -> 3
            available >= 300.dp -> 2
            else -> 1
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
            maxItemsInEachRow = columns,
        ) {
            val cell = Modifier.weight(1f).fillMaxRowHeight()
            CompositionLocalProvider(LocalFilterLayout provides layout.copy(cell = cell)) { content() }
        }
    }
}

@Composable
internal fun FilterGroupCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (title != null) {
            Text(title, style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        content()
    }
}

@Composable
internal fun FilterEmptyResults() {
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = stringResource(Res.string.no_results),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun ColumnScope.FilterMenuList(spacing: Dp = 10.dp, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    val desktop = isDesktopUi
    Box(Modifier.fillMaxWidth().weight(1f, fill = false)) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(scroll)
                .padding(
                    start = if (desktop) 20.dp else 16.dp,
                    end = if (desktop) 20.dp else 16.dp,
                    top = if (desktop) 2.dp else 6.dp,
                    bottom = if (desktop) 12.dp else 6.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(spacing),
            content = content,
        )
        if (desktop) {
            Box(Modifier.matchParentSize()) {
                DesktopContentScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}

@Composable
internal fun DesktopFilterOption(
    layout: DesktopFilterLayout,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    role: Role = Role.Checkbox,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val focusManager = LocalFocusManager.current
    val isChip = layout.presentation == DesktopFilterPresentation.CHIP
    val colors = MaterialTheme.colorScheme
    val optionModifier = modifier
        .then(layout.cell ?: if (!isChip || layout.narrowStack) Modifier.fillMaxWidth() else Modifier)
        .heightIn(min = 40.dp)
        .onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                Key.DirectionDown -> focusManager.moveFocus(FocusDirection.Down)
                Key.DirectionUp -> focusManager.moveFocus(FocusDirection.Up)
                Key.DirectionLeft -> if (isChip && !layout.narrowStack) focusManager.moveFocus(FocusDirection.Left) else false
                Key.DirectionRight -> if (isChip && !layout.narrowStack) focusManager.moveFocus(FocusDirection.Right) else false
                else -> false
            }
        }
        .semantics {
            this.role = role
            this.selected = selected
            if (role == Role.Checkbox) toggleableState = if (selected) ToggleableState.On else ToggleableState.Off
        }
    if (layout.cell != null) {
        Surface(
            onClick = onClick, enabled = enabled, modifier = optionModifier,
            shape = if (selected) RoundedCornerShape(22.dp) else RoundedCornerShape(5.dp),
            color = if (selected) colors.secondaryContainer else colors.surfaceContainerLowest,
            contentColor = if (selected) colors.onSecondaryContainer else colors.onSurface,
        ) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (selected) Icon(MonicaIcons.Action.check, null, Modifier.size(18.dp))
                else if (leadingIcon != null) CompositionLocalProvider(LocalContentColor provides colors.primary) { leadingIcon() }
                Box(Modifier.weight(1f)) {
                    ProvideTextStyle(MaterialTheme.typography.labelLarge) { label() }
                }
                trailingContent?.invoke()
            }
        }
        return
    }
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        modifier = optionModifier,
        label = {
            if (!isChip || layout.narrowStack) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { label() }
                trailingContent?.invoke()
            } else label()
        },
        leadingIcon = if (selected) ({ Icon(MonicaIcons.Action.check, null, Modifier.size(FilterChipDefaults.IconSize)) }) else leadingIcon,
        shape = if (isChip) FilterChipDefaults.shape else MaterialTheme.shapes.medium,
        border = null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = colors.surfaceContainerHigh,
        ),
    )
}

@Composable
internal fun FilterUnlockBadge() {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = colors.primaryContainer.copy(alpha = 0.85f),
        contentColor = colors.onPrimaryContainer,
    ) {
        Text(
            text = stringResource(Res.string.unlock),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
internal fun DesktopFilterFooter(
    clearTag: String,
    clear: () -> Unit,
    done: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.2f))
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(
                onClick = clear,
                modifier = Modifier.testTag(clearTag),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(stringResource(Res.string.local_clear_filters), textAlign = TextAlign.Center)
            }
            FilledTonalButton(
                onClick = done,
                modifier = Modifier.testTag("$clearTag-done"),
                shapes = ButtonDefaults.shapes(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 9.dp),
            ) {
                Text(stringResource(Res.string.autofill_blacklist_dialog_done))
            }
        }
    }
}

@Composable
internal fun DesktopFilterTools(
    edit: Boolean,
    newTag: String,
    editTag: String,
    clearTag: String,
    newFolder: () -> Unit,
    toggleEdit: () -> Unit,
    clear: () -> Unit,
    done: () -> Unit,
) {
    DesktopFilterFooter(clearTag = clearTag, clear = clear, done = done)
}
