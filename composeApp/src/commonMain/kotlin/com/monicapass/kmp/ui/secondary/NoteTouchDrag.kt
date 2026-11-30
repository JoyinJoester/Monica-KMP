package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.geometry.Offset
import sh.calvin.reorderable.DragGestureDetector

/** A swipe scrolls. After a long press, moving reorders; lifting in place selects. */
internal fun noteTouchDragDetector(select: () -> Unit) = DragGestureDetector { start, stop, cancel, drag ->
    var origin = Offset.Zero
    var travel = Offset.Zero
    var moving = false
    detectDragGesturesAfterLongPress(
        onDragStart = { origin = it; travel = Offset.Zero; moving = false },
        onDragEnd = { if (moving) stop() else select() },
        onDragCancel = { if (moving) cancel() },
        onDrag = { change, delta ->
            if (moving) drag(change, delta)
            else {
                travel += delta
                if (travel.getDistance() > viewConfiguration.touchSlop) {
                    moving = true
                    start(origin)
                    drag(change, travel)
                }
            }
        },
    )
}
