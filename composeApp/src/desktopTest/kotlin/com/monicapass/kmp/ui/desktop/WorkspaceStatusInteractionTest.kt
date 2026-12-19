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
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.providers.cloud.*
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import monica_kmp.composeapp.generated.resources.*
import java.io.File
import java.nio.file.Files
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class WorkspaceStatusInteractionTest {
    @Test fun aggregateSelectionKeepsListAndChromeStillDuringDetailEntrance() = withUi { app, _ ->
        runOnIdle { app.updateReduceAnimations(false); app.selectDestination(VaultDestination.VAULT_V2) }
        await(hasText("Synthetic login") and hasClickAction())
        val list = onNodeWithTag("vault-master-pane").getUnclippedBoundsInRoot()
        val listContent = onNodeWithTag("vault-toolbar").getUnclippedBoundsInRoot()
        val settings = onNodeWithTag("dock_settings").getUnclippedBoundsInRoot()
        val bar = onNodeWithTag("workspace-status-wide").getUnclippedBoundsInRoot()
        mainClock.autoAdvance = false
        try {
            onNode(hasText("Synthetic login") and hasClickAction()).performClick()
            mainClock.advanceTimeByFrame()
            assertTrue(app.returnToUnifiedVault)
            assertEquals(VaultDestination.PASSWORDS, app.currentDestination)
            for (advance in listOf(0L, 64L, 250L)) {
                if (advance > 0) mainClock.advanceTimeBy(advance)
                assertEquals(list, onNodeWithTag("vault-master-pane").getUnclippedBoundsInRoot())
                assertEquals(listContent, onNodeWithTag("vault-toolbar").getUnclippedBoundsInRoot())
                assertEquals(settings, onNodeWithTag("dock_settings").getUnclippedBoundsInRoot())
                assertEquals(bar, onNodeWithTag("workspace-status-wide").getUnclippedBoundsInRoot())
            }
        } finally { mainClock.autoAdvance = true }
    }

    @Test fun desktopNavigationMotionKeepsSettingsButtonFixedAndAppPreferenceStopsIt() = withUi { app, _ ->
        runOnIdle { app.updateReduceAnimations(false) }
        val settings = onNodeWithTag("dock_settings").getUnclippedBoundsInRoot()
        // The outer pane tag precedes its draw transform; measure a child inside the layer.
        val toolbar = onNodeWithTag("password-toolbar").getUnclippedBoundsInRoot()
        val list = onNodeWithTag("password_list_pane").getUnclippedBoundsInRoot()
        mainClock.autoAdvance = false
        try {
            runOnIdle { app.selectDestination(VaultDestination.SETTINGS) }
            mainClock.advanceTimeByFrame()
            assertEquals(settings, onNodeWithTag("dock_settings").getUnclippedBoundsInRoot())
            mainClock.advanceTimeBy(250)
            runOnIdle { app.selectDestination(VaultDestination.PASSWORDS) }
            mainClock.advanceTimeByFrame()
            assertEquals(toolbar, onNodeWithTag("password-toolbar").getUnclippedBoundsInRoot())
            val entering = onNodeWithTag("password_list_pane").getUnclippedBoundsInRoot()
            assertTrue(entering.top > list.top, "List content should move inside a fixed pane: $list -> $entering")
            assertEquals(settings, onNodeWithTag("dock_settings").getUnclippedBoundsInRoot())
            runOnIdle { app.updateReduceAnimations(true) }
            mainClock.advanceTimeByFrame()
            assertEquals(list, onNodeWithTag("password_list_pane").getUnclippedBoundsInRoot())
        } finally { mainClock.autoAdvance = true }
    }

    @Test fun wideBarLivesBelowContentAndHasSeparateActions() = withUi { app, _ ->
        val bar = onNodeWithTag("workspace-status-wide").getUnclippedBoundsInRoot()
        val content = onNodeWithTag("workspace-status-content").getUnclippedBoundsInRoot()
        assertTrue(bar.top >= content.bottom && bar.bottom <= 820.dp)
        val name = onNodeWithTag("workspace-vault-name", useUnmergedTree = true).assertTextEquals("Monica").assertHasNoClickAction().getUnclippedBoundsInRoot()
        val path = onNodeWithTag("workspace-location", useUnmergedTree = true).assertIsDisplayed()
            .assertTextContains("Passwords", substring = true).getUnclippedBoundsInRoot()
        assertTrue(path.right > path.left && path.left >= name.right)
        onNodeWithTag("workspace-activity").assertDoesNotExist()
        val security = onNodeWithTag("workspace-security").getUnclippedBoundsInRoot()
        val lock = onNodeWithTag("workspace-lock").getUnclippedBoundsInRoot()
        assertTrue(name.right <= security.left && security.right <= lock.left)
        onNodeWithTag("workspace-security").requestFocus().performKeyInput { pressKey(Key.Enter) }
        assertTrue(app.desktopSecurityTool.isOpenFor(true, app.desktopSessionVersion))
        capture("wide-en")
        runOnIdle { app.updateLanguage(VaultLanguage.CHINESE) }
        await(hasContentDescription("安全建议 1"))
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

    @Test fun settingsRootAndDetailsHideStatusAndOnlyWideWindowsKeepTheInset() = withUi { app, controls ->
        for (width in listOf(1180, 620, 390)) {
            runOnIdle { controls.width.value = width; app.selectDestination(VaultDestination.SETTINGS) }
            if (width == 1180) assertHiddenStatusWithInset() else assertNoStatusOrReservedSpace()
            capture("settings-$width")
            runOnIdle { app.openSettingsPage("DATA") }
            await(hasText("Database & Backup"))
            if (width == 1180) assertHiddenStatusWithInset() else assertNoStatusOrReservedSpace()
            runOnIdle { app.selectDestination(VaultDestination.AUTHENTICATOR) }
            if (width == 1180) onNodeWithTag("workspace-status-wide").assertIsDisplayed()
            else assertNoStatusOrReservedSpace()
        }
    }

    @Test fun settingsButtonNeverMovesOnMouseNavigation() = checkSettingsGeometry(1f)

    @Test fun settingsButtonNeverMovesWithLargeText() = checkSettingsGeometry(1.4f)

    @Test fun settingsButtonNeverMovesAtFractionalInterfaceScale() = checkSettingsGeometry(1f, 115)

    private fun checkSettingsGeometry(fontScale: Float, scalePercent: Int = 100) = withUi(fontScale = fontScale) { app, _ ->
        runOnIdle { app.updateInterfaceScalePercent(scalePercent) }
        val button = onNodeWithTag("dock_settings").getUnclippedBoundsInRoot()
        val content = onNodeWithTag("workspace-status-content").getUnclippedBoundsInRoot()
        capture("before-settings-$fontScale-$scalePercent")
        repeat(2) {
            onNodeWithTag("dock_settings").performMouseInput { click() }
            waitForIdle()
            assertEquals(VaultDestination.SETTINGS, app.currentDestination)
            assertHiddenStatusWithInset()
            assertEquals(button, onNodeWithTag("dock_settings").getUnclippedBoundsInRoot())
            assertEquals(content, onNodeWithTag("workspace-status-content").getUnclippedBoundsInRoot())
            onNode(hasText("Database & Backup") and hasClickAction() and hasAnyAncestor(hasTestTag("desktop_master_list")))
                .performScrollTo().performMouseInput { click() }
            waitForIdle()
            assertTrue(app.settingsDetailVisible)
            assertEquals(button, onNodeWithTag("dock_settings").getUnclippedBoundsInRoot())
            capture("settings-stable-$fontScale-$scalePercent")
            onNodeWithTag("dock_item_PASSWORDS").performMouseInput { click() }
            onNodeWithTag("workspace-location", useUnmergedTree = true).assertIsDisplayed()
            assertEquals(button, onNodeWithTag("dock_settings").getUnclippedBoundsInRoot())
            assertEquals(content, onNodeWithTag("workspace-status-content").getUnclippedBoundsInRoot())
        }
    }

    @Test fun hidingStatusDismissesActivityDialogAndWideningRestoresOnlyTheBar() = withUi(connections = pendingConnection) { app, controls ->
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
        assertHiddenStatusWithInset()
        onNodeWithText("Activity & sync").assertDoesNotExist()
    }

    @Test fun passwordToolbarShortcutsAndSettingsProtectAnUnsavedEditor() = withUi { app, _ ->
        val host = onNodeWithTag("workspace-status-host")
        host.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.F) } }
        onNodeWithTag("topbar-search-input").assertIsFocused()
        host.performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.N) } }
        val title = hasText("Title *") and hasSetTextAction()
        await(title)
        onNode(title).performTextInput("Keep this draft")
        waitUntil { app.desktopWorkspace.hasUnsavedChanges }
        onNodeWithTag("password-more-open").performClick()
        onNode(hasText("Settings") and hasAnyAncestor(isPopup())).performClick()
        await(hasText("Discard unsaved changes?"))
        onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        onNode(title).assertTextContains("Keep this draft")
        assertEquals(VaultDestination.PASSWORDS, app.currentDestination)
    }

    @Test fun resizingAcrossBreakpointPreservesAnActualUnsavedEditor() = withUi { app, controls ->
        onNodeWithTag("password-new").performClick()
        await(hasText("Title *") and hasSetTextAction())
        onNode(hasText("Title *") and hasSetTextAction()).performTextInput("Retain while resizing")
        waitUntil { app.desktopWorkspace.hasUnsavedChanges }
        runOnIdle { controls.width.value = 620 }
        assertNoStatusOrReservedSpace()
        onNodeWithTag("password-toolbar").assertDoesNotExist()
        onNode(hasText("Title *") and hasSetTextAction()).assertTextContains("Retain while resizing")
        runOnIdle { controls.width.value = 1180 }
        onNodeWithTag("workspace-status-wide").assertIsDisplayed()
        onNodeWithTag("password-toolbar").assertIsDisplayed()
        onNode(hasText("Title *") and hasSetTextAction()).assertTextContains("Retain while resizing")
        assertTrue(app.desktopWorkspace.hasUnsavedChanges)
    }

    @Test fun activityNavigationProtectsDraftUntilDiscardIsConfirmed() = withUi { app, _ ->
        runOnIdle { app.selectedCategory = "Synthetic folder"; app.requestNewLocalLogin() }
        await(hasText("Title *") and hasSetTextAction())
        onNode(hasText("Title *") and hasSetTextAction()).performTextInput("Must not save this draft")
        await(hasContentDescription("Unsaved changes"))
        onNodeWithTag("workspace-activity").performClick()
        onNodeWithText("Open databases & backup").performClick()
        await(hasText("Discard unsaved changes?"))
        onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        onNode(hasText("Title *") and hasSetTextAction()).assertTextContains("Must not save this draft")
        assertEquals("Synthetic folder", app.selectedCategory)
        onNodeWithTag("workspace-activity").performClick()
        onNodeWithText("Open databases & backup").performClick()
        onNodeWithText("Discard and continue").performClick()
        waitUntil { !app.isAddDialogOpen && !app.desktopWorkspace.hasUnsavedChanges }
        assertEquals(VaultDestination.SETTINGS, app.currentDestination)
        assertEquals(listOf("one"), app.entries.map { it.id })
        onNodeWithText("Must not save this draft").assertDoesNotExist()
    }

    @Test fun savedPasswordRecomputesSecurityWithoutReopeningTheVault() = withUi { app, _ ->
        runOnIdle { app.saveEntry("one", "Synthetic login", "fixture", "Vz9!mT4#sK8@pR2", "https://example.invalid", "", "") }
        waitUntil { app.entries.single().password == "Vz9!mT4#sK8@pR2" && onAllNodesWithTag("workspace-security").fetchSemanticsNodes().isEmpty() }
        onNodeWithTag("workspace-activity").assertDoesNotExist()
        onNodeWithTag("workspace-lock").assertIsDisplayed()
        capture("quiet")
        assertEquals("Vz9!mT4#sK8@pR2", app.entries.single().password)
        runOnIdle { app.saveEntry("one", "Synthetic login", "fixture", "weak", "http://example.invalid", "", "") }
        await(hasContentDescription("Security suggestions: 1"))
    }

    @Test fun compactDetailKeepsItsOwnBackActionWithoutAStatusBar() = withUi(width = 620) { app, _ ->
        runOnIdle { app.openLocalSearchResult("one") }
        await(hasContentDescription("Edit"))
        assertNoStatusOrReservedSpace()
        onNodeWithContentDescription("Back").performClick()
        await(hasContentDescription("Add Password"))
        assertNoStatusOrReservedSpace()
    }

    @Test fun privacyShieldDisposesIdentityAndActivityDialogAndLockClearsActions() = withUi(connections = pendingConnection) { app, controls ->
        onNodeWithTag("workspace-activity").performClick()
        await(hasText("Activity & sync"))
        runOnIdle { controls.shield.value = true }
        onNodeWithTag("workspace-status-host").assertDoesNotExist()
        onNodeWithText("Activity & sync").assertDoesNotExist()
        onNodeWithTag("workspace-vault-name", useUnmergedTree = true).assertDoesNotExist()
        runOnIdle { controls.shield.value = false }
        onNodeWithTag("workspace-status-wide").assertIsDisplayed()
        onNodeWithText("Activity & sync").assertDoesNotExist()
        onNodeWithTag("workspace-lock").performClick()
        waitUntil { !app.isUnlocked }
        onNodeWithTag("workspace-status-host").assertDoesNotExist()
        onNodeWithContentDescription("Security suggestions: 1").assertDoesNotExist()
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

    @Test fun keyboardCanOpenStatusDetailsAndNavigateToDataSettings() = withUi(connections = pendingConnection) { app, _ ->
        onNodeWithTag("workspace-activity").requestFocus().performKeyInput { pressKey(Key.Enter) }
        await(hasText("Activity & sync"))
        onNodeWithText("Open databases & backup").performClick()
        waitUntil { app.currentDestination == VaultDestination.SETTINGS }
        await(hasText("Database & Backup"))
        assertHiddenStatusWithInset()
    }

    @Test fun keePassNameStaysInBarWhileFolderPickerNavigatesWithoutRewritingFile() {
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
                onNodeWithTag("workspace-vault-name", useUnmergedTree = true).assertTextEquals(file.name).assertHasNoClickAction()
                onNodeWithTag("workspace-location", useUnmergedTree = true).assertTextEquals("› Projects › Private folder")
                onNode(hasText("Private folder") and hasClickAction()).performClick()
                onNodeWithText("Projects").performClick()
                assertEquals(parent, app.providers.selectedGroup)
                onNodeWithTag("workspace-location", useUnmergedTree = true).assertTextEquals("› Projects")
                capture("native-keepass")
                onNode(hasText("Projects") and hasClickAction()).performClick()
                onNodeWithText("All items").performClick()
                assertNull(app.providers.selectedGroup)
                onNodeWithTag("workspace-location", useUnmergedTree = true).assertIsDisplayed().assertTextEquals("› All items")
                runOnIdle { app.providers.trash = true }
                onNodeWithTag("workspace-location", useUnmergedTree = true).assertTextEquals("› Recycle bin")
                assertContentEquals(original, file.readBytes())
            }
        } finally {
            // Retain the synthetic encrypted fixture with this run's recovery evidence.
            session.lock()
        }
    }

    @Test fun keePassSaveNoticeOnlyAppearsInsideTheBottomBar() {
        val file = Files.createTempDirectory("monica-status-save-").resolve("synthetic.kdbx").toFile()
        val picker = object : LocalKeePassGateway {
            override val available = true
            override fun source(location: String) = JvmLocalKeePassSource(location)
            override suspend fun choose(create: Boolean) = LocalKeePassSelection(file.name, file.absolutePath, source(file.absolutePath))
        }
        withUi(picker = picker) { app, controls ->
            runOnIdle { app.providers.show(); app.providers.chooseKeePass(true, "Synthetic vault", MASTER) }
            await(hasTestTag("provider-new") and isEnabled())
            onNodeWithTag("provider-new").performClick()
            onNodeWithTag("provider-entry-title").performTextInput("Synthetic item")
            onNodeWithTag("provider-save").performClick()
            await(hasTestTag("workspace-provider-notice"))
            val content = onNodeWithTag("workspace-status-content").getUnclippedBoundsInRoot()
            val bar = onNodeWithTag("workspace-status-wide").getUnclippedBoundsInRoot()
            val notice = onNodeWithTag("workspace-provider-notice").assertIsDisplayed().getUnclippedBoundsInRoot()
            assertEquals(content.bottom, bar.top)
            assertTrue(notice.top >= bar.top && notice.bottom <= bar.bottom)
            onAllNodesWithText("Operation completed").assertCountEquals(1)
            capture("native-keepass-saved")
            runOnIdle { controls.width.value = 620 }
            assertNoStatusOrReservedSpace()
            onNodeWithText("Operation completed").assertDoesNotExist()
            runOnIdle { controls.width.value = 1180 }
            onNodeWithTag("workspace-provider-notice").assertIsDisplayed()
        }
    }

    @Test fun largeFontCompactLayoutAlsoHidesTheStatusBar() = withUi(fontScale = 1.6f) { _, _ ->
        assertNoStatusOrReservedSpace()
    }

    @Test fun nativeMdbxBreadcrumbIncludesEveryAncestorAndReturnsToRoot() {
        val directory = Files.createTempDirectory("monica-status-mdbx-")
        val selection = SavedMdbxConnection(directory.resolve("Synthetic.mdbx").toString(), "Synthetic MDBX")
        val gateway = testMdbxGateway(DesktopExchangeFileGateway(javax.swing.JPanel()))
        withUi(mdbxGateway = gateway) { app, controls ->
            val state = app.providers.mdbx
            runOnIdle { app.providers.show(); state.show() }
            waitUntil { !state.busy }
            runOnIdle { state.connect(selection, "Synthetic-Mdbx!", null, true, false) {} }
            waitUntil(timeoutMillis = 30_000) { state.unlocked && !state.busy }
            val path = mutableListOf<String>()
            for (name in listOf("Projects", "Work", "Accounts")) {
                runOnIdle { state.saveFolder(name) {} }
                waitUntil(timeoutMillis = 20_000) { !state.busy && state.folders.any { it.title == name } }
                runOnIdle { state.select(state.folders.single { it.title == name }) }
                waitUntil { !state.busy }
                path += name
                onNodeWithTag("workspace-location", useUnmergedTree = true).assertIsDisplayed()
                    .assertTextEquals("› " + path.joinToString(" › "))
            }
            val saved = "An encrypted recovery copy was saved before this change."
            fun assertBottomNotice() {
                onNodeWithTag("mdbx-status-bar").assertDoesNotExist()
                val host = onNodeWithTag("workspace-status-host").getUnclippedBoundsInRoot()
                val content = onNodeWithTag("workspace-status-content").getUnclippedBoundsInRoot()
                val bar = onNodeWithTag("workspace-status-wide").getUnclippedBoundsInRoot()
                val notice = onNodeWithTag("workspace-mdbx-notice").assertIsDisplayed()
                    .assertContentDescriptionEquals(saved).getUnclippedBoundsInRoot()
                assertEquals(host.bottom, bar.bottom)
                assertEquals(content.bottom, bar.top)
                assertTrue(notice.top >= bar.top && notice.bottom <= bar.bottom)
                onAllNodesWithText(saved).assertCountEquals(1)
            }
            assertBottomNotice()
            capture("native-mdbx-path")
            onNodeWithTag("workspace-mdbx-notice").performClick()
            await(hasText("Activity & sync"))
            onNode(hasText(saved) and !hasClickAction()).performScrollTo().assertIsDisplayed()
            onNodeWithText("Close").performClick()
            runOnIdle { controls.width.value = 620 }
            assertNoStatusOrReservedSpace()
            onNodeWithTag("workspace-mdbx-notice").assertDoesNotExist()
            onNodeWithTag("mdbx-status-bar").assertDoesNotExist()
            runOnIdle { controls.width.value = 1180 }
            assertBottomNotice()
            runOnIdle { state.root() }
            onNodeWithTag("workspace-location", useUnmergedTree = true).assertTextEquals("› All items")
            runOnIdle { app.lock() }
            onNodeWithTag("workspace-location", useUnmergedTree = true).assertDoesNotExist()
            onNodeWithText(saved).assertDoesNotExist()
        }
    }

    @Test fun bitwardenFolderFilterIsPartOfTheVisiblePath() {
        val account = BitwardenVaultAccount("fixture", "https://vault.example.invalid", "https://vault.example.invalid/identity",
            "https://vault.example.invalid/api", "fixture@example.invalid", "device", "synthetic", vaultKeyBase64 = "synthetic")
        val view = BitwardenVaultView(account, BitwardenVaultSnapshot(account.accountId, account.vaultUrl, account.email, "{}", 0),
            emptyList(), listOf(BitwardenVaultFolder("work", "Work accounts")))
        val service = object : BitwardenVaultService by UnavailableBitwardenVaultService {
            override val available = true
            override suspend fun beginLogin(vaultUrl: String, email: String, password: String, captchaResponse: String?) = BitwardenVaultLoginResult.Ready(view)
            override suspend fun sync(account: BitwardenVaultAccount) = view
            override suspend fun restoreCached(account: BitwardenVaultAccount, snapshot: BitwardenVaultSnapshot) = view
        }
        withUi(bitwardenService = service) { app, _ ->
            runOnIdle { app.providers.show(); app.providers.loginBitwarden(account.vaultUrl, account.email, "synthetic") }
            waitUntil { app.providers.bitwardenView != null && !app.providers.busy }
            onNodeWithTag("workspace-location", useUnmergedTree = true).assertTextEquals("› All items")
            onNode(hasText("All items") and hasClickAction()).performClick()
            onNodeWithText("Work accounts").performClick()
            onNodeWithTag("workspace-location", useUnmergedTree = true).assertIsDisplayed().assertTextEquals("› Work accounts")
            capture("bitwarden-folder-path")
        }
    }

    @Test fun cloudBreadcrumbTracksDirectoryNavigationAndBack() {
        val fixture = CloudWorkspaceFixture()
        try {
            withUi(cloudGateway = fixture.gateway) { app, _ ->
                val state = app.providers.cloud
                runOnIdle { app.providers.show(); state.show() }
                waitUntil { !state.busy }
                runOnIdle { state.signIn(CloudProvider.ONEDRIVE) }
                waitUntil { state.accounts.isNotEmpty() && !state.busy }
                runOnIdle { state.browse(state.accounts.single()) }
                waitUntil { state.path.size == 1 && !state.busy }
                onNodeWithTag("workspace-location", useUnmergedTree = true).assertTextEquals("› Root")
                onNodeWithTag("cloud-file-folder").performMouseInput { doubleClick() }
                waitUntil { state.path.size == 2 && !state.busy }
                onNodeWithTag("workspace-location", useUnmergedTree = true).assertIsDisplayed().assertTextEquals("› Root › Folder")
                capture("cloud-folder-path")
                onNodeWithTag("cloud-back").performClick()
                waitUntil { state.path.size == 1 && !state.busy }
                onNodeWithTag("workspace-location", useUnmergedTree = true).assertTextEquals("› Root")
            }
        } finally { fixture.vault.close() } // Keep this run's synthetic fixture directory with the evidence.
    }

    @Test fun backupRetryConflictAndRetentionNeverLookSuccessfullySynced() {
        for (status in listOf(BackupStatus.FAILED, BackupStatus.RETRY, BackupStatus.AUTHENTICATION))
            assertEquals(WorkspacePhase.FAILED, workspaceBackupPhase(false, false, true, status))
        for (status in listOf(BackupStatus.REVIEW, BackupStatus.RETENTION))
            assertEquals(WorkspacePhase.PENDING, workspaceBackupPhase(false, false, false, status))
        assertEquals(WorkspacePhase.CONFLICT, workspaceBackupPhase(false, false, true, BackupStatus.CONFLICT))
        assertEquals(WorkspacePhase.RUNNING, workspaceBackupPhase(true, false, true, BackupStatus.COMPLETE))
        assertEquals(WorkspacePhase.PENDING, workspaceBackupPhase(false, false, true, BackupStatus.COMPLETE))
        assertEquals(WorkspacePhase.COMPLETE, workspaceBackupPhase(false, false, false, BackupStatus.COMPLETE))
        assertEquals(WorkspacePhase.IDLE, workspaceBackupPhase(false, false, false, BackupStatus.IDLE))
    }

    @Test fun highestPriorityActivityWinsAndOldSuccessStaysQuiet() {
        fun primary(vararg phases: WorkspacePhase) = phases.map { WorkspaceActivity(it.name, Res.string.workspace_sources, it) }.primaryActivity()?.phase
        assertNull(primary(WorkspacePhase.IDLE, WorkspacePhase.COMPLETE))
        assertEquals(WorkspacePhase.SAVING, primary(WorkspacePhase.DIRTY, WorkspacePhase.SAVING))
        assertEquals(WorkspacePhase.SYNCING, primary(WorkspacePhase.QUEUED, WorkspacePhase.SYNCING))
        assertEquals(WorkspacePhase.PENDING, primary(WorkspacePhase.COMPLETE, WorkspacePhase.RUNNING, WorkspacePhase.PENDING))
        assertEquals(WorkspacePhase.FAILED, primary(WorkspacePhase.PENDING, WorkspacePhase.FAILED))
        assertEquals(WorkspacePhase.CONFLICT, primary(WorkspacePhase.SYNCING, WorkspacePhase.CONFLICT))
    }

    @Test fun vaultNameFollowsPasswordAndAggregateSourceSelections() = withUi(
        connections = ProviderConnections(localKeePass = listOf(SavedKeePassConnection("fixture", "Team vault", "synthetic.kdbx"))),
    ) { app, _ ->
        onNodeWithTag("workspace-vault-name", useUnmergedTree = true).assertTextEquals("All databases")
        runOnIdle { app.selectPasswordDatabase("keepass:fixture", PasswordSourceFilter.KEEPASS) }
        onNodeWithTag("workspace-vault-name", useUnmergedTree = true).assertTextEquals("Team vault")
        runOnIdle { app.selectDestination(VaultDestination.VAULT_V2); app.unifiedVaultSource = "local" }
        onNodeWithTag("workspace-vault-name", useUnmergedTree = true).assertTextEquals("Monica")
        runOnIdle { app.unifiedVaultSource = "keepass:fixture" }
        onNodeWithTag("workspace-vault-name", useUnmergedTree = true).assertTextEquals("Team vault")
    }

    @Test fun breadcrumbTracksActualEditorStorageAndClearsOnLeaveAndLock() = withUi(
        connections = ProviderConnections(localKeePass = listOf(SavedKeePassConnection("fixture", "Team vault", "synthetic.kdbx"))),
    ) { app, controls ->
        runOnIdle { app.selectPasswordDatabase("keepass:fixture", PasswordSourceFilter.KEEPASS) }
        onNodeWithTag("workspace-vault-name", useUnmergedTree = true).assertTextEquals("Team vault")
        runOnIdle { app.selectedCategory = "Projects/Work"; app.requestNewLocalLogin() }
        await(hasText("Title *") and hasSetTextAction())
        onNodeWithTag("workspace-vault-name", useUnmergedTree = true).assertTextEquals("Monica")
        onNodeWithTag("workspace-location", useUnmergedTree = true).assertTextContains("No category", substring = true)
            .assertTextContains("Add Password", substring = true)
        onNodeWithText("Storage Location").performScrollTo().performClick()
        onNode(hasText("Category") and hasSetTextAction()).performTextReplacement("Actual/Draft folder")
        onNodeWithTag("workspace-location", useUnmergedTree = true).assertTextContains("Actual/Draft folder", substring = true)
        onNodeWithText("No category", substring = false).performClick()
        onNodeWithTag("workspace-location", useUnmergedTree = true).assertTextContains("No category", substring = true)
        runOnIdle { controls.width.value = 620 }
        assertNoStatusOrReservedSpace()
        runOnIdle { controls.width.value = 1180 }
        onNodeWithTag("workspace-location", useUnmergedTree = true).assertTextContains("No category", substring = true)
        capture("editor-path")
        runOnIdle { app.isAddDialogOpen = false; app.desktopWorkspace.resetEditors(); app.select(null); app.selectDestination(VaultDestination.NOTES) }
        onNodeWithTag("workspace-location", useUnmergedTree = true).assertTextContains("Notes", substring = true)
        onNodeWithTag("workspace-location", useUnmergedTree = true).assertTextEquals("› Notes")
        runOnIdle { app.lock() }
        onNodeWithTag("workspace-location", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun detailBreadcrumbUsesRecordCategoryAndTitle() = withUi { app, _ ->
        runOnIdle { app.openLocalSearchResult("one") }
        await(hasContentDescription("Edit"))
        onNodeWithTag("workspace-location", useUnmergedTree = true).assertTextContains("Synthetic login", substring = true)
        onNodeWithContentDescription("Edit").performClick()
        await(hasText("Title *") and hasSetTextAction())
        onNodeWithTag("workspace-location", useUnmergedTree = true).assertTextContains("Edit Password", substring = true)
    }

    @Test fun lockingWithDesktopModalOpenDisposesItsContentAndLocation() = withUi { app, _ ->
        runOnIdle { app.requestNewLocalLogin() }
        await(hasTestTag("password_editor_icon"))
        onNodeWithTag("password_editor_icon").performClick()
        onNodeWithTag("entry_icon_actions").assertIsDisplayed()
        capture("modal-background")
        runOnIdle { app.lock() }
        onNodeWithTag("entry_icon_actions").assertDoesNotExist()
        onNodeWithTag("desktop-modal-panel").assertDoesNotExist()
        onNodeWithTag("workspace-location", useUnmergedTree = true).assertDoesNotExist()
        runOnIdle { app.unlock(MASTER) }
        waitUntil { app.isUnlocked }
        onNodeWithTag("workspace-status-wide").assertIsDisplayed()
        onNodeWithTag("desktop-modal-panel").assertDoesNotExist()
        capture("after-modal-lock")
    }

    private val pendingConnection = ProviderConnections(pendingWrites = setOf("dav:fixture"))

    private class Controls(width: Int) {
        val width = mutableStateOf(width)
        val shield = mutableStateOf(false)
    }

    private fun withUi(width: Int = 1180, fontScale: Float = 1f, connections: ProviderConnections = ProviderConnections(),
        picker: LocalKeePassGateway = UnavailableLocalKeePassGateway,
        mdbxGateway: MdbxWorkspaceGateway = UnavailableMdbxWorkspaceGateway,
        bitwardenService: BitwardenVaultService = UnavailableBitwardenVaultService,
        cloudGateway: CloudGateway = UnavailableCloudGateway,
        block: ComposeUiTest.(VaultAppState, Controls) -> Unit) {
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
                                localKeePassGateway = picker, mdbxGateway = mdbxGateway,
                                bitwardenVaultService = bitwardenService, cloudGateway = cloudGateway, onStateReady = { app = it })
                        }
                    }
                }
                waitUntil(timeoutMillis = 15_000) { app?.isInitialized == true }
                runOnIdle { app!!.unlock(MASTER) }
                waitUntil(timeoutMillis = 20_000) { app?.isUnlocked == true }
                if (width >= 900 && width / fontScale >= 800) await(hasContentDescription("Security suggestions: 1"))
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
        onNodeWithTag("workspace-vault-name", useUnmergedTree = true).assertDoesNotExist()
        val host = onNodeWithTag("workspace-status-host").getUnclippedBoundsInRoot()
        val content = onNodeWithTag("workspace-status-content").getUnclippedBoundsInRoot()
        assertEquals(host.bottom, content.bottom)
    }
    private fun ComposeUiTest.assertHiddenStatusWithInset() {
        onNodeWithTag("workspace-status-wide").assertDoesNotExist()
        for (tag in listOf("workspace-vault-name", "workspace-location", "workspace-lock", "workspace-security", "workspace-activity")) {
            onNodeWithTag(tag, useUnmergedTree = true).assertDoesNotExist()
        }
        val inset = onNodeWithTag("workspace-status-inset").getUnclippedBoundsInRoot()
        val host = onNodeWithTag("workspace-status-host").getUnclippedBoundsInRoot()
        val content = onNodeWithTag("workspace-status-content").getUnclippedBoundsInRoot()
        // Rounded physical pixels need not convert back to exactly 37dp at e.g. 115%.
        // Navigation tests above compare the entire button and body rectangles exactly.
        assertTrue(inset.bottom - inset.top >= 36.dp)
        assertEquals(content.bottom, inset.top)
        assertEquals(host.bottom, inset.bottom)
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
