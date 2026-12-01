package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.App
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.backup.BackupStatus
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import monica_kmp.composeapp.generated.resources.*
import java.io.File
import java.nio.file.Files
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class WorkspaceStatusInteractionTest {
    @Test fun wideBarLivesBelowContentAndHasSeparateActions() = withUi { app, _ ->
        val bar = onNodeWithTag("workspace-status-wide").getUnclippedBoundsInRoot()
        val content = onNodeWithTag("workspace-status-content").getUnclippedBoundsInRoot()
        assertTrue(bar.top >= content.bottom && bar.bottom <= 820.dp)
        val path = onNodeWithTag("workspace-path").getUnclippedBoundsInRoot()
        val activity = onNodeWithTag("workspace-activity").getUnclippedBoundsInRoot()
        val security = onNodeWithTag("workspace-security").getUnclippedBoundsInRoot()
        assertTrue(path.right <= activity.left && activity.right <= security.left)
        onNodeWithTag("workspace-crumb-source").assertTextEquals("Monica")
        onNodeWithTag("workspace-security").assertContentDescriptionEquals("Local check · 1 at risk")
        capture("wide-en")
        runOnIdle { app.updateLanguage(VaultLanguage.CHINESE) }
        await(hasContentDescription("本地检查 · 1 项风险"))
        capture("wide-zh")
    }

    @Test fun compactWindowsHideStatusOnEveryPageWithoutReservingSpace() = withUi(width = 390, fontScale = 1.5f) { app, _ ->
        for (destination in VaultDestination.entries) {
            runOnIdle { app.selectDestination(destination) }
            assertNoStatusOrReservedSpace()
            if (destination in listOf(VaultDestination.AUTHENTICATOR, VaultDestination.SETTINGS, VaultDestination.PASSWORDS)) {
                capture("compact-large-${destination.name.lowercase()}")
            }
        }
    }

    @Test fun settingsRootAndDetailsHideStatusAtEveryWindowSize() = withUi { app, controls ->
        for (width in listOf(1180, 620, 390)) {
            runOnIdle { controls.width.value = width; app.selectDestination(VaultDestination.SETTINGS) }
            assertNoStatusOrReservedSpace()
            capture("settings-$width")
            runOnIdle { app.openSettingsPage("DATA") }
            await(hasText("Database & Backup"))
            assertNoStatusOrReservedSpace()
            runOnIdle { app.selectDestination(VaultDestination.AUTHENTICATOR) }
            if (width == 1180) onNodeWithTag("workspace-status-wide").assertIsDisplayed()
            else assertNoStatusOrReservedSpace()
        }
    }

    @Test fun hidingStatusDismissesActivityDialogAndWideningRestoresOnlyTheBar() = withUi { app, controls ->
        onNodeWithTag("workspace-activity").performClick()
        await(hasText("Activity & sync"))
        runOnIdle { controls.width.value = 620 }
        assertNoStatusOrReservedSpace()
        onNodeWithText("Activity & sync").assertDoesNotExist()
        runOnIdle { controls.width.value = 1180 }
        onNodeWithTag("workspace-status-wide").assertIsDisplayed()
        onNodeWithText("Activity & sync").assertDoesNotExist()
        onNodeWithTag("workspace-activity").performClick()
        runOnIdle { app.selectDestination(VaultDestination.SETTINGS) }
        assertNoStatusOrReservedSpace()
        onNodeWithText("Activity & sync").assertDoesNotExist()
    }

    @Test fun resizingAcrossBreakpointPreservesAnActualUnsavedEditor() = withUi { app, controls ->
        runOnIdle { app.requestNewLocalLogin() }
        await(hasText("Title *") and hasSetTextAction())
        onNode(hasText("Title *") and hasSetTextAction()).performTextInput("Retain while resizing")
        waitUntil { app.desktopWorkspace.hasUnsavedChanges }
        runOnIdle { controls.width.value = 620 }
        assertNoStatusOrReservedSpace()
        onNode(hasText("Title *") and hasSetTextAction()).assertTextContains("Retain while resizing")
        runOnIdle { controls.width.value = 1180 }
        onNodeWithTag("workspace-status-wide").assertIsDisplayed()
        onNode(hasText("Title *") and hasSetTextAction()).assertTextContains("Retain while resizing")
        assertTrue(app.desktopWorkspace.hasUnsavedChanges)
    }

    @Test fun breadcrumbCancelRetainsDraftAndDiscardReturnsToRootWithoutSaving() = withUi { app, _ ->
        runOnIdle { app.selectedCategory = "Synthetic folder"; app.requestNewLocalLogin() }
        await(hasText("Title *") and hasSetTextAction())
        onNode(hasText("Title *") and hasSetTextAction()).performTextInput("Must not save this draft")
        await(hasContentDescription("Local save · Unsaved changes"))
        onNodeWithTag("workspace-crumb-source").performClick()
        await(hasText("Discard unsaved changes?"))
        onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        onNode(hasText("Title *") and hasSetTextAction()).assertTextContains("Must not save this draft")
        assertEquals("Synthetic folder", app.selectedCategory)
        onNodeWithTag("workspace-crumb-source").performClick()
        onNodeWithText("Discard and continue").performClick()
        waitUntil { !app.isAddDialogOpen && !app.desktopWorkspace.hasUnsavedChanges }
        assertNull(app.selectedCategory)
        assertEquals(listOf("one"), app.entries.map { it.id })
        onNodeWithText("Must not save this draft").assertDoesNotExist()
    }

    @Test fun savedPasswordRecomputesSecurityWithoutReopeningTheVault() = withUi { app, _ ->
        runOnIdle { app.saveEntry("one", "Synthetic login", "fixture", "Vz9!mT4#sK8@pR2", "https://example.invalid", "", "") }
        await(hasContentDescription("Local check · no findings"))
        assertEquals("Vz9!mT4#sK8@pR2", app.entries.single().password)
        runOnIdle { app.saveEntry("one", "Synthetic login", "fixture", "weak", "http://example.invalid", "", "") }
        await(hasContentDescription("Local check · 1 at risk"))
    }

    @Test fun compactDetailKeepsItsOwnBackActionWithoutAStatusBar() = withUi(width = 620) { app, _ ->
        runOnIdle { app.openLocalSearchResult("one") }
        await(hasContentDescription("Edit"))
        assertNoStatusOrReservedSpace()
        onNodeWithContentDescription("Back").performClick()
        await(hasContentDescription("Add Password"))
        assertNoStatusOrReservedSpace()
    }

    @Test fun privacyShieldDisposesPathAndActivityDialogAndLockClearsActions() = withUi { app, controls ->
        runOnIdle { app.selectedCategory = "Private synthetic path" }
        onNodeWithTag("workspace-activity").performClick()
        await(hasText("Activity & sync"))
        runOnIdle { controls.shield.value = true }
        onNodeWithTag("workspace-status-host").assertDoesNotExist()
        onNodeWithText("Activity & sync").assertDoesNotExist()
        onNodeWithText("Private synthetic path").assertDoesNotExist()
        runOnIdle { controls.shield.value = false }
        onNodeWithTag("workspace-status-wide").assertIsDisplayed()
        onNodeWithText("Activity & sync").assertDoesNotExist()
        onNodeWithTag("workspace-lock").performClick()
        waitUntil { !app.isUnlocked }
        onNodeWithTag("workspace-status-host").assertDoesNotExist()
        onNodeWithContentDescription("Local check · 1 at risk").assertDoesNotExist()
    }

    @Test fun pendingConnectionRecoveryIsVisibleWithoutOpeningOrContactingIt() =
        withUi(connections = ProviderConnections(pendingWrites = setOf("dav:fixture"))) { app, _ ->
            await(hasContentDescription("Connection recovery · Review needed"))
            assertEquals(1, workspaceActivities(app).single { it.id == "pending" }.count)
            onNodeWithTag("workspace-activity").performClick()
            onNodeWithText("1 pending items").assertIsDisplayed()
            onNodeWithText("Shows current operations and the last reported result. Idle does not confirm that remote copies are up to date.")
                .performScrollTo().assertIsDisplayed()
        }

    @Test fun keyboardCanOpenStatusDetailsAndNavigateToDataSettings() = withUi { app, _ ->
        onNodeWithTag("workspace-activity").requestFocus().performKeyInput { pressKey(Key.Enter) }
        await(hasText("Activity & sync"))
        onNodeWithText("Open databases & backup").performClick()
        waitUntil { app.currentDestination == VaultDestination.SETTINGS }
        await(hasText("Database & Backup"))
        assertNoStatusOrReservedSpace()
    }

    @Test fun nativeKeePassAncestorsNavigateWithoutRewritingTheEncryptedFile() {
        val directory = Files.createTempDirectory("monica-status-kdbx-").toFile()
        val file = File(directory, "synthetic.kdbx")
        val source = JvmLocalKeePassSource(file.absolutePath)
        val session = createNativeKeePassSession(source)
        val secret = "Synthetic-Status-Kdbx!"
        lateinit var parent: String
        lateinit var child: String
        try {
            runBlocking {
                val root = session.create("Synthetic vault", KdbxCredentials(secret)).rootGroupId
                parent = session.createGroup(root, "Projects").groups.single { it.name == "Projects" }.id
                child = session.createGroup(parent, "Private folder").groups.single { it.name == "Private folder" }.id
            }
            session.lock()
            val original = file.readBytes()
            val picker = object : LocalKeePassGateway {
                override val available = true
                override fun source(location: String) = JvmLocalKeePassSource(location)
                override suspend fun choose(create: Boolean) = LocalKeePassSelection(file.name, file.absolutePath, source)
            }
            withUi(picker = picker) { app, _ ->
                runOnIdle { app.providers.chooseKeePass(false, "Synthetic vault", secret) }
                waitUntil(timeoutMillis = 20_000) { app.providers.keepassWorkspace != null && !app.providers.busy }
                runOnIdle { app.providers.show(); app.providers.selectedGroup = child }
                onNodeWithTag("workspace-crumb-$child").assertTextEquals("Private folder")
                onNodeWithTag("workspace-crumb-$parent").performClick()
                assertEquals(parent, app.providers.selectedGroup)
                onNodeWithTag("workspace-crumb-$child").assertDoesNotExist()
                capture("native-keepass")
                onNodeWithTag("workspace-crumb-source").performClick()
                assertNull(app.providers.selectedGroup)
                assertContentEquals(original, file.readBytes())
            }
        } finally {
            // Retain the synthetic encrypted fixture with this run's recovery evidence.
            session.lock()
        }
    }

    @Test fun largeFontCompactLayoutAlsoHidesTheStatusBar() = withUi(fontScale = 1.6f) { _, _ ->
        assertNoStatusOrReservedSpace()
    }

    @Test fun backupRetryConflictAndRetentionNeverLookSuccessfullySynced() {
        for (status in listOf(BackupStatus.FAILED, BackupStatus.RETRY, BackupStatus.AUTHENTICATION))
            assertEquals(WorkspacePhase.FAILED, workspaceBackupPhase(false, false, true, status))
        for (status in listOf(BackupStatus.REVIEW, BackupStatus.CONFLICT, BackupStatus.RETENTION))
            assertEquals(WorkspacePhase.PENDING, workspaceBackupPhase(false, false, false, status))
        assertEquals(WorkspacePhase.RUNNING, workspaceBackupPhase(true, false, true, BackupStatus.COMPLETE))
        assertEquals(WorkspacePhase.PENDING, workspaceBackupPhase(false, false, true, BackupStatus.COMPLETE))
        assertEquals(WorkspacePhase.COMPLETE, workspaceBackupPhase(false, false, false, BackupStatus.COMPLETE))
        assertEquals(WorkspacePhase.IDLE, workspaceBackupPhase(false, false, false, BackupStatus.IDLE))
    }

    @Test fun failuresAndPendingWorkOutrankOldSuccessAndPathsTerminateOnInvalidTrees() {
        fun activity(phase: WorkspacePhase) = WorkspaceActivity(phase.name, Res.string.workspace_sources, phase)
        assertEquals(WorkspacePhase.FAILED, listOf(WorkspacePhase.COMPLETE, WorkspacePhase.RUNNING, WorkspacePhase.PENDING, WorkspacePhase.FAILED).map(::activity).primaryActivity().phase)
        assertEquals(WorkspacePhase.PENDING, listOf(WorkspacePhase.COMPLETE, WorkspacePhase.PENDING).map(::activity).primaryActivity().phase)
        assertEquals(listOf("root", "parent", "child"), workspaceAncestorIds("child", mapOf("root" to null, "parent" to "root", "child" to "parent")))
        assertEquals(listOf("child"), workspaceAncestorIds("child", mapOf("child" to "missing")))
        assertEquals(2, workspaceAncestorIds("a", mapOf("a" to "b", "b" to "a")).distinct().size)
        assertTrue(workspaceAncestorIds("missing", emptyMap()).isEmpty())
    }

    private class Controls(width: Int) {
        val width = mutableStateOf(width)
        val shield = mutableStateOf(false)
    }

    private fun withUi(width: Int = 1180, fontScale: Float = 1f, connections: ProviderConnections = ProviderConnections(),
        picker: LocalKeePassGateway = UnavailableLocalKeePassGateway, block: ComposeUiTest.(VaultAppState, Controls) -> Unit) {
        val locale = java.util.Locale.getDefault()
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        runBlocking {
            assertEquals(VaultCreateResult.Success, service.create(MASTER))
            service.saveUiPreferences(VaultUiPreferences(language = "en", quickSetupCompleted = true, reduceAnimations = true))
            service.upsert(VaultEntry("one", "Synthetic login", "fixture", "weak"))
            service.saveProviderConnections(connections, service.sessionGeneration, service.getProviderConnections())
            service.lock()
        }
        try {
            runDesktopComposeUiTest(width = 1180, height = 820) {
                var app: VaultAppState? = null
                val controls = Controls(width)
                setContent {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                        Box(Modifier.width(controls.width.value.dp).fillMaxHeight()) {
                            App(service, UnavailableExchangeFileGateway, UnavailableRemoteTransportFactory, System::currentTimeMillis,
                                desktopWorkspaceEnabled = true, privacyShieldVisible = controls.shield.value,
                                localKeePassGateway = picker, onStateReady = { app = it })
                        }
                    }
                }
                waitUntil(timeoutMillis = 15_000) { app?.isInitialized == true }
                runOnIdle { app!!.unlock(MASTER) }
                waitUntil(timeoutMillis = 20_000) { app?.isUnlocked == true }
                if (width >= 900 && width / fontScale >= 800) await(hasContentDescription("Local check · 1 at risk"))
                block(app!!, controls)
            }
        } finally { service.close(); java.util.Locale.setDefault(locale) }
    }

    private fun ComposeUiTest.await(matcher: SemanticsMatcher) = waitUntil(timeoutMillis = 20_000) {
        onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    }
    private fun ComposeUiTest.assertNoStatusOrReservedSpace() {
        onNodeWithTag("workspace-status-wide").assertDoesNotExist()
        onNodeWithTag("workspace-status-compact").assertDoesNotExist()
        onNodeWithTag("workspace-path").assertDoesNotExist()
        val host = onNodeWithTag("workspace-status-host").getUnclippedBoundsInRoot()
        val content = onNodeWithTag("workspace-status-content").getUnclippedBoundsInRoot()
        assertEquals(host.bottom, content.bottom)
    }
    private fun ComposeUiTest.capture(name: String) {
        val dir = System.getProperty("monica.kmp.uiEvidenceDir")?.let { File(it).apply { mkdirs() } } ?: return
        val bitmap = onNodeWithTag("workspace-status-host").captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.readPixels(pixels)
        val image = java.awt.image.BufferedImage(bitmap.width, bitmap.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        check(javax.imageio.ImageIO.write(image, "png", File(dir, "status-$name.png")))
    }
    companion object { const val MASTER = "Synthetic-Workspace-Status!" }
}
