package com.monicapass.kmp.autofill

import android.app.Activity
import android.os.Process
import android.os.SystemClock
import android.service.autofill.Dataset
import android.view.View
import android.view.ViewGroup
import android.view.autofill.AutofillManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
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

@RunWith(AndroidJUnit4::class)
class NativeAutofillDeviceTest {
    @Test fun foregroundNativePickerReturnsAuthenticatedDatasetAndSavesOnlyAfterChoosingDestination() = runBlocking<Unit> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val args = InstrumentationRegistry.getArguments()
        val user = Process.myUid() / 100_000
        require(user > 0 && context.packageName == "com.monicapass.kmp.parityux")
        require(args.getString("recoveryFixture") == "true" && args.getString("fixtureUserId") == user.toString())
        val vault = AndroidVaultRuntime.get(context)
        val localPass = "Synthetic-MDBX-20261129!"
        if (vault.hasVault()) assertIs<VaultOpenResult.Success>(vault.unlock(localPass)) else assertIs<VaultCreateResult.Success>(vault.create(localPass))
        val dir = File(context.filesDir, "native-keepass"); check(dir.isDirectory || dir.mkdirs())
        val id = UUID.randomUUID().toString(); val name = "AF-" + id.take(8)
        val path = File(dir, "$id.kdbx")
        val source = JvmLocalKeePassSource(path.absolutePath)
        val session = JvmNativeKeePassSession(source)
        val dbPass = "Synthetic-native-autofill!"
        val saved = SavedKeePassConnection(id, name, "monica-kdbx:$id")
        val root = session.create("Root", KdbxCredentials(dbPass)).rootGroupId
        val grant = "androidapp://org.example.synthetic"
        session.createEntry(root, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Site", false),
            NativeKeePassField("URL", grant, false), NativeKeePassField("UserName", "first", false), NativeKeePassField("Password", "synthetic-value", true))))
        session.lock()
        val orig = vault.getProviderConnections()
        vault.saveProviderConnections(orig.copy(localKeePass = orig.localKeePass + saved), vault.sessionGeneration, orig)
        fun views(view: View): List<View> = listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()
        fun interact(scenario: ActivityScenario<NativeAutofillActivity>, operation: (List<View>) -> Boolean) {
            val deadline = SystemClock.elapsedRealtime() + 20_000; var done = false
            while (!done && SystemClock.elapsedRealtime() < deadline) {
                scenario.onActivity { done = operation(views(it.window.decorView)) }
                if (!done) SystemClock.sleep(50)
            }
            assertTrue(done, "Native picker step did not become available")
        }
        fun click(scenario: ActivityScenario<NativeAutofillActivity>, label: String) = interact(scenario) { nodes ->
            nodes.filterIsInstance<Button>().firstOrNull { it.text.toString() == label }?.performClick() == true
        }
        fun unlock(scenario: ActivityScenario<NativeAutofillActivity>) {
            click(scenario, "KeePass · $name")
            interact(scenario) { nodes -> nodes.filterIsInstance<EditText>().firstOrNull()?.also { it.setText(dbPass) } != null }
            click(scenario, context.getString(android.R.string.ok))
        }
        try {
            val before = path.readBytes()
            val intent = NativeAutofillRequests.register(context, vault.sessionGeneration, "org.example.synthetic", null, null,
                View(context).autofillId, View(context).autofillId)
            ActivityScenario.launchActivityForResult<NativeAutofillActivity>(intent).use { scenario ->
                unlock(scenario)
                interact(scenario) { nodes ->
                    assertTrue(nodes.filterIsInstance<TextView>().none { it.text.contains("synthetic-value") })
                    nodes.filterIsInstance<Button>().firstOrNull { it.text == "Site" }?.performClick() == true
                }
                val result = scenario.result
                assertEquals(Activity.RESULT_OK, result.resultCode)
                assertNotNull(result.resultData?.getParcelableExtra<Dataset>(AutofillManager.EXTRA_AUTHENTICATION_RESULT))
            }
            assertNull(NativeAutofillRequests.claim(intent.data))
            assertContentEquals(before, path.readBytes())
            val save = NativeAutofillRequests.SavePayload("second", "new-synthetic-value")
            val toSave = NativeAutofillRequests.register(context, vault.sessionGeneration, "org.example.synthetic", null, null, null, null, save)
            ActivityScenario.launchActivityForResult<NativeAutofillActivity>(toSave).use { scenario ->
                unlock(scenario); click(scenario, "Root")
                assertContentEquals(before, path.readBytes())
                click(scenario, context.getString(R.string.native_autofill_save_new))
                scenario.result
            }
            val after = session.open(KdbxCredentials(dbPass))
            val added = after.entries.single { it.userName == "second" }
            assertEquals(grant, added.url)
            assertEquals("new-synthetic-value", session.entry(added.id).fields.single { it.name == "Password" }.value)
            assertEquals(2, after.entries.size)
            assertTrue(vault.getAll().none { it.username == "second" })
        } finally {
            session.lock()
            val current = vault.getProviderConnections()
            vault.saveProviderConnections(current.copy(localKeePass = current.localKeePass - saved), vault.sessionGeneration, current)
            vault.lock()
        }
    }
}
