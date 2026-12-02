package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isAltPressed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

/** Ordinary desktop wheel input advances a horizontal strip under the pointer. */
internal fun Modifier.desktopHorizontalWheel(state: ScrollableState): Modifier {
    if (!isDesktopUi) return this
    return pointerInput(state) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val keys = event.keyboardModifiers
                if (event.type != PointerEventType.Scroll || keys.isCtrlPressed || keys.isAltPressed ||
                    keys.isMetaPressed || keys.isShiftPressed) continue
                // Native horizontal/diagonal touchpad input keeps the platform's own handling.
                if (event.changes.any { it.isConsumed || it.type != PointerType.Mouse || it.scrollDelta.x != 0f }) continue
                val delta = event.changes.fold(0f) { total, change -> total + change.scrollDelta.y } * 48.dp.toPx()
                if (delta == 0f || !delta.isFinite()) continue
                // Synchronous consumption preserves rapid wheel ticks and lets parents handle edges.
                if (state.dispatchRawDelta(delta) != 0f) event.changes.forEach { it.consume() }
            }
        }
    }
}
