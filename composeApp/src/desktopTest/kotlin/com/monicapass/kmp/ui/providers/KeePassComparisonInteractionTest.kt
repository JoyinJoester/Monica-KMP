package com.monicapass.kmp.ui.providers

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.Role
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

    @Test fun toolsSearchDragConfirmMaintainAndBackUpLocalDatabase() {
        val dir = Files.createTempDirectory("kp-workspace-")
        val file = dir.resolve("database.kdbx")
        val folder = Files.createDirectory(dir.resolve("backup"))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        val gateway = object : LocalKeePassGateway {
            override val available = true
            override fun source(location: String) = JvmLocalKeePassSource(location)
            override suspend fun chooseBackupDirectory() = folder.toString()
            override suspend fun choose(create: Boolean) = LocalKeePassSelection("Work", file.toString(), source(file.toString()))
        }
        val state = VaultAppState(vault, scope, System::currentTimeMillis, localKeePassGateway = gateway).providers
        val password = "tools-fixture"
        try {
            runBlocking {
                vault.create("fixture-master")
                state.hydrate()
                state.show()
                state.chooseKeePass(true, "Work", password)
                withTimeout(30_000) { while (state.busy) delay(5) }
                val root = checkNotNull(state.keepassWorkspace).rootGroupId
                state.mutateKeePass({ session ->
                    session.createGroup(root, "Engineering")
                    val item = session.createEntry(root, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Portal", false),
                        NativeKeePassField("UserName", "demo", false))))
                    session.addAttachment(item.entries.single().id, "guide.txt", ByteArray(2048))
                })
                withTimeout(30_000) { while (state.busy) delay(5) }
                assertNull(state.problem)
            }
            val initial = checkNotNull(state.keepassWorkspace)
            val id = initial.entries.single().id
            val group = initial.groups.single { it.name == "Engineering" }.id
            runDesktopComposeUiTest(width = 1080, height = 850) {
                setContent { MonicaResourceProvider(VaultLanguage.CHINESE) { MonicaTheme(VaultThemeMode.LIGHT) {
                    val ws = checkNotNull(state.keepassWorkspace)
                    KeePassToolsDialog(state, ws, "", {}, {})
                } } }
                onNodeWithTag("kp-advanced").performClick()
                onNodeWithTag("kp-query").performTextInput("Port")
                waitUntil(timeoutMillis = 15_000) { onAllNodesWithText("Portal").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("kp-batch-copy").assertDoesNotExist()
                onNode(isDialog()).capturePageDesign("kp-organize")
                onNodeWithTag("kp-pick-$id").performClick()
                onNodeWithTag("kp-batch-copy").assertIsDisplayed()
                onNodeWithTag("kp-pick-$id").performClick()
                onNodeWithTag("kp-batch-copy").assertDoesNotExist()
                val from = onNodeWithTag("kp-drag-$id", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
                val to = onNodeWithTag("kp-group-$group").fetchSemanticsNode().boundsInRoot.center
                onNode(isDialog()).performMouseInput {
                    moveTo(from); press()
                    moveTo(from + (to - from) * .2f, delayMillis = 15)
                    moveTo(to, delayMillis = 20)
                    release()
                }
                onNodeWithTag("kp-tools-confirm").performClick()
                waitUntil(timeoutMillis = 30_000) { !state.busy }
                assertNull(state.problem)
                assertEquals(group, state.keepassWorkspace?.entries?.single()?.groupId)
                onNodeWithTag("kp-tools-MAINTENANCE").performClick()
                waitUntil(timeoutMillis = 30_000) { onAllNodesWithTag("kp-keep").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("kp-keep").performTextReplacement("0")
                onNode(isDialog()).capturePageDesign("kp-maintenance")
                onNodeWithTag("kp-trim").performClick()
                assertEquals(1, state.keepassWorkspace?.entries?.single()?.historyCount)
                onNodeWithTag("kp-tools-confirm").performClick()
                waitUntil(timeoutMillis = 30_000) { !state.busy }
                assertEquals(0, state.keepassWorkspace?.entries?.single()?.historyCount)
                waitUntil(timeoutMillis = 30_000) { !state.busy && onAllNodesWithTag("kp-keep").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("kp-tools-BACKUP").performClick()
                onNodeWithTag("kp-backup-folder").performClick()
                waitUntil(timeoutMillis = 30_000) { !state.busy }
                val backupSwitches = onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch))
                backupSwitches.assertCountEquals(2)
                backupSwitches[0].performClick()
                waitUntil(timeoutMillis = 30_000) { !state.busy }
                backupSwitches[1].performClick()
                waitUntil(timeoutMillis = 30_000) { !state.busy }
                onNode(isDialog()).capturePageDesign("kp-backup")
                onNodeWithTag("kp-backup-now").performClick()
                waitUntil(timeoutMillis = 30_000) { !state.busy }
                assertNull(state.problem)
                assertEquals(KeePassBackup(folder.toString(), true, true), state.localConnection?.backup)
                assertEquals(1L, Files.list(folder).use { it.count() })
                runOnIdle { state.openSavedKeePass(checkNotNull(state.localConnection), password) }
                waitUntil(timeoutMillis = 30_000) { !state.busy }
                assertNull(state.problem)
                assertEquals(2L, Files.list(folder).use { it.count() })
            }
        } finally { state.lock(); scope.cancel(); vault.close() }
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
                val crypto = onNodeWithTag("kp-crypto-options")
                onNode(isDialog()).capturePageDesign("kp-security")
                onAllNodes(hasSetTextAction()).assertCountEquals(1)
                crypto.performClick()
                onAllNodes(hasSetTextAction()).assertCountEquals(4)
                onNode(isDialog()).capturePageDesign("kp-security-expanded")
                crypto.performClick()
                onNodeWithTag("kp-security-save").assertIsNotEnabled()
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
