package com.monicapass.kmp.platform

import com.sun.jna.Native
import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import java.awt.Canvas
import java.awt.Color
import java.awt.Component
import java.awt.Container
import java.awt.Window
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.util.Collections
import java.util.WeakHashMap
import javax.imageio.ImageIO
import javax.swing.JLayeredPane
import javax.swing.JPanel
import javax.swing.JRootPane
import javax.swing.RootPaneContainer

internal const val WINDOWS_D3D_SYNC_LIVE_RESIZE_PROPERTY =
    "skiko.rendering.windows.direct3DSynchronousLiveResize"
internal const val AWT_DISABLE_MIXING_PROPERTY = "sun.awt.disableMixing"

/**
 * Opt into Skiko's synchronous Windows D3D12 live-resize path before SkikoProperties initializes.
 * Respects any explicit system property override passed on the command line.
 */
internal fun configureDesktopRenderingDefaults(isWindows: Boolean = Platform.isWindows()) {
    if (!isWindows) return
    if (System.getProperty(WINDOWS_D3D_SYNC_LIVE_RESIZE_PROPERTY) == null) {
        System.setProperty(WINDOWS_D3D_SYNC_LIVE_RESIZE_PROPERTY, "true")
    }
    // Monica draws overlays inside Compose or in separate windows. AWT needlessly
    // rebuilds the heavyweight canvas clip on every resize for overlapping Swing peers.
    if (System.getProperty(AWT_DISABLE_MIXING_PROPERTY) == null) {
        System.setProperty(AWT_DISABLE_MIXING_PROPERTY, "true")
    }
}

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

private data class AppliedDwmAppearance(val surfaceArgb: Int, val textArgb: Int, val dark: Boolean)

private val appliedDwmAppearance = Collections.synchronizedMap(WeakHashMap<Window, AppliedDwmAppearance>())

internal fun opaqueAwtColor(argb: Int): Color = Color(argb and 0x00FFFFFF)

/**
 * Sync the opaque surface color across the AWT window, Swing root/content panes and SkiaLayer
 * so resize/expose never flashes Swing's default light container or uninitialized canvas fill.
 */
internal fun applyDesktopWindowBackground(window: Window, background: Color) {
    if (window.background != background) window.background = background
    if (window is RootPaneContainer) {
        window.rootPane?.let { syncContainerBackground(it, background) }
    } else {
        syncContainerBackground(window, background)
    }
}

private fun syncContainerBackground(component: Component, background: Color) {
    val className = component.javaClass.name
    if (className == "org.jetbrains.skiko.SkiaLayer") {
        // SkiaLayer.setBackground propagates to HardwareLayer while respecting transparency;
        // guard against redundant sets so SkiaLayer.needRender() is not triggered needlessly.
        if (component.background != background) component.background = background
        return
    }
    if (shouldSyncWindowBackground(component, className) && component.background != background) {
        component.background = background
    }
    if (component is JRootPane) {
        component.layeredPane?.let { syncContainerBackground(it, background) }
        component.contentPane?.let { syncContainerBackground(it, background) }
    }
    if (component is Container) {
        for (child in component.components) {
            syncContainerBackground(child, background)
        }
    }
}

private fun shouldSyncWindowBackground(component: Component, className: String): Boolean =
    component is Window ||
        component is JRootPane ||
        component is JLayeredPane ||
        component is JPanel ||
        component is Canvas ||
        className.startsWith("org.jetbrains.skiko.") ||
        className.startsWith("androidx.compose.")

/** Preserve native resize, snap, system menu and caption buttons while matching the app surface. */
internal fun applyDesktopWindowAppearance(window: Window, surfaceArgb: Int, textArgb: Int, dark: Boolean) {
    applyDesktopWindowBackground(window, opaqueAwtColor(surfaceArgb))
    if (!Platform.isWindows() || !window.isDisplayable) return
    val desired = AppliedDwmAppearance(surfaceArgb, textArgb, dark)
    if (appliedDwmAppearance[window] == desired) return
    val applied = runCatching {
        val handle = Native.getWindowPointer(window)
        fun attribute(key: Int, value: Int) {
            DwmWindowAppearance.instance.DwmSetWindowAttribute(handle, key, IntByReference(value), 4)
        }
        attribute(20, if (dark) 1 else 0) // Windows immersive dark caption.
        attribute(35, windowsColorRef(surfaceArgb))
        attribute(36, windowsColorRef(textArgb))
        attribute(34, windowsColorRef(surfaceArgb))
        true
    }.getOrDefault(false)
    if (applied) appliedDwmAppearance[window] = desired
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
