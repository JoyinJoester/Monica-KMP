package com.monicapass.kmp.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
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
import com.monicapass.kmp.ui.desktop.desktopMotionEnabled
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
                shape = com.monicapass.kmp.ui.desktop.DesktopExpressive.pane,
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
                            .padding(start = 22.dp, end = 14.dp, top = 16.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                stringResource(if (editing) Res.string.ux_edit_layout else Res.string.filter_title),
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.primary,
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
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val pressed by interactions.collectIsPressedAsState()
    val colors = MaterialTheme.colorScheme
    val motion = desktopMotionEnabled()
    val targetBg = when {
        active && (hovered || pressed) -> lerp(colors.primaryContainer, colors.primary, 0.12f)
        active -> colors.primaryContainer
        pressed -> colors.surfaceContainerHighest
        hovered || focused -> colors.surfaceContainerHighest
        tonal -> colors.surfaceContainerHigh
        else -> Color.Transparent
    }
    val animatedBg by animateColorAsState(
        targetBg,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "FilterActionIconBg",
    )
    val bg = if (motion) animatedBg else targetBg
    val tint = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        active -> colors.onPrimaryContainer
        hovered || focused -> colors.onSurface
        else -> colors.onSurfaceVariant
    }
    DesktopTooltip(label) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(bg)
                .then(if (focused && LocalInputModeManager.current.inputMode == InputMode.Keyboard) Modifier.border(1.5.dp, colors.primary.copy(alpha = 0.82f), CircleShape) else Modifier)
                .hoverable(interactions, enabled = enabled)
                .clickable(
                    interactionSource = interactions,
                    indication = null,
                    enabled = enabled,
                    role = Role.Button,
                    onClickLabel = label,
                    onClick = onClick,
                )
                .testTag(tag)
                .semantics {
                    contentDescription = label
                    if (active) selected = true
                },
        ) {
            Icon(icon, null, Modifier.size(18.dp), tint = tint)
        }
    }
}

@Composable
private fun FilterSearch(
    query: String,
    change: (String) -> Unit,
    focus: FocusRequester,
    tag: String,
    modifier: Modifier = Modifier,
) {
    val label = stringResource(Res.string.search)
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    var focused by remember { mutableStateOf(false) }
    val motion = desktopMotionEnabled()
    val targetBg = if (focused || hovered) colors.surfaceContainerHighest else colors.surfaceContainerHigh
    val animatedBg by animateColorAsState(
        targetBg,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "FilterSearchBg",
    )
    val bg = if (motion) animatedBg else targetBg
    BasicTextField(
        query,
        change,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        modifier = modifier
            .hoverable(interactions)
            .focusRequester(focus)
            .onFocusChanged { focused = it.isFocused }
            .testTag(tag)
            .semantics { contentDescription = label },
        decorationBox = { field ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(bg)
                    .then(
                        if (focused && LocalInputModeManager.current.inputMode == InputMode.Keyboard) Modifier.border(1.5.dp, colors.primary.copy(alpha = 0.72f), CircleShape)
                        else Modifier,
                    )
                    .heightIn(min = 38.dp)
                    .padding(start = 12.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    MonicaIcons.Action.search,
                    null,
                    Modifier.size(16.dp),
                    tint = if (focused) colors.primary else colors.onSurfaceVariant,
                )
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            label,
                            color = colors.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    field()
                }
                if (query.isNotEmpty()) {
                    IconButton({ change(""); focus.requestFocus() }, Modifier.size(28.dp).testTag("$tag-clear")) {
                        Icon(
                            MonicaIcons.Action.clear,
                            stringResource(Res.string.clear_search),
                            Modifier.size(15.dp),
                            tint = colors.onSurfaceVariant,
                        )
                    }
                } else {
                    Spacer(Modifier.width(4.dp))
                }
            }
        },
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
                    checkedContainerColor = colors.primary,
                    checkedContentColor = colors.onPrimary,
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
                                .background(if (active) colors.onPrimary else colors.primary),
                        )
                    }
                }
            }
        }
    }
}

internal fun filterTextMatches(label: String, query: String): Boolean =
    query.isBlank() || label.contains(query.trim(), ignoreCase = true)

