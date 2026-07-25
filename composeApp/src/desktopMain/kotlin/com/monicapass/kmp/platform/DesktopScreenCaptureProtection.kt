package com.monicapass.kmp.platform

import com.sun.jna.Native
import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.win32.StdCallLibrary
import java.awt.Window

private interface User32ScreenAffinity : StdCallLibrary {
    fun SetWindowDisplayAffinity(hwnd: Pointer, affinity: Int): Boolean

    companion object {
        val INSTANCE: User32ScreenAffinity = Native.load("user32", User32ScreenAffinity::class.java)
    }
}

actual fun setPlatformScreenCaptureProtection(window: Any, enabled: Boolean): Boolean {
    if (!Platform.isWindows()) return false
    val awtWindow = window as? Window ?: return false
    val hwnd = runCatching { Native.getWindowPointer(awtWindow) }.getOrNull() ?: return false
    return runCatching {
        User32ScreenAffinity.INSTANCE.SetWindowDisplayAffinity(
            hwnd,
            if (enabled) WDA_EXCLUDEFROMCAPTURE else WDA_NONE,
        )
    }.getOrDefault(false)
}

private const val WDA_NONE = 0x0
private const val WDA_EXCLUDEFROMCAPTURE = 0x11
