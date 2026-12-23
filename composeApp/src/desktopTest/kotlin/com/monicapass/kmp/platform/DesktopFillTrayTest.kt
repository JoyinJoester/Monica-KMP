package com.monicapass.kmp.platform

import java.awt.EventQueue
import java.awt.Canvas
import java.awt.GraphicsEnvironment
import java.awt.Point
import java.awt.TrayIcon
import java.awt.event.ActionEvent
import java.awt.event.MouseEvent
import org.junit.Test
import kotlin.test.*

/** Fake tray backend: no OS tray icon or native window is installed by these tests. */
class DesktopFillTrayTest {
    @Test fun defaultTrayActivationOpensTheMainWindowWhileFillRemainsInTheMenu() {
        if (GraphicsEnvironment.isHeadless()) return
        val backend = Backend(true)
        val actions = mutableListOf<String>()
        val tray = DesktopFillTray(DesktopFillTrayLabels(), { actions += "fill" }, { actions += "open" },
            {}, {}, {}, backend, onSearch = { actions += "search" })
        try {
            assertTrue(tray.start())
            val icon = assertNotNull(backend.icon)
            EventQueue.invokeAndWait {
                icon.actionListeners.forEach { it.actionPerformed(ActionEvent(icon, ActionEvent.ACTION_PERFORMED, "restore-hidden-main")) }
            }
            assertEquals(listOf("open"), actions)
            EventQueue.invokeAndWait {
                val fill = icon.popupMenu.getItem(0)
                fill.actionListeners.forEach { it.actionPerformed(ActionEvent(fill, ActionEvent.ACTION_PERFORMED, "explicit-fill")) }
            }
            EventQueue.invokeAndWait {
                val search = icon.popupMenu.getItem(2)
                search.actionListeners.forEach { it.actionPerformed(ActionEvent(search, ActionEvent.ACTION_PERFORMED, "search")) }
            }
            assertEquals(listOf("open", "fill", "search"), actions)
        } finally { tray.close() }
    }

    @Test fun unsupportedTrayDoesNotPublishAnIconAndClosingIsIdempotent() {
        val backend = Backend(false)
        val tray = DesktopFillTray(DesktopFillTrayLabels(), {}, {}, {}, {}, {}, backend)
        assertFalse(tray.start())
        tray.close()
        tray.close()
        assertFalse(tray.isStarted)
        assertEquals(0, backend.added)
        assertEquals(0, backend.removed)
    }

    @Test fun menuAndDefaultActionOnlyDispatchConfiguredCallbacksAndCloseRevokesThem() {
        if (GraphicsEnvironment.isHeadless()) return
        val backend = Backend(true)
        val actions = mutableListOf<String>()
        val tray = DesktopFillTray(DesktopFillTrayLabels(), { actions += "fill" }, { actions += "open" },
            { actions += "lock" }, { actions += "exit" }, {}, backend)
        try {
            assertTrue(tray.start())
            assertTrue(tray.start())
            assertEquals(1, backend.added)
            val icon = assertNotNull(backend.icon)
            EventQueue.invokeAndWait {
                icon.actionListeners.forEach { it.actionPerformed(ActionEvent(icon, ActionEvent.ACTION_PERFORMED, "synthetic-default")) }
                listOf(0, 1, 3, 4).forEach { index ->
                    val item = icon.popupMenu.getItem(index)
                    item.actionListeners.forEach { it.actionPerformed(ActionEvent(item, ActionEvent.ACTION_PERFORMED, "synthetic-menu")) }
                }
            }
            assertEquals(listOf("open", "fill", "open", "lock", "exit"), actions)
            tray.close()
            EventQueue.invokeAndWait {
                icon.actionListeners.forEach { it.actionPerformed(ActionEvent(icon, ActionEvent.ACTION_PERFORMED, "stale-default")) }
                val item = icon.popupMenu.getItem(0)
                item.actionListeners.forEach { it.actionPerformed(ActionEvent(item, ActionEvent.ACTION_PERFORMED, "stale-menu")) }
            }
            assertEquals(5, actions.size)
            assertEquals(1, backend.removed)
            assertFalse(tray.start())
        } finally { tray.close() }
    }

