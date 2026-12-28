package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo

/** Commands act on the current page/editor; text selection and clipboard shortcuts stay native. */
enum class DesktopCommand(val shortcut: String) {
    SEARCH("Ctrl+F"), NEW("Ctrl+N"), SAVE("Ctrl+S"), LOCK("Ctrl+L"),
    EDIT("F2"), BACK("Alt+←"), REFRESH("F5"), NEW_FOLDER("Ctrl+Shift+N"),
    GENERATE("Ctrl+R"), HISTORY("Ctrl+H"), SETTINGS("Ctrl+,"), CONNECTIONS("Ctrl+Shift+D"),
    NEXT_PAGE("Ctrl+Tab"), PREVIOUS_PAGE("Ctrl+Shift+Tab"),
    DESTINATION_1("Ctrl+1"), DESTINATION_2("Ctrl+2"), DESTINATION_3("Ctrl+3"),
    DESTINATION_4("Ctrl+4"), DESTINATION_5("Ctrl+5"), DESTINATION_6("Ctrl+6"),
    DESTINATION_7("Ctrl+7"), DESTINATION_8("Ctrl+8"), DESTINATION_9("Ctrl+9"),
    COMMANDS("Ctrl+K"), HELP("F1");

    companion object {
        val destinations = listOf(DESTINATION_1, DESTINATION_2, DESTINATION_3, DESTINATION_4,
            DESTINATION_5, DESTINATION_6, DESTINATION_7, DESTINATION_8, DESTINATION_9)
    }
}

class DesktopCommandRouter {
    private class Registration(val command: DesktopCommand, val enabled: () -> Boolean,
        val canExecute: () -> Boolean, val label: () -> String?, val action: () -> Unit)
    private val handlers = mutableListOf<Registration>()

    fun register(command: DesktopCommand, enabled: () -> Boolean = { true },
        canExecute: () -> Boolean = { true }, label: () -> String? = { null }, action: () -> Unit): () -> Unit {
        val registration = Registration(command, enabled, canExecute, label, action)
        handlers += registration
        return { handlers.remove(registration); Unit }
    }

    fun execute(command: DesktopCommand): Boolean {
        // A disabled editor command must not trigger the page underneath it.
        val handler = handlers.lastOrNull { it.command == command } ?: return false
        if (!handler.enabled() || !handler.canExecute()) return false
        handler.action()
        return true
    }

    fun isAvailable(command: DesktopCommand): Boolean = handlers.lastOrNull { it.command == command }?.enabled?.invoke() == true
    fun label(command: DesktopCommand): String? = handlers.lastOrNull { it.command == command }?.label?.invoke()
}

val LocalDesktopCommandRouter = staticCompositionLocalOf<DesktopCommandRouter?> { null }
val LocalDesktopCommandsEnabled = staticCompositionLocalOf { true }

@Composable
fun DesktopCommandHost(enabled: Boolean = true, modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val router = remember { DesktopCommandRouter() }
    CompositionLocalProvider(LocalDesktopCommandRouter provides router, LocalDesktopCommandsEnabled provides enabled) {
        Box(modifier.desktopCommandDispatcher(router, enabled), content = content)
    }
}

@Composable
fun RegisterDesktopCommand(command: DesktopCommand, enabled: Boolean = true, action: () -> Unit) {
    RegisterLabeledDesktopCommand(command, null, enabled, action)
}

@Composable
fun RegisterLabeledDesktopCommand(command: DesktopCommand, label: String?, enabled: Boolean = true, action: () -> Unit) {
    val router = LocalDesktopCommandRouter.current
    val window = LocalWindowInfo.current
    val hostEnabled = LocalDesktopCommandsEnabled.current
    val currentEnabled by rememberUpdatedState(enabled && hostEnabled)
    val currentAction by rememberUpdatedState(action)
    val currentLabel by rememberUpdatedState(label)
    DisposableEffect(router, command, window) {
        val remove = router?.register(command, enabled = { currentEnabled },
            canExecute = { window.isWindowFocused }, label = { currentLabel }) { currentAction() }
        onDispose { remove?.invoke() }
    }
}

expect val isDesktopUi: Boolean

internal expect fun Modifier.desktopCommandDispatcher(router: DesktopCommandRouter, enabled: Boolean): Modifier

/** The wrapper itself must have focus. Editable descendants keep their own arrows/Control+A. */
expect fun Modifier.desktopListKeyboardNavigation(
    orderedIds: List<String>,
    activeId: String?,
    onActiveChange: (String) -> Unit,
    onOpen: (String) -> Unit,
    onSelectAll: (() -> Unit)? = null,
    onToggleSelection: ((String) -> Unit)? = null,
    onRangeSelection: ((String?, String) -> Unit)? = null,
    onEdit: ((String) -> Unit)? = null,
    columns: () -> Int = { 1 },
    pageSize: () -> Int = { 1 },
): Modifier

internal enum class DesktopListMove { PREVIOUS, NEXT, FIRST, LAST }

internal fun desktopListDestination(orderedIds: List<String>, activeId: String?, move: DesktopListMove, step: Int = 1): String? {
    if (orderedIds.isEmpty()) return null
    val current = orderedIds.indexOf(activeId)
    val index = when (move) {
        DesktopListMove.FIRST -> 0
        DesktopListMove.LAST -> orderedIds.lastIndex
        DesktopListMove.PREVIOUS -> if (current < 0) orderedIds.lastIndex else (current - step.coerceAtLeast(1)).coerceAtLeast(0)
        DesktopListMove.NEXT -> if (current < 0) 0 else (current + step.coerceAtLeast(1)).coerceAtMost(orderedIds.lastIndex)
    }
    return orderedIds[index]
}

@Composable
expect fun DesktopTooltip(text: String, beside: Boolean = false, content: @Composable () -> Unit)
