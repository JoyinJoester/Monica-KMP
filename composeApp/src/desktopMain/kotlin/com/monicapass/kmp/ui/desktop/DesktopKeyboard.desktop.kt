package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

actual val isDesktopUi: Boolean = true

internal actual fun Modifier.desktopCommandDispatcher(router: DesktopCommandRouter, enabled: Boolean): Modifier =
    composed {
        val fallbackFocus = remember { FocusRequester() }
        var hasFocus by remember { mutableStateOf(false) }
        val windowFocused = LocalWindowInfo.current.isWindowFocused
        // Closing search or disposing an editor can leave no focus target. Keep a
        // fallback on the command host without taking focus from a live child.
        LaunchedEffect(enabled, windowFocused, hasFocus) {
            if (enabled && windowFocused && !hasFocus) fallbackFocus.requestFocus()
        }
        this.onPreviewKeyEvent { event ->
            if (!enabled || !windowFocused || event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val command = desktopCommandForKey(event.key, event.isCtrlPressed, event.isShiftPressed, event.isAltPressed, event.isMetaPressed)
            if (command == DesktopCommand.EDIT) false else command?.let(router::execute) ?: false
        }.onKeyEvent { event ->
            // Focused list/row edit actions take precedence over the selected detail.
            enabled && windowFocused && event.type == KeyEventType.KeyDown &&
                desktopCommandForKey(event.key, event.isCtrlPressed, event.isShiftPressed, event.isAltPressed, event.isMetaPressed) == DesktopCommand.EDIT && router.execute(DesktopCommand.EDIT)
        }.focusRequester(fallbackFocus)
            .onFocusChanged { hasFocus = it.hasFocus }
            .focusable(enabled)
    }

/** Exact modifiers keep AltGr, text clipboard/undo and OS shortcuts out of app routing. */
internal fun desktopCommandForKey(key: Key, ctrl: Boolean = false, shift: Boolean = false,
    alt: Boolean = false, meta: Boolean = false): DesktopCommand? {
    if (meta || ctrl && alt) return null
    if (alt) return if (!ctrl && !shift && key == Key.DirectionLeft) DesktopCommand.BACK else null
    if (!ctrl) return if (shift) null else when (key) {
        Key.F1 -> DesktopCommand.HELP
        Key.F2 -> DesktopCommand.EDIT
        Key.F5 -> DesktopCommand.REFRESH
        else -> null
    }
    if (shift) return when (key) {
        Key.Tab -> DesktopCommand.PREVIOUS_PAGE
        Key.N -> DesktopCommand.NEW_FOLDER
        Key.D -> DesktopCommand.CONNECTIONS
        Key.P -> DesktopCommand.COMMANDS
        else -> null
    }
    return when (key) {
        Key.F -> DesktopCommand.SEARCH
        Key.N -> DesktopCommand.NEW
        Key.S -> DesktopCommand.SAVE
        Key.L -> DesktopCommand.LOCK
        Key.R -> DesktopCommand.GENERATE
        Key.H -> DesktopCommand.HISTORY
        Key.Comma -> DesktopCommand.SETTINGS
        Key.Tab -> DesktopCommand.NEXT_PAGE
        Key.K -> DesktopCommand.COMMANDS
        Key.One -> DesktopCommand.DESTINATION_1
        Key.Two -> DesktopCommand.DESTINATION_2
        Key.Three -> DesktopCommand.DESTINATION_3
        Key.Four -> DesktopCommand.DESTINATION_4
        Key.Five -> DesktopCommand.DESTINATION_5
        Key.Six -> DesktopCommand.DESTINATION_6
        Key.Seven -> DesktopCommand.DESTINATION_7
        Key.Eight -> DesktopCommand.DESTINATION_8
        Key.Nine -> DesktopCommand.DESTINATION_9
        else -> null
    }
}

actual fun Modifier.desktopListKeyboardNavigation(
    orderedIds: List<String>, activeId: String?, onActiveChange: (String) -> Unit, onOpen: (String) -> Unit,
    onSelectAll: (() -> Unit)?, onToggleSelection: ((String) -> Unit)?, onRangeSelection: ((String?, String) -> Unit)?,
    onEdit: ((String) -> Unit)?,
    columns: () -> Int, pageSize: () -> Int,
): Modifier = composed {
    var ownFocus by remember { mutableStateOf(false) }
    val commandsEnabled = LocalDesktopCommandsEnabled.current && LocalWindowInfo.current.isWindowFocused
    this.onFocusChanged { ownFocus = it.isFocused }
        .onKeyEvent { event ->
            if (!commandsEnabled || !ownFocus || event.type != KeyEventType.KeyDown || event.isAltPressed || event.isMetaPressed) return@onKeyEvent false
            if (event.isCtrlPressed) {
                if (event.key == Key.A && !event.isShiftPressed && onSelectAll != null) { onSelectAll(); true }
                else false
            } else {
                val move = when (event.key) {
                    Key.DirectionUp, Key.PageUp -> DesktopListMove.PREVIOUS
                    Key.DirectionDown, Key.PageDown -> DesktopListMove.NEXT
                    Key.DirectionLeft -> DesktopListMove.PREVIOUS.takeIf { columns() > 1 }
                    Key.DirectionRight -> DesktopListMove.NEXT.takeIf { columns() > 1 }
                    Key.MoveHome -> DesktopListMove.FIRST
                    Key.MoveEnd -> DesktopListMove.LAST
                    else -> null
                }
                if (move != null) {
                    val step = when (event.key) {
                        Key.PageUp, Key.PageDown -> pageSize()
                        Key.DirectionUp, Key.DirectionDown -> columns()
                        else -> 1
                    }
                    desktopListDestination(orderedIds, activeId, move, step)?.let { destination ->
                        if (event.isShiftPressed) onRangeSelection?.invoke(activeId, destination)
                        onActiveChange(destination)
                    }
                    orderedIds.isNotEmpty()
                } else when (event.key) {
                    Key.Enter, Key.NumPadEnter -> if (!event.isShiftPressed && activeId in orderedIds) { onOpen(checkNotNull(activeId)); true } else false
                    Key.Spacebar -> if (!event.isShiftPressed && activeId in orderedIds && onToggleSelection != null) { onToggleSelection(checkNotNull(activeId)); true } else false
                    Key.F2 -> if (!event.isShiftPressed && onEdit != null) {
                        activeId?.takeIf { it in orderedIds }?.let(onEdit)
                        true
                    } else false
                    else -> false
                }
            }
        }.focusable()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
actual fun DesktopTooltip(text: String, beside: Boolean, content: @Composable () -> Unit) {
    if (text.isBlank()) { content(); return }
    val gap = with(androidx.compose.ui.platform.LocalDensity.current) { 8.dp.roundToPx() }
    val sidePosition = remember(gap) { object : androidx.compose.ui.window.PopupPositionProvider {
        override fun calculatePosition(anchorBounds: androidx.compose.ui.unit.IntRect,
            windowSize: androidx.compose.ui.unit.IntSize, layoutDirection: androidx.compose.ui.unit.LayoutDirection,
            popupContentSize: androidx.compose.ui.unit.IntSize): androidx.compose.ui.unit.IntOffset {
            val left = anchorBounds.left - popupContentSize.width - gap
            val x = (if (left >= 0) left else anchorBounds.right + gap)
                .coerceIn(0, (windowSize.width - popupContentSize.width).coerceAtLeast(0))
            val y = (anchorBounds.top + (anchorBounds.height - popupContentSize.height) / 2)
                .coerceIn(0, (windowSize.height - popupContentSize.height).coerceAtLeast(0))
            return androidx.compose.ui.unit.IntOffset(x, y)
        }
    } }
    TooltipBox(
        positionProvider = if (beside) sidePosition else TooltipDefaults.rememberPlainTooltipPositionProvider(),
        tooltip = {
            PlainTooltip(
                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                containerColor = androidx.compose.material3.MaterialTheme.colorScheme.inverseSurface,
                contentColor = androidx.compose.material3.MaterialTheme.colorScheme.inverseOnSurface,
                shadowElevation = 6.dp,
            ) {
                Text(
                    text = text,
                    modifier = Modifier.widthIn(max = 280.dp),
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                )
            }
        },
        state = rememberTooltipState(),
        focusable = false,
        content = content,
    )
}
