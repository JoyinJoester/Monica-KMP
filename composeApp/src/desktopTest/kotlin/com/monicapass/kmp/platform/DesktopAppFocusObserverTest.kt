package com.monicapass.kmp.platform

import java.awt.event.WindowEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import kotlin.test.*

class DesktopAppFocusObserverTest {
    @Test fun inputExtendsIdleTimeButWindowAndHoverNotificationsDoNot() {
        assertTrue(isDesktopActivity(KeyEvent.KEY_PRESSED))
        assertTrue(isDesktopActivity(MouseEvent.MOUSE_PRESSED))
        assertTrue(isDesktopActivity(MouseEvent.MOUSE_WHEEL))
        assertTrue(isDesktopActivity(MouseEvent.MOUSE_MOVED))
        assertTrue(isDesktopActivity(MouseEvent.MOUSE_DRAGGED))
        assertFalse(isDesktopActivity(MouseEvent.MOUSE_ENTERED))
        assertFalse(isDesktopActivity(WindowEvent.WINDOW_ACTIVATED))
    }
    @Test fun movingThroughOwnedDialogsKeepsTheApplicationForeground() {
        var focused = true
        focused = desktopFocusAfterEvent(WindowEvent.WINDOW_LOST_FOCUS, true, true, focused)
        assertTrue(focused, "Main to its picker must not discard an editor or start the background timer")
        focused = desktopFocusAfterEvent(WindowEvent.WINDOW_GAINED_FOCUS, true, true, focused)
        focused = desktopFocusAfterEvent(WindowEvent.WINDOW_LOST_FOCUS, true, true, focused)
        assertTrue(focused, "An owned dialog returning to the main window stays foreground")
    }
    @Test fun leavingAnOwnedDialogForAnotherApplicationStillHidesAndLocks() {
        val background = desktopFocusAfterEvent(WindowEvent.WINDOW_LOST_FOCUS, true, false, true)
        assertFalse(background)
        assertTrue(desktopFocusAfterEvent(WindowEvent.WINDOW_GAINED_FOCUS, true, false, background))
    }
    @Test fun unrelatedWindowEventsCannotAuthorizeOrHideThisApplication() {
        assertFalse(desktopFocusAfterEvent(WindowEvent.WINDOW_GAINED_FOCUS, false, true, false))
        assertTrue(desktopFocusAfterEvent(WindowEvent.WINDOW_LOST_FOCUS, false, false, true))
        assertFalse(desktopFocusAfterEvent(WindowEvent.WINDOW_ICONIFIED, true, false, true))
    }
}
