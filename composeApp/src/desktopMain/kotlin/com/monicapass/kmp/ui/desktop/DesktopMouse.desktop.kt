package com.monicapass.kmp.ui.desktop

import com.monicapass.kmp.ui.components.rowAction
import androidx.compose.foundation.ContextMenuArea
import androidx.compose.foundation.ContextMenuItem
import androidx.compose.foundation.ContextMenuRepresentation
import androidx.compose.foundation.ContextMenuState
import androidx.compose.foundation.LocalContextMenuRepresentation
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.monicapass.kmp.ui.components.MonicaDropdownMenuItem
import com.monicapass.kmp.ui.components.MonicaMenuSurface
import kotlin.math.roundToInt
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.Role
import monica_kmp.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

@Composable
actual fun DesktopItemContextMenu(actions: List<DesktopMenuAction>, keyboardOnly: Boolean, content: @Composable () -> Unit) {
    val workspace = com.monicapass.kmp.ui.platform.LocalDesktopWorkspace.current
    val commandsEnabled = LocalDesktopCommandsEnabled.current && androidx.compose.ui.platform.LocalWindowInfo.current.isWindowFocused
    val contextState = remember { ContextMenuState() }
    val representation = remember(actions) {
        object : ContextMenuRepresentation {
            @Composable
            override fun Representation(state: ContextMenuState, items: () -> List<ContextMenuItem>) {
                val open = state.status as? ContextMenuState.Status.Open ?: return
                val density = LocalDensity.current
                val position = remember(open.rect) {
                    object : PopupPositionProvider {
                        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize,
                            layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                            val x = anchorBounds.left + open.rect.left.roundToInt()
                            val y = anchorBounds.top + open.rect.top.roundToInt()
                            return IntOffset(x.coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0)),
                                y.coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0)))
                        }
                    }
                }
                Popup(popupPositionProvider = position, onDismissRequest = { state.status = ContextMenuState.Status.Closed },
                    properties = PopupProperties(focusable = true)) {
                    val window = androidx.compose.ui.platform.LocalWindowInfo.current.containerSize
                    val maxHeight = with(density) { window.height.toDp() }.coerceAtLeast(48.dp)
                    // Only this row's actions: an ancestor keyboard menu must never contribute
                    // actions for a different active row or selection.
                    DesktopContextMenuContent(actions, { state.status = ContextMenuState.Status.Closed },
                        Modifier.heightIn(max = maxHeight).testTag("desktop_item_context_menu"))
                }
            }
        }
    }
    CompositionLocalProvider(LocalContextMenuRepresentation provides representation) {
        ContextMenuArea(items = { actions.map { ContextMenuItem(it.label, it.action) } }, state = contextState,
            enabled = !keyboardOnly && actions.isNotEmpty()) {
            Box(Modifier.onKeyEvent { event ->
                val edit = actions.firstOrNull { it.shortcut == DesktopMenuShortcut.EDIT }
                if (event.type == KeyEventType.KeyDown && !event.isCtrlPressed && !event.isAltPressed &&
                    !event.isMetaPressed && (event.key == Key.Menu || event.key == Key.F10 && event.isShiftPressed) && actions.isNotEmpty()) {
                    contextState.status = ContextMenuState.Status.Open(Rect(8f, 8f, 8f, 8f)); true
                } else if (event.type == KeyEventType.KeyDown && event.key == Key.F2 && !event.isCtrlPressed &&
                    !event.isAltPressed && !event.isMetaPressed && !event.isShiftPressed && edit != null) {
                    if (commandsEnabled && edit.available) {
                        val action = { workspace?.resetEditors(); edit.action() }
                        workspace?.requestLeave(action) ?: action()
                    }
                    true
                } else false
            }) { content() }
        }
    }
}

