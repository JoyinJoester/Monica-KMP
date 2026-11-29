package com.monicapass.kmp.mdbx

import android.os.Process
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.monicapass.kmp.MainActivity
import com.monicapass.kmp.exchange.AndroidExchangeFileGateway
import com.monicapass.kmp.exchange.ExchangeSaveRequest
import com.monicapass.kmp.platform.AndroidVaultRuntime
import com.monicapass.kmp.providers.AndroidLocalKeePassGateway
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.*

@RunWith(AndroidJUnit4::class)
class AndroidPickerLeaseDeviceTest {
    @Test fun cancelledResultSlotsBlockNewLaunchButNeverRetainActivePermission() = runBlocking<Unit> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val args = InstrumentationRegistry.getArguments()
        require(context.packageName == "com.monicapass.kmp.recoverytest")
        require(args.getString("recoveryFixture") == "true")
        require(args.getString("fixtureUserId") == (Process.myUid()/100_000).toString())
        val password = "Synthetic-MDBX-20261129!"
        val vault = AndroidVaultRuntime.get(context)
        if (vault.hasVault()) assertIs<VaultOpenResult.Success>(vault.unlock(password))
        else assertIs<VaultCreateResult.Success>(vault.create(password))
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        lateinit var activity: MainActivity
        lateinit var exchange: AndroidExchangeFileGateway
        lateinit var keepass: AndroidLocalKeePassGateway
        scenario.onActivity {
            activity = it
            exchange = MainActivity::class.java.getDeclaredField("exchangeGateway").apply { isAccessible = true }.get(it) as AndroidExchangeFileGateway
            keepass = MainActivity::class.java.getDeclaredField("keepassGateway").apply { isAccessible = true }.get(it) as AndroidLocalKeePassGateway
        }
        suspend fun waitUntil(predicate: () -> Boolean) = withTimeout(20_000) { while (!predicate()) delay(50) }
        fun back() {
            instrumentation.uiAutomation.executeShellCommand("input keyevent KEYCODE_BACK").use {
                android.os.ParcelFileDescriptor.AutoCloseInputStream(it).use { input -> input.readBytes() }
            }
        }
        val automation = instrumentation.uiAutomation
        val serviceInfo = automation.serviceInfo
        val originalFlags = serviceInfo.flags
        automation.serviceInfo = serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        fun documentsVisible(): Boolean = (automation.windows.filter { it.isActive || it.isFocused }.mapNotNull { it.root } +
            listOfNotNull(automation.rootInActiveWindow)).any {
                it.refresh()
                it.packageName?.toString()?.contains("documentsui") == true
            }
        val gateway = activity.mdbxGateway
        val target = requireNotNull(gateway.choose(true))
        val session = gateway.session(target.location)
        try {
            val revision = session.open(password, null, true, false)
            data class Picker(val name: String, val reserved: () -> Boolean, val active: () -> Boolean, val launch: suspend () -> Any?)
            val pickers = listOf(
                Picker("mdbx-open", { gateway.isSelectionPending }, { gateway.hasActiveSelection }) { gateway.choose(false) },
                Picker("mdbx-export", { gateway.isSelectionPending }, { gateway.hasActiveSelection }) { session.exportComplete(revision) },
                Picker("exchange-open", { exchange.isSelectionPending }, { exchange.hasActiveSelection }) { exchange.open(emptyList()) },
                Picker("exchange-save", { exchange.isSelectionPending }, { exchange.hasActiveSelection }) {
                    exchange.save(ExchangeSaveRequest("synthetic.txt", byteArrayOf(1), "text/plain"))
                },
                Picker("keepass-open", { keepass.isSelectionPending }, { keepass.hasActiveSelection }) { keepass.choose(false) },
            )
            for (picker in pickers) {
                var delivered = false
                val pending = async(Dispatchers.Default) { picker.launch().also { delivered = true } }
                waitUntil { picker.active() && documentsVisible() }
                pending.cancelAndJoin()
                assertTrue(picker.reserved(), picker.name)
                assertFalse(picker.active(), picker.name)
                assertFalse(delivered, picker.name)
                assertFails { picker.launch() }
                assertTrue(picker.reserved(), "old ActivityResult remains reserved")
                back()
                waitUntil { !picker.reserved() }
                assertFalse(delivered, "old result cannot be delivered")
                val fresh = async(Dispatchers.Default) { picker.launch() }
                waitUntil { picker.active() && documentsVisible() }
                back()
                assertNull(withTimeout(20_000) { fresh.await() })
                assertFalse(picker.reserved()); assertFalse(picker.active())
                println("ANDROID_PICKER_LEASE ${picker.name} cancelledInactive=true oldSlotRetained=true newLaunchBlocked=true oldResultDiscarded=true nextLaunch=true")
            }
        } finally {
            session.lock(); scenario.close(); vault.lock()
            automation.serviceInfo = automation.serviceInfo.apply { flags = originalFlags }
        }
    }
    @Test fun canceledOutstandingPickerThenRealHomeRevokesNativeWorkspace() = runBlocking<Unit> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val args = InstrumentationRegistry.getArguments()
        require(context.packageName == "com.monicapass.kmp.recoverytest" && args.getString("recoveryFixture") == "true")
        require(args.getString("fixtureUserId") == (Process.myUid()/100_000).toString())
        val password = "Synthetic-MDBX-20261129!"
        val vault = AndroidVaultRuntime.get(context)
        if (vault.hasVault()) assertIs<VaultOpenResult.Success>(vault.unlock(password)) else assertIs<VaultCreateResult.Success>(vault.create(password))
        // Drive the real Activity directly: REORDER_TO_FRONT changes the task
        // ordering while ActivityScenario's synthetic invoker still tracks pause.
        val activity = instrumentation.startActivitySync(
            android.content.Intent(context, MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
        ) as MainActivity
        fun shell(command: String) { instrumentation.uiAutomation.executeShellCommand(command).use {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(it).use { input -> input.readBytes() }
        } }
        suspend fun await(predicate: () -> Boolean) = withTimeout(20_000) { while (!predicate()) delay(30) }
        try {
            val pending = async(Dispatchers.Default) { activity.mdbxGateway.choose(false) }
            await { activity.mdbxGateway.hasActiveSelection }
            pending.cancelAndJoin()
            assertTrue(activity.mdbxGateway.isSelectionPending); assertFalse(activity.mdbxGateway.hasActiveSelection)
            instrumentation.runOnMainSync {
                activity.startActivity(android.content.Intent(activity, MainActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
            }
            await { activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) }
            assertTrue(activity.mdbxGateway.isSelectionPending, "Unconsumed external result still reserved")
            var app: com.monicapass.kmp.presentation.VaultAppState? = null
            instrumentation.runOnMainSync { app = MainActivity::class.java.getDeclaredField("workspaceState").apply { isAccessible=true }.get(activity) as? com.monicapass.kmp.presentation.VaultAppState }
            await { app?.isInitialized == true }
            instrumentation.runOnMainSync { app!!.unlock(password) }
            await { app!!.isUnlocked && !app!!.isBusy }
            val selected = requireNotNull(activity.mdbxGateway.choose(true))
            val native = app!!.providers.mdbx
            instrumentation.runOnMainSync { native.connect(selected,password,null,true,false) {} }
            await { native.unlocked && !native.busy }
            assertTrue(activity.mdbxGateway.isSelectionPending)
            val suspended = MainActivity::class.java.getDeclaredField("workspaceSuspended").apply { isAccessible=true }
            assertFalse(suspended.getBoolean(activity), "Actual onResume cleared prior provider suspension")
            assertTrue(activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
            shell("input keyevent KEYCODE_HOME")
            await { suspended.getBoolean(activity) && !activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) }
            assertTrue(suspended.getBoolean(activity), "MainActivity.onStop executed inactive-slot revocation branch")
            await { !native.unlocked }
            assertTrue(activity.mdbxGateway.isSelectionPending); assertFalse(activity.mdbxGateway.hasActiveSelection)
            assertTrue(native.folders.isEmpty());assertNull(native.detail)
            instrumentation.sendStatus(0, android.os.Bundle().apply {
                putString("stream", "ANDROID_CANCELLED_SLOT_HOME reserved=true active=false nativeRevoked=true\n")
            })
        } catch (error: Throwable) {
            instrumentation.sendStatus(0, android.os.Bundle().apply { putString("stream", error.stackTraceToString()) })
            throw error
        } finally {
            instrumentation.runOnMainSync { activity.finishAndRemoveTask() }
            await { activity.lifecycle.currentState == androidx.lifecycle.Lifecycle.State.DESTROYED }
            vault.lock()
        }
    }

}
