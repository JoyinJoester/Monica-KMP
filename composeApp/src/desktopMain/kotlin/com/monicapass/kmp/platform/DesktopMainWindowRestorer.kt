package com.monicapass.kmp.platform

import java.awt.Dialog
import java.awt.EventQueue
import java.awt.Frame
import java.awt.KeyboardFocusManager
import java.awt.Window
import java.util.concurrent.atomic.AtomicBoolean

/** Restore both Compose visibility and the native AWT peer before requesting focus. */
internal class DesktopMainWindowRestorer(
    private val window: Window,
    private val protectWindow: () -> Unit,
    private val onShowRequested: () -> Unit,
) : AutoCloseable {
    private val closed = AtomicBoolean(false)

    fun restore() {
        if (closed.get()) return
        EventQueue.invokeLater {
            if (closed.get() || !window.isDisplayable) return@invokeLater
            // Apply the current lock/capture policy before any native restore can expose a frame.
            protectWindow()
            onShowRequested()
            (window as? Frame)?.let { it.extendedState = it.extendedState and Frame.ICONIFIED.inv() }
            window.isVisible = true
            protectWindow()
            window.toFront()
            val active = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
            val modal = active?.takeIf { candidate ->
                candidate is Dialog && candidate.isModal && candidate.isVisible &&
                    generateSequence(candidate.owner) { it.owner }.any { it === window }
            } ?: window.ownedWindows.filterIsInstance<Dialog>().firstOrNull { it.isModal && it.isVisible }
            (modal ?: window).apply { toFront(); requestFocus() }
        }
    }

    override fun close() { closed.set(true) }
}
