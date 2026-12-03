package com.monicapass.kmp.ui

import android.app.UiAutomation
import android.graphics.Rect
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.monicapass.kmp.MainActivity
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.platform.AndroidVaultRuntime
import com.monicapass.kmp.vault.VaultCreateResult
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import kotlin.test.*

@RunWith(AndroidJUnit4::class)
class AndroidNoteDragDeviceTest {
    @Test fun wholeCardLongPressDragsWithoutSelectionAndStationaryHoldSelects() = runBlocking<Unit> {
        val i = InstrumentationRegistry.getInstrumentation()
        val ctx = i.targetContext
        val user = Process.myUid() / 100_000
        val args = InstrumentationRegistry.getArguments()
        require(ctx.packageName == "com.monicapass.kmp.parityux" && user > 0 &&
            args.getString("recoveryFixture") == "true" && args.getString("fixtureUserId") == user.toString())
        val vault = AndroidVaultRuntime.get(ctx)
        require(!vault.hasVault()) { "Requires a new isolated test user." }
        val pass = "Synthetic-Touch-Notes!"
        assertEquals(VaultCreateResult.Success, vault.create(pass))
        for ((id, title) in listOf("a" to "Travel fixture", "b" to "Reading fixture")) {
            vault.saveSecureItem(VaultSecureItem(id, VaultSecureItemType.NOTE, title, note = VaultNoteData("Synthetic note body")), 1)
        }
        vault.saveUiPreferences(VaultUiPreferences(defaultsVersion = 3, language = "en", quickSetupCompleted = true,
            destinationOrder = listOf("PASSWORDS", "NOTES", "SETTINGS"), navigationDestinationOrder = listOf("PASSWORDS", "NOTES", "SETTINGS"),
            reduceAnimations = true, noteGridMode = true, noteTileOrder = listOf("a", "b")))
        vault.lock()
        val ui = i.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        fun nodes(): List<AccessibilityNodeInfo> {
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            ui.rootInActiveWindow?.let(queue::addLast)
            val result = mutableListOf<AccessibilityNodeInfo>()
            while (queue.isNotEmpty() && result.size < 800) {
                val n = queue.removeFirst()
                if (n.packageName != ctx.packageName) continue
                result += n
                for (j in 0 until n.childCount) n.getChild(j)?.let(queue::addLast)
            }
            return result.filter { it.isVisibleToUser }
        }
        fun waitNode(label: String, match: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
            val end = SystemClock.elapsedRealtime() + 15_000
            while (SystemClock.elapsedRealtime() < end) {
                nodes().firstOrNull(match)?.let { return it }
                SystemClock.sleep(70)
            }
            error("Missing visible control: " + label)
        }
        fun label(n: AccessibilityNodeInfo, s: String) = listOf(n.text, n.contentDescription).any {
            it?.toString()?.lineSequence()?.any { line -> line.trim().equals(s, ignoreCase = true) } == true }
        fun find(s: String) = waitNode(s) { label(it, s) }
        fun bounds(node: AccessibilityNodeInfo) = Rect().also(node::getBoundsInScreen)
        fun card(title: String): Rect {
            var n = find(title)
            while (!n.isClickable) n = checkNotNull(n.parent) { "No clickable card for " + title }
            return bounds(n)
        }
        fun event(action: Int, down: Long, x: Float, y: Float) {
            val ev = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            ev.source = InputDevice.SOURCE_TOUCHSCREEN
            try { assertTrue(ui.injectInputEvent(ev, true)) } finally { ev.recycle() }
        }
        fun tap(n: AccessibilityNodeInfo) {
            val r = bounds(n); val down = SystemClock.uptimeMillis()
            event(MotionEvent.ACTION_DOWN, down, r.exactCenterX(), r.exactCenterY())
            event(MotionEvent.ACTION_UP, down, r.exactCenterX(), r.exactCenterY())
        }
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                val field = waitNode("master password") { it.isEditable }
                assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, pass)
                }))
                tap(waitNode("unlock") { label(it, "Unlock") || label(it, "解锁") || label(it, "解鎖") })
                tap(waitNode("notes destination") { label(it, "Note") || label(it, "Notes") })
                val a = card("Travel fixture"); val b = card("Reading fixture")
                assertTrue(a.right <= b.left)
                val x = a.left + .84f * a.width(); val y = a.top + .78f * a.height()
                val target = b.left + .84f * b.width()
                val down = SystemClock.uptimeMillis()
                event(MotionEvent.ACTION_DOWN, down, x, y)
                SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 180L)
                for (j in 1..12) {
                    event(MotionEvent.ACTION_MOVE, down, x + (target - x) * j / 12, y)
                    SystemClock.sleep(16)
                }
                event(MotionEvent.ACTION_UP, down, target, y)
                val end = SystemClock.elapsedRealtime() + 5_000
                while (vault.getUiPreferences().noteTileOrder != listOf("b", "a") && SystemClock.elapsedRealtime() < end) SystemClock.sleep(60)
                assertEquals(listOf("b", "a"), vault.getUiPreferences().noteTileOrder)
                val moved = card("Reading fixture")
                assertTrue(moved.left < b.left)
                assertFalse(nodes().any { label(it, "Select all") })
                val hold = SystemClock.uptimeMillis()
                event(MotionEvent.ACTION_DOWN, hold, moved.exactCenterX(), moved.exactCenterY())
                SystemClock.sleep(ViewConfiguration.getLongPressTimeout() + 180L)
                event(MotionEvent.ACTION_UP, hold, moved.exactCenterX(), moved.exactCenterY())
                find("Select all")
                assertEquals(listOf("b", "a"), vault.getUiPreferences().noteTileOrder)
                tap(find("Close"))
                tap(find("Reading fixture"))
                find("Back")
                assertFalse(nodes().any { label(it, "Select all") })
            }
        } finally { vault.lock() }
    }
}
