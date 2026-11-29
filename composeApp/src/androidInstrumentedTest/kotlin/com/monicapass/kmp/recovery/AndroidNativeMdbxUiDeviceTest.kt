package com.monicapass.kmp.mdbx

import android.os.Process
import android.os.SystemClock
import android.net.Uri
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.monicapass.kmp.MainActivity
import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.platform.AndroidVaultRuntime
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.providers.NativeMdbxPackage
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.vault.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.*

@RunWith(AndroidJUnit4::class)
class AndroidNativeMdbxUiDeviceTest {
    @Test fun realSystemPickerCancelCompleteExportAndHomeRevoke() = runBlocking<Unit> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val previousServiceInfo = automation.serviceInfo
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        fun documentRoot(): AccessibilityNodeInfo? {
            val roots = automation.windows.filter { it.isActive || it.isFocused }.mapNotNull { it.root } +
                listOfNotNull(automation.rootInActiveWindow)
            return roots.firstOrNull { root ->
                root.refresh()
                root.packageName?.toString()?.contains("documentsui") == true
            }
        }
        val context = instrumentation.targetContext
        val args = InstrumentationRegistry.getArguments()
        require(context.packageName == "com.monicapass.kmp.recoverytest")
        require(args.getString("recoveryFixture") == "true")
        require(args.getString("fixtureUserId") == (Process.myUid()/100_000).toString())
        val password="Synthetic-MDBX-20261129!"
        val local = AndroidVaultRuntime.get(context)
        if (local.hasVault()) assertIs<VaultOpenResult.Success>(local.unlock(password))
        else assertIs<VaultCreateResult.Success>(local.create(password))
        local.saveUiPreferences(VaultUiPreferences(defaultsVersion=2, quickSetupCompleted=true, language="ENGLISH", reduceAnimations=true))
        fun waitUntil(message:String, condition:()->Boolean) {
            val deadline=SystemClock.elapsedRealtime()+25_000
            while (!condition() && SystemClock.elapsedRealtime()<deadline) SystemClock.sleep(50)
            if (!condition()) instrumentation.sendStatus(0, android.os.Bundle().apply {
                putString("stream", "UI_WAIT_FAILED $message root=${automation.rootInActiveWindow?.packageName} windows=" +
                    automation.windows.joinToString { "${it.id}/${it.isActive}/${it.isFocused}/${it.root?.packageName}" } + "\n")
            })
            assertTrue(condition(),message)
        }
        fun key(name:String) {
            instrumentation.uiAutomation.executeShellCommand("input keyevent $name").use {
                android.os.ParcelFileDescriptor.AutoCloseInputStream(it).use { input -> input.readBytes() }
            }
        }
        val scenario=ActivityScenario.launch(MainActivity::class.java)
        var app:VaultAppState?=null
        var activity:MainActivity?=null
        var exported:Uri?=null
        try {
            waitUntil("MainActivity state ready") {
                scenario.onActivity {
                    activity=it
                    app=MainActivity::class.java.getDeclaredField("workspaceState").apply{isAccessible=true}.get(it) as? VaultAppState
                }
                app?.isInitialized==true
            }
            instrumentation.runOnMainSync { app!!.unlock(password) }
            waitUntil("Local profile unlocked") { app?.isUnlocked==true && app?.isBusy==false }
            val state=app!!.providers.mdbx
            assertTrue(state.available)
            instrumentation.runOnMainSync { app!!.providers.show(); state.show() }
            waitUntil("Workspace ready") { !state.busy }
            assertTrue(app!!.providers.visible, "Provider navigation visible")
            assertTrue(state.visible, "MDBX navigation visible")
            assertFalse(app!!.isQuickSetupVisible, "Synthetic profile setup completed")
            fun visibleTexts(): List<String> {
                val queue = java.util.ArrayDeque<AccessibilityNodeInfo>()
                instrumentation.uiAutomation.rootInActiveWindow?.let(queue::add)
                val texts = mutableListOf<String>()
                while (queue.isNotEmpty()) {
                    val node = queue.removeFirst()
                    node.text?.toString()?.let(texts::add)
                    for (i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
                }
                return texts
            }
            try { waitUntil("Actual MDBX screen rendered") { visibleTexts().any { it.contains("MDBX", true) } } }
            catch (failure: Throwable) {
                println("SYNTHETIC_UI_DIAGNOSTIC package=${instrumentation.uiAutomation.rootInActiveWindow?.packageName} texts=${visibleTexts()}")
                throw failure
            }
            var target:SavedMdbxConnection?=null
            instrumentation.runOnMainSync { state.choose(true) { target=it } }
            waitUntil("Private native target selected") { !state.busy && target!=null }
            instrumentation.runOnMainSync { state.connect(target!!,password,null,true,false) {} }
            waitUntil("Native vault created") { !state.busy }
            assertTrue(state.unlocked);assertNull(state.problem)
            instrumentation.runOnMainSync { state.saveFolder("UI synthetic") {} }
            waitUntil("Native save completed") { !state.busy }
            assertNull(state.problem);assertEquals("UI synthetic",state.folders.single().title)
            var unexpectedSelection=false
            instrumentation.runOnMainSync { state.choose(false) { unexpectedSelection=true } }
            waitUntil("System picker shown") {
                documentRoot()!=null
            }
            assertTrue(state.selectionPending);assertTrue(state.unlocked)
            key("KEYCODE_BACK")
            waitUntil("Picker cancellation resumes own lease") { !state.busy }
            assertNull(state.problem);assertFalse(unexpectedSelection);assertTrue(state.unlocked)
            instrumentation.runOnMainSync { state.exportBackup() }
            waitUntil("Complete export picker shown") {
                documentRoot()!=null
            }
            fun saveButton():AccessibilityNodeInfo? {
                val queue=java.util.ArrayDeque<AccessibilityNodeInfo>()
                documentRoot()?.let(queue::add)
                while(queue.isNotEmpty()) {
                    val node=queue.removeFirst()
                    if(node.isEnabled && node.isClickable && node.text?.toString()?.equals("save",true)==true) return node
                    for(i in 0 until node.childCount) node.getChild(i)?.let(queue::add)
                }
                return null
            }
            waitUntil("DocumentsUI save action") { saveButton()!=null }
            assertTrue(saveButton()!!.performAction(AccessibilityNodeInfo.ACTION_CLICK))
            waitUntil("Complete export returned to foreground") { !state.busy }
            assertNull(state.problem);assertTrue(state.unlocked)
            exported=Uri.parse(assertNotNull(state.exportedBackup))
            instrumentation.sendStatus(0, android.os.Bundle().apply { putString("stream", "SYNTHETIC_EXPORT_URI $exported\n") })
            val extracted=File(MdbxNativeRuntime.privateFilesDirectory(context).toFile(),"native-acceptance-20261129/ui-export-${UUID.randomUUID()}").toPath()
            context.contentResolver.openInputStream(exported!!)!!.use { NativeMdbxPackage.unpack(it,extracted) }
            val independent=NativeMdbxSession(extracted.resolve("vault.mdbx"),"synthetic-ui-restore")
            try {
                val fresh=independent.open(password)
                assertEquals("UI synthetic",independent.collections(expected=fresh).items.single().title)
            } finally { independent.close() }
            key("KEYCODE_HOME")
            waitUntil("Home revokes native workspace") { !state.unlocked && !state.busy }
            assertTrue(state.folders.isEmpty());assertNull(state.detail)
            println("ANDROID_REAL_UI nativeCreateSave=true pickerCancel=true completeSafExport=true independentRead=true homeRevoked=true")
        } finally {
            exported?.let { assertTrue(android.provider.DocumentsContract.deleteDocument(context.contentResolver,it)) }
            instrumentation.runOnMainSync { activity?.finish() }
            scenario.close();local.lock()
            automation.serviceInfo=previousServiceInfo
        }
    }
}
