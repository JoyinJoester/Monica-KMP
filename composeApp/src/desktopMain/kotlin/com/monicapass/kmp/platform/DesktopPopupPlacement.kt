package com.monicapass.kmp.platform

import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.Point
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.MouseInfo
import com.sun.jna.Platform
import kotlin.math.roundToInt

/** AWT screen coordinates: monitor bounds select the display, work area excludes its taskbar. */
internal data class DesktopPopupDisplay(
    val bounds: Rectangle,
    val workArea: Rectangle,
    val deviceBounds: Rectangle = bounds,
    val scaleX: Double = 1.0,
    val scaleY: Double = 1.0,
)

internal fun desktopPopupDisplays(): List<DesktopPopupDisplay> =
    GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map { device ->
        val configuration = device.defaultConfiguration
        val bounds = Rectangle(configuration.bounds)
        val insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration)
        val transform = configuration.defaultTransform
        // Windows AWT keeps physical monitor origins but scales each monitor's extents.
        val deviceBounds = if (Platform.isWindows()) {
            val mode = device.displayMode
            Rectangle(bounds.x, bounds.y, mode.width, mode.height)
        } else Rectangle(bounds)
        DesktopPopupDisplay(bounds, Rectangle(bounds.x + insets.left, bounds.y + insets.top,
            bounds.width - insets.left - insets.right, bounds.height - insets.top - insets.bottom),
            deviceBounds, transform.scaleX, transform.scaleY)
    }

internal fun desktopTrayPointInAwtCoordinates(point: Point, displays: List<DesktopPopupDisplay>): Point {
    val display = displays.firstOrNull { it.deviceBounds.contains(point) &&
        it.bounds.width > 0 && it.bounds.height > 0 &&
        it.scaleX.isFinite() && it.scaleY.isFinite() && it.scaleX > 0 && it.scaleY > 0 }
        ?: return Point(point)
    // Rounding the last physical pixel must not move it onto another monitor.
    return Point(
        (display.bounds.x + ((point.x.toDouble() - display.deviceBounds.x) / display.scaleX).roundToInt())
            .coerceIn(display.bounds.x, display.bounds.x + display.bounds.width - 1),
        (display.bounds.y + ((point.y.toDouble() - display.deviceBounds.y) / display.scaleY).roundToInt())
            .coerceIn(display.bounds.y, display.bounds.y + display.bounds.height - 1),
    )
}

/** Windows TrayIcon events contain physical pixels; ordinary AWT pointer/window bounds do not. */
internal fun desktopTrayClickPosition(point: Point): Point {
    if (!Platform.isWindows()) return Point(point)
    return runCatching { desktopTrayPointInAwtCoordinates(point, desktopPopupDisplays()) }
        .getOrElse { runCatching { MouseInfo.getPointerInfo()?.location }.getOrNull() ?: Point(point) }
}

internal fun desktopAnchoredPopupBounds(
    anchor: Point?,
    requestedSize: Dimension,
    displays: List<DesktopPopupDisplay>,
    fallbackWindow: Rectangle? = null,
): Rectangle {
    val available = displays.filter { it.bounds.width > 0 && it.bounds.height > 0 &&
        it.workArea.width > 0 && it.workArea.height > 0 && it.bounds.intersects(it.workArea) }
    val fallbackCenter = fallbackWindow?.let { Point(it.x + it.width / 2, it.y + it.height / 2) }
    // A tray click can be outside the work area while still inside the correct monitor.
    val display = available.firstOrNull { anchor != null && it.bounds.contains(anchor) }
        ?: available.firstOrNull { fallbackCenter != null && it.bounds.contains(fallbackCenter) }
        ?: available.firstOrNull()
        ?: DesktopPopupDisplay(Rectangle(0, 0, 800, 600), Rectangle(0, 0, 800, 600))
    val area = display.bounds.intersection(display.workArea)
    val marginX = minOf(8, (area.width - 1) / 2)
    val marginY = minOf(8, (area.height - 1) / 2)
    val width = requestedSize.width.coerceIn(1, area.width - 2 * marginX)
    val height = requestedSize.height.coerceIn(1, area.height - 2 * marginY)
    val point = anchor ?: fallbackCenter ?: Point(area.x + area.width / 2, area.y + area.height / 2)
    val above = point.y - 8 - height
    val y = if (above >= area.y + marginY) above else point.y + 8
    return Rectangle(
        (point.x - width / 2).coerceIn(area.x + marginX, area.x + area.width - marginX - width),
        y.coerceIn(area.y + marginY, area.y + area.height - marginY - height),
        width, height,
    )
}

internal fun desktopFillPickerBounds(placement: DesktopFillPlacement, anchor: Point?, size: Dimension,
    displays: List<DesktopPopupDisplay>, savedPosition: Point? = null): Rectangle {
    val initial = desktopAnchoredPopupBounds(anchor, size, displays)
    val display = displays.firstOrNull { it.bounds.contains(if (placement == DesktopFillPlacement.FLOATING && savedPosition != null) savedPosition else anchor ?: initial.location) }
        ?: displays.firstOrNull { it.workArea.intersects(initial) }
    val area = display?.workArea?.takeIf { it.width > 0 && it.height > 0 } ?: Rectangle(0, 0, 800, 600)
    val marginX = minOf(8, (area.width - 1) / 2)
    val marginY = minOf(8, (area.height - 1) / 2)
    val width = size.width.coerceIn(1, area.width - marginX * 2)
    val height = size.height.coerceIn(1, area.height - marginY * 2)
    val right = area.x + area.width - marginX - width
    val bottom = area.y + area.height - marginY - height
    val position = if (placement == DesktopFillPlacement.FLOATING) savedPosition ?: initial.location else Point(right, bottom)
    return Rectangle(position.x.coerceIn(area.x + marginX, right), position.y.coerceIn(area.y + marginY, bottom), width, height)
}
