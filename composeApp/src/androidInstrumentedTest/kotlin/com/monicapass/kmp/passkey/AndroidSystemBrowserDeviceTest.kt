package com.monicapass.kmp.passkey

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import androidx.credentials.provider.CallingAppInfo
import android.content.pm.PackageManager
import android.content.ComponentName
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.monicapass.kmp.platform.AndroidVaultRuntime
import com.monicapass.kmp.vault.*
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith
import kotlin.test.*

/** The external driver runs official browser WebAuthn. This test only operates device UI. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 34)
class AndroidSystemBrowserDeviceTest {
    private val password = "synthetic-system-browser-password"
    private fun permittedGuest() {
        require(Process.myUid() / 100_000 == 10 &&
            InstrumentationRegistry.getArguments().getString("fixtureUserId") == "10")
    }

    private fun sha256(file: File) = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

    @Test fun officialBrowserSystemSelectorAndSharedConfirmation() = runBlocking(Dispatchers.Default) {
        assumeTrue("Requires the explicit isolated browser driver", InstrumentationRegistry.getArguments().getString("systemBrowserFixture") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val browserPackage = InstrumentationRegistry.getArguments().getString("browserPackage") ?: "com.android.chrome"
        require(browserPackage in setOf("com.android.chrome", "com.microsoft.emmx"))
        permittedGuest()
        val file = File(context.filesDir, "monica-vault.mkv")
        require(!file.exists()) { "Refuse to replace any existing vault" }
        val modeFile = File(context.filesDir, "system-browser-mode.txt")
        val stageFile = File(context.filesDir, "system-browser-stage.txt")
        val finishFile = File(context.filesDir, "system-browser-finish.txt")
        require(!modeFile.exists() && !stageFile.exists() && !finishFile.exists())
        val scenario = InstrumentationRegistry.getArguments().getString("fixtureScenario")
        val processDeath = scenario == "process-death"
        val slowProof = scenario == "foreground"
        val deathReceipt = File(context.filesDir, "system-browser-process-death.txt")
        require(!deathReceipt.exists())
        val vault = AndroidVaultRuntime.get(context)
        val automation = instrumentation.uiAutomation
        val priorInfo = automation.serviceInfo
        val priorFlags = priorInfo.flags
        val component = ComponentName(context, MonicaCredentialProviderService::class.java)
        val priorEnabled = context.packageManager.getComponentEnabledSetting(component)
        var proofCount = 0
        var cancelledProofCount = 0
        var recreationRequested = false
        var confirmationReadyAt = 0L
        var submittedDelayedProof = false
        val modesVerified = mutableSetOf<String>()
        try {
            val signing = requireNotNull(context.packageManager.getPackageInfo(browserPackage, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo)
            val info = CallingAppInfo(browserPackage, signing, "https://example.com")
            val pins = context.assets.open("passkey_privileged_apps.json").bufferedReader().use { it.readText() }
            assertEquals("https://example.com", info.getOrigin(pins))
            vault.create(password)
            vault.saveUiPreferences(vault.getUiPreferences().copy(language = "ENGLISH"))
            context.packageManager.setComponentEnabledSetting(component, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
            automation.serviceInfo = priorInfo.apply {
                flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            }
            stageFile.writeText("ready")
            val deadline = SystemClock.elapsedRealtime() + 150_000L
            var lastMode = ""
            while (!finishFile.exists() && SystemClock.elapsedRealtime() < deadline) {
                val mode = if (modeFile.exists()) modeFile.readText().trim() else ""
                if (mode != lastMode && mode.isNotEmpty()) {
                    stageFile.writeText("waiting:$mode")
                    lastMode = mode
                    confirmationReadyAt = 0L
                    submittedDelayedProof = false
                }
                val nodes = automation.windows.mapNotNull { it.root }.flatMap(::flatten)
                val monica = nodes.filter { it.packageName?.toString() == context.packageName }
                val selector = nodes.filter { it.packageName?.toString() == "com.android.credentialmanager" }
                // All clicks act on actual accessibility nodes supplied by the system.
                if (monica.isEmpty()) {
                    clickText(selector, "Monica KMP") || clickText(selector, "Synthetic Browser User") ||
                        clickText(selector, "Continue") || clickText(selector, "Create")
                } else if (mode !in modesVerified) {
                    val siteVerified = monica.any { it.text?.toString() == "https://example.com" }
                    val passwordNode = monica.firstOrNull { it.isEditable && it.isPassword }
                    if (siteVerified && passwordNode != null) {
                        stageFile.writeText("proof-ready:$mode")
                        if (mode == "process-death") {
                            require(processDeath && modesVerified == setOf("create", "assert") && proofCount == 2)
                            val before = vault.getPasskeys().single()
                            assertEquals(1, before.useCount)
                            deathReceipt.writeText("${Process.myPid()}\n${sha256(file)}\n${before.credentialId}")
                            stageFile.writeText("process-death-ready")
                            // Simulate OS process loss without allowing Activity or test cleanup.
                            Process.killProcess(Process.myPid())
                            error("Process survived requested test termination")
                        } else if (mode == "cancel" || mode == "cancel-ui" || mode == "background" || mode == "recreate" || mode == "lock") {
                            if (mode == "cancel-ui" && clickText(monica, "Cancel")) stageFile.writeText("cancelled-in-confirmation")
                            if (mode == "background") automation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                            if (mode == "recreate" && !recreationRequested) {
                                instrumentation.runOnMainSync {
                                    val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                                        .filterIsInstance<PasskeyRequestActivity>().single()
                                    activity.recreate()
                                }
                                recreationRequested = true
                                stageFile.writeText("recreation-requested")
                            }
                            if (mode == "lock") vault.lock()
                        } else if (mode == "create" || mode == "assert" || mode == "cancel-proof") {
                            if (slowProof && mode != "cancel-proof") {
                                if (confirmationReadyAt == 0L) {
                                    confirmationReadyAt = SystemClock.elapsedRealtime()
                                    Log.i("MonicaSystemFixture", "Password prompt ready for delayed $mode")
                                }
                                if (SystemClock.elapsedRealtime() - confirmationReadyAt < 7_500L) {
                                    SystemClock.sleep(100)
                                    continue
                                }
                                if (!submittedDelayedProof) {
                                    passwordNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                                    SystemClock.sleep(250L)
                                    automation.executeShellCommand("input text $password").use {
                                        android.os.ParcelFileDescriptor.AutoCloseInputStream(it).use { stream -> stream.readBytes() }
                                    }
                                    automation.executeShellCommand("input keyevent KEYCODE_ENTER").use {
                                        android.os.ParcelFileDescriptor.AutoCloseInputStream(it).use { stream -> stream.readBytes() }
                                    }
                                    submittedDelayedProof = true
                                    modesVerified += mode
                                    proofCount++
                                    stageFile.writeText("proof-submitted:$mode")
                                    Log.i("MonicaSystemFixture", "Sent delayed proof through the Android input channel for $mode")
                                }
                                SystemClock.sleep(100)
                                continue
                            }
                            val arguments = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, password) }
                            assertTrue(passwordNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments))
                            SystemClock.sleep(100)
                            val updated = automation.windows.mapNotNull { it.root }.flatMap(::flatten)
                                .filter { it.packageName?.toString() == context.packageName }
                            if (clickText(updated, "Verify identity")) {
                                Log.i("MonicaSystemFixture", "Verification clicked for $mode")
                                modesVerified += mode
                                if (mode == "cancel-proof") cancelledProofCount++ else proofCount++
                                stageFile.writeText("proof-submitted:$mode")
                                if (mode == "cancel-proof") {
                                    instrumentation.runOnMainSync {
                                        ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                                            .filterIsInstance<PasskeyRequestActivity>().single()
                                            .onBackPressedDispatcher.onBackPressed()
                                    }
                                    stageFile.writeText("proof-cancelled")
                                }
                            }
                        }
                    } else if (siteVerified) {
                        clickText(monica, "Synthetic Browser User")
                        clickText(monica, "Continue")
                    }
                }
                SystemClock.sleep(100)
            }
            assertTrue(finishFile.exists(), "External browser did not finish; public stages retained")
            assertEquals("passed", finishFile.readText().trim())
            assertEquals(setOf("create", "assert", "cancel-proof"), modesVerified)
            assertEquals(2, proofCount)
            assertEquals(1, cancelledProofCount)
            assertTrue(recreationRequested)
            assertFalse(vault.isUnlocked, "Final lock stage must revoke the session")
            assertIs<VaultOpenResult.Success>(vault.unlock(password))
            assertEquals(1, vault.getPasskeys().size)
            val record = vault.getPasskeys().single()
            assertEquals("example.com", record.rpId)
            // Portable credentials cannot promise a monotonic counter across copies.
            assertEquals(0L, record.signCount)
            assertEquals(1, record.useCount)
            val key = assertNotNull(record.privateKeyPkcs8)
            assertFalse(file.readBytes().decodeToString().contains(key))
            vault.lock()
            val fresh = SecureVaultService(JvmFileVaultStorage(file), JvmVaultCrypto())
            assertIs<VaultOpenResult.Success>(fresh.unlock(password))
            assertEquals(record, fresh.getPasskeys().single())
            fresh.lock()
            stageFile.writeText("accepted:2proofs:1encrypted-record:cold-read")
        } finally {
            priorInfo.flags = priorFlags
            automation.serviceInfo = priorInfo
            context.packageManager.setComponentEnabledSetting(component, priorEnabled, PackageManager.DONT_KILL_APP)
            AndroidCredentialRuntime.requests.cancelAll()
            vault.lock()
            // Only the new fixture vault is removed. Stage evidence remains for the driver.
            if (file.exists()) assertTrue(file.delete())
        }
    }

    @Test fun processDeathPreservesOnlyCompletedOperations() = runBlocking(Dispatchers.Default) {
        assumeTrue("Requires the isolated process death fixture",
            InstrumentationRegistry.getArguments().getString("processDeathColdFixture") == "true")
        permittedGuest()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.filesDir, "monica-vault.mkv")
        val receipt = File(context.filesDir, "system-browser-process-death.txt")
        val (priorPid, priorDigest, credentialId) = receipt.readLines()
        assertNotEquals(priorPid.toInt(), Process.myPid())
        assertEquals(priorDigest, sha256(file))
        val reopened = AndroidVaultRuntime.get(context)
        assertFalse(reopened.isUnlocked)
        try {
            assertIs<VaultOpenResult.Success>(reopened.unlock(password))
            val record = reopened.getPasskeys().single()
            assertEquals(credentialId, record.credentialId)
            assertEquals("example.com", record.rpId)
            assertEquals(1, record.useCount)
            assertEquals(0L, record.signCount)
            assertEquals(priorDigest, sha256(file))
            File(context.filesDir, "system-browser-stage.txt")
                .writeText("process-death-cold-accepted:$priorPid:${Process.myPid()}")
        } finally {
            reopened.lock()
        }
    }

    private fun flatten(root: AccessibilityNodeInfo): List<AccessibilityNodeInfo> = buildList {
        add(root)
        for (index in 0 until root.childCount) root.getChild(index)?.let { addAll(flatten(it)) }
    }
    private fun clickText(nodes: List<AccessibilityNodeInfo>, text: String): Boolean {
        var current = nodes.firstOrNull { it.text?.toString()?.equals(text, ignoreCase = true) == true } ?: return false
        repeat(5) {
            if (current.isClickable && current.isEnabled) return current.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            current = current.parent ?: return false
        }
        return false
    }
}