@Composable
internal fun DesktopContextMenuContent(actions: List<DesktopMenuAction>, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val requests = remember(actions.size) { List(actions.size) { FocusRequester() } }
    val enabled = actions.indices.filter { actions[it].available }
    var focusedIndex by remember { mutableIntStateOf(enabled.firstOrNull() ?: -1) }
    fun focus(index: Int?) { index?.let { focusedIndex = it; requests[it].requestFocus() } }
    fun invoke(index: Int) { if (actions[index].available) { onDismiss(); actions[index].action() } }
    LaunchedEffect(actions) { focus(enabled.firstOrNull()) }
    val menuScale = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(1f, 1.5f)
    Surface(modifier.widthIn(min = DesktopMenuDefaults.minWidth, max = DesktopMenuDefaults.maxWidth * menuScale)
        .width(IntrinsicSize.Max).onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown || event.isAltPressed || event.isMetaPressed) false
        else if (!event.isCtrlPressed && event.key == Key.Escape) { onDismiss(); true }
        else if (!event.isCtrlPressed && event.key in listOf(Key.DirectionDown, Key.DirectionUp, Key.MoveHome, Key.MoveEnd)) {
            val current = enabled.indexOf(focusedIndex)
            focus(when (event.key) {
                Key.MoveHome -> enabled.firstOrNull()
                Key.MoveEnd -> enabled.lastOrNull()
                Key.DirectionDown -> enabled.getOrNull(if (current < 0) 0 else (current + 1) % enabled.size.coerceAtLeast(1))
                else -> enabled.getOrNull(if (current <= 0) enabled.lastIndex else current - 1)
            }); true
        } else {
            val shortcut = when {
                event.key == Key.F2 && !event.isCtrlPressed && !event.isShiftPressed -> DesktopMenuShortcut.EDIT
                event.key == Key.C && event.isCtrlPressed && !event.isShiftPressed -> DesktopMenuShortcut.COPY
                else -> null
            }
            val index = actions.indexOfFirst { it.available && it.shortcut == shortcut && shortcut != null }
            if (index >= 0) { invoke(index); true } else false
        }
    }, shape = RoundedCornerShape(DesktopMenuDefaults.radius), color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = .4f)), shadowElevation = 10.dp) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(DesktopMenuDefaults.padding)) {
            actions.firstOrNull()?.scopeCount?.let { count ->
                Text(stringResource(if (count > 1) Res.string.desktop_menu_selected_count else Res.string.desktop_menu_current_item, *if (count > 1) arrayOf(count) else emptyArray()),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp).testTag("desktop_menu_scope"))
            }
            if (actions.any { it.singleItemOnly && (it.scopeCount ?: 1) > 1 }) {
                Text(stringResource(Res.string.desktop_menu_single_item_only),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp).testTag("desktop_menu_selection_hint"))
            }
            actions.forEachIndexed { index, action ->
                if (index > 0 && (action.group != actions[index - 1].group || action.destructive != actions[index - 1].destructive))
                    HorizontalDivider(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = MaterialTheme.colorScheme.outlineVariant)
                val interactions = remember { MutableInteractionSource() }
                val focused by interactions.collectIsFocusedAsState()
                LaunchedEffect(focused) { if (focused) focusedIndex = index }
                val colors = MaterialTheme.colorScheme
                val foreground = if (action.destructive) colors.error else colors.onSurface
                val tint = if (action.available) foreground else colors.onSurface.copy(alpha = .38f)
                Row(Modifier.fillMaxWidth().focusRequester(requests[index]).clip(RoundedCornerShape(DesktopMenuDefaults.rowRadius))
                    .rowAction(enabled = action.available, interactionSource = interactions, role = Role.Button) { invoke(index) }
                    .heightIn(min = DesktopMenuDefaults.rowHeight).padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesktopMenuDefaults.gap)) {
                    Box(Modifier.size(DesktopMenuDefaults.iconSize)) { action.icon?.let { Icon(it, null, Modifier.size(DesktopMenuDefaults.iconSize), tint = tint) } }
                    Column(Modifier.weight(1f)) {
                        Text(action.label, style = DesktopMenuDefaults.labelStyle(), color = tint)
                    }
                    action.shortcut?.let { Text(it.label, style = MaterialTheme.typography.labelSmall, color = tint) }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
actual fun Modifier.desktopItemClickable(onClick: () -> Unit, onLongClick: (() -> Unit)?,
    onDoubleClick: (() -> Unit)?, onModifiedClick: ((Boolean, Boolean) -> Unit)?, enabled: Boolean,
    desktopInteractionSource: MutableInteractionSource?): Modifier = composed {
    val sequence = LocalDesktopImmediateClickSequence.current
    val click = rememberUpdatedState(onClick)
    val longClick = rememberUpdatedState(onLongClick)
    val doubleClick = rememberUpdatedState(onDoubleClick)
    val modifiedClick = rememberUpdatedState(onModifiedClick)
    val config = LocalViewConfiguration.current
    val row = remember(sequence) { Any() }
    val release = remember(sequence) { arrayOfNulls<DesktopImmediateClickSequence.Click>(1) }
    val immediate = sequence != null && onDoubleClick != null
    DisposableEffect(sequence, row) {
        onDispose { if (sequence?.last?.row === row) sequence.last = null }
    }
    val trackRelease = if (!immediate || sequence == null) Modifier else Modifier.pointerInput(sequence, row, enabled) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val keys = currentEvent.keyboardModifiers
            val primaryClick = enabled && down.type == PointerType.Mouse && currentEvent.buttons.isPrimaryPressed &&
                !keys.isCtrlPressed && !keys.isShiftPressed && !keys.isAltPressed && !keys.isMetaPressed
            if (!primaryClick) {
                sequence.last = null
                return@awaitEachGesture
            }
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (change.changedToUpIgnoreConsumed()) {
                    release[0] = DesktopImmediateClickSequence.Click(row, change.position, change.uptimeMillis)
                    awaitPointerEvent(PointerEventPass.Final)
                    if (release[0] != null) sequence.last = null
                    release[0] = null
                    break
                }
            }
        }
    }
    trackRelease.pointerInput(onModifiedClick != null, enabled) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val keys = currentEvent.keyboardModifiers
            val modified = modifiedClick.value
            if (enabled && currentEvent.buttons.isPrimaryPressed && modified != null && (keys.isCtrlPressed || keys.isShiftPressed)) {
                down.consume()
                val up = waitForUpOrCancellation(pass = PointerEventPass.Initial)
                if (up != null) { up.consume(); modifiedClick.value?.invoke(keys.isCtrlPressed, keys.isShiftPressed) }
            }
        }
    }.combinedClickable(
        interactionSource = desktopInteractionSource,
        indication = null,
        enabled = enabled,
        onClick = {
            if (!immediate || sequence == null) click.value()
            else {
                val current = release[0]
                release[0] = null
                val last = sequence.last
                val matches = current != null && last != null && last.row === row &&
                    current.time - last.time in config.doubleTapMinTimeMillis..config.doubleTapTimeoutMillis &&
                    (current.position - last.position).getDistance() <= config.touchSlop
                sequence.last = if (matches) null else current
                if (matches) doubleClick.value?.invoke() else click.value()
            }
        },
        onLongClick = if (onLongClick == null) null else ({
            sequence?.last = null
            longClick.value?.invoke()
        }),
        onDoubleClick = if (immediate || onDoubleClick == null) null else ({ doubleClick.value?.invoke() }),
    ).pointerHoverIcon(PointerIcon.Hand)
}
