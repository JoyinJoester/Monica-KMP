package com.monicapass.kmp.platform

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import java.awt.BasicStroke
import java.awt.GraphicsDevice
import java.awt.Point
import java.awt.Rectangle
import java.awt.Window
import java.awt.geom.Arc2D
import java.awt.geom.Area
import java.awt.geom.Ellipse2D
import kotlin.math.*

internal const val WHEEL_SIZE = 448
internal const val WHEEL_COUNT = 8
private const val STEP = 360f / WHEEL_COUNT
private const val MAX_FAN = 78f
internal const val RIM = 166f
internal const val INNER = 82f
internal const val OUTER = 155f
internal const val ACTIVE = 159f
internal const val FAN_RADIUS = 192f
internal const val FAN_STROKE = 60f
internal const val FAN_INSET = 8.8f
internal const val CHILD_INNER = 164f
internal const val CHILD_OUTER = 211f

internal fun pointerMenuBounds(point: Point?, size: Int, displays: List<DesktopPopupDisplay>, owner: Rectangle): Rectangle {
    val anchor = point ?: Point(owner.centerX.toInt(), owner.centerY.toInt())
    val areas = displays.filter { it.bounds.intersects(it.workArea) }
    val display = areas.firstOrNull { it.bounds.contains(anchor) } ?: areas.firstOrNull()
    val area = display?.let { it.bounds.intersection(it.workArea) } ?: Rectangle(0, 0, 800, 600)
    val side = minOf(size, area.width, area.height).coerceAtLeast(1)
    return Rectangle((anchor.x - side / 2).coerceIn(area.x, area.x + area.width - side),
        (anchor.y - side / 2).coerceIn(area.y, area.y + area.height - side), side, side)
}

internal fun Window.applyPointerMenuShape(fan: WheelArc?) {
    if (graphicsConfiguration.device.isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSPARENT)) {
        shape = pointerMenuShape(width, fan)
    }
}

// A shaped native window keeps the desktop visible and clickable outside the wheel.
internal fun pointerMenuShape(side: Int, fan: WheelArc?): Area {
    val scale = side.toDouble() / WHEEL_SIZE
    val inset = (WHEEL_SIZE / 2 - RIM) * scale
    val area = Area(Ellipse2D.Double(inset, inset, side - 2 * inset, side - 2 * inset))
    if (fan != null) {
        val radius = FAN_RADIUS * scale
        val origin = side / 2.0 - radius
        val arc = Arc2D.Double(origin, origin, radius * 2, radius * 2,
            -(fan.start + FAN_INSET).toDouble(), -(fan.sweep - 2 * FAN_INSET).toDouble(), Arc2D.OPEN)
        val rim = BasicStroke((FAN_STROKE * scale).toFloat(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        area.add(Area(rim.createStrokedShape(arc)))
    }
    return area
}

internal fun wheelAngle(index: Int) = -90f + index * STEP
internal fun polar(radius: Float, angle: Float): Offset {
    val radians = Math.toRadians(angle.toDouble())
    return Offset(cos(radians).toFloat() * radius, sin(radians).toFloat() * radius)
}

internal data class WheelArc(val start: Float, val sweep: Float) {
    val middle get() = start + sweep / 2
    fun contains(angle: Float) = (angle - start + 720f) % 360f < sweep

    fun path(inner: Float, outer: Float, rounding: Float, expansion: Float = 0f): Path = Path().apply {
        val end = start + sweep
        val half = Math.toRadians(sweep / 2.0)
        val sine = sin(half).toFloat()
        val cosine = cos(half).toFloat()
        // Limit the outer fillets so their tangent points never cross as a sector narrows.
        val radius = minOf(rounding, (outer - inner) / 2f, outer * sine / (1f + sine))
        val track = outer - radius
        val turn = Math.toDegrees(asin((radius / track).toDouble())).toFloat()
        arcTo(Rect(Offset.Zero, outer), start + turn, (sweep - 2 * turn).coerceAtLeast(0f), true)
        arcTo(Rect(polar(track, end - turn), radius), end - turn, 90f + turn, false)

        // A straight inner edge at rest bends around the hub as the card expands.
        val corner = minOf(radius * 0.7f, inner * sine / (1f - sine))
        val flatSide = (inner + corner - corner * sine) / cosine
        val curvedSide = sqrt(inner * (inner + 2f * corner))
        val side = flatSide + (curvedSide - flatSide) * expansion
        val depth = side * cosine + corner * sine
        val width = side * sine - corner * cosine
        val bend = atan2(width, depth) * expansion
        val degrees = Math.toDegrees(bend.toDouble()).toFloat()
        val endCenter = polar(depth, middle) + polar(width, middle + 90f)
        val startCenter = polar(depth, middle) - polar(width, middle + 90f)
        val cornerSweep = 90f - sweep / 2f + degrees
        arcTo(Rect(endCenter, corner), end + 90f, cornerSweep, false)
        val control = polar(depth + width * tan(bend) - corner / cos(bend), middle)
        val tip = startCenter - polar(corner, middle - degrees)
        quadraticTo(control.x, control.y, tip.x, tip.y)
        arcTo(Rect(startCenter, corner), middle - degrees + 180f, cornerSweep, false)
        arcTo(Rect(polar(track, start + turn), radius), start - 90f, 90f + turn, false)
        close()
    }
}

// Neighbouring sectors share animated boundaries. Hit testing follows the visible arcs.
internal fun wheelArcs(weights: List<Float>): List<WheelArc> {
    fun edge(index: Int): Float {
        fun weight(offset: Int) = weights[(index + offset).mod(WHEEL_COUNT)]
        return wheelAngle(index) - STEP / 2 + (weight(-1) - weight(0)) * 16.5f +
            (weight(-2) - weight(1)) * 6f
    }
    return List(WHEEL_COUNT) { index -> WheelArc(edge(index) + 1.45f, edge(index + 1) - edge(index) - 2.9f) }
}

internal fun childFan(parent: Int?, count: Int): WheelArc? {
    if (parent == null || count == 0) return null
    val span = min(34f * count, MAX_FAN) + 4f
    return WheelArc(wheelAngle(parent) - span / 2, span)
}

internal fun childArcs(fan: WheelArc?, count: Int): List<WheelArc> {
    if (fan == null || count == 0) return emptyList()
    val step = (fan.sweep - 4f) / count
    return List(count) { WheelArc(fan.start + 2f + it * step + 0.9f, step - 1.8f) }
}

internal data class WheelSelection(val parent: Int, val child: Int? = null)

internal fun wheelHit(offset: Offset, arcs: List<WheelArc>, parent: Int?, children: List<WheelArc>): WheelSelection? {
    val radius = offset.getDistance()
    if (radius < INNER || radius > CHILD_OUTER) return null
    val angle = Math.toDegrees(atan2(offset.y, offset.x).toDouble()).toFloat()
    if (radius >= CHILD_INNER) {
        if (parent == null) return null
        val child = children.indexOfFirst { it.contains(angle) }
        return if (child < 0) null else WheelSelection(parent, child)
    }
    val index = arcs.indexOfFirst { it.contains(angle) }
    if (index < 0 || radius > (if (index == parent) ACTIVE else OUTER)) return null
    return WheelSelection(index)
}
