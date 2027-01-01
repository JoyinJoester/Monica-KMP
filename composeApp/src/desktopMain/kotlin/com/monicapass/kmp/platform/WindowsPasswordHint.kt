package com.monicapass.kmp.platform

import com.monicapass.kmp.platform.globalfill.WindowsFillTarget
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.platform.win32.User32
import com.sun.jna.platform.win32.WinDef.RECT
import com.sun.jna.platform.win32.WinUser.GUITHREADINFO
import com.sun.jna.platform.win32.WinUser.GWL_STYLE
import com.sun.jna.ptr.IntByReference
import java.awt.Color
import java.awt.Cursor
import java.awt.Point
import java.awt.Rectangle
import java.awt.Window
import java.awt.geom.RoundRectangle2D
import javax.swing.BorderFactory
import javax.swing.ImageIcon
import javax.swing.JButton
import javax.swing.JWindow
import javax.swing.Timer
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

internal data class NativePasswordField(val window: Long, val pid: Long, val edit: Long, val bounds: Rectangle) {
    fun matches(target: WindowsFillTarget?) = target != null && target.isPasswordField &&
        target.windowHandle == window && target.processId == pid && target.descriptor["nativeFocus"]?.jsonPrimitive?.longOrNull == edit
}

private const val ES_PASSWORD = 0x20
private const val ES_READONLY = 0x800

internal fun isPasswordEdit(name: String, style: Int): Boolean =
    (name.equals("Edit", ignoreCase = true) || name.startsWith("WindowsForms10.EDIT.", ignoreCase = true)) &&
        style and (ES_PASSWORD or ES_READONLY) == ES_PASSWORD

/** Only native control metadata. Browsers expose DOM fields through the extension. */
internal fun focusedPasswordField(): NativePasswordField? {
    val user = User32.INSTANCE
    val window = user.GetForegroundWindow() ?: return null
    val pid = IntByReference()
    val thread = user.GetWindowThreadProcessId(window, pid)
    if (thread == 0 || pid.value <= 0 || pid.value.toLong() == ProcessHandle.current().pid()) return null
    val gui = GUITHREADINFO().apply { cbSize = size() }
    if (!user.GetGUIThreadInfo(thread, gui) || gui.hwndActive != window) return null
    val edit = gui.hwndFocus ?: return null
    val name = CharArray(128)
    if (user.GetClassName(edit, name, name.size) <= 0 || !isPasswordEdit(Native.toString(name), user.GetWindowLong(edit, GWL_STYLE))) return null
    if (!user.IsWindowVisible(edit) || !user.IsWindowEnabled(edit) || user.GetWindowThreadProcessId(edit, null) != thread) return null
    val rect = RECT()
    if (!user.GetWindowRect(edit, rect) || rect.right <= rect.left || rect.bottom <= rect.top) return null
    return NativePasswordField(Pointer.nativeValue(window.pointer), pid.value.toLong(), Pointer.nativeValue(edit.pointer), rect.toRectangle())
}

/** EDT only. The hint never takes focus or contains account data. */
internal class WindowsPasswordHint(
    private val owner: Window,
    private val label: () -> String,
    private val allowed: () -> Boolean,
    private val activate: (NativePasswordField) -> Unit,
) {
    private var popup: JWindow? = null
    private var previous: NativePasswordField? = null
    private val timer = Timer(300) { refresh() }
    private val timeout = Timer(8_000) { hide() }.apply { isRepeats = false }

    fun setActive(active: Boolean) {
        if (active) timer.start() else {
            timer.stop()
            previous = null
            hide()
        }
    }

    fun hide() {
        timeout.stop()
        popup?.dispose()
        popup = null
    }

    private fun refresh() {
        if (!timer.isRunning || !allowed()) return hide()
        val field = focusedPasswordField()
        if (field == previous) return
        previous = field
        hide()
        if (field == null) return
        val screens = desktopPopupDisplays()
        val anchor = desktopTrayPointInAwtCoordinates(Point(field.bounds.centerX.toInt(), field.bounds.y), screens)
        val button = JButton(label(), ImageIcon(DesktopMonicaIcon.sizes.first { it.width == 24 })).apply {
            isFocusable = false
            cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
            iconTextGap = 8
            background = Color(0xEADDFF)
            foreground = Color(0x21005D)
            border = BorderFactory.createEmptyBorder(8, 16, 8, 16)
        }
        val hint = JWindow(owner).apply {
            focusableWindowState = false
            isAutoRequestFocus = false
            isAlwaysOnTop = true
            type = Window.Type.POPUP
            contentPane.add(button)
            pack()
            bounds = desktopAnchoredPopupBounds(anchor, size, screens)
            if (y >= anchor.y) {
                val bottom = desktopTrayPointInAwtCoordinates(Point(field.bounds.centerX.toInt(), field.bounds.maxY.toInt()), screens)
                setLocation(x, bottom.y + 8)
            }
            shape = RoundRectangle2D.Double(0.0, 0.0, width.toDouble(), height.toDouble(), 40.0, 40.0)
        }
        button.addActionListener {
            if (popup !== hint) return@addActionListener
            hide()
            if (allowed() && field == focusedPasswordField()) activate(field)
        }
        popup = hint
        hint.isVisible = true
        timeout.restart()
    }
}
