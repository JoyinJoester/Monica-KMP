package com.monicapass.kmp.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.Density
import com.monicapass.kmp.App
import com.monicapass.kmp.platform.AppLifecycleLock
import com.monicapass.kmp.platform.DesktopSensitiveClipboard
import com.monicapass.kmp.platform.NoOpAppLifecycleLock
import com.monicapass.kmp.platform.NoOpSensitiveClipboard
import com.monicapass.kmp.platform.SensitiveClipboard
import com.monicapass.kmp.domain.VaultUiPreferences
import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.exchange.KdbxCredentials
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultDestination
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.backup.FolderBackupGateway
import com.monicapass.kmp.providers.backup.NoFolderBackupGateway
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.ui.settings.LocalRegisteredFillShortcut
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.desktop_setup_open
import org.jetbrains.compose.resources.getString
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class FirstStepsInteractionTest {
    @Test fun cancellingFileSelectionPreservesTheFormAndRetryOpensTheEncryptedKdbx() {
        val directory = Files.createTempDirectory("monica-first-steps-kdbx").toFile()
        val file = directory.resolve("existing.kdbx")
        val source = JvmLocalKeePassSource(file.absolutePath)
        val native = createNativeKeePassSession(source)
        val password = "Synthetic-Existing-File!"
        try {
            runBlocking {
                val root = native.create("Fixture", KdbxCredentials(password)).rootGroupId
                native.createEntry(root, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "First steps KDBX item", false))))
            }
            native.lock()
            val original = file.readBytes()
            val picks = AtomicInteger()
            val picker = object : LocalKeePassGateway {
                override val available = true
                override fun source(location: String) = JvmLocalKeePassSource(location)
                override suspend fun choose(create: Boolean): LocalKeePassSelection? {
                    check(!create)
                    if (picks.incrementAndGet() == 1) return null
                    return LocalKeePassSelection(file.name, file.absolutePath, source(file.absolutePath))
                }
            }
            firstRun(true, picker) { app ->
                onNodeWithTag("setup-KEEPASS").performScrollTo().performClick()
                val secretField = hasText("Password") and hasSetTextAction()
                await(hasTestTag("provider-select-file"))
                onNodeWithTag("provider-select-file").performClick()
                waitUntil(timeoutMillis = 15_000) { picks.get() == 1 && !app.providers.busy }
                onNode(secretField).assertDoesNotExist()
                assertTrue(app.providers.connections.localKeePass.isEmpty())
                onNodeWithTag("provider-select-file").performClick()
                await(secretField)
                onNodeWithText("Choose a key file (optional)").assertIsDisplayed()
                onNode(secretField).performTextInput(password)
                onNodeWithText("Connect or open").performClick()
                await(hasText("First steps KDBX item"))
                assertEquals(2, picks.get())
                assertContentEquals(original, file.readBytes())
                runOnIdle { app.lock() }
                onNodeWithText("First steps KDBX item").assertDoesNotExist()
            }
        } finally {
            native.lock()
            directory.deleteRecursively()
        }
    }

    @Test fun providerShortcutsOpenTheCorrectFormsAndCancelWithoutConnecting() = firstRun(true) { app ->
        val vaults = onNodeWithTag("setup-section-vaults").getUnclippedBoundsInRoot()
        val tools = onNodeWithTag("setup-section-tools").getUnclippedBoundsInRoot()
        assertTrue(vaults.right <= tools.left && vaults.top == tools.top)
        capture("wide")
        for ((route, field) in listOf("KEEPASS" to "Select File", "BITWARDEN" to "Server URL")) {
            runOnIdle { app.openQuickSetup() }
            onNodeWithTag("setup-$route").performScrollTo().performClick()
            await(hasText(field))
            onNodeWithText(field).assertIsDisplayed()
            if (route == "BITWARDEN") onNode(hasText("Account or email") and hasSetTextAction()).performTextInput("fixture@example.invalid")
            onNodeWithText("Cancel").performClick()
            onNodeWithText(field).assertDoesNotExist()
            onNodeWithTag("provider-workspace").assertIsDisplayed()
            runOnIdle {
                assertTrue(app.providers.connections.localKeePass.isEmpty() && app.providers.connections.bitwarden.isEmpty())
                assertNull(app.providers.newConnection)
                app.providers.hide()
            }
        }
        runOnIdle { app.openQuickSetup() }
        onNodeWithTag("setup-mdbx").performScrollTo().performClick()
        await(hasTestTag("mdbx-back"))
        waitUntil(timeoutMillis = 15_000) { !app.providers.mdbx.busy }
        onNodeWithTag("mdbx-back").assertIsDisplayed()
        onNodeWithTag("mdbx-back").performClick()
        onNodeWithTag("provider-workspace").assertIsDisplayed()
    }

    @Test fun repeatedSessionLossClearsOwnedClipboardAndRevokesOnceBeforeDisposal() {
        val isolated = java.awt.datatransfer.Clipboard("isolated")
        val backend = DesktopSensitiveClipboard(isolated)
        val lifecycle = object : AppLifecycleLock {
            lateinit var notifyLoss: () -> Unit
            override fun attach(onBackground: () -> Unit) { notifyLoss = onBackground }
            override fun detach() = Unit
            override fun updateGracePeriodMillis(gracePeriodMillis: Long) = Unit
        }
        firstRun(false, clipboard = backend, lifecycle = lifecycle) { app ->
            runBlocking { backend.copySensitive("marker", 0L) }
            runOnIdle {
                val session = app.desktopSessionVersion
                var revocations = 0
                app.desktopSessionInvalidation = { revocations++ }
                lifecycle.notifyLoss()
                lifecycle.notifyLoss()
                assertFalse(app.isUnlocked)
                assertEquals(session + 1, app.desktopSessionVersion)
                assertEquals(1, revocations)
                assertEquals("", isolated.getData(java.awt.datatransfer.DataFlavor.stringFlavor))
            }
            await(hasTestTag("vault_access_password"))
            onNodeWithTag("vault_access_password").performTextInput(passphrase)
            onNodeWithTag("vault_access_submit").assertIsEnabled()
            runOnIdle { lifecycle.notifyLoss() }
            onNodeWithTag("vault_access_submit").assertIsNotEnabled()
            assertFalse(app.isUnlocked)
        }
    }

    @Test fun lockedConnectionFormDoesNotReturnOnUnlock() = firstRun(true) { app ->
        onNodeWithTag("setup-BITWARDEN").performScrollTo().performClick()
        await(hasText("Account or email") and hasSetTextAction())
        onNode(hasText("Account or email") and hasSetTextAction()).performTextInput("not-retained@example.invalid")
        runOnIdle { app.lock() }
        waitUntil { !app.isUnlocked }
        onNodeWithText("not-retained@example.invalid").assertDoesNotExist()
        runOnIdle { app.unlock(passphrase) }
        waitUntil(timeoutMillis = 15_000) { app.isUnlocked && !app.isBusy }
        onNodeWithTag("provider-workspace").assertDoesNotExist()
        onNodeWithTag("setup-local").assertDoesNotExist()
        runOnIdle { assertTrue(app.quickSetupCompleted); assertNull(app.providers.newConnection) }
    }

    @Test fun unavailableSourcesAreHiddenAndAutofillShowsTheRegisteredShortcut() = firstRun(false) {
        listOf("KEEPASS", "BITWARDEN", "mdbx").forEach { onNodeWithTag("setup-$it").assertDoesNotExist() }
        onNodeWithTag("setup-autofill").performScrollTo().performClick()
        await(hasText("Global fill"))
        onNodeWithText("Global fill").assertIsDisplayed()
        onNodeWithText("Ctrl+Alt+F8", substring = true).assertIsDisplayed()
    }

    @Test fun enteringTheLocalVaultPersistsAndTheStartPageCanBeReopened() = firstRun(false) { app ->
        onNodeWithTag("setup-workspace").assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        waitUntil { !app.isQuickSetupVisible && app.quickSetupCompleted }
        assertEquals(VaultDestination.PASSWORDS, app.currentDestination)
        runOnIdle { app.lock() }
        waitUntil { !app.isUnlocked }
        runOnIdle { app.unlock(passphrase) }
        waitUntil(timeoutMillis = 15_000) { app.isUnlocked && !app.isBusy }
        onNodeWithTag("desktop-setup").assertDoesNotExist()
        runOnIdle { app.selectDestination(VaultDestination.SETTINGS) }
        onNodeWithText("Quick initialization").performScrollTo().performClick()
        onNodeWithTag("setup-workspace").assertIsDisplayed().performClick()
        waitUntil { !app.isQuickSetupVisible && app.currentDestination == VaultDestination.PASSWORDS }
    }

    @Test fun compactWindowAndLargeTextKeepDesktopActionsAndOpenImportWithoutChangingData() =
        firstRun(true, width = 520, height = 470, fontScale = 1.5f) { app ->
            val vaults = onNodeWithTag("setup-section-vaults").getUnclippedBoundsInRoot()
            val tools = onNodeWithTag("setup-section-tools").getUnclippedBoundsInRoot()
            assertTrue(tools.top >= vaults.bottom && tools.left == vaults.left)
            onNodeWithTag("desktop_content_scrollbar").assertIsDisplayed()
            capture("compact")
            onNodeWithTag("setup-language").performScrollTo().assertIsDisplayed()
            capture("compact-tools")
            onNodeWithTag("setup-import").performScrollTo().performClick()
            await(hasText("Import mode"))
            onNodeWithText("Merge").assertIsSelected()
            runOnIdle { assertTrue(app.entries.isEmpty()); assertFalse(app.exchangeBusy) }
        }

    @Test fun databaseSettingsOpenTheSelectedManagerAndReturnToTheHub() = firstRun(true, width = 1240, height = 800) { app ->
        onNodeWithTag("setup-workspace").performClick()
        runOnIdle { app.selectDestination(VaultDestination.SETTINGS) }
        val overview = hasAnyAncestor(hasTestTag("desktop_master_list"))
        val detail = hasAnyAncestor(hasTestTag("desktop_master_detail"))
        onNode(hasText("Databases and connections") and overview).assertDoesNotExist()
        onNode(hasText("Ctrl+K / F1", substring = true) and overview).assertDoesNotExist()
        val settingsSearch = onNode(hasTestTag("settings-overview-search"))
        settingsSearch.performTextInput("KeePass")
        onNode(hasText("Database & Backup") and overview).performScrollTo().performClick()
        capture("database-hub-wide")
        fun row(name: String) = onNode(hasText(name) and hasClickAction() and detail)
        val workspace = hasAnyAncestor(hasTestTag("provider-workspace"))
        val back = onNode(hasContentDescription("Back") and workspace)
        val dock = onNodeWithTag("dock_settings")
        val dockBounds = dock.getUnclippedBoundsInRoot()
        row("MDBX databases").performScrollTo().performClick()
        await(hasTestTag("mdbx-back"))
        waitUntil(timeoutMillis = 15_000) { !app.providers.mdbx.busy }
        onNode(hasTestTag("mdbx-back") and detail).assertIsDisplayed().performClick()
        for ((label, action, excluded) in listOf(
            Triple("Local KeePass Database", "KeePass", "Bitwarden / Vaultwarden"),
            Triple("Bitwarden sync", "Bitwarden / Vaultwarden", "KeePass"),
            Triple("WebDAV Backup", "WebDAV", "KeePass"),
        )) {
            row(label).performScrollTo().performClick()
            onNode(hasTestTag("provider-workspace") and detail).assertIsDisplayed()
            onNode(hasText(excluded) and workspace).assertDoesNotExist()
            onNode(hasText(action) and hasClickAction() and workspace).assertIsDisplayed().performMouseInput { click() }
            val field = if (action == "KeePass") "Select File" else "Server URL"
            await(hasText(field))
            onNodeWithText(field).assertIsDisplayed()
            onNodeWithText("Cancel").assertIsDisplayed().performClick()
            back.performClick()
            await(hasText("Database tools"))
        }
        row("Databases and connections").performScrollTo().performClick()
        onNode(hasText("Manage databases and cloud vaults") and workspace).assertIsDisplayed()
        settingsSearch.assertIsDisplayed().assertTextContains("KeePass")
        dock.assertIsDisplayed()
        assertEquals(dockBounds, dock.getUnclippedBoundsInRoot())
        onNodeWithTag("workspace-status-inset").assertExists()
        onNodeWithTag("workspace-status-wide").assertDoesNotExist()
        capture("database-connections-wide")
        back.performClick()
        settingsSearch.assertTextContains("KeePass")

        row("Databases and connections").performScrollTo().performClick()
        onNode(hasText("Database & Backup") and overview).performScrollTo().performClick()
        onNodeWithTag("provider-workspace").assertDoesNotExist()
        row("Databases and connections").performScrollTo().performClick()
        dock.assertIsDisplayed()
        runOnIdle { app.selectDestination(VaultDestination.PASSWORDS) }
        onNodeWithTag("provider-workspace").assertDoesNotExist()
        runOnIdle { assertFalse(app.providers.visible) }
        dock.performClick()
        onNode(hasText("Database & Backup") and overview).performScrollTo().performClick()
        row("Folder backups").performScrollTo().performClick()
        onNodeWithText("Close").performClick()
        row("Folder backups").assertIsDisplayed()
        runOnIdle { app.updateLanguage(VaultLanguage.CHINESE) }
        await(hasText("数据库工具"))
        row("MDBX 数据库").performScrollTo()
        capture("database-settings-wide")
        row("导入数据").performScrollTo()
        capture("database-settings-exchange")
        runOnIdle { assertTrue(app.providers.connections.localKeePass.isEmpty() && app.providers.connections.bitwarden.isEmpty()) }
    }

    @Test fun compactDatabaseConnectionsReturnToTheSettingsDetail() =
        firstRun(true, width = 560, height = 650) { app ->
            onNodeWithTag("setup-workspace").performScrollTo().performClick()
            runOnIdle { app.selectDestination(VaultDestination.SETTINGS) }
            onNodeWithText("Database & Backup").performScrollTo().performClick()
            onNodeWithText("Databases and connections").performScrollTo().performClick()

            val workspace = hasAnyAncestor(hasTestTag("provider-workspace"))
            onNode(hasTestTag("provider-workspace") and hasAnyAncestor(hasTestTag("desktop_master_detail"))).assertIsDisplayed()
            onNodeWithTag("desktop_master_list").assertDoesNotExist()
            onNode(hasText("Manage databases and cloud vaults") and workspace).assertIsDisplayed()
            capture("database-connections-compact")
            onNode(hasContentDescription("Back") and workspace).performClick()
            onNodeWithTag("provider-workspace").assertDoesNotExist()
            onNodeWithText("Database tools").performScrollTo().assertIsDisplayed()
            onNodeWithContentDescription("Back").performClick()
            onNodeWithTag("desktop_master_list").assertIsDisplayed()
        }

    @Test fun compactDatabaseSettingsSeparateImportAndExportWithoutChangingTheVault() =
        firstRun(false, width = 520, height = 600, fontScale = 1.5f) { app ->
            onNodeWithTag("setup-import").performScrollTo().performClick()
            await(hasText("Import mode"))
            onNodeWithText("Merge").assertIsSelected()
            onNodeWithText("Back up").assertDoesNotExist()
            onNodeWithContentDescription("Back").performClick()
            onNodeWithText("Databases and connections").assertDoesNotExist()
            onNodeWithText("Folder backups").assertDoesNotExist()
            onNodeWithText("Export Data").performScrollTo().performClick()
            onNodeWithText("Import mode").assertDoesNotExist()
            onNodeWithText("Restore").assertDoesNotExist()
            onNodeWithText("Back up").performScrollTo().assertIsDisplayed()
            onNodeWithContentDescription("Back").performClick()
            onNodeWithText("Import Data").performScrollTo().performClick()
            onNodeWithText("Merge").assertIsSelected()
            runOnIdle { assertTrue(app.entries.isEmpty()); assertFalse(app.exchangeBusy) }
        }

    @Test fun helpAndLanguageStayOnStartPageAndKeysOpenTheNamedDestination() = firstRun(true) { app ->
        onNodeWithTag("setup-language").performClick()
        onNodeWithTag("language_options").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.N) } }
        onNodeWithTag("language_options").performScrollToNode(hasTestTag("language_option_CHINESE"))
        onNode(hasAnyAncestor(hasTestTag("language_option_CHINESE")) and isSelectable()).performClick()
        await(hasText("打开本地密码库"))
        assertFalse(app.quickSetupCompleted)
        runOnIdle { app.updateLanguage(VaultLanguage.ENGLISH) }
        onNodeWithTag("setup-shortcuts").performClick()
        onNodeWithTag("desktop-shortcuts-dialog").assertIsDisplayed()
        onNodeWithText("Close").performClick()
        assertFalse(app.quickSetupCompleted)
        onNodeWithTag("desktop-setup").performKeyInput { pressKey(Key.F1) }
        onNodeWithTag("desktop-shortcuts-dialog").assertIsDisplayed()
        onNodeWithText("Close").performClick()
        onNodeWithTag("desktop-setup").performKeyInput { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.D) } } }
        await(hasTestTag("provider-workspace"))
        runOnIdle { assertNull(app.providers.newConnection); app.providers.hide(); app.openQuickSetup() }
        onNodeWithTag("desktop-setup").performKeyInput { withKeyDown(Key.CtrlLeft) { pressKey(Key.N) } }
        await(hasText("Title *") and hasSetTextAction())
    }

    @Test fun tabMovesFromOpenVaultToNewLoginAndEnterOpensEditor() = firstRun(false) {
        onNodeWithTag("setup-workspace").assertIsFocused().performKeyInput { pressKey(Key.Tab) }
        onNodeWithTag("setup-local").assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        await(hasText("Title *") and hasSetTextAction())
    }

    @Test fun eachLanguageKeepsTheDesktopStartPageAndArabicMirrorsTheColumns() = firstRun(true) { app ->
        for (language in VaultLanguage.entries.filter { it != VaultLanguage.SYSTEM }) {
            runOnIdle { app.updateLanguage(language) }
            waitForIdle()
            val label = runBlocking { getString(Res.string.desktop_setup_open) }
            onNodeWithTag("setup-workspace").assertTextEquals(label).assertIsDisplayed()
            if (language == VaultLanguage.ARABIC) {
                val vaults = onNodeWithTag("setup-section-vaults").getUnclippedBoundsInRoot()
                val tools = onNodeWithTag("setup-section-tools").getUnclippedBoundsInRoot()
                assertTrue(tools.right <= vaults.left)
            }
            if (language == VaultLanguage.CHINESE) capture("zh")
        }
        assertFalse(app.quickSetupCompleted)
    }

    @Test fun failedPreferenceWriteKeepsTheStartPageAndRetryRunsTheChosenAction() {
        val memory = MemoryVaultStorage()
        val rejectWrites = java.util.concurrent.atomic.AtomicBoolean(false)
        val storage = object : VaultStorage by memory {
            override suspend fun writeIfUnchanged(data: ByteArray, expected: ByteArray) {
                if (rejectWrites.get()) throw java.io.IOException("Synthetic write failure")
                memory.writeIfUnchanged(data, expected)
            }
        }
        firstRun(false, storage = storage) { app ->
            rejectWrites.set(true)
            onNodeWithTag("setup-local").performClick()
            await(hasText("Could not save your settings. Please try again."))
            assertFalse(app.quickSetupCompleted)
            onNode(hasText("Title *") and hasSetTextAction()).assertDoesNotExist()
            rejectWrites.set(false)
            onNodeWithTag("setup-local").performClick()
            await(hasText("Title *") and hasSetTextAction())
        }
    }

    @Test fun cliCenterIsSearchableOutsideMasterPasswordAndIssuesARevocableGrantWithoutATerminal() {
        val binary = com.monicapass.kmp.platform.packagedProxyForTest()
        val dir = Files.createTempDirectory("proxy-center-ui-").toFile()
        val manager = com.monicapass.kmp.platform.DesktopProxyManager(binary,dir) { true }
        try {
            firstRun(false, width = 1200, height = 860, proxy = manager) { app ->
                onNodeWithTag("setup-workspace").performClick()
                runOnIdle { app.selectDestination(VaultDestination.SETTINGS); app.updateLanguage(VaultLanguage.CHINESE) }
                val overview = hasAnyAncestor(hasTestTag("desktop_master_list"))
                val detail = hasAnyAncestor(hasTestTag("desktop_master_detail"))
                onNode(hasText("主密码与锁定") and overview).performScrollTo().performClick()
                onNode(hasText("仓库工具") and detail).assertDoesNotExist()
                onNode(hasTestTag("settings-overview-search")).performTextInput("MCP")
                onNode(hasText("客户端访问") and overview).performScrollTo().performClick()
                onNodeWithText("已有独立代理配置与密码库访问").performScrollTo().performClick()
                await(hasText("尚未授权任何客户端。"))
                onNodeWithText("模型代理").performClick()
                onNodeWithText("选择 MDBX 文件").assertExists()
                onNodeWithText("密码库访问").performClick()
                onNodeWithText("登录项授权").assertExists()
                onNodeWithText("仓库工具").performClick()
                await(hasText("尚未授权任何客户端。"))
                onNodeWithText("连接仓库").performScrollTo().performClick()
                onNodeWithTag("proxy-submit").assertIsNotEnabled()
                onNodeWithText("取消").performClick()
                onNodeWithText("连接仓库").performClick()
                fun fill(tag: String, value: String) = onNodeWithTag("proxy-"+tag).performScrollTo().performTextReplacement(value)
                fill("name","desk-reader"); fill("repo","*"); fill("token","synthetic-repository-only-328571")
                fill("pwd","Synthetic-Gui-Proxy!"); fill("confirm","Synthetic-Gui-Proxy!")
                onNodeWithTag("proxy-submit").assertIsNotEnabled()
                fill("repo","demo/project")
                onNodeWithTag("proxy-submit").assertIsEnabled().performClick()
                waitUntil(timeoutMillis = 55_000) { onAllNodesWithText("desk-reader").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithText("复制 MCP 配置").assertExists()
                capture("proxy-center")
                onNodeWithContentDescription("撤销授权").performScrollTo().performClick()
                onNodeWithTag("proxy-submit").performClick()
                await(hasText("尚未授权任何客户端。"))
            }
        } finally { manager.invalidate(); dir.deleteRecursively() }
    }

    private fun ComposeUiTest.capture(name: String) {
        val directory = System.getProperty("monica.kmp.uiEvidenceDir")?.let { java.io.File(it).apply { mkdirs() } } ?: return
        val bitmap = onRoot().captureToImage()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.readPixels(pixels)
        val image = java.awt.image.BufferedImage(bitmap.width, bitmap.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, bitmap.width, bitmap.height, pixels, 0, bitmap.width)
        check(javax.imageio.ImageIO.write(image, "png", java.io.File(directory, "desktop-setup-$name.png")))
    }

    private fun ComposeUiTest.await(matcher: SemanticsMatcher) = waitUntil(timeoutMillis = 15_000) {
        onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    }

    private fun firstRun(connectedPlatforms: Boolean, picker: LocalKeePassGateway? = null,
        width: Int = 1000, height: Int = 720, fontScale: Float = 1f, storage: VaultStorage = MemoryVaultStorage(),
        proxy: com.monicapass.kmp.platform.DesktopProxyManager? = null,
        clipboard: SensitiveClipboard = NoOpSensitiveClipboard,
        lifecycle: AppLifecycleLock = NoOpAppLifecycleLock,
        block: ComposeUiTest.(VaultAppState) -> Unit) {
        val previousLocale = java.util.Locale.getDefault()
        val service = SecureVaultService(storage, JvmVaultCrypto(defaultKdfIterations = 10_000))
        runBlocking {
            assertEquals(VaultCreateResult.Success, service.create(passphrase))
            service.saveUiPreferences(VaultUiPreferences(language = "en", reduceAnimations = true))
            service.lock()
        }
        try {
            runDesktopComposeUiTest(width = width, height = height) {
                var app: VaultAppState? = null
                val kp = object : LocalKeePassGateway by UnavailableLocalKeePassGateway { override val available = connectedPlatforms }
                val folders = object : FolderBackupGateway by NoFolderBackupGateway { override val available = connectedPlatforms }
                val bw = object : BitwardenVaultService by UnavailableBitwardenVaultService { override val available = connectedPlatforms }
                val mdbx = object : MdbxWorkspaceGateway by UnavailableMdbxWorkspaceGateway { override val available = connectedPlatforms }
                setContent {
                    CompositionLocalProvider(com.monicapass.kmp.platform.LocalProxyManager provides proxy,
                        LocalRegisteredFillShortcut provides "Ctrl+Alt+F8",
                        LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                        App(service, UnavailableExchangeFileGateway, UnavailableRemoteTransportFactory, { 1_000L },
                            sensitiveClipboard = clipboard, lifecycleLock = lifecycle,
                            desktopWorkspaceEnabled = true, localKeePassGateway = picker ?: kp, bitwardenVaultService = bw,
                            mdbxGateway = mdbx, folderBackupGateway = folders, onStateReady = { app = it })
                    }
                }
                waitUntil(timeoutMillis = 15_000) { app?.isInitialized == true }
                runOnIdle { app!!.unlock(passphrase) }
                waitUntil(timeoutMillis = 15_000) { app?.isQuickSetupVisible == true && app?.isBusy == false }
                block(app!!)
            }
        } finally { service.close(); java.util.Locale.setDefault(previousLocale) }
    }
    private val passphrase = "Synthetic-First-Steps!"
}
