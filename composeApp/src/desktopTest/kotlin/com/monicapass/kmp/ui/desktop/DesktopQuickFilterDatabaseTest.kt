@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package com.monicapass.kmp.ui.desktop

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toAwtImage
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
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
import com.monicapass.kmp.ui.capturePageDesign
import com.monicapass.kmp.ui.screens.PasswordVaultScreen
import com.monicapass.kmp.ui.platform.LocalDesktopWorkspace
import com.monicapass.kmp.ui.providers.ProviderWorkspaceScreen
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import java.io.File
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class DesktopQuickFilterDatabaseTest {
    @Test fun inlineDatabaseListScrollsAfterFiveRowsWithoutMovingNavigation() = withLockedSourceUi(extraSources = 5, language = "zh", theme = "LIGHT") { app ->
        fun bounds(tag: String) = onNodeWithTag(tag).getUnclippedBoundsInRoot()
        val header = bounds("sidebar-database")
        val settings = bounds("dock_settings")
        val closedTop = bounds("dock_list").top
        onNodeWithTag("sidebar-database").performClick()
        onNode(hasTestTag("sidebar-database-menu") and hasAnyAncestor(hasTestTag("desktop_dock"))).assertIsDisplayed()
        val panel = bounds("sidebar-database-menu")
        val dock = bounds("desktop_dock")
        val openTop = bounds("dock_list").top
        assertEquals(header, bounds("sidebar-database"))
        assertEquals(settings, bounds("dock_settings"))
        assertTrue(panel.left >= dock.left && panel.right <= dock.right && panel.top == header.bottom,
            "Panel $panel must sit inside $dock directly below $header")
        assertTrue(openTop > closedTop && openTop >= panel.bottom, "Navigation: $closedTop -> $openTop below $panel")
        val scroll = bounds("sidebar-database-scroll")
        val sources = app.providers.sourceTiles()
        assertEquals(7, sources.size)
        val fifth = bounds("sidebar-source-${sources[2].key}")
        assertTrue(fifth.bottom <= scroll.bottom && scroll.bottom - fifth.bottom <= 2.dp,
            "Fifth item $fifth must fit at the bottom of $scroll")
        fun assertOffscreen(tag: String) {
            assertTrue(onAllNodesWithTag(tag).fetchSemanticsNodes().none { it.boundsInRoot.height > 0f }, tag)
        }
        assertOffscreen("sidebar-source-${sources[3].key}")
        captureDock("database-open")
        val last = "sidebar-source-${sources.last().key}"
        onNodeWithTag("sidebar-database-scroll").performScrollToNode(hasTestTag(last))
        onNodeWithTag(last).assertIsDisplayed()
        assertOffscreen("sidebar-source-all")
        assertEquals(openTop, bounds("dock_list").top)
        assertEquals(settings, bounds("dock_settings"))
        onNodeWithTag("sidebar-source-manage").assertIsDisplayed()
        captureDock("database-scrolled")
        onNodeWithTag("sidebar-database-search").performTextInput("archive")
        onNodeWithTag("sidebar-source-keepass:second").assertIsDisplayed()
        val filtered = bounds("sidebar-database-scroll")
        assertTrue(filtered.bottom - filtered.top < scroll.bottom - scroll.top)
        onNodeWithTag("sidebar-database-search").performKeyInput { pressKey(Key.Escape) }
        onNodeWithTag("sidebar-database-clear").assertDoesNotExist()
        onNodeWithTag("sidebar-source-all").assertIsSelected()
        onNodeWithTag("sidebar-database-search").performKeyInput { pressKey(Key.Escape) }
        onNodeWithTag("sidebar-database-menu").assertDoesNotExist()
        assertEquals(closedTop, bounds("dock_list").top)
        assertNull(app.selectedPasswordSourceKey)
        onNodeWithTag("sidebar-database").performClick()
        onNodeWithTag("sidebar-database-scroll").performScrollToNode(hasTestTag(last))
        onNodeWithTag(last).performMouseInput { click() }
        onNodeWithTag("sidebar-database-menu").assertDoesNotExist()
        onNode(hasText("KeePass") and hasAnyAncestor(isDialog())).assertIsDisplayed()
        assertNull(app.selectedPasswordSourceKey)
    }

    @Test fun databaseDisclosureMovesNavigationContinuouslyBothWays() = withLockedSourceUi(reduceAnimations = false) {
        fun top() = onNodeWithTag("dock_list").getUnclippedBoundsInRoot().top
        val closed = top()
        mainClock.autoAdvance = false
        try {
            onNodeWithTag("sidebar-database").performClick()
            mainClock.advanceTimeBy(80)
            val opening = top()
            captureDock("database-opening")
            mainClock.advanceTimeBy(1000)
            val opened = top()
            captureDock("database-open-dark")
            assertTrue(opening > closed && opening < opened, "Opening: $closed -> $opening -> $opened")
            onNodeWithTag("sidebar-database").performClick()
            mainClock.advanceTimeBy(64)
            val closing = top()
            onNodeWithTag("sidebar-database-menu").assertDoesNotExist()
            onNodeWithTag("sidebar-database").performClick()
            mainClock.advanceTimeByFrame()
            assertTrue(top() > closed && top() < opened, "Reopening must not snap to either endpoint")
            mainClock.advanceTimeBy(1000)
            assertEquals(opened, top())
            onNodeWithTag("sidebar-database").performClick()
            mainClock.advanceTimeBy(1000)
            assertTrue(closing > closed && closing < opened, "Closing: $opened -> $closing -> $closed")
            assertEquals(closed, top())
        } finally { mainClock.autoAdvance = true }
    }

    private fun ComposeUiTest.captureDock(name: String) {
        val directory = System.getProperty("monica.kmp.uiEvidenceDir")?.let { File(it).apply { mkdirs() } } ?: return
        ImageIO.write(onNodeWithTag("desktop_dock").captureToImage().toAwtImage(), "png", File(directory, "$name.png"))
    }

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
        val search = onNodeWithTag("sidebar-database-search").getUnclippedBoundsInRoot()
        val edit = onNodeWithTag("sidebar-database-sort").getUnclippedBoundsInRoot()
        assertEquals(search.top, edit.top)
        assertEquals(search.bottom, edit.bottom)
        assertEquals(edit.bottom - edit.top, edit.right - edit.left)
        onNodeWithTag("sidebar-database-sort").performClick()
        val done = onNodeWithTag("sidebar-database-sort").getUnclippedBoundsInRoot()
        assertEquals(edit.top, done.top)
        assertEquals(edit.bottom, done.bottom)
        assertEquals(edit.right - edit.left, done.right - done.left)
        assertTrue(done.right > edit.right)
        captureDock("database-sorting")
        dragDatabase(before.first(), before.last()) {
            assertEquals(before, app.providers.sourceTiles().map { it.key })
            onRoot().performMouseInput { release() }
        }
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

    @OptIn(InternalComposeUiApi::class)
    @Test fun cancellingADatabaseDragRestoresTheOriginalOrder() = withLockedSourceUi { app ->
        val before = app.providers.sourceTiles().map { it.key }
        onNodeWithTag("sidebar-database").performClick()
        onNodeWithTag("sidebar-database-sort").performClick()
        fun top(key: String) = onNodeWithTag("sidebar-reorder-$key").getUnclippedBoundsInRoot().top
        val firstSlot = top(before.first())
        dragDatabase(before.first(), before.last()) {
            assertEquals(firstSlot, top(before.last()))
            runOnUiThread { (this as SkikoComposeUiTest).scene.cancelPointerInput() }
            onRoot().performMouseInput { release() }
        }
        waitForIdle()
        assertEquals(firstSlot, top(before.first()))
        assertEquals(before, app.providers.sourceTiles().map { it.key })
        assertFalse(app.providers.busy)
    }

    @Test fun sortingAnimatesBothWaysAndDraggingAtTheEdgeReachesHiddenSources() =
        withLockedSourceUi(extraSources = 5, language = "zh", theme = "LIGHT", reduceAnimations = false) { app ->
            val before = app.providers.sourceTiles().map { it.key }
            fun width() = onNodeWithTag("desktop_dock").getUnclippedBoundsInRoot().right
            fun toggle() {
                val start = width()
                mainClock.autoAdvance = false
                try {
                    onNodeWithTag("sidebar-database-sort").performClick()
                    mainClock.advanceTimeBy(64)
                    val middle = width()
                    mainClock.advanceTimeBy(1000)
                    val end = width()
                    assertTrue(middle > minOf(start, end) && middle < maxOf(start, end), "$start -> $middle -> $end")
                } finally { mainClock.autoAdvance = true }
            }
            onNodeWithTag("sidebar-database").performClick()
            val normal = width()
            toggle()
            assertTrue(width() > normal)
            captureDock("database-sort-light")
            val dragged = onNodeWithTag("sidebar-reorder-${before.first()}")
            val fullHeight = dragged.fetchSemanticsNode().boundsInRoot.height
            dragDatabase(before[0], before[4], edge = true) {
                repeat(60) { mainClock.advanceTimeByFrame(); waitForIdle() }
                captureDock("database-dragging")
                assertEquals(fullHeight, dragged.fetchSemanticsNode().boundsInRoot.height, 1f, "Clipped drag preview")
                onNodeWithTag("sidebar-reorder-${before.last()}").assertIsDisplayed()
                assertEquals(before, app.providers.sourceTiles().map { it.key })
                onRoot().performMouseInput { release() }
            }
            waitUntil(timeoutMillis = 10_000) {
                !app.providers.busy && app.providers.sourceTiles().map { it.key } == before.drop(1) + before.first()
            }
            toggle()
            assertEquals(normal, width())
            onNodeWithTag("sidebar-database-search").assertIsDisplayed()
            assertNull(app.selectedPasswordSourceKey)
            assertTrue(app.providers.sourceTiles().none { it.open })
        }

    private fun ComposeUiTest.dragDatabase(from: String, to: String, edge: Boolean = false, finish: ComposeUiTest.() -> Unit) {
        val start = onNodeWithTag("sidebar-reorder-$from").fetchSemanticsNode().boundsInRoot.center
        val bounds = onNodeWithTag("sidebar-reorder-$to").fetchSemanticsNode().boundsInRoot
        val target = if (edge) Offset(start.x, bounds.bottom - 2f) else bounds.center
        mainClock.autoAdvance = false
        try {
            onRoot().performMouseInput { moveTo(start); press(); moveBy(Offset(0f, 20f), delayMillis = 16) }
            repeat(4) { mainClock.advanceTimeByFrame(); waitForIdle() }
            onRoot().performMouseInput { moveTo(target, delayMillis = 64) }
            mainClock.advanceTimeBy(180)
            waitForIdle()
            finish()
        } finally { mainClock.autoAdvance = true }
    }

    @Test fun notesAndWalletFilterNativeCatalogRowsViaSidebarAndOpenInPlace() {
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
            for ((kind, title) in listOf("BANK_CARD" to "Travel card", "DOCUMENT" to "Passport", "BILLING_ADDRESS" to "Home")) {
                provider.saveKeePass(
                    null, root,
                    NativeKeePassEntryPatch(listOf(
                        NativeKeePassField("Title", title, false),
                        NativeKeePassField("MonicaItemType", kind, false),
                        NativeKeePassField("Notes", "synthetic private card data", true),
                    )),
                )
                settle()
            }
            provider.clearDetail()
            provider.hide()
            app.selectDestination(VaultDestination.NOTES)
            val catalog = provider.itemCatalogs().single()
            val row = runBlocking { catalog.rows(NativeItemPage.NOTES).single() }
            val cards = runBlocking { catalog.rows(NativeItemPage.WALLET) }
            assertEquals(3, cards.size)
            val card = cards.single { it.title == "Travel card" }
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

                runOnIdle { app.selectDestination(VaultDestination.WALLET) }
                val cardTag = "native-catalog-item-" + card.id
                waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag(cardTag).fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag(cardTag).assertHeightIsAtLeast(120.dp).assertIsDisplayed()
                onNodeWithText(card.previewTitle).assertIsDisplayed()
                onNodeWithText("synthetic private card data", substring = true).assertDoesNotExist()
                onRoot().capturePageDesign("wallet-native-list")
                onNodeWithTag(cardTag).performClick()
                waitUntil(timeoutMillis = 10_000) { app.currentNativeRecord?.itemId == card.id }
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

    private fun withLockedSourceUi(
        extraSources: Int = 0,
        language: String = "en",
        theme: String = "DARK",
        reduceAnimations: Boolean = true,
        block: ComposeUiTest.(VaultAppState) -> Unit,
    ) {
        val locale = java.util.Locale.getDefault()
        val service = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        runBlocking {
            service.create(MASTER)
            service.saveProviderConnections(
                ProviderConnections(localKeePass = listOf(
                    SavedKeePassConnection("synthetic", "Synthetic external vault", "synthetic-unused.kdbx"),
                    SavedKeePassConnection("second", "Personal archive", "secondary-unused.kdbx"),
                ) + List(extraSources) { SavedKeePassConnection("demo-$it", "Workspace ${it + 1}", "demo-$it.kdbx") }),
                service.sessionGeneration,
                ProviderConnections(),
            )
            service.saveUiPreferences(VaultUiPreferences(
                defaultsVersion = 5, language = language, themeMode = theme, quickSetupCompleted = true,
                reduceAnimations = reduceAnimations,
            ))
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
