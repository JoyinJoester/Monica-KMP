package com.monicapass.kmp.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalWindowInfo
import java.awt.KeyEventPostProcessor
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.launch

@Composable
actual fun PlatformBackHandler(enabled: Boolean, onBack: () -> Unit) {
    if (enabled) com.monicapass.kmp.ui.desktop.RegisterDesktopCommand(com.monicapass.kmp.ui.desktop.DesktopCommand.BACK, action = onBack)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnBack by rememberUpdatedState(onBack)
    val windowInfo = LocalWindowInfo.current
    val scope = rememberCoroutineScope()
    DisposableEffect(windowInfo) {
        val remove = DesktopBackActions.register {
            if (currentEnabled && windowInfo.isWindowFocused) {
                scope.launch { currentOnBack() }
                true
            } else {
                false
            }
        }
        onDispose(remove)
    }
}

/** Post-processing gives focused popups and dialogs first refusal of Escape. */
private object DesktopBackActions {
    private val actions = CopyOnWriteArrayList<() -> Boolean>()
    private val processor = KeyEventPostProcessor { event ->
        if (!event.isConsumed && event.id == KeyEvent.KEY_PRESSED && event.keyCode == KeyEvent.VK_ESCAPE) {
            val handled = actions.asReversed().any { it() }
            if (handled) event.consume()
            handled
        } else {
            false
        }
    }

    fun register(action: () -> Boolean): () -> Unit {
        synchronized(this) {
            if (actions.isEmpty()) KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventPostProcessor(processor)
            actions += action
        }
        return {
            synchronized(this) {
                actions -= action
                if (actions.isEmpty()) KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventPostProcessor(processor)
            }
        }
    }
}
