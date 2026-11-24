package com.monicapass.kmp.platform

import java.awt.AWTEvent
import java.awt.Frame
import java.awt.KeyboardFocusManager
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.AWTEventListener
import java.awt.event.WindowEvent

/** Native pickers and dialogs are part of this window's application, not a background transition. */
internal class DesktopAppFocusObserver(private val root: Window, private val onFocused: (Boolean) -> Unit) : AutoCloseable {
    private var attached = false
    private var focused = false
    private val listener = AWTEventListener { event ->
        if (event is WindowEvent) {
            val next = desktopFocusAfterEvent(event.id, belongsToRoot(event.window), belongsToRoot(event.oppositeWindow), focused)
            if (next != focused) { focused = next; onFocused(next) }
        }
    }

    fun attach() {
        check(!attached)
        attached = true
        focused = belongsToRoot(KeyboardFocusManager.getCurrentKeyboardFocusManager().focusedWindow) &&
            (root !is Frame || root.extendedState and Frame.ICONIFIED == 0)
        onFocused(focused)
        Toolkit.getDefaultToolkit().addAWTEventListener(listener, AWTEvent.WINDOW_FOCUS_EVENT_MASK or AWTEvent.WINDOW_EVENT_MASK)
    }

    private fun belongsToRoot(window: Window?): Boolean = generateSequence(window) { it.owner }.any { it === root }

    override fun close() {
        if (attached) { attached = false; Toolkit.getDefaultToolkit().removeAWTEventListener(listener) }
    }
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