@Composable
internal fun FilterGroupCard(
    title: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = colors.surfaceContainerLowest,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (title != null) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurfaceVariant,
                )
            }
            content()
        }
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
    val colors = MaterialTheme.colorScheme
    val interactions = remember { MutableInteractionSource() }
    val hovered by interactions.collectIsHoveredAsState()
    val focused by interactions.collectIsFocusedAsState()
    val pressed by interactions.collectIsPressedAsState()
    val motion = desktopMotionEnabled()
    val isChip = layout.presentation == DesktopFilterPresentation.CHIP

    val targetBg = when {
        !enabled -> colors.surfaceContainerLow.copy(alpha = 0.55f)
        selected && pressed -> lerp(colors.secondaryContainer, colors.primary, 0.14f)
        selected && hovered -> lerp(colors.secondaryContainer, colors.primary, 0.08f)
        selected -> colors.secondaryContainer
        pressed -> colors.surfaceContainerHighest
        hovered || focused -> if (isChip) colors.surfaceContainerHighest else colors.surfaceContainerHigh
        else -> if (isChip) colors.surfaceContainerHigh else colors.surfaceContainerLow
    }
    val animatedBg by animateColorAsState(
        targetBg,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastEffectsSpec() else snap(),
        label = "DesktopFilterOptionBg",
    )
    val bg = if (motion) animatedBg else targetBg

    val targetCorner = when {
        !isChip -> 14.dp
        selected -> 19.dp
        else -> 12.dp
    }
    val animatedCorner by animateDpAsState(
        targetCorner,
        animationSpec = if (motion) MaterialTheme.motionScheme.fastSpatialSpec() else snap(),
        label = "DesktopFilterOptionCorner",
    )
    val shape = RoundedCornerShape(if (motion) animatedCorner else targetCorner)

    val contentColor = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        selected -> colors.onSecondaryContainer
        hovered || focused -> colors.onSurface
        else -> colors.onSurfaceVariant
    }
    val sizeModifier = if (!isChip || layout.narrowStack) {
        Modifier.fillMaxWidth().heightIn(min = if (isChip) 40.dp else 42.dp)
    } else {
        Modifier.heightIn(min = 38.dp)
    }

    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = modifier
            .then(sizeModifier)
            .clip(shape)
            .background(bg)
            .then(if (focused && LocalInputModeManager.current.inputMode == InputMode.Keyboard) Modifier.border(1.5.dp, colors.primary.copy(alpha = 0.85f), shape) else Modifier)
            .hoverable(interactions, enabled = enabled)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                    Key.DirectionDown -> focusManager.moveFocus(FocusDirection.Down)
                    Key.DirectionUp -> focusManager.moveFocus(FocusDirection.Up)
                    Key.DirectionLeft -> if (isChip && !layout.narrowStack) focusManager.moveFocus(FocusDirection.Left) else false
                    Key.DirectionRight -> if (isChip && !layout.narrowStack) focusManager.moveFocus(FocusDirection.Right) else false
                    else -> false
                }
            }
            .clickable(
                interactionSource = interactions,
                indication = null,
                enabled = enabled,
                role = role,
                onClick = onClick,
            )
            .semantics {
                this.role = role
                this.selected = selected
                if (role == Role.Checkbox) {
                    toggleableState = if (selected) ToggleableState.On else ToggleableState.Off
                }
            },
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            if (isChip) {
                Row(
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (leadingIcon != null) {
                        CompositionLocalProvider(
                            LocalContentColor provides if (selected) colors.primary else contentColor,
                        ) {
                            Box(Modifier.size(17.dp), contentAlignment = Alignment.Center) { leadingIcon() }
                        }
                    } else if (selected) {
                        Icon(MonicaIcons.Action.check, null, Modifier.size(16.dp), tint = colors.primary)
                    }
                    Box(
                        modifier = if (layout.narrowStack) Modifier.weight(1f) else Modifier,
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        ProvideTextStyle(
                            MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            label,
                        )
                    }
                    if (leadingIcon != null && selected) {
                        Icon(MonicaIcons.Action.check, null, Modifier.size(15.dp), tint = colors.primary)
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .vaultSelectionMark(selected)
                        .padding(start = 14.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (leadingIcon != null) {
                        CompositionLocalProvider(
                            LocalContentColor provides if (selected) colors.primary else contentColor,
                        ) {
                            Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) { leadingIcon() }
                        }
                    }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        ProvideTextStyle(
                            MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            label,
                        )
                    }
                    trailingContent?.invoke()
                    if (selected) {
                        Icon(MonicaIcons.Action.check, null, Modifier.size(18.dp), tint = colors.primary)
                    }
                }
            }
        }
    }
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
