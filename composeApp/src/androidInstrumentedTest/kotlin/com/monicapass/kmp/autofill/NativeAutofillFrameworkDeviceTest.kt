package com.monicapass.kmp.autofill

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.graphics.Rect
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.monicapass.kmp.R
import com.monicapass.kmp.exchange.KdbxCredentials
import com.monicapass.kmp.platform.AndroidVaultRuntime
import com.monicapass.kmp.providers.SavedKeePassConnection
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.vault.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import kotlin.test.*

/** Real framework request from the separate test APK's activity, with an independent UID. */
@RunWith(AndroidJUnit4::class)
class NativeAutofillFrameworkDeviceTest {
    @Test fun systemPickerFillsOnlyTheMatchingLoginIntoTheExternalForm() = runBlocking<Unit> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val args = InstrumentationRegistry.getArguments()
        val user = Process.myUid() / 100_000
        require(user > 0 && context.packageName == "com.monicapass.kmp.parityux")
        require(args.getString("recoveryFixture") == "true" && args.getString("fixtureUserId") == user.toString())
        val external = instrumentation.context.packageName
        require(external == "com.monicapass.kmp.parityux.test" && context.packageManager.getApplicationInfo(external, 0).uid != Process.myUid())
        val vault = AndroidVaultRuntime.get(context)
        val localPass = "Synthetic-MDBX-20261129!"
        if (vault.hasVault()) assertIs<VaultOpenResult.Success>(vault.unlock(localPass)) else assertIs<VaultCreateResult.Success>(vault.create(localPass))
        val id = UUID.randomUUID().toString()
        val saved = SavedKeePassConnection(id, "Framework-" + id.take(8), "monica-kdbx:$id")
        val directory = File(context.filesDir, "native-keepass"); check(directory.isDirectory || directory.mkdirs())
        val session = JvmNativeKeePassSession(JvmLocalKeePassSource(File(directory, "$id.kdbx").absolutePath))
        val password = "Synthetic-native-autofill!"
        val root = session.create("Root", KdbxCredentials(password)).rootGroupId
        suspend fun add(name: String, pkg: String) {
            session.createEntry(root, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", name, false),
                NativeKeePassField("URL", "androidapp://$pkg", false), NativeKeePassField("UserName", "first", false),
                NativeKeePassField("Password", "synthetic-value", true))))
        }
        add("External form match", external); add("Unrelated test login", "org.example.unrelated")
        session.lock()
        val original = vault.getProviderConnections()
        vault.saveProviderConnections(original.copy(localKeePass = original.localKeePass + saved), vault.sessionGeneration, original)
        val automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
        val previousInfo = automation.serviceInfo
        automation.serviceInfo = automation.serviceInfo.apply { flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS }
        fun shell(command: String): String = android.os.ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }
        fun find(predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
            val queue = ArrayDeque<AccessibilityNodeInfo>()
            automation.windows.mapNotNull { it.root }.forEach(queue::addLast)
            automation.rootInActiveWindow?.let(queue::addLast)
            var visited = 0
            while (queue.isNotEmpty() && visited++ < 1500) {
                val node = queue.removeFirst()
                if (node.isVisibleToUser && predicate(node)) return node
                for (i in 0 until node.childCount) node.getChild(i)?.let(queue::addLast)
            }
            return null
        }
        fun waitFor(label: String, predicate: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo {
            val deadline = SystemClock.elapsedRealtime() + 20_000
            while (SystemClock.elapsedRealtime() < deadline) { find(predicate)?.let { return it }; SystemClock.sleep(100) }
            error("No visible node at framework step: $label")
        }
        fun click(label: String) {
            val node = waitFor(label) { it.text?.toString().equals(label, true) }
            val r = Rect(); node.getBoundsInScreen(r); require(!r.isEmpty)
            val time = SystemClock.uptimeMillis()
            for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                val e = MotionEvent.obtain(time, SystemClock.uptimeMillis(), action, r.exactCenterX(), r.exactCenterY(), 0)
                try { e.source = InputDevice.SOURCE_TOUCHSCREEN; check(automation.injectInputEvent(e, true)) } finally { e.recycle() }
            }
        }
        val component = "$external/com.monicapass.kmp.autofill.SyntheticLoginFormActivity"
        try {
            val service = shell("settings --user $user get secure autofill_service").trim()
            check(service == context.packageName + "/com.monicapass.kmp.autofill.MonicaAutofillService") { "Test-user Autofill service is not configured" }
            val started = shell("am start --user $user -W -n $component")
            check("Status: ok" in started)
            click("Request synthetic login")
            click(context.getString(R.string.native_autofill_choose))
            click("KeePass · " + saved.name)
            val editor = waitFor("source password") { it.isEditable && it.packageName?.toString() == context.packageName }
            val value = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, password) }
            check(editor.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, value))
            click(context.getString(android.R.string.ok))
            waitFor("matching entry") { it.text?.toString() == "External form match" }
            assertNull(find { it.text?.toString() == "Unrelated test login" })
            click("External form match")
            click("Check synthetic match")
            waitFor("external form received the expected username and password") { it.text?.toString() == "SYNTHETIC_MATCH_CONFIRMED" }
        } finally {
            automation.serviceInfo = previousInfo
            val current = vault.getProviderConnections()
            vault.saveProviderConnections(current.copy(localKeePass = current.localKeePass - saved), vault.sessionGeneration, current)
            vault.lock()
        }
    }
}
