package com.monicapass.kmp.platform

import com.sun.jna.Native
import com.sun.jna.platform.win32.Kernel32
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.HWND
import com.sun.jna.platform.win32.WinUser
import java.awt.Component
import java.awt.KeyboardFocusManager
import java.awt.Window
import java.io.File
import javax.swing.SwingUtilities
import javax.swing.Timer
import javax.swing.UIManager
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine

/** Windows owns the modal loop on a short-lived STA. Keep AWT responsive to lock and cancellation. */
internal class WindowsPickerSession private constructor(
    private val root: Window,
    private val continuation: CancellableContinuation<Selection?>,
) {
    class Selection(val file: File?)

    private val user = User32.INSTANCE
    private val rootHandle = HWND(Native.getWindowPointer(root))
    @Volatile private var threadId = 0
    private val timer = Timer(80) {
        if (!root.isShowing) continuation.cancel()
        if (!continuation.isActive) closeDialog()
        notifyFocus()
    }
    private val onFocusChange = mutableSetOf<(Boolean) -> Unit>()

    private fun notifyFocus() {
        val focused = ownsForeground()
        // A lock notification can detach an observer while callbacks are running.
        onFocusChange.toList().forEach { it(focused) }
    }

    private fun ownsForeground(): Boolean {
        val foreground = user.GetForegroundWindow() ?: return false
        return root.isShowing && user.GetAncestor(foreground, WinUser.GA_ROOTOWNER) == rootHandle
    }

    private fun closeDialog() {
        val id = threadId
        if (id == 0) return
        user.EnumThreadWindows(id, { window, _ ->
            val name = CharArray(32)
            user.GetClassName(window, name, name.size)
            if (Native.toString(name) == "#32770" && user.GetAncestor(window, WinUser.GA_ROOTOWNER) == rootHandle) {
                user.PostMessage(window, WinUser.WM_CLOSE, null, null)
            }
            true
        }, null)
    }

    private fun start(request: WindowsFileDialog, remember: (File) -> Unit) {
        val focused = KeyboardFocusManager.getCurrentKeyboardFocusManager().focusedWindow
        val owner = focused?.takeIf { generateSequence(it) { w -> w.owner }.any { w -> w === root } } ?: root
        val handle = HWND(Native.getWindowPointer(owner))
        val allFiles = UIManager.getString("FileChooser.acceptAllFileFilterText") ?: "*.*"
        thread(name = "monica-file-picker", isDaemon = true) {
            var shown = false
            val result = runCatching {
                threadId = Kernel32.INSTANCE.GetCurrentThreadId()
                Selection(request.show(handle, allFiles, active = { continuation.isActive }, remember) { shown = true })
            }
            threadId = 0
            SwingUtilities.invokeLater {
                timer.stop()
                sessions.remove(root)
                if (!root.isShowing) continuation.cancel()
                notifyFocus()
                if (continuation.isActive) {
                    if (!shown && result.isFailure) continuation.resume(null) else continuation.resumeWith(result)
                }
            }
        }
        sessions[root] = this
        timer.start()
    }

    companion object {
        // Accessed exclusively on the event dispatch thread. Null means native setup was unavailable.
        private val sessions = mutableMapOf<Window, WindowsPickerSession>()

        suspend fun pick(owner: Component, request: WindowsFileDialog, remember: (File) -> Unit): Selection? =
            suspendCancellableCoroutine { continuation ->
                SwingUtilities.invokeLater {
                    if (!continuation.isActive) return@invokeLater
                    val root = owner as? Window ?: SwingUtilities.getWindowAncestor(owner)
                    when {
                        root == null -> continuation.resume(null)
                        !root.isShowing || root in sessions -> continuation.resume(Selection(null))
                        else -> try {
                            WindowsPickerSession(root, continuation).start(request, remember)
                        } catch (_: LinkageError) {
                            continuation.resume(null)
                        } catch (failure: Exception) {
                            continuation.resumeWith(Result.failure(failure))
                        }
                    }
                }
            }

        fun trackFocus(root: Window, observer: (Boolean) -> Unit): Boolean {
            val picker = sessions[root] ?: return false
            picker.onFocusChange.add(observer)
            return picker.ownsForeground()
        }

        fun stopTracking(root: Window, observer: (Boolean) -> Unit) {
            sessions[root]?.onFocusChange?.remove(observer)
        }

        fun cancel(root: Window) {
            if (SwingUtilities.isEventDispatchThread()) sessions[root]?.continuation?.cancel()
            else SwingUtilities.invokeLater { cancel(root) }
        }
    }
}
