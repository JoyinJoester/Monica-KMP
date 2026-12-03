package com.monicapass.kmp.autofill

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.graphics.Rect
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.monicapass.kmp.MainActivity
import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.platform.AndroidVaultRuntime
import com.monicapass.kmp.vault.VaultCreateResult
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import kotlin.test.*

@RunWith(AndroidJUnit4::class)
class FirstRunAutofillDeviceTest {
    @Test fun firstUnlockOpensServicePickerAndRereadsSelectionOnReturn() = runBlocking<Unit> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val user = Process.myUid() / 100_000
        val args = InstrumentationRegistry.getArguments()
        require(context.packageName == "com.monicapass.kmp.parityux" && user > 0 &&
            args.getString("recoveryFixture") == "true" && args.getString("fixtureUserId") == user.toString())
        val vault = AndroidVaultRuntime.get(context)
        val password = "Synthetic-MDBX-20261129!"
        require(!vault.hasVault()) { "This check requires a fresh, isolated test user" }
        assertEquals(VaultCreateResult.Success, vault.create(password))
        vault.saveUiPreferences(VaultUiPreferences(language = "en", reduceAnimations = true))
        vault.lock()
        val automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        fun shell(command: String) = ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))
            .bufferedReader().use { it.readText().trim() }
        val own = context.packageName + "/com.monicapass.kmp.autofill.MonicaAutofillService"
        val setting = "settings --user $user"
        val original = shell("$setting get secure autofill_service")
        require(original == own || original == "null")
        val previousFlags = automation.serviceInfo.flags
        fun nodes(): List<AccessibilityNodeInfo> {
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            automation.rootInActiveWindow?.let(queue::addLast)
            val out = mutableListOf<AccessibilityNodeInfo>()
            while (queue.isNotEmpty() && out.size < 1200) {
                val n = queue.removeFirst()
                out += n
                for (i in 0 until n.childCount) n.getChild(i)?.let(queue::addLast)
            }
            return out
        }
        fun waitNode(label: String, scroll: Boolean = false, matches: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
            val deadline = SystemClock.elapsedRealtime() + 20_000
            while (SystemClock.elapsedRealtime() < deadline) {
                val current = nodes()
                current.firstOrNull { it.isVisibleToUser && matches(it) }?.let { return it }
                if (scroll) current.firstOrNull { it.isVisibleToUser && it.isScrollable }?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
                SystemClock.sleep(120)
            }
            error("Missing visible control: $label")
        }
        fun text(label: String, scroll: Boolean = false) =
            waitNode(label, scroll) { it.text?.toString().equals(label, ignoreCase = true) }
        fun click(node: AccessibilityNodeInfo) {
            val bounds = Rect().also(node::getBoundsInScreen)
            assertFalse(bounds.isEmpty)
            val down = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, bounds.exactCenterX(), bounds.exactCenterY(), 0)
                event.source = InputDevice.SOURCE_TOUCHSCREEN
                try { assertTrue(automation.injectInputEvent(event, true)) } finally { event.recycle() }
            }
        }
        try {
            automation.serviceInfo = automation.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS }
            shell("$setting delete secure autofill_service")
            ActivityScenario.launch(MainActivity::class.java).use {
                val field = waitNode("master password") { it.isEditable }
                assertTrue(field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, password)
                }))
                click(waitNode("unlock") { it.text?.toString()?.lowercase() in setOf("unlock", "解锁", "解鎖") })
                text("How would you like to start?")
                click(text("Open autofill settings", true))
                text("Autofill Disabled")
                click(text("Open autofill settings"))
                waitNode("system service picker") { it.packageName == "com.android.settings" }
                shell("input keyevent KEYCODE_BACK")
                text("Autofill Disabled")
                assertEquals("null", shell("$setting get secure autofill_service"))
                click(text("Open autofill settings"))
                val serviceLabel = context.packageManager.getServiceInfo(
                    android.content.ComponentName(context, MonicaAutofillService::class.java), 0
                ).loadLabel(context.packageManager).toString()
                // Android can badge secondary-user services (e.g. "#N13 Monica Pass Autofill").
                val visibleLabel = Regex("(?:#N[0-9]+ )?" + Regex.escape(serviceLabel))
                click(waitNode("Monica in system provider list") { it.packageName == "com.android.settings" &&
                    visibleLabel.matches(it.text?.toString().orEmpty()) })
                click(waitNode("system confirmation") { it.packageName == "com.android.settings" &&
                    it.viewIdResourceName == "android:id/button1" })
                val deadline = SystemClock.elapsedRealtime() + 5_000
                while (shell("$setting get secure autofill_service") != own && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100)
                assertEquals(own, shell("$setting get secure autofill_service"))
                // Android 15's combined credential picker stays open after confirming the change.
                if (automation.rootInActiveWindow?.packageName == "com.android.settings") shell("input keyevent KEYCODE_BACK")
                text("Autofill Enabled")
            }
        } finally {
            automation.serviceInfo = automation.serviceInfo.apply { flags = previousFlags }
            if (original == "null") shell("$setting delete secure autofill_service") else shell("$setting put secure autofill_service $own")
            assertEquals(original, shell("$setting get secure autofill_service"))
        }
    }
}
