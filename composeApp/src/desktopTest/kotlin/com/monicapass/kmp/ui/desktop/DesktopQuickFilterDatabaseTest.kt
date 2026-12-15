@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.App
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.ui.MonicaResourceProvider
import com.monicapass.kmp.ui.MonicaTheme
import com.monicapass.kmp.ui.screens.PasswordVaultScreen
import com.monicapass.kmp.ui.platform.LocalDesktopWorkspace
import com.monicapass.kmp.ui.providers.ProviderWorkspaceScreen
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import java.nio.file.Files
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class DesktopQuickFilterDatabaseTest {
    @Test fun switchingDatabasesYieldsToUnsavedEditorConfirmation() = withLockedSourceUi { app ->
        runOnIdle {
            app.selectDestination(VaultDestination.WALLET)
            app.desktopWorkspace.track("filter-guard-fixture", true)
        }
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("wallet_filter_open").fetchSemanticsNodes().isNotEmpty() }
        fun chooseLocal() {
            onNodeWithTag("sidebar-database").performClick()
            onNodeWithTag("sidebar-source-local").performClick()
        }
        chooseLocal()
        onNodeWithTag("sidebar-database-menu").assertDoesNotExist()
        onNodeWithText("Discard unsaved changes?").assertIsDisplayed()
        assertNull(app.secondarySourceKey(VaultDestination.WALLET))
        onNodeWithText("Cancel").performClick()
        assertTrue(app.desktopWorkspace.hasUnsavedChanges)
        assertNull(app.secondarySourceKey(VaultDestination.WALLET))
        chooseLocal()
        onNodeWithText("Discard and continue").performClick()
        assertEquals("local", app.secondarySourceKey(VaultDestination.WALLET))
        assertFalse(app.desktopWorkspace.hasUnsavedChanges)

        runOnIdle { app.desktopWorkspace.track("filter-guard-fixture", true) }
        fun clearFilters() {
            onNodeWithTag("wallet_filter_open").performClick()
            onNodeWithTag("wallet_filter_clear").performClick()
            onNodeWithTag("wallet_filter_menu").assertDoesNotExist()
        }
        clearFilters()
        onNodeWithText("Discard unsaved changes?").assertIsDisplayed()
        onNodeWithText("Cancel").performClick()
        assertEquals("local", app.secondarySourceKey(VaultDestination.WALLET))
        assertTrue(app.desktopWorkspace.hasUnsavedChanges)
        clearFilters()
        onNodeWithText("Discard and continue").performClick()
        assertEquals("local", app.secondarySourceKey(VaultDestination.WALLET))
    }

    @Test fun walletKeepsCurrentDatabaseIfUnlockIsCancelled() = withLockedSourceUi { app ->
        runOnIdle { app.selectDestination(VaultDestination.WALLET) }
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("wallet-toolbar").fetchSemanticsNodes().isNotEmpty() }
        val toolbar = onNodeWithTag("wallet-toolbar").getUnclippedBoundsInRoot()
        val quick = onNodeWithTag("wallet_quick_shortcuts").getUnclippedBoundsInRoot()
        assertTrue(toolbar.top <= 4.dp, "Wallet toolbar must sit at the top with no orphan database tile above it")
        assertTrue(toolbar.bottom <= quick.top, "Quick filters must sit below the wallet toolbar")
        onNodeWithText("Synthetic external vault").assertDoesNotExist()
        onNodeWithText("Delta card").assertIsDisplayed()

        onNodeWithTag("sidebar-database").assertIsDisplayed().performClick()
        onNodeWithTag("sidebar-source-local").assertIsDisplayed().performClick()
        onNodeWithTag("wallet_quick_database").assertDoesNotExist()
        assertEquals("local", app.secondarySourceKey(VaultDestination.WALLET))
        onNodeWithText("Delta card").assertIsDisplayed()
        onNodeWithTag("workspace-vault-name", useUnmergedTree = true).assertTextEquals("Monica")

        onNodeWithTag("sidebar-database").performClick()
        onNodeWithTag("sidebar-source-keepass:synthetic").assertIsDisplayed().performClick()
        onNode(hasText("KeePass") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        assertFalse(app.providers.visible)
        assertEquals("local", app.secondarySourceKey(VaultDestination.WALLET))
        onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        assertEquals("local", app.secondarySourceKey(VaultDestination.WALLET))
        onNodeWithText("Delta card").assertIsDisplayed()
        onNodeWithTag("native-catalog-unlock-WALLET").assertDoesNotExist()

        onNodeWithTag("sidebar-database").performClick()
        onNodeWithTag("sidebar-source-all").performClick()
        assertNull(app.secondarySourceKey(VaultDestination.WALLET))
        onNodeWithText("Delta card").assertIsDisplayed()

        onNodeWithTag("sidebar-database").performClick()
        onNodeWithTag("sidebar-source-manage").assertIsDisplayed().performClick()
        waitUntil(timeoutMillis = 15_000) { app.currentDestination == VaultDestination.SETTINGS }
        assertFalse(app.providers.visible)
    }

    @Test fun sidebarSwitchesAcrossPagesAndSearchDoesNotChangeCurrentDatabase() = withLockedSourceUi { app ->
        waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("password_quick_shortcuts").fetchSemanticsNodes().isNotEmpty() }
        val toolbar = onNodeWithTag("password-toolbar").getUnclippedBoundsInRoot()
        val quick = onNodeWithTag("password_quick_shortcuts").getUnclippedBoundsInRoot()
        assertTrue(toolbar.bottom <= quick.top)
        onNodeWithText("Synthetic external vault").assertDoesNotExist()
        val loginRow = hasText("Alpha login") and hasAnyAncestor(hasTestTag("password_list"))
        onNode(loginRow).assertIsDisplayed()

        onNodeWithTag("sidebar-database").assertIsDisplayed().performClick()
        onNodeWithTag("sidebar-source-local").assertIsDisplayed().performClick()
        onNodeWithTag("shortcut_database_filter").assertDoesNotExist()
        assertEquals("local", app.selectedPasswordSourceKey)
        assertEquals("local", app.unifiedVaultSource)
        assertEquals("local", app.secondarySourceKey(VaultDestination.NOTES))
        onNode(loginRow).assertIsDisplayed()

        onNodeWithTag("sidebar-database").performClick()
        onNodeWithTag("sidebar-database-search").performTextInput("external")
        onNodeWithTag("sidebar-source-local").assertDoesNotExist()
        assertEquals("local", app.selectedPasswordSourceKey)
        onNodeWithTag("sidebar-source-keepass:synthetic").assertIsDisplayed().performClick()
        onNode(hasText("KeePass") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        assertFalse(app.providers.visible)
        assertEquals("local", app.selectedPasswordSourceKey)
        onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        assertEquals("local", app.selectedPasswordSourceKey)
        onNode(loginRow).assertIsDisplayed()

        onNodeWithTag("sidebar-database").performClick()
        onNodeWithTag("sidebar-source-all").performClick()
        assertNull(app.selectedPasswordSourceKey)
        onNode(loginRow).assertIsDisplayed()
    }

    @Test fun sidebarReordersConnectionsWithoutOpeningOrSelectingThem() = withLockedSourceUi { app ->
        val before = app.providers.sourceTiles().map { it.key }
        assertEquals(2, before.size)
        onNodeWithTag("sidebar-database").performClick()
        onNodeWithTag("sidebar-database-sort").performClick()
        onNodeWithTag("sidebar-source-0_up").assertIsNotEnabled()
        onNodeWithTag("sidebar-source-0_down").performClick()
        waitUntil(timeoutMillis = 10_000) {
            !app.providers.busy && app.providers.sourceTiles().map { it.key } == before.reversed()
        }
        onNodeWithTag("sidebar-database-sort").performClick()
        val first = onNodeWithTag("sidebar-source-${before.last()}").getUnclippedBoundsInRoot()
        val second = onNodeWithTag("sidebar-source-${before.first()}").getUnclippedBoundsInRoot()
        assertTrue(first.bottom <= second.top)
        assertNull(app.selectedPasswordSourceKey)
        assertTrue(app.providers.sourceTiles().none { it.open })
    }

    @Test fun notesFiltersUnlockedNativeCatalogRowsViaSidebarAndEditsInPlace() {
        val folder = Files.createTempDirectory("quick-filter-notes-")
        val path = folder.resolve("catalog.kdbx").toString()
        val gateway = object : LocalKeePassGateway {
            override val available = true
            override suspend fun choose(create: Boolean) = LocalKeePassSelection("catalog.kdbx", path, source(path))
            override fun source(location: String) = JvmLocalKeePassSource(location)
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val local = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        val app = VaultAppState(local, scope, System::currentTimeMillis, localKeePassGateway = gateway)
        val provider = app.providers
        fun settle() = runBlocking { withTimeout(20_000) { while (provider.busy) delay(5) } }
        try {
            runBlocking {
                local.create(MASTER)
                local.saveSecureItem(
                    VaultSecureItem("local-note", VaultSecureItemType.NOTE, "Local Monica note", note = VaultNoteData("Local body")),
                    1L,
                )
                local.lock()
            }
            app.unlock(MASTER)
            runBlocking { withTimeout(20_000) { while (!app.isUnlocked || app.isBusy || provider.busy) delay(5) } }
            runBlocking { provider.hydrate() }
            provider.chooseKeePass(true, "KDBX", "native-master"); settle()
            val root = assertNotNull(provider.keepassWorkspace).rootGroupId
            provider.saveKeePass(
                null,
                root,
                NativeKeePassEntryPatch(
                    listOf(
                        NativeKeePassField("Title", "External KDBX note", false),
                        NativeKeePassField("MonicaItemType", "NOTE", false),
                        NativeKeePassField("Notes", "hidden native body", true),
                    ),
                ),
            )
            settle()
            provider.clearDetail()
            provider.hide()
            app.selectDestination(VaultDestination.NOTES)
            val catalog = provider.itemCatalogs().single()
            val row = runBlocking { catalog.rows(NativeItemPage.NOTES).single() }
            runDesktopComposeUiTest(width = 1100, height = 840) {
                setContent {
                    val base = LocalWindowInfo.current
                    val window = remember(base) { object : WindowInfo by base { override val isWindowFocused get() = true } }
                    CompositionLocalProvider(LocalWindowInfo provides window, LocalDesktopWorkspace provides app.desktopWorkspace) {
                        MonicaResourceProvider(VaultLanguage.ENGLISH) {
                            MonicaTheme {
                                DesktopCommandHost(true, Modifier.fillMaxSize()) {
                                    if (provider.visible) ProviderWorkspaceScreen(app)
                                    else PasswordVaultScreen(app)
                                }
                            }
                        }
                    }
                }
                waitUntil(timeoutMillis = 15_000) { onAllNodesWithTag("native-catalog-item-${row.id}").fetchSemanticsNodes().isNotEmpty() }
                val toolbar = onNodeWithTag("note-toolbar").getUnclippedBoundsInRoot()
                val quick = onNodeWithTag("note_quick_shortcuts").getUnclippedBoundsInRoot()
                val nativeItem = onNodeWithTag("native-catalog-item-${row.id}").getUnclippedBoundsInRoot()
                assertTrue(toolbar.bottom <= quick.top && quick.bottom <= nativeItem.top)
                onNodeWithText("Local Monica note").assertIsDisplayed()

                onNodeWithTag("sidebar-database").performClick()
                onNodeWithTag("sidebar-source-local").performClick()
                onNodeWithTag("native-catalog-item-${row.id}").assertDoesNotExist()
                onNodeWithText("Local Monica note").assertIsDisplayed()

                onNodeWithTag("sidebar-database").performClick()
                onNodeWithTag("sidebar-source-${catalog.key}").performClick()
                waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("native-catalog-item-${row.id}").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithText("Local Monica note").assertDoesNotExist()
                assertEquals(catalog.key, app.unifiedVaultSource)
                assertEquals(catalog.key, app.selectedPasswordSourceKey)
                assertEquals(catalog.key, app.secondarySourceKey(VaultDestination.WALLET))
                onNodeWithTag("note_quick_database").assertDoesNotExist()

                onNodeWithTag("native-catalog-item-${row.id}").performClick()
                waitUntil(timeoutMillis = 10_000) { app.currentNativeRecord?.itemId == row.id }
                val splitToolbar = onNodeWithTag("note-toolbar").assertIsDisplayed().getUnclippedBoundsInRoot()
                val recordPane = onNodeWithTag("monica-native-record").getUnclippedBoundsInRoot()
                assertTrue(splitToolbar.left == toolbar.left && splitToolbar.right == toolbar.right)
                assertTrue(splitToolbar.bottom <= recordPane.top)
                val pane = hasAnyAncestor(hasTestTag("monica-native-record"))
                onNode(hasText(row.title) and pane).assertIsDisplayed()
                assertFalse(provider.visible)
                onNode(hasText("Edit") and pane).performClick()
                onNodeWithTag("provider-entry-title").performTextReplacement("Edited in Monica Notes")
                onNodeWithTag("provider-save").performClick()
                waitUntil(timeoutMillis = 25_000) {
                    !provider.busy && provider.keepassWorkspace?.entries?.any { it.id == row.id && it.title == "Edited in Monica Notes" } == true
                }
                onNodeWithTag("monica-native-close").performClick()
                onNodeWithTag("sidebar-database").performClick()
                onNodeWithTag("sidebar-source-open-selected").assertDoesNotExist()
                onNodeWithTag("sidebar-source-manage").assertIsDisplayed()
            }
        } finally {
            provider.lock()
            local.close()
            scope.cancel()
        }
    }

    private fun withLockedSourceUi(block: ComposeUiTest.(VaultAppState) -> Unit) {
        val locale = java.util.Locale.getDefault()
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        runBlocking {
            service.create(MASTER)
            service.saveProviderConnections(
                ProviderConnections(localKeePass = listOf(
                    SavedKeePassConnection("synthetic", "Synthetic external vault", "synthetic-unused.kdbx"),
                    SavedKeePassConnection("second", "Personal archive", "secondary-unused.kdbx"),
                )),
                service.sessionGeneration,
                ProviderConnections(),
            )
            service.saveUiPreferences(VaultUiPreferences(defaultsVersion = 5, language = "en", quickSetupCompleted = true, reduceAnimations = true))
            service.upsert(VaultEntry("login", "Alpha login", "alice", "synthetic-secret"))
            service.saveSecureItem(
                VaultSecureItem(
                    "card",
                    VaultSecureItemType.BANK_CARD,
                    "Delta card",
                    bankCard = VaultBankCardData(cardNumber = "4111111111111111", cardholderName = "SYNTHETIC", expiryMonth = "12", expiryYear = "2030"),
                ),
                1L,
            )
            service.lock()
        }
        try {
            runDesktopComposeUiTest(width = 1180, height = 820) {
                var app: VaultAppState? = null
                setContent {
                    Box(Modifier.width(1180.dp).fillMaxHeight()) {
                        App(
                            service,
                            UnavailableExchangeFileGateway,
                            UnavailableRemoteTransportFactory,
                            System::currentTimeMillis,
                            localKeePassGateway = object : LocalKeePassGateway {
                                override val available = true
                                override suspend fun choose(create: Boolean): LocalKeePassSelection? = null
                                override fun source(location: String): KeePassSource = error("Fixture must not open a file")
                            },
                            desktopWorkspaceEnabled = true,
                            onStateReady = { app = it },
                        )
                    }
                }
                waitUntil(timeoutMillis = 20_000) { app?.isInitialized == true }
                runOnIdle { app!!.unlock(MASTER) }
                waitUntil(timeoutMillis = 20_000) {
                    app?.isUnlocked == true && onAllNodesWithTag("workspace-status-host").fetchSemanticsNodes().isNotEmpty()
                }
                block(app!!)
            }
        } finally {
            service.close()
            java.util.Locale.setDefault(locale)
        }
    }

    companion object {
        private const val MASTER = "Synthetic-Quick-Filter-Db!"
    }
}