    @Test fun liveLabelUpdatesPreserveOnlyLocalMenuTextAndCleanupDetachesTheIcon() {
        if (GraphicsEnvironment.isHeadless()) return
        val backend = Backend(true)
        val tray = DesktopFillTray(DesktopFillTrayLabels(), {}, {}, {}, {}, {}, backend)
        try {
            assertTrue(tray.start())
            tray.updateLabels(DesktopFillTrayLabels("Monica 合成入口", "辅助填写", "打开 Monica", "锁定", "退出"))
            val icon = assertNotNull(backend.icon)
            assertEquals("Monica 合成入口", icon.toolTip)
            assertEquals("辅助填写", icon.popupMenu.getItem(0).label)
            assertEquals("打开 Monica", icon.popupMenu.getItem(1).label)
            assertEquals("锁定", icon.popupMenu.getItem(3).label)
            assertEquals("退出", icon.popupMenu.getItem(4).label)
            assertTrue(icon.isImageAutoSize)
        } finally { tray.close() }
        assertEquals(1, backend.removed)
        assertNull(backend.icon)
    }

    @Test fun customMenuHasNoLegacyPopupAndEachRightClickDispatchesOnceWithCloseRevokingEveryListener() {
        if (GraphicsEnvironment.isHeadless()) return
        val backend = Backend(true)
        val actions = mutableListOf<String>()
        val anchors = mutableListOf<Point>()
        val tray = DesktopFillTray(DesktopFillTrayLabels(), { actions += "fill" }, { actions += "open" }, {}, {},
            { actions += "capture" }, backend, onShowMenu = { actions += "menu"; anchors += it },
            menuAnchor = { point -> Point(point) })
        try {
            assertTrue(tray.start())
            val icon = assertNotNull(backend.icon)
            assertNull(icon.popupMenu)
            EventQueue.invokeAndWait {
                val source = Canvas()
                fun click(pressPopup: Boolean, releasePopup: Boolean, button: Int, point: Point) {
                    val press = MouseEvent(source, MouseEvent.MOUSE_PRESSED, 1, 0, 4, 6,
                        point.x, point.y, 1, pressPopup, button)
                    val release = MouseEvent(source, MouseEvent.MOUSE_RELEASED, 2, 0, 4, 6,
                        point.x + 20, point.y + 30, 1, releasePopup, button)
                    icon.mouseListeners.forEach { it.mousePressed(press); it.mouseReleased(release) }
                }
                click(true, true, MouseEvent.BUTTON3, Point(1400, 1000))
                click(false, true, MouseEvent.BUTTON3, Point(500, 700))
                click(false, true, MouseEvent.BUTTON1, Point(-600, 400))
                click(false, false, MouseEvent.BUTTON1, Point(300, 500))
                icon.actionListeners.forEach { it.actionPerformed(ActionEvent(icon, ActionEvent.ACTION_PERFORMED, "synthetic-default")) }
            }
            assertEquals(listOf("capture", "menu", "capture", "menu", "capture", "menu", "capture", "open"), actions)
            assertEquals(listOf(Point(1400, 1000), Point(500, 700), Point(-580, 430)), anchors)
            tray.updateLabels(DesktopFillTrayLabels(tooltip = "Monica · Ctrl+Alt+Space"))
            assertEquals("Monica · Ctrl+Alt+Space", icon.toolTip)
            assertNull(icon.popupMenu)
            tray.close()
            EventQueue.invokeAndWait {
                val event = MouseEvent(Canvas(), MouseEvent.MOUSE_PRESSED, 3, 0, 0, 0, 1, true, MouseEvent.BUTTON3)
                icon.mouseListeners.forEach { it.mousePressed(event); it.mouseReleased(event) }
                icon.actionListeners.forEach { it.actionPerformed(ActionEvent(icon, ActionEvent.ACTION_PERFORMED, "stale-default")) }
            }
            assertEquals(8, actions.size)
            assertEquals(3, anchors.size)
            assertEquals(1, backend.removed)
        } finally { tray.close() }
    }

    private class Backend(private val supported: Boolean) : DesktopFillTrayBackend {
        var added = 0
        var removed = 0
        var icon: TrayIcon? = null
        override fun isSupported(): Boolean = supported
        override fun add(icon: TrayIcon): Boolean { assertTrue(EventQueue.isDispatchThread()); added++; this.icon = icon; return true }
        override fun remove(icon: TrayIcon) { assertTrue(EventQueue.isDispatchThread()); assertSame(this.icon, icon); removed++; this.icon = null }
    }
}
