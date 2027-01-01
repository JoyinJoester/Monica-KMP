package com.monicapass.kmp.ui.providers

import androidx.compose.ui.test.*
import androidx.compose.runtime.mutableStateOf
import java.nio.file.Files
import com.monicapass.kmp.platform.globalfill.autoTypePlan
import com.monicapass.kmp.exchange.KdbxCredentials
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class KeePassComparisonInteractionTest {
    private class Source(var bytes: ByteArray = byteArrayOf()) : KeePassSource {
        override val writable = true
        var rev = 0
        override suspend fun read() = KeePassSourceSnapshot(bytes.copyOf(), rev.toString())
        override suspend fun create(newBytes: ByteArray, ensureActive: () -> Unit): String {
            check(bytes.isEmpty()); ensureActive(); bytes = newBytes.copyOf(); return (++rev).toString()
        }
        override suspend fun write(expectedRevision: String, previousBytes: ByteArray, newBytes: ByteArray, ensureActive: () -> Unit): String {
            check(expectedRevision == rev.toString() && bytes.contentEquals(previousBytes)); ensureActive(); bytes = newBytes.copyOf(); return (++rev).toString()
        }
    }

    @Test fun localSecurityAndReviewedSyncUseDistinctConfirmationSteps() {
        val dir = Files.createTempDirectory("kp-dialog-")
        val left = dir.resolve("current.kdbx")
        val right = dir.resolve("peer.kdbx")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        val gateway = object : LocalKeePassGateway {
            override val available = true
            override fun source(location: String) = JvmLocalKeePassSource(location)
            override suspend fun choose(create: Boolean): LocalKeePassSelection {
                val path = if (create) left else right
                return LocalKeePassSelection(path.fileName.toString(), path.toString(), source(path.toString()))
            }
        }
        val state = VaultAppState(vault, scope, System::currentTimeMillis, localKeePassGateway = gateway).providers
        val security = mutableStateOf(true)
        val password = "fixture-previous"
        try {
            runBlocking {
                vault.create("fixture-master")
                state.hydrate()
                state.show()
                state.chooseKeePass(true, "Work", password)
                withTimeout(30_000) { while (state.busy) delay(5) }
                assertNull(state.problem)
            }
            runDesktopComposeUiTest(width = 1080, height = 850) {
                setContent { MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(VaultThemeMode.LIGHT) {
                    if (security.value) KeePassSecurityDialog(state, checkNotNull(state.keepassWorkspace)) { security.value = false }
                    else KeePassComparisonAction(state)
                } } }
                onNodeWithTag("kp-security-save").assertIsNotEnabled()
                onNode(isDialog()).capturePageDesign("kp-security")
                onNodeWithTag("kp-current").performTextInput(password)
                onNode(isToggleable()).performClick()
                onNodeWithTag("kp-new").performScrollTo().performTextInput("fixture-next")
                onNodeWithTag("kp-security-save").assertIsNotEnabled()
                onNodeWithTag("kp-repeat").performScrollTo().performTextInput("fixture-next")
                onNodeWithTag("kp-security-save").performClick()
                waitUntil(timeoutMillis = 30_000) { !state.busy && !security.value }
                Files.copy(left, right)
                onNodeWithTag("keepass-compare").performClick()
                waitUntil(timeoutMillis = 30_000) { state.comparisonTarget != null && !state.busy }
                onNodeWithTag("keepass-compare-auth").performTextInput("fixture-next")
                onNodeWithTag("keepass-compare-start").performClick()
                waitUntil(timeoutMillis = 30_000) { state.comparisonPlan != null && !state.busy }
                onNodeWithTag("kp-sync").performClick()
                onNode(isDialog()).capturePageDesign("kp-sync-confirm")
                onNodeWithTag("kp-sync-confirm").performClick()
                waitUntil(timeoutMillis = 30_000) { state.comparisonPlan == null && !state.busy }
                assertNull(state.problem)
                assertTrue(state.message)
                assertEquals(left.toString(), state.localConnection?.location)
                val ws = assertNotNull(state.keepassWorkspace)
                val rule = NativeKeePassWindowRule("Test *", "{USERNAME}{TAB}{PASSWORD}")
                val patch = NativeKeePassEntryPatch(listOf(
                    NativeKeePassField("Title", "Sample", false),
                    NativeKeePassField("UserName", "fixture", false),
                    NativeKeePassField("Password", "fixture-data", true),
                ), options = NativeKeePassEntryOptions(autoType = NativeKeePassAutoType(rules = listOf(rule))))
                runOnIdle { state.saveKeePass(null, ws.rootGroupId, patch) }
                waitUntil(timeoutMillis = 30_000) { !state.busy }
                val updated = assertNotNull(state.keepassWorkspace)
                val id = updated.entries.single().id
                runOnIdle { state.selectKeePassEntry(id) }
                waitUntil(timeoutMillis = 30_000) { !state.busy }
                val selected = assertNotNull(state.keepassDetail)
                assertFalse(updated.entries.single().fillEligible)
                val checked = runBlocking { state.checkedAutoTypeEntry(selected) }
                assertEquals(rule.sequence, autoTypePlan(updated, checked, "Test Window")?.sequence)
                assertNull(autoTypePlan(updated, checked, "Different Window"))
                Files.write(left, Files.readAllBytes(right))
                runBlocking { state.checkLocalKeePassRevision() }
                assertEquals(ProviderProblem.CONFLICT, state.problem)
                assertFalse(checkNotNull(state.keepassWorkspace).writable)
                assertFalse(checkNotNull(state.keepassDetail).entry.writable)
            }
        } finally { state.lock(); scope.cancel(); vault.close() }
    }

    @Test fun selectRightMaskConflictRequireChoiceAndOpenSavedCopy() {
        val left = Source(); val right = Source(); val output = Source()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        var leftSelected = false
        val gateway = object : LocalKeePassGateway {
            override val available = true
            override fun source(location: String): KeePassSource = when (location) { "left" -> left; "right" -> right; "output" -> output; else -> error("Unexpected selection") }
            override suspend fun choose(create: Boolean): LocalKeePassSelection {
                val name = if (create) "output" else if (leftSelected) "right" else "left".also { leftSelected = true }
                return LocalKeePassSelection(name, name, source(name))
            }
        }
        val app = VaultAppState(vault, scope, System::currentTimeMillis, localKeePassGateway = gateway)
        val state = app.providers; val password = "synthetic-compare"
        fun title(value: String) = NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Example", false), NativeKeePassField("Password", value, true)))
        try {
            val id = runBlocking {
                val a = JvmNativeKeePassSession(left); val first = a.create("Fixture", KdbxCredentials(password))
                val added = a.createEntry(first.rootGroupId, title("before-secret")).entries.single().id
                a.lock(); right.bytes = left.bytes.copyOf()
                val b = JvmNativeKeePassSession(right); b.open(KdbxCredentials(password)); b.updateEntry(added, title("after-secret")); b.lock()
                vault.create("synthetic-local-master"); state.hydrate(); state.show()
                state.chooseKeePass(false, "left", password)
                withTimeout(30_000) { while (state.busy) delay(5) }; assertNull(state.problem)
                added
            }
            val originalLeft = left.bytes.copyOf(); val originalRight = right.bytes.copyOf()
            runDesktopComposeUiTest(width = 1100, height = 850) {
                setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) { KeePassComparisonAction(state) } } }
                onNodeWithTag("keepass-compare").performClick()
                waitUntil(timeoutMillis = 30_000) { state.comparisonTarget == "right" && !state.busy }
                onNodeWithTag("keepass-compare-auth").performTextInput(password)
                onNodeWithTag("keepass-compare-start").performClick()
                waitUntil(timeoutMillis = 30_000) { !state.busy && state.comparisonPlan != null }
                onNodeWithTag("keepass-compare-preview").assertIsNotEnabled()
                onNodeWithText("after-secret", substring = true).assertDoesNotExist()
                onNodeWithTag("keepass-compare-entry:$id-RIGHT").performScrollTo().performClick()
                onNodeWithTag("keepass-compare-preview").performClick()
                onNodeWithTag("keepass-compare-password").performTextInput("output-secret")
                onNodeWithTag("keepass-compare-write").assertIsNotEnabled()
                onNodeWithTag("keepass-compare-repeat").performTextInput("output-secret")
                onNodeWithTag("keepass-compare-write").performClick()
                waitUntil(timeoutMillis = 30_000) { !state.busy && state.localConnection?.location == "output" }
                assertNull(state.problem); assertNull(state.comparisonPlan)
            }
            assertContentEquals(originalLeft, left.bytes); assertContentEquals(originalRight, right.bytes)
        } finally { state.lock(); scope.cancel(); vault.close() }
    }
}
