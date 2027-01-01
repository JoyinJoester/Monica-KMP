package com.monicapass.kmp.platform

import java.awt.AWTEvent
import java.awt.Frame
import java.awt.KeyboardFocusManager
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.AWTEventListener
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.awt.event.WindowEvent
import javax.swing.SwingUtilities

/** Native pickers and dialogs are part of this window's application, not a background transition. */
internal class DesktopAppFocusObserver(
    private val root: Window,
    private val onActivity: (() -> Unit)? = null,
    private val onFocused: (Boolean) -> Unit,
) : AutoCloseable {
    private var attached = false
    private var focused = false
    private val updateFocus: (Boolean) -> Unit = { next ->
        if (attached && next != focused) {
            focused = next
            onFocused(next)
        }
    }
    private val listener = AWTEventListener { event ->
        if (event is WindowEvent) {
            val owned = belongsToRoot(event.window)
            val oppositeOwned = belongsToRoot(event.oppositeWindow) ||
                (owned && event.id == WindowEvent.WINDOW_LOST_FOCUS && WindowsPickerSession.trackFocus(root, updateFocus))
            updateFocus(desktopFocusAfterEvent(event.id, owned, oppositeOwned, focused))
        } else if (focused && event is InputEvent && isDesktopActivity(event.id)) {
            val window = event.component as? Window ?: SwingUtilities.getWindowAncestor(event.component)
            if (belongsToRoot(window)) onActivity?.invoke()
        }
    }

    fun attach() {
        check(!attached)
        attached = true
        focused = belongsToRoot(KeyboardFocusManager.getCurrentKeyboardFocusManager().focusedWindow) &&
            (root !is Frame || root.extendedState and Frame.ICONIFIED == 0)
        onFocused(focused)
        var mask = AWTEvent.WINDOW_FOCUS_EVENT_MASK or AWTEvent.WINDOW_EVENT_MASK
        if (onActivity != null) {
            mask = mask or AWTEvent.KEY_EVENT_MASK or AWTEvent.MOUSE_EVENT_MASK or
                AWTEvent.MOUSE_MOTION_EVENT_MASK or AWTEvent.MOUSE_WHEEL_EVENT_MASK
        }
        Toolkit.getDefaultToolkit().addAWTEventListener(listener, mask)
    }

    private fun belongsToRoot(window: Window?): Boolean = generateSequence(window) { it.owner }.any { it === root }

    override fun close() {
        WindowsPickerSession.stopTracking(root, updateFocus)
        if (attached) { attached = false; Toolkit.getDefaultToolkit().removeAWTEventListener(listener) }
    }
}

internal fun isDesktopActivity(id: Int): Boolean = when (id) {
    KeyEvent.KEY_PRESSED, MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_MOVED,
    MouseEvent.MOUSE_DRAGGED, MouseEvent.MOUSE_WHEEL -> true
    else -> false
}

internal fun desktopFocusAfterEvent(eventId: Int, owned: Boolean, oppositeOwned: Boolean, current: Boolean): Boolean {
    if (!owned) return current
    return when (eventId) {
        WindowEvent.WINDOW_GAINED_FOCUS -> true
        WindowEvent.WINDOW_LOST_FOCUS -> oppositeOwned
        WindowEvent.WINDOW_ICONIFIED -> false
        else -> current
    }
}
