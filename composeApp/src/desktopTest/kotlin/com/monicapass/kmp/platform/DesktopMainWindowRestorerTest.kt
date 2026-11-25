package com.monicapass.kmp.platform

import java.awt.Dialog
import java.awt.EventQueue
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.util.concurrent.TimeUnit
import org.junit.Assume.assumeFalse
import org.junit.Test
import kotlin.test.*

class DesktopMainWindowRestorerTest {
    @Test fun hiddenAndMinimizedWindowsRestoreWithProtectionBeforeExposure() = withFrame { frame ->
        var requests = 0
        var protectedWhileHidden = false
        val restorer = DesktopMainWindowRestorer(frame,
            protectWindow = { if (!frame.isVisible) protectedWhileHidden = true },
            onShowRequested = { requests++ })
        try {
            onEdt { frame.isVisible = false }
            restorer.restore()
            onEdt {
                assertTrue(protectedWhileHidden)
                assertTrue(frame.isVisible)
                assertEquals(1, requests)
                frame.extendedState = Frame.ICONIFIED
            }
            restorer.restore()
            onEdt {
                assertTrue(frame.isVisible)
                assertEquals(0, frame.extendedState and Frame.ICONIFIED)
                assertEquals(2, requests)
            }
        } finally { restorer.close() }
    }

    @Test fun closedRestorerDropsAlreadyQueuedRequestsAndDisposedPeersStayDisposed() = withFrame { frame ->
        var requests = 0
        val restorer = DesktopMainWindowRestorer(frame, {}, { requests++ })
        onEdt {
            frame.isVisible = false
            restorer.restore()
            restorer.close()
        }
        onEdt { assertFalse(frame.isVisible); assertEquals(0, requests); frame.dispose() }
        restorer.restore()
        onEdt { assertFalse(frame.isDisplayable); assertEquals(0, requests) }
    }

    @Test fun restoringTheOwnerKeepsItsExistingModalConfirmationOpen() = withFrame { frame ->
        lateinit var dialog: Dialog
        onEdt {
            dialog = Dialog(frame, "Synthetic confirmation", Dialog.ModalityType.DOCUMENT_MODAL)
            dialog.setSize(160, 100)
            EventQueue.invokeLater { dialog.isVisible = true }
        }
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        var visible = false
        while (!visible && System.nanoTime() < deadline) { onEdt { visible = dialog.isVisible }; if (!visible) Thread.sleep(10) }
        val restorer = DesktopMainWindowRestorer(frame, {}, {})
        try {
            assertTrue(visible)
            restorer.restore()
            onEdt {
                assertTrue(dialog.isVisible)
                assertTrue(dialog.isModal)
                assertSame(frame, dialog.owner)
            }
        } finally { restorer.close(); onEdt { dialog.dispose() } }
    }

    private fun withFrame(block: (Frame) -> Unit) {
        assumeFalse(GraphicsEnvironment.isHeadless())
        lateinit var frame: Frame
        onEdt { frame = Frame("Synthetic window restore"); frame.setSize(200, 140); frame.isVisible = true }
        try { block(frame) } finally { onEdt { frame.dispose() } }
    }

    private fun onEdt(block: () -> Unit) = EventQueue.invokeAndWait(block)
}
