package com.monicapass.kmp.platform

import com.sun.jna.Native
import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import java.awt.Color
import java.awt.Window
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

/** Use the same bundled Monica artwork for the running window, tray and native launcher. */
internal object DesktopMonicaIcon {
    val image: BufferedImage by lazy {
        checkNotNull(DesktopMonicaIcon::class.java.getResourceAsStream("/icons/monica.png")).use {
            checkNotNull(ImageIO.read(it))
        }
    }
    val sizes: List<BufferedImage> by lazy {
        listOf(16, 24, 32, 48, 64, 128, 256).map { size ->
            BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB).apply {
                val graphics = createGraphics()
                try {
                    graphics.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                        java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                    graphics.drawImage(image, 0, 0, size, size, null)
                } finally { graphics.dispose() }
            }
        }
    }
}

private interface DwmWindowAppearance : StdCallLibrary {
    fun DwmSetWindowAttribute(window: Pointer, attribute: Int, value: IntByReference, bytes: Int): Int
    companion object {
        val instance: DwmWindowAppearance by lazy { Native.load("dwmapi", DwmWindowAppearance::class.java) }
    }
}

internal fun windowsColorRef(argb: Int): Int =
    ((argb ushr 16) and 0xff) or (argb and 0xff00) or ((argb and 0xff) shl 16)

/** Preserve native resize, snap, system menu and caption buttons while matching the app surface. */
internal fun applyDesktopWindowAppearance(window: Window, surfaceArgb: Int, textArgb: Int, dark: Boolean) {
    val background = Color(surfaceArgb, true)
    if (window.background != background) window.background = background
    if (!Platform.isWindows() || !window.isDisplayable) return
    runCatching {
        val handle = Native.getWindowPointer(window)
        fun attribute(key: Int, value: Int) {
            DwmWindowAppearance.instance.DwmSetWindowAttribute(handle, key, IntByReference(value), 4)
        }
        attribute(20, if (dark) 1 else 0) // Windows immersive dark caption.
        attribute(35, windowsColorRef(surfaceArgb))
        attribute(36, windowsColorRef(textArgb))
        attribute(34, windowsColorRef(surfaceArgb))
    }
}

/** Let the Windows compositor smooth the outer edge; regions have binary, jagged edges. */
internal fun roundDesktopPopup(window: Window, radius: Double) {
    if (window.width <= 0 || window.height <= 0) return
    if (Platform.isWindows()) {
        val nativeRounded = runCatching {
            window.shape = null
            // Apply the preference before showing the popup and installing its focus listener.
            if (!window.isDisplayable) window.addNotify()
            DwmWindowAppearance.instance.DwmSetWindowAttribute(Native.getWindowPointer(window),
                33, IntByReference(2), 4) >= 0 // DWMWA_WINDOW_CORNER_PREFERENCE / DWMWCP_ROUND.
        }.getOrDefault(false)
        if (nativeRounded) return
    }
    // Older Windows and other desktops retain the existing non-rectangular popup.
    runCatching {
        window.shape = RoundRectangle2D.Double(0.0, 0.0, window.width.toDouble(), window.height.toDouble(),
            radius * 2, radius * 2)
    }
}
