package com.monicapass.kmp.ui.providers

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.ui.desktop.DesktopCommandHost
import com.monicapass.kmp.ui.platform.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import org.junit.Test
import org.junit.Before
import org.junit.After
import java.util.Locale
import java.awt.image.BufferedImage
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class ProviderWorkspaceInteractionTest {
    @Test fun referencedTitleAndPasswordStayOriginalInActualEditorAndEncryptedFile() = fixture { fixture ->
        fixture.native()
        val state = fixture.app.providers
        val root = state.keepassWorkspace!!.rootGroupId
        state.saveKeePass(null, root, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Reference target", false),
            NativeKeePassField("Password", "synthetic-reference-secret", true))))
        fixture.settle()
        val target = state.keepassWorkspace!!.entries.single().id
        val title = "{REF:T@I:$target}"
        val password = "{REF:P@I:$target}"
        state.saveKeePass(null, root, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", title, false),
            NativeKeePassField("Password", password, true), NativeKeePassField("Notes", "original notes", false))))
        fixture.settle()
        val id = state.keepassWorkspace!!.entries.single { it.rawTitle == title }.id
        state.selectKeePassEntry(id); fixture.settle()
        val revision = state.keepassWorkspace!!.revision
        render(fixture, large = true) {
            onNodeWithTag("kp-field-display-Title").assertTextEquals("Reference target")
            onNodeWithTag("kp-field-raw-Title").assertTextContains(title, substring = true)
            onNodeWithTag("kp-field-display-Password").assertDoesNotExist()
            onNodeWithTag("kp-field-reveal-Password").performScrollTo().performMouseInput { click() }
            onNodeWithTag("kp-field-display-Password").assertTextEquals("synthetic-reference-secret")
            save(onNodeWithTag("provider-workspace").captureToImage(), "native-reference-detail-large")
            onNodeWithText("Edit", substring = false).assertIsDisplayed().performMouseInput { click() }
            onNodeWithTag("provider-entry-title").assertTextContains(title)
            assertEquals(revision, state.keepassWorkspace!!.revision)
            assertEquals(password, state.keepassDetail!!.fields.single { it.name == "Password" }.value)
            onNodeWithTag("provider-entry-title").performTextClearance()
            onNodeWithTag("provider-entry-title").performTextInput(title + " (edited)")
            onNodeWithTag("provider-save").performMouseInput { click() }
            waitUntil(timeoutMillis = 15_000) { !state.busy && state.keepassDetail?.entry?.rawTitle == title + " (edited)" }
            assertNull(state.problem)
            assertEquals(password, state.keepassDetail!!.fields.single { it.name == "Password" }.value)
            onNodeWithTag("kp-field-display-Password").assertDoesNotExist()
        }
        state.lock()
        val reopened = JvmNativeKeePassSession(JvmLocalKeePassSource(File(fixture.directory, "synthetic.kdbx").absolutePath))
        try {
            runBlocking {
                reopened.open(com.monicapass.kmp.exchange.KdbxCredentials("Synthetic-native-kdbx-master"))
                val detail = reopened.entry(id)
                assertEquals(title + " (edited)", detail.entry.rawTitle)
                assertEquals(password, detail.fields.single { it.name == "Password" }.value)
                assertEquals("synthetic-reference-secret", detail.fields.single { it.name == "Password" }.displayValue)
            }
        } finally { reopened.lock() }
    }

    @Test fun longNativeHistoryExpandsAndDeletesOnlyTheReviewedSecondPageVersion() = fixture { fixture ->
        fixture.native()
        val state = fixture.app.providers
        val initial = state.keepassWorkspace!!
        val now = System.currentTimeMillis()
        val versions = List(12) { index ->
            com.monicapass.kmp.domain.VaultPasswordHistoryEntry("", "synthetic-$index", now - 1000L * index)
        }
        state.mutateKeePass({ session ->
            val configured = session.updateDatabaseOptions(initial.databaseOptions.copy(historyMaxItems = -1), initial.revision)
            session.createLogin(initial.rootGroupId, listOf(NativeKeePassField("Title", "Long history", false),
                NativeKeePassField("Password", "current", true)), emptyList(), versions, configured.revision)
        })
        fixture.settle()
        assertNull(state.problem)
        val id = state.keepassWorkspace!!.entries.single().id
        state.selectKeePassEntry(id); fixture.settle()
        render(fixture, large = true) {
            onNodeWithTag("kp-history-preview-11").assertDoesNotExist()
            onNodeWithTag("kp-history-expand").performScrollTo().performClick()
            waitUntil(timeoutMillis = 15_000) { !state.busy && state.keepassHistoryPage?.number == 0 }
            onNodeWithTag("kp-history-previous").assertIsNotEnabled()
            onNodeWithTag("kp-history-preview-11").assertExists()
            onNodeWithTag("kp-history-preview-1").assertDoesNotExist()
            onNodeWithTag("kp-history-next").performScrollTo().performClick()
            waitUntil(timeoutMillis = 15_000) { !state.busy && state.keepassHistoryPage?.number == 1 }
            onNodeWithTag("kp-history-next").assertIsNotEnabled()
            onNodeWithTag("kp-history-preview-11").assertDoesNotExist()
            onNodeWithTag("kp-history-preview-1").performScrollTo().performClick()
            waitUntil(timeoutMillis = 15_000) { !state.busy && state.keepassDetail?.entry?.writable == false }
            assertEquals("synthetic-10", state.keepassDetail!!.fields.single { it.name == "Password" }.value)
            onNodeWithTag("kp-history-delete-1").performScrollTo().performClick()
            onNodeWithTag("kp-history-confirm").performClick()
            waitUntil(timeoutMillis = 15_000) { !state.busy && state.keepassDetail?.entry?.historyCount == 11 }
            assertNull(state.keepassHistoryPage)
            onNodeWithTag("kp-history-expand").assertExists()
            runOnIdle { state.showKeePassHistoryPage(0) {} }
            waitUntil(timeoutMillis = 15_000) { !state.busy && state.keepassDetail?.entry?.writable == false }
            assertEquals("synthetic-0", state.keepassDetail!!.fields.single { it.name == "Password" }.value)
            runOnIdle { state.lock() }
            assertNull(state.keepassHistoryPage)
            assertNull(state.keepassDetail)
        }
    }

    @Test fun nativeHistoryMousePreviewCancelRestoreAndDeleteUseRealEncryptedSource() = fixture { fixture ->
        fixture.native()
        val state = fixture.app.providers
        val group = state.keepassWorkspace!!.rootGroupId
        state.saveKeePass(null, group, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Saved synthetic title", false),
            NativeKeePassField("Password", "synthetic-history-secret", true))))
        fixture.settle()
        val id = state.keepassWorkspace!!.entries.single().id
        state.saveKeePass(id, group, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Current synthetic title", false))))
        fixture.settle()
        state.selectKeePassEntry(id); fixture.settle()
        val revision = state.keepassWorkspace!!.revision
        render(fixture, large = true) {
            onNodeWithTag("kp-history-restore-0").performScrollTo().performMouseInput { click() }
            onNodeWithTag("kp-history-confirm").assertIsDisplayed()
            save(onNode(isDialog()).captureToImage(), "native-history-restore-large")
            onNodeWithTag("kp-history-cancel").performMouseInput { click() }
            onNodeWithTag("kp-history-confirm").assertDoesNotExist()
            assertEquals(revision, state.keepassWorkspace!!.revision)
            onNodeWithTag("kp-history-preview-0").performScrollTo().performMouseInput { click() }
            waitUntil(timeoutMillis = 15_000) { !state.busy && state.keepassDetail?.entry?.title == "Saved synthetic title" }
            assertFalse(state.keepassDetail!!.entry.writable)
            onNodeWithText("synthetic-history-secret").assertDoesNotExist()
            save(onRoot().captureToImage(), "native-history-preview-large")
            onNodeWithTag("kp-history-restore-0").performScrollTo().performMouseInput { click() }
            onNodeWithTag("kp-history-confirm").performMouseInput { click() }
            waitUntil(timeoutMillis = 15_000) { !state.busy && state.keepassDetail?.entry?.writable == true }
            onNodeWithTag("kp-history-confirm").assertDoesNotExist()
            assertEquals("Saved synthetic title", state.keepassDetail!!.entry.title)
            assertEquals(2, state.keepassDetail!!.historyVersions.size)
            assertNull(state.problem)
            onNodeWithTag("kp-history-delete-0").performScrollTo().performMouseInput { click() }
            save(onNode(isDialog()).captureToImage(), "native-history-delete-large")
            onNodeWithTag("kp-history-confirm").performMouseInput { click() }
            waitUntil(timeoutMillis = 15_000) { !state.busy && state.keepassDetail?.historyVersions?.size == 1 }
            assertEquals("Saved synthetic title", state.keepassDetail!!.entry.title)
            assertEquals("Current synthetic title", state.keepassDetail!!.historyVersions.single().title)
            assertNull(state.problem)
            runOnIdle { state.mutateKeePass({ it.trashEntry(id) }) }
            waitUntil(timeoutMillis = 15_000) { !state.busy && state.keepassDetail?.entry?.recycled == true }
            onNodeWithTag("kp-history-delete-0").performScrollTo().assertIsNotEnabled()
            onNodeWithTag("kp-history-restore-0").assertIsNotEnabled()
        }
    }

    private lateinit var previousLocale: Locale
    @Before fun preserveLocale() { previousLocale = Locale.getDefault() }
    @After fun restoreLocale() { Locale.setDefault(previousLocale) }

    @Test fun connectedSearchSupportsFiveLanguagesLargeFontAndDismissalWithoutChangingNativeSource() {
        for (language in listOf(VaultLanguage.ENGLISH, VaultLanguage.CHINESE, VaultLanguage.JAPANESE, VaultLanguage.RUSSIAN, VaultLanguage.VIETNAMESE)) {
            fixture { fixture ->
                fixture.native()
                val state = fixture.app.providers
                state.saveKeePass(null, state.keepassWorkspace!!.rootGroupId, NativeKeePassEntryPatch(listOf(
                    NativeKeePassField("Title", "Synthetic source", false), NativeKeePassField("Password", "synthetic-secret", true))))
                fixture.settle()
                val revision = state.keepassWorkspace!!.revision
                render(fixture, large = true, language = language) {
                    onNodeWithTag("keepass-more").performClick()
                    onNodeWithTag("provider-search-open").performClick()
                    waitUntil(timeoutMillis = 15_000) { state.searchComplete }
                    onNodeWithTag("provider-search-all").assertIsDisplayed().performTextInput("Synthetic")
                    onNode(hasText("Synthetic source") and hasAnyAncestor(isDialog())).assertIsDisplayed()
                    onNodeWithText("synthetic-secret").assertDoesNotExist()
                    save(onNode(isDialog()).captureToImage(), "connected-search-${language.name.lowercase()}-large")
                    runOnIdle { state.clearSearch() }
                    onNodeWithTag("provider-search-all").assertDoesNotExist()
                    assertEquals(revision, state.keepassWorkspace!!.revision)
                    assertTrue(state.searchResults.isEmpty())
                }
            }
        }
    }

    @Test fun connectedSearchKeepsUnlockedNativeSourceAndOpensRealDetail() = fixture { fixture ->
        fixture.native()
        val state = fixture.app.providers
        state.saveKeePass(null, state.keepassWorkspace!!.rootGroupId, NativeKeePassEntryPatch(listOf(
            NativeKeePassField("Title", "Search fixture", false), NativeKeePassField("Password", "search-secret", true))))
        fixture.settle()
        render(fixture, large = true) {
            onNodeWithTag("keepass-more").performClick()
            onNodeWithTag("provider-search-open").performClick()
            waitUntil(timeoutMillis = 15_000) { state.searchComplete }
            onNodeWithTag("provider-search-all").performTextInput("missing")
            onNodeWithText("No matching items in the searchable sources").assertIsDisplayed()
            onNodeWithTag("provider-search-all").performTextClearance()
            onNodeWithTag("provider-search-all").performTextInput("fixture")
            onNodeWithTag("provider-search-source").performClick()
            onNode(hasText("synthetic.kdbx") and SemanticsMatcher.expectValue(SemanticsProperties.Role, androidx.compose.ui.semantics.Role.RadioButton)).performClick()
            save(onNode(isDialog()).captureToImage(), "connected-search-large")
            onNode(hasText("Search fixture") and hasAnyAncestor(isDialog())).performClick()
            waitUntil(timeoutMillis = 15_000) { !state.busy && state.keepassDetail != null }
            assertEquals("Search fixture", state.keepassDetail!!.entry.title)
            onNodeWithTag("provider-search-all").assertDoesNotExist()
            onNodeWithText("search-secret").assertDoesNotExist()
        }
    }

    @Test fun lockedSearchSourceOpensExistingUnlockDialogWithoutUnlockingItself() = fixture { fixture ->
        fixture.native(); fixture.app.providers.home()
        val providers = fixture.app.providers
        val source = providers.sourceTiles().single()
        assertTrue(source.open)
        providers.lockLocal(source.key)
        assertFalse(providers.sourceTiles().single().open)
        render(fixture) {
            onNodeWithTag("provider-search-open").performClick()
            waitUntil(timeoutMillis = 15_000) { fixture.app.providers.searchComplete }
            onNodeWithText("Unlock this source before searching").performClick()
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Choose a key file (optional)").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithText("Choose a key file (optional)").assertIsDisplayed()
            assertNull(fixture.app.providers.keepassWorkspace)
            onNodeWithText("Cancel").performClick()
        }
    }

    @Test fun serverDeletionRequiresTypedAccountPasswordAndSeparateRecoveryAcknowledgement() {
        val backend = SyntheticBitwarden().apply { view = view.copy(accountSecuritySupported = true) }
        val payloads = object : com.monicapass.kmp.providers.backup.BackupPayloadStore {
            override val available = true
            private val values = mutableMapOf<String, ByteArray>()
            override suspend fun create(id: String, encryptedBundle: ByteArray) { check(id !in values); values[id] = encryptedBundle.copyOf() }
            override suspend fun read(id: String) = values.getValue(id).copyOf()
            override suspend fun remove(id: String) { values.remove(id)?.fill(0) }
        }
        Fixture(backend, payloads).use { fixture ->
            fixture.app.providers.loginBitwarden(backend.account.vaultUrl, backend.account.email, "synthetic"); fixture.settle()
            render(fixture) {
                onNodeWithTag("bitwarden-more").performClick()
                onNodeWithTag("provider-account-security").performClick()
                onNodeWithText("Delete server account").performClick()
                onNodeWithTag("provider-account-submit").assertIsNotEnabled()
                onNodeWithTag("provider-account-current-password").performScrollTo().performTextInput("remote-synthetic-password")
                onNodeWithTag("provider-account-delete-email").performScrollTo().performTextInput("wrong@example.invalid")
                onNodeWithTag("provider-account-reviewed").performScrollTo().performClick()
                onNodeWithTag("provider-account-submit").assertIsNotEnabled()
                onNodeWithTag("provider-account-delete-email").performTextClearance()
                onNodeWithTag("provider-account-delete-email").performTextInput(backend.account.email)
                onNodeWithTag("provider-account-submit").assertIsEnabled().performClick()
                waitUntil(timeoutMillis = 10_000) { backend.accountChanges == 1 && !fixture.app.providers.busy }
                runOnIdle { assertTrue(fixture.app.providers.bitwardenView!!.account.serverDeleted); assertTrue(fixture.app.providers.accountSecurityExportAvailable) }
                onNodeWithTag("bitwarden-more").performClick()
                onNodeWithTag("provider-account-security").assertIsNotEnabled()
                onNodeWithTag("provider-reauthenticate").assertIsNotEnabled()
                onNodeWithTag("provider-account-current-password").assertDoesNotExist()
            }
        }
    }
    @Test fun editableProtectedProjectionStillRequestsNewConfirmationForEachSave() {
        val backend = SyntheticBitwarden().apply { protectedItem(); allowProtectedEditing = true }
        Fixture(backend).use { fixture ->
            fixture.app.providers.loginBitwarden(backend.account.vaultUrl, backend.account.email, "synthetic"); fixture.settle()
            render(fixture) {
                repeat(2) { index ->
                    onAllNodesWithText("Retained item").filter(hasClickAction()).onFirst().performClick()
                    awaitTag("provider-verify-protected")
                onNodeWithTag("provider-verify-protected").performClick()
                    onNodeWithTag("provider-protected-password").performTextInput("remote-synthetic-password")
                    onNodeWithTag("provider-protected-submit").performClick()
                    waitUntil(timeoutMillis = 10_000) { fixture.app.providers.protectedDetail != null && !fixture.app.providers.busy }
                    onNodeWithText("Edit", substring = false).performClick()
                    runOnIdle { assertNotNull(fixture.app.providers.protectedDetail) }
                    onNodeWithTag("provider-entry-title").performTextClearance()
                    onNodeWithTag("provider-entry-title").performTextInput("Protected save $index")
                    onNodeWithTag("provider-save").assertIsEnabled().performClick()
                    runOnIdle { assertEquals(index, backend.protectedOperations) }
                    onNodeWithTag("provider-protected-password").performTextInput("remote-synthetic-password")
                    onNodeWithTag("provider-protected-submit").performClick()
                    waitUntil(timeoutMillis = 10_000) { backend.protectedOperations == index + 1 && !fixture.app.providers.busy }
                    runOnIdle { assertNull(fixture.app.providers.protectedDetail); assertFalse(fixture.app.providers.protectedOperationPending) }
                }
                runOnIdle { assertEquals(2, backend.verifications); assertEquals(2, backend.protectedOperations); assertTrue(backend.drafts.isEmpty()) }
            }
        }
    }
    @Test fun nativeSearchListEditFolderAndReloadShortcutsUseExistingDialogsAndGates() = fixture { fixture ->
        fixture.native()
        val provider = fixture.app.providers
        provider.saveKeePass(null, provider.keepassWorkspace!!.rootGroupId,
            NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Synthetic keyboard item", false))))
        fixture.settle()
        render(fixture) {
            onNodeWithTag("provider-workspace").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.F) } }
            onNodeWithTag("provider-search").assertIsFocused().performTextInput("keyboard")
            onNodeWithTag("provider-entry-list").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
            onNodeWithTag("provider-entry-list").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.F2) }
            waitUntil(timeoutMillis = 10_000) { onAllNodes(hasTestTag("provider-entry-title")).fetchSemanticsNodes().isNotEmpty() }
            onNodeWithTag("provider-entry-title").assertTextContains("Synthetic keyboard item")
            onNodeWithTag("provider-entry-title").performClick().performKeyInput { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.N) } } }
            onAllNodes(isDialog()).assertCountEquals(0)
            onNodeWithTag("provider-entry-title").performKeyInput { withKeyDown(Key.AltLeft) { pressKey(Key.DirectionLeft) } }
            onNodeWithTag("provider-entry-title").assertDoesNotExist()
            val groups = provider.keepassWorkspace!!.groups.size
            onNodeWithTag("provider-workspace").performKeyInput { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.N) } } }
            onNode(isDialog()).assertExists()
            assertEquals(groups, provider.keepassWorkspace!!.groups.size)
            onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
            onNodeWithTag("provider-workspace").performKeyInput { pressKey(Key.F5) }
            onNodeWithText("Choose a key file (optional)").assertExists()
            onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
            assertEquals(1, provider.keepassWorkspace!!.entries.size)
        }
    }
    @Test fun savedDatabaseShowsDetailsAndCanBeMadeDefault() = fixture { fixture ->
        fixture.native(); fixture.app.providers.home()
        render(fixture, dark = true) {
            fun openActions() = onNodeWithContentDescription("Actions").performClick()
            openActions()
            onNodeWithText("Set as default").assertIsDisplayed().performClick()
            waitUntil(timeoutMillis = 10_000) { fixture.app.providers.connections.defaultLoginSource != null }
            save(onRoot().captureToImage(), "connections-saved-dark")
            openActions()
            onNodeWithText("Clear default").assertIsDisplayed()
            onNodeWithText("Lock").assertIsDisplayed().performClick()
            waitUntil { fixture.app.providers.sourceTiles().none { it.open } }
            assertTrue(fixture.app.providers.uiLoginSources().isEmpty())
            openActions()
            onNodeWithText("Forget local connection").performClick()
            onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
            assertEquals(1, fixture.app.providers.connections.localKeePass.size)
            onNodeWithTag("provider-connect").performClick()
            onNodeWithText("Bitwarden / Vaultwarden").assertIsDisplayed().performClick()
            onNodeWithText("https://vault.bitwarden.com").assertExists()
        }
    }

    @Test fun bitwardenServerChoiceRetainsCustomAddressWithoutConnecting() = fixture { fixture ->
        render(fixture, width = 540, height = 640, large = true) {
            onNodeWithText("Bitwarden / Vaultwarden").performClick()
            onNodeWithText("https://vault.bitwarden.com").assertExists()
            onNodeWithText("EU official").performClick()
            onNodeWithText("https://vault.bitwarden.eu").assertExists()
            onNodeWithText("Self-hosted").performScrollTo().performClick()
            onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog()))[0].performTextInput("https://team.invalid")
            onNodeWithText("US official").performScrollTo().performClick()
            onNodeWithText("https://vault.bitwarden.com").assertExists()
            onNodeWithText("Self-hosted").performScrollTo().performClick()
            onNodeWithText("https://team.invalid").assertExists()
            save(onNode(isDialog()).captureToImage(), "bitwarden-server-compact-large")
            onNodeWithText("Cancel").performClick()
            assertTrue(fixture.app.providers.connections.bitwarden.isEmpty())
        }
    }

    @Test fun connectionCardsAndPasswordDialogUseThemeAndDoNotStartAConnectionUntilChosen() = fixture { fixture ->
        render(fixture) {
            onNodeWithText("Databases and connections").assertIsDisplayed()
            onNodeWithText("Bitwarden / Vaultwarden").assertIsDisplayed()
            save(onRoot().captureToImage(), "connections-light")
            onNodeWithText("KeePass", substring = false).performClick()
            waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("Select File").fetchSemanticsNodes().isNotEmpty() }
            onNodeWithText("Select File").assertIsDisplayed()
            onNodeWithText("Cancel").performClick()
            assertTrue(fixture.app.providers.connections.localKeePass.isEmpty())
        }
    }

    @Test fun compactLargeTextMenusOpenIndependentFolderAndMetadataDialogs() = fixture { fixture ->
        fixture.native()
        render(fixture, width = 540, height = 640, large = true) {
            onNodeWithTag("provider-create-menu").performClick()
            onNodeWithTag("provider-new").assertIsDisplayed()
            onNodeWithTag("provider-new-folder").performClick()
            onNodeWithText("New folder").assertIsDisplayed()
            onNodeWithText("Cancel").performClick()
            onNodeWithTag("keepass-more").performClick()
            onNodeWithText("KeePass metadata").performScrollTo().performClick()
            onNodeWithTag("keepass-compare").assertDoesNotExist()
            onNodeWithText("KeePass metadata").assertIsDisplayed()
            onNodeWithText("Cancel").performClick()
            onNodeWithTag("provider-search").assertIsEnabled()
        }
    }

    @Test fun actualNativeEditorSavesFromKeyboardRetainsDraftOnCancelledLeaveAndClearsOnLock() = fixture { fixture ->
        fixture.native()
        render(fixture) {
            val searchBounds = onNodeWithTag("provider-search").fetchSemanticsNode().boundsInRoot
            val reloadBounds = onNodeWithTag("provider-reload").fetchSemanticsNode().boundsInRoot
            onNodeWithTag("provider-new").performClick()
            assertEquals(searchBounds, onNodeWithTag("provider-search").fetchSemanticsNode().boundsInRoot)
            assertEquals(reloadBounds, onNodeWithTag("provider-reload").fetchSemanticsNode().boundsInRoot)
            onNodeWithTag("provider-entry-title").performTextInput("Synthetic desktop item")
            runOnIdle { assertTrue(fixture.app.desktopWorkspace.hasUnsavedChanges) }
            onNodeWithContentDescription("Return to local vault").performClick()
            runOnIdle { assertTrue(fixture.app.desktopWorkspace.leaveConfirmationVisible); fixture.app.desktopWorkspace.cancelLeave() }
            onNodeWithTag("provider-entry-title").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("Synthetic desktop item")))
            onNodeWithTag("provider-entry-title").performClick()
            onNodeWithTag("provider-entry-title").assertIsFocused()
            onNodeWithTag("provider-save").assertIsEnabled()
            onNodeWithTag("provider-entry-title").performKeyInput { keyDown(Key.CtrlLeft); pressKey(Key.S); keyUp(Key.CtrlLeft) }
            waitUntil(timeoutMillis = 15_000) { !fixture.app.providers.busy && fixture.app.providers.keepassWorkspace?.entries?.size == 1 }
            runOnIdle { assertNull(fixture.app.providers.problem); assertEquals("Synthetic desktop item", fixture.app.providers.keepassWorkspace!!.entries.single().title) }
            onNodeWithText("Synthetic desktop item").performClick()
            waitUntil(timeoutMillis = 10_000) { fixture.app.providers.keepassDetail != null && !fixture.app.providers.busy }
            onNodeWithText("Login").assertDoesNotExist()
            onNodeWithText("Add attachment").assertIsDisplayed()
            save(onRoot().captureToImage(), "native-detail-light")
            onNodeWithContentDescription("Lock").performClick()
            runOnIdle { assertFalse(fixture.app.providers.visible); assertNull(fixture.app.providers.keepassDetail); assertFalse(fixture.app.desktopWorkspace.hasUnsavedChanges) }
        }
    }

    @Test fun compactLargeTextDetailRemainsScrollableAndReadOnlyHistoryCannotUseEdit() = fixture { fixture ->
        fixture.native()
        val provider = fixture.app.providers
        provider.saveKeePass(null, provider.keepassWorkspace!!.rootGroupId, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Synthetic history item", false), NativeKeePassField("Password", "Synthetic-secret", true))))
        fixture.settle()
        val id = provider.keepassWorkspace!!.entries.single().id
        provider.mutateKeePass({ it.updateEntry(id, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Synthetic current item", false)))) }); fixture.settle()
        render(fixture, width = 700, height = 900, large = true, dark = true) {
            onNodeWithText("Synthetic current item").performClick()
            waitUntil(timeoutMillis = 10_000) { provider.keepassDetail != null && !provider.busy }
            onNodeWithTag("kp-history-preview-0").performScrollTo()
            save(onAllNodes(isRoot()).onLast().captureToImage(), "diagnostic-history-before-click")
            onNodeWithTag("kp-history-preview-0").assertIsDisplayed().performClick()
            waitUntil(timeoutMillis = 10_000) { !provider.busy && provider.keepassDetail?.fields?.any { it.name == "Title" && it.value == "Synthetic history item" } == true }
            runOnIdle { assertEquals(1, provider.keepassDetail!!.entry.historyCount); assertFalse(provider.keepassDetail!!.entry.writable) }
            onNodeWithText("Current version").performScrollTo().assertIsDisplayed()
            onNodeWithTag("kp-history-restore-0").performScrollTo().assertIsDisplayed()
            save(onAllNodes(isRoot()).onLast().captureToImage(), "native-history-compact-dark-large")
            onNodeWithText("Close").performClick()
            runOnIdle { assertNull(provider.keepassDetail) }
        }
    }

    @Test fun contextMenuOpensNativeEditorWithF2AndKeepsProtectedPasswordHiddenInDetail() = fixture { fixture ->
        fixture.native()
        val provider = fixture.app.providers
        provider.saveKeePass(null, provider.keepassWorkspace!!.rootGroupId, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Synthetic context item", false), NativeKeePassField("Password", "Synthetic-secret-visible-only-on-request", true))))
        fixture.settle()
        render(fixture, dark = true) {
            onNodeWithText("Synthetic context item").performMouseInput { click(button = MouseButton.Secondary) }
            onNodeWithText("Open", substring = false).performKeyInput { pressKey(Key.F2) }
            waitUntil(timeoutMillis = 10_000) { !provider.busy && provider.keepassDetail != null }
            onNodeWithTag("provider-entry-title").assert(SemanticsMatcher.expectValue(SemanticsProperties.EditableText, AnnotatedString("Synthetic context item")))
            save(onRoot().captureToImage(), "native-editor-dark")
            onNodeWithText("Cancel", substring = false).performClick()
            onNodeWithText("Synthetic-secret-visible-only-on-request").assertDoesNotExist()
            onAllNodesWithText("••••••••").assertCountEquals(1)
        }
    }

    @Test fun allFiveNativeBitwardenTypesSubmitTheirOwnFieldsAndUntouchedArraysRemainNull() {
        val backend = SyntheticBitwarden()
        Fixture(backend).use { fixture ->
            fixture.app.providers.loginBitwarden(backend.account.vaultUrl, backend.account.email, "synthetic"); fixture.settle()
            render(fixture) {
                listOf("Login", "Secure note", "Card", "Identity", "SSH key").forEachIndexed { index, label ->
                    onNodeWithTag("provider-new").performClick()
                    onNodeWithTag("provider-item-type").performClick()
                    onAllNodesWithText(label, substring = false).onLast().performClick()
                    onNodeWithTag("provider-entry-title").performTextInput("Synthetic type ${index + 1}")
                    onNodeWithTag("provider-save").performClick()
                    waitUntil(timeoutMillis = 10_000) { backend.drafts.size == index + 1 && !fixture.app.providers.busy }
                    runOnIdle {
                        val draft = backend.drafts.last()
                        assertEquals(index + 1, draft.type); assertEquals(bitwardenTypeFields(index + 1).keys, draft.values.keys)
                        assertNull(draft.customFields); assertNull(draft.uris)
                    }
                }
                save(onRoot().captureToImage(), "bitwarden-native-types-light")
            }
        }
    }

    @Test fun bitwardenLoginEditsInMonicaAndWritesTheOriginalCipher() {
        val backend = SyntheticBitwarden()
        val login = BitwardenVaultCipher("external-login", 1, "Original remote login", "", null, false, 0,
            mapOf("username" to "synthetic-user", "password" to "synthetic-password"),
            emptyList(), emptyList(), emptyList(), "remote-revision")
        backend.view = backend.view.copy(ciphers = listOf(login))
        Fixture(backend, monicaShell = true).use { fixture ->
            val app = fixture.app
            app.providers.loginBitwarden(backend.account.vaultUrl, backend.account.email, "synthetic")
            fixture.settle()
            app.providers.hide()
            app.selectDestination(VaultDestination.VAULT_V2)
            render(fixture, monicaShell = true) {
                val list = hasAnyAncestor(hasTestTag("unified-vault-list"))
                val row = hasText(login.name) and list
                waitUntil(timeoutMillis = 15_000) { onAllNodes(row).fetchSemanticsNodes().isNotEmpty() }
                onNode(row).performClick().assertIsSelected()
                awaitTag("monica-native-record")
                assertFalse(app.providers.visible)
                onNode(hasText("Edit") and hasAnyAncestor(hasTestTag("monica-native-record"))).performClick()
                onNodeWithTag("provider-entry-title").performTextReplacement("Updated remote login")
                onNodeWithTag("provider-save").performClick()
                waitUntil(timeoutMillis = 15_000) { backend.drafts.size == 1 && !app.providers.busy }
                val draft = backend.drafts.single()
                assertEquals(login.id, draft.id)
                assertEquals("Updated remote login", draft.name)
                assertEquals(login.values, draft.values)
                assertEquals(login.revisionDate, backend.savedRevision)
                assertTrue(app.entries.isEmpty())
            }
        }
    }

    @Test fun nativeCardAndIdentityValuesAreMaskedAndRepromptRecordShowsRetainedReason() {
        val backend = SyntheticBitwarden()
        fun cipher(id: String, values: Map<String, String>, reprompt: Int = 0) = BitwardenVaultCipher(id, 3, if (reprompt == 0) "Synthetic $id" else "", "", null, false, reprompt, values, emptyList(), emptyList(), emptyList(), "revision", readOnlyReason = if (reprompt != 0) BitwardenVaultReadOnlyReason.PASSWORD_REQUIRED else null)
        backend.view = backend.view.copy(ciphers = listOf(cipher("card", mapOf("number" to "4111111111111111", "ssn" to "Synthetic-SSN", "passportNumber" to "Synthetic-passport", "licenseNumber" to "Synthetic-license")), cipher("reprompt", emptyMap(), 1)))
        Fixture(backend).use { fixture ->
            fixture.app.providers.loginBitwarden(backend.account.vaultUrl, backend.account.email, "synthetic"); fixture.settle()
            render(fixture, dark = true) {
                onNodeWithText("Synthetic card").performClick()
                onNodeWithText("4111111111111111").assertDoesNotExist(); onNodeWithText("Synthetic-SSN").assertDoesNotExist()
                onNodeWithText("Synthetic-passport").assertDoesNotExist(); onNodeWithText("Synthetic-license").assertDoesNotExist()
                waitUntil(timeoutMillis = 10_000) { onAllNodesWithText("••••••••••••").fetchSemanticsNodes().size == 4 }
                onAllNodesWithText("••••••••••••").assertCountEquals(4)
                onNodeWithText("Retained item").performClick()
                awaitTag("provider-verify-protected")
                onAllNodesWithText("Enter this Bitwarden account’s master password", substring = true).onLast().assertIsDisplayed()
                save(onRoot().captureToImage(), "bitwarden-retained-dark")
            }
        }
    }

    @Test fun protectedItemRequiresRemotePasswordClearsInputAndReturnsToUnconfirmedAfterClose() {
        val backend = SyntheticBitwarden().apply { protectedItem() }
        Fixture(backend).use { fixture ->
            fixture.app.providers.loginBitwarden(backend.account.vaultUrl, backend.account.email, "synthetic"); fixture.settle()
            render(fixture) {
                onNodeWithText("Retained item").performClick()
                awaitTag("provider-verify-protected")
                onNodeWithTag("provider-verify-protected").performClick()
                onNodeWithTag("provider-protected-password").performTextInput("local-wrong-password")
                onNodeWithTag("provider-protected-submit").performClick()
                waitUntil(timeoutMillis = 10_000) { backend.verifications == 1 && !fixture.app.providers.busy }
                assertNull(fixture.app.providers.protectedDetail)
                onNodeWithTag("provider-protected-password").assertTextEquals("Bitwarden master password", "")
                onNodeWithTag("provider-protected-password").performTextInput("remote-synthetic-password")
                onNodeWithTag("provider-protected-submit").performClick()
                waitUntil(timeoutMillis = 10_000) { fixture.app.providers.protectedDetail != null && !fixture.app.providers.busy }
                onNodeWithText("Verified synthetic item").assertIsDisplayed()
                onNodeWithText("Edit", substring = false).assertIsNotEnabled()
                onNodeWithText("Synthetic protected secret").assertDoesNotExist()
                assertTrue(fixture.app.providers.bitwardenView!!.ciphers.single().values.isEmpty())
                save(onRoot().captureToImage(), "bitwarden-confirmed-read-only")
                runOnIdle { fixture.app.providers.clearDetail() }
                onNodeWithText("Retained item").performClick()
                awaitTag("provider-verify-protected")
                onNodeWithTag("provider-verify-protected").assertIsDisplayed()
                onNodeWithText("Verified synthetic item").assertDoesNotExist()
            }
        }
    }

    @Test fun cancellingBusyProtectedConfirmationRejectsLateResultAtLargeFont() {
        val gate = CompletableDeferred<Unit>()
        val backend = SyntheticBitwarden().apply { protectedItem(); verificationGate = gate }
        Fixture(backend).use { fixture ->
            fixture.app.providers.loginBitwarden(backend.account.vaultUrl, backend.account.email, "synthetic"); fixture.settle()
            render(fixture, dark = true, large = true) {
                onNodeWithText("Retained item").performClick(); awaitTag("provider-verify-protected")
                onNodeWithTag("provider-verify-protected").performClick()
                onNodeWithTag("provider-protected-password").performTextInput("remote-synthetic-password")
                save(onNode(isDialog()).captureToImage(), "bitwarden-confirmation-large-dark")
                onNodeWithTag("provider-protected-submit").performClick()
                waitUntil(timeoutMillis = 10_000) { fixture.app.providers.busy }
                onNodeWithTag("provider-protected-cancel").assertIsEnabled().performClick()
                gate.complete(Unit)
                waitUntil(timeoutMillis = 10_000) { !fixture.app.providers.busy }
                assertNull(fixture.app.providers.protectedDetail)
                onNodeWithText("Verified synthetic item").assertDoesNotExist()
            }
        }
    }

    @Test fun bitwardenRefreshErrorOffersReadOnlyRetry() {
        val backend = SyntheticBitwarden().apply { syncError = BitwardenVaultError.NETWORK }
        Fixture(backend).use { fixture ->
            val state = fixture.app.providers
            state.loginBitwarden(backend.account.vaultUrl, backend.account.email, "synthetic"); fixture.settle()
            state.syncBitwarden(); fixture.settle()
            assertTrue(state.syncIssue!!.retryable)
            render(fixture, language = VaultLanguage.CHINESE, windowFocus = mutableStateOf(true)) {
                awaitTag("provider-sync-retry")
                onNodeWithText("重试刷新").assertIsDisplayed()
                onNodeWithText("密码库为空").assertDoesNotExist()
                save(onRoot().captureToImage(), "bitwarden-sync-issue")
                runOnIdle { backend.syncError = null }
                onNodeWithTag("provider-sync-retry").performClick()
                waitUntil(timeoutMillis = 10_000) { state.syncIssue == null && !state.bitwardenRefreshing }
                onNodeWithTag("provider-error").assertDoesNotExist()
            }
        }
    }

    @Test fun reauthenticationUsesLockedAccountFieldsAndSharedPasswordInput() {
        val backend = SyntheticBitwarden()
        Fixture(backend).use { fixture ->
            fixture.app.providers.loginBitwarden(backend.account.vaultUrl, backend.account.email, "synthetic"); fixture.settle()
            render(fixture) {
                onNodeWithTag("bitwarden-more").performClick()
                onNodeWithTag("provider-reauthenticate").performClick()
                onNodeWithText("https://example.invalid").assertIsNotEnabled()
                onNodeWithTag("provider-reauth-password").performTextInput("remote-synthetic-password")
                onNodeWithTag("provider-reauth-password").performKeyInput { pressKey(Key.Enter) }
                waitUntil(timeoutMillis = 10_000) { backend.reauthentications == 1 && !fixture.app.providers.busy }
                assertEquals("synthetic-key", fixture.app.providers.bitwardenView!!.account.vaultKeyBase64)
                onNodeWithTag("provider-reauth-password").assertDoesNotExist()
            }
        }
    }

    @Test fun protectedConfirmationUsesAllFiveLanguagesAndLargeFontWithoutStartingAuthentication() {
        for (language in listOf(VaultLanguage.ENGLISH, VaultLanguage.CHINESE, VaultLanguage.JAPANESE, VaultLanguage.RUSSIAN, VaultLanguage.VIETNAMESE)) {
            val backend = SyntheticBitwarden().apply { protectedItem() }
            Fixture(backend).use { fixture ->
                fixture.app.providers.loginBitwarden(backend.account.vaultUrl, backend.account.email, "synthetic"); fixture.settle()
                fixture.app.providers.selectBitwarden("protected")
                render(fixture, large = true, language = language) {
                    awaitTag("provider-verify-protected")
                onNodeWithTag("provider-verify-protected").performClick()
                    onNodeWithTag("provider-protected-password").assertIsDisplayed()
                    onNodeWithTag("provider-protected-submit").assertIsNotEnabled()
                    onNodeWithTag("provider-protected-cancel").performClick()
                    assertEquals(0, backend.verifications); assertNull(fixture.app.providers.protectedDetail)
                }
            }
        }
    }

    @Test fun focusedWindowLosingFocusRevokesConfirmedDetailWithoutTouchingEncryptedList() {
        val backend = SyntheticBitwarden().apply { protectedItem() }
        val focused = mutableStateOf(true)
        Fixture(backend).use { fixture ->
            fixture.app.providers.loginBitwarden(backend.account.vaultUrl, backend.account.email, "synthetic"); fixture.settle()
            fixture.app.providers.selectBitwarden("protected")
            render(fixture, windowFocus = focused) {
                awaitTag("provider-verify-protected")
                onNodeWithTag("provider-verify-protected").performClick()
                onNodeWithTag("provider-protected-password").performTextInput("remote-synthetic-password")
                onNodeWithTag("provider-protected-submit").performClick()
                waitUntil(timeoutMillis = 10_000) { fixture.app.providers.protectedDetail != null && !fixture.app.providers.busy }
                runOnIdle { focused.value = false }
                waitUntil(timeoutMillis = 10_000) { fixture.app.providers.protectedDetail == null }
                onNodeWithText("Verified synthetic item").assertDoesNotExist()
                assertTrue(fixture.app.providers.bitwardenView!!.ciphers.single().values.isEmpty())
            }
        }
    }

    private class SyntheticBitwarden : BitwardenVaultService by UnavailableBitwardenVaultService {
        override val available = true
        val account = BitwardenVaultAccount("synthetic", "https://example.invalid", "https://example.invalid/identity", "https://example.invalid/api", "sample@example.invalid", "device", "synthetic-access", vaultKeyBase64 = "synthetic-key",
            passwordVerification = com.monicapass.kmp.send.BitwardenPasswordVerification(0, 1, keyEnvelope = "synthetic-envelope"))
        var view = BitwardenVaultView(account, BitwardenVaultSnapshot(account.accountId, account.vaultUrl, account.email, "synthetic encrypted", 1), emptyList(), emptyList())
        val drafts = mutableListOf<BitwardenVaultCipherDraft>()
        var savedRevision: String? = null
        var verifications = 0
        var reauthentications = 0
        var syncError: BitwardenVaultError? = null
        override suspend fun sync(account: BitwardenVaultAccount): BitwardenVaultView {
            syncError?.let { throw BitwardenVaultException(it) }
            return view
        }
        var allowProtectedEditing = false
        var protectedOperations = 0
        var accountChanges = 0
        var verificationGate: CompletableDeferred<Unit>? = null
        fun protectedItem() { view = view.copy(ciphers = listOf(BitwardenVaultCipher("protected", 1, "", "", null, false, 1, emptyMap(), emptyList(), emptyList(), emptyList(), "revision", readOnlyReason = BitwardenVaultReadOnlyReason.PASSWORD_REQUIRED))) }
        override suspend fun revealProtectedCipher(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String, password: String): BitwardenVaultCipher {
            verifications++
            verificationGate?.let { withContext(NonCancellable) { it.await() } }
            if (password != "remote-synthetic-password") throw BitwardenVaultException(BitwardenVaultError.AUTHENTICATION)
            return view.ciphers.single().copy(name = "Verified synthetic item", values = mapOf("password" to "Synthetic protected secret"), readOnlyReason = BitwardenVaultReadOnlyReason.VERIFIED_PROTECTED, protectedEditable = allowProtectedEditing)
        }
        override suspend fun performProtectedCipherOperation(account: BitwardenVaultAccount, cipherId: String, expectedRevisionDate: String, password: String, action: BitwardenProtectedAction): BitwardenProtectedResult {
            assertTrue(allowProtectedEditing); assertEquals("remote-synthetic-password", password)
            assertEquals("protected", cipherId); assertEquals("revision", expectedRevisionDate)
            val save = assertIs<BitwardenProtectedAction.Save>(action)
            assertEquals(1, save.draft.reprompt); protectedOperations++
            return BitwardenProtectedResult.View(view)
        }
        override suspend fun reauthenticate(account: BitwardenVaultAccount, password: String, captchaResponse: String?): BitwardenVaultLoginResult {
            reauthentications++; assertEquals("remote-synthetic-password", password); assertEquals(this.account, account)
            return BitwardenVaultLoginResult.Ready(view)
        }
        override suspend fun changeAccountSecurity(account: BitwardenVaultAccount, password: String, action: BitwardenAccountSecurityAction, journal: BitwardenAccountSecurityJournal): BitwardenAccountSecurityOutcome {
            assertEquals("remote-synthetic-password", password)
            assertEquals(account.email, assertIs<BitwardenAccountSecurityAction.Delete>(action).typedEmail)
            val record = journal.stage(BitwardenAccountSecurityRecord(java.util.UUID.randomUUID().toString(), "synthetic", BitwardenAccountSecurityKind.DELETE,
                account.passwordVerification!!, account.passwordVerification!!, "synthetic-stamp"))
            journal.save(record.copy(phase = BitwardenAccountSecurityPhase.SENDING))
            val confirmed = record.copy(phase = BitwardenAccountSecurityPhase.CONFIRMED)
            journal.save(confirmed); accountChanges++
            return BitwardenAccountSecurityOutcome(confirmed, account.copy(securityOperationId = record.id, serverDeleted = true, requiresReauthentication = true))
        }
        override suspend fun beginLogin(vaultUrl: String, email: String, password: String, captchaResponse: String?) = BitwardenVaultLoginResult.Ready(view)
        override suspend fun saveCipher(account: BitwardenVaultAccount, draft: BitwardenVaultCipherDraft, expectedRevisionDate: String?): BitwardenVaultView {
            savedRevision = expectedRevisionDate
            drafts += draft
            return view
        }
    }

    private fun ComposeUiTest.awaitTag(tag: String) = waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }

    private fun fixture(block: (Fixture) -> Unit) { Fixture().use(block) }
    private fun render(fixture: Fixture, width: Int = 1280, height: Int = 800, dark: Boolean = false, large: Boolean = false, language: VaultLanguage = VaultLanguage.ENGLISH, windowFocus: State<Boolean>? = null, monicaShell: Boolean = false, block: ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(width = width, height = height) {
        setContent {
            val platformWindow = LocalWindowInfo.current
            val focusedWindow = remember(platformWindow, windowFocus) { object : WindowInfo by platformWindow { override val isWindowFocused get() = windowFocus?.value ?: true } }
            CompositionLocalProvider(LocalDensity provides Density(1f, if (large) 1.5f else 1f), LocalDesktopWorkspace provides fixture.app.desktopWorkspace, LocalWindowInfo provides focusedWindow) {
                MonicaResourceProvider(language) { MonicaTheme(if (dark) VaultThemeMode.DARK else VaultThemeMode.LIGHT) {
                    DesktopCommandHost(true, Modifier.fillMaxSize()) {
                        if (monicaShell) com.monicapass.kmp.ui.screens.PasswordVaultScreen(fixture.app)
                        else ProviderWorkspaceScreen(fixture.app)
                    }
                } }
            }
        }
        block()
    }
    private class Fixture(backend: BitwardenVaultService = UnavailableBitwardenVaultService,
        payloads: com.monicapass.kmp.providers.backup.BackupPayloadStore = com.monicapass.kmp.providers.backup.UnavailableBackupPayloadStore,
        monicaShell: Boolean = false) : AutoCloseable {
        val directory = Files.createTempDirectory("monica-provider-ui-").toFile()
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        private val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(), workerContext = Dispatchers.IO)
        private val gateway = object : LocalKeePassGateway {
            override val available = true
            override suspend fun choose(create: Boolean) = LocalKeePassSelection("synthetic.kdbx", File(directory, "synthetic.kdbx").absolutePath, source(File(directory, "synthetic.kdbx").absolutePath))
            override fun source(location: String) = JvmLocalKeePassSource(location)
        }
        val app = VaultAppState(vault, scope, System::currentTimeMillis, localKeePassGateway = gateway, bitwardenVaultService = backend, backupPayloadStore = payloads)
        init {
            val password = "Synthetic-desktop-local-master"
            runBlocking {
                vault.create(password)
                if (monicaShell) vault.lock() else app.providers.hydrate()
            }
            if (monicaShell) {
                app.unlock(password)
                runBlocking { withTimeout(20_000) { while (!app.isUnlocked || app.isBusy) delay(5) }; app.providers.hydrate() }
            }
            app.desktopWorkspace.enabled = true
            app.providers.show()
        }
        fun native() { app.providers.chooseKeePass(true, "Synthetic", "Synthetic-native-kdbx-master"); settle(); check(app.providers.keepassWorkspace != null) { app.providers.problem.toString() } }
        fun settle() = runBlocking { withTimeout(15_000) { while (app.providers.busy) delay(5) } }
        override fun close() { app.providers.lock(); scope.cancel(); vault.close(); check(directory.name.startsWith("monica-provider-ui-")); directory.deleteRecursively() }
    }
    private fun save(bitmap: ImageBitmap, name: String) {
        val pixels = bitmap.toPixelMap(); val output = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) output.setRGB(x, y, pixels[x,y].toArgb())
        val directory = File(System.getProperty("monica.kmp.uiEvidenceDir"), "providers-20261117").apply { mkdirs() }
        ImageIO.write(output, "png", File(directory, "$name.png"))
    }
}
