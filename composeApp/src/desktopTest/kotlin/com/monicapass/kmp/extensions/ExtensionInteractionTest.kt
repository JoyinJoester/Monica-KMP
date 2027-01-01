package com.monicapass.kmp.extensions

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import com.monicapass.kmp.App
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.exchange.*
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.sync.UnavailableRemoteTransportFactory
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.ui.secondary.MigratedWalletDraftEditor
import com.monicapass.kmp.ui.secondary.secureWalletAttachmentAccess
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.Locale
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class ExtensionInteractionTest {
    @get:Rule val temp = TemporaryFolder()
    private val master = "Synthetic-extension-test-vault!"

    @Test fun installDisableReplaceRemoveRunAndLock() = withVault { vault ->
        val files = object : ExchangeFileGateway by UnavailableExchangeFileGateway {
            override suspend fun openBounded(types: List<ExchangeFileType>, maxBytes: Int): ExchangeFile {
                assertEquals(PACKAGE_LIMIT, maxBytes)
                return ExchangeFile("upper.monicaplugin", scriptPackage("luau", "return string.upper(input)"))
            }
        }
        val host = DesktopExtensions(temp.root, files, testRunner())
        val store = ExtensionStore(temp.root)
        var app: VaultAppState? = null
        setContent {
            CompositionLocalProvider(LocalExtensions provides host) {
                App(vault, files, UnavailableRemoteTransportFactory, System::currentTimeMillis,
                    desktopWorkspaceEnabled = true, onStateReady = { app = it })
            }
        }
        waitUntil(timeoutMillis = 20_000) { app?.isInitialized == true }
        runOnIdle { app!!.unlock(master) }
        waitUntil(timeoutMillis = 20_000) { app?.isUnlocked == true && app?.isBusy == false }
        onNodeWithTag("dock_settings").performMouseInput { click() }
        onNode(hasAnyAncestor(hasTestTag("desktop_master_list")) and hasText("Extensions") and hasClickAction())
            .performScrollTo().performClick()
        awaitText("No extensions installed")
        fun preview() {
            onNode(hasText("Install extension") and hasClickAction()).performClick()
            awaitText("Confirm")
            onNodeWithText("Publisher identity is unverified.", substring = true).assertExists()
        }
        preview()
        assertTrue(store.read().isEmpty())
        onNodeWithText("Cancel").performClick()
        assertTrue(store.read().isEmpty())
        preview()
        onNodeWithText("Confirm").performClick()
        awaitText("Run")
        onNodeWithTag("desktop_master_detail").capturePageDesign("extensions-installed")
        onNodeWithContentDescription("Upper case").assertIsOn().performClick()
        waitUntil(timeoutMillis = 10_000) { store.read().singleOrNull()?.enabled == false }
        waitForIdle()
        onNodeWithText("Run").assertIsNotEnabled()
        preview()
        onNodeWithText("Replace installed extension?").assertExists()
        onNodeWithText("Confirm").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Install extension") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        onNodeWithContentDescription("Upper case").assertIsOff()
        onNodeWithContentDescription("Remove").performClick()
        onNodeWithText("Confirm").performClick()
        awaitText("No extensions installed")
        assertTrue(store.read().isEmpty())
        preview()
        onNodeWithText("Confirm").performClick()
        awaitText("Run")
        onNodeWithText("Run").performClick()
        val input = onNode(hasSetTextAction() and hasAnyAncestor(isDialog()))
        val run = onNode(hasText("Run") and hasAnyAncestor(isDialog()))
        input.performTextInput("字".repeat(1366))
        onNodeWithText("Input exceeds 4096 UTF-8 bytes.", substring = true).assertExists()
        run.assertIsNotEnabled()
        input.performTextReplacement("local example")
        run.assertIsEnabled().performClick()
        awaitText("LOCAL EXAMPLE")
        onNode(isDialog()).capturePageDesign("extension-result")
        runOnIdle { app!!.lock() }
        waitForIdle()
        onNodeWithText("LOCAL EXAMPLE").assertDoesNotExist()
        onNodeWithText("local example").assertDoesNotExist()
        assertFalse(temp.root.resolve("extensions-v1.json").readText().contains("local example", ignoreCase = true))
    }

    @Test fun includedExtensionsInstallWithConsentAndRunBothEngines() = withVault(width = 720) { vault ->
        val store = ExtensionStore(temp.root)
        val host = DesktopExtensions(temp.root, UnavailableExchangeFileGateway, testRunner())
        val clipboard = object : com.monicapass.kmp.platform.SensitiveClipboard by com.monicapass.kmp.platform.NoOpSensitiveClipboard {
            var copied = ""
            override suspend fun copySensitiveIfCurrent(text: String, expiresAfterMillis: Long, current: () -> Boolean): Boolean {
                if (!current()) return false
                copied = text
                return true
            }
        }
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { VaultAppState(vault, scope, System::currentTimeMillis) }
            LaunchedEffect(state) { state.initialize(); state.unlock(master) }
            CompositionLocalProvider(com.monicapass.kmp.ui.platform.LocalSensitiveClipboard provides clipboard) {
                MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                    Surface(Modifier.fillMaxSize()) { host.Settings(state) }
                } }
            }
        }
        awaitText("No extensions installed")
        onRoot().capturePageDesign("extensions-first-use")
        fun install(id: String) {
            val before = store.read()
            if (before.isNotEmpty()) onNode(hasText("Included extensions") and hasClickAction()).performClick()
            onNodeWithTag("included_example.$id").performClick()
            awaitText("Confirm")
            val scope = if (id == "student" || id == "lagoon") "Static configuration" else "Local script"
            onNode(hasText(scope) and hasAnyAncestor(isDialog())).assertIsDisplayed()
            assertEquals(before, store.read())
            onNodeWithText("Publisher identity is unverified.", substring = true).assertDoesNotExist()
            onNodeWithText("Confirm").performClick()
            waitUntil(timeoutMillis = 10_000) { store.read().size == before.size + 1 }
            waitForIdle()
        }
        install("trim")
        onNodeWithText("Run").performClick()
        onNodeWithTag("tool_field_input").performTextInput("  alpha  ")
        val run = onNode(hasText("Run") and hasAnyAncestor(isDialog()))
        run.performClick()
        awaitText("alpha")
        onNodeWithContentDescription("Copy").performClick()
        waitUntil(timeoutMillis = 5000) { clipboard.copied == "alpha" }
        onNodeWithTag("tool_field_input").performTextReplacement(" ")
        run.performClick()
        awaitText("The script returned no text.")
        onNodeWithText("Close").performClick()
        install("lines")
        onAllNodesWithText("Run")[1].performClick()
        onNodeWithTag("tool_field_input").performTextInput("first\nfirst\nsecond")
        run.performClick()
        awaitText("first\nsecond")
        onNodeWithText("Close").performClick()
        install("student")
        install("lagoon")
        assertEquals(4, store.read().single { it.manifest.type == "wallet.template" }.manifest.preset().fields.size)
        onNodeWithContentDescription("Trim whitespace").performClick()
        waitUntil(timeoutMillis = 5000) { !store.read().first().enabled }
        waitForIdle()
        onRoot().capturePageDesign("extensions-catalog")
        onNodeWithTag("extensions_filter_false").performClick()
        onNodeWithText("Student card").assertDoesNotExist()
        onNodeWithTag("extension_details_example.trim").performClick()
        onNodeWithText("example.trim").assertIsDisplayed()
        onNodeWithTag("extensions_filter_true").performClick()
        onNodeWithText("Trim whitespace").assertDoesNotExist()
        onNodeWithText("Student card").assertIsDisplayed()
        onNode(hasSetTextAction()).performTextReplacement("luau")
        onNodeWithText("Remove duplicate lines").assertIsDisplayed()
        onNodeWithText("Student card").assertDoesNotExist()
    }

    @Test fun revokeFromRiskPanelPreservesSettingsAndBlocksExecution() = withVault(width = 600) { vault ->
        val store = ExtensionStore(temp.root)
        val base = entryTool("luau")
        val tool = base.copy(manifest = base.manifest.copy(name = "登录标签", wheel = WheelStyle("生成标签")))
        store.update(null, tool)
        val configured = tool.copy(defaults = mapOf("number" to "2"))
        store.update(tool, configured.copy(allowEntryPicker = true))
        showSettings(vault, UnavailableExchangeFileGateway, VaultLanguage.CHINESE)
        awaitText("敏感 · 登录预览 · 已授予")
        onNodeWithText("风险与权限").performClick()
        onNodeWithText("entry.preview · 已授予").assertIsDisplayed()
        onNodeWithText("选择器不会分享用户名、密码、备注或完整网址。").assertIsDisplayed()
        onRoot().capturePageDesign("extension-risk")
        onNodeWithText("撤销授权").performClick()
        awaitText("entry.preview · 未授予")
        assertEquals(configured, store.read().single())
        onNodeWithText("撤销授权").assertDoesNotExist()
        onNodeWithText("生成标签", substring = true).assertDoesNotExist()
        onNodeWithText("运行").assertIsNotEnabled()
    }

    @Test fun replacementReportsNewPermissionBeforeSavingAndDoesNotGrantIt() = withVault(width = 680) { vault ->
        val store = ExtensionStore(temp.root)
        val previous = parseExtension(scriptPackage("luau", "return input"))
        store.update(null, previous)
        val manifest = """{"id":"example.upper","name":"Labels","version":"2","runtime":"luau",
            "entry":"main.luau","permissions":["entry.preview"]}"""
        val bytes = archive("manifest.json" to manifest, "main.luau" to "return input")
        val files = object : ExchangeFileGateway by UnavailableExchangeFileGateway {
            override suspend fun openBounded(types: List<ExchangeFileType>, maxBytes: Int) =
                ExchangeFile("labels.monicaplugin", bytes)
        }
        showSettings(vault, files, VaultLanguage.ENGLISH)
        awaitText("Upper case")
        onNode(hasText("Install extension") and hasClickAction()).performClick()
        awaitText("New permission requested")
        onNodeWithText("Local script → Sensitive · Login preview").assertIsDisplayed()
        onNodeWithText("entry.preview · Not Granted").assertIsDisplayed()
        onNode(isDialog()).capturePageDesign("extension-risk-update")
        assertEquals(previous, store.read().single())
        onNodeWithText("Confirm").performClick()
        awaitText("Sensitive · Login preview · Not Granted")
        assertEquals(parseExtension(bytes), store.read().single())
        onNodeWithText("Run").assertIsNotEnabled()
    }

    @Test fun installRevealsNewExtensionInLongChineseList() = withVault(width = 680) { vault ->
        val store = ExtensionStore(temp.root)
        val theme = parseExtension(lagoon.encodeToByteArray())
        store.update(null, theme)
        store.update(theme, theme.copy(themeApplied = true))
        val base = formTool("lua54")
        store.update(null, base.copy(manifest = base.manifest.copy(name = "整理文本行", wheel = WheelStyle("整理行"))))
        val card = parseExtension(student.encodeToByteArray())
        store.update(null, card.copy(manifest = card.manifest.copy(name = "校园卡", author = "Monica")))
        val picker = entryTool("luau")
        store.update(null, picker.copy(manifest = picker.manifest.copy(name = "登录标签")))
        repeat(5) { index ->
            store.update(null, base.copy(enabled = false, manifest = base.manifest.copy(id = "more.$index", name = "备用工具 $index")))
        }
        showSettings(vault, UnavailableExchangeFileGateway, VaultLanguage.CHINESE)
        awaitText("整理文本行")
        onNodeWithTag("extensions_filter_true").performClick()
        onRoot().capturePageDesign("extensions-chinese")
        onNodeWithText("随附扩展").performClick()
        onNodeWithTag("included_example.trim").performClick()
        awaitText("确定")
        onNodeWithText("确定").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasContentDescription("去除首尾空白")).fetchSemanticsNodes().isNotEmpty() }
        waitForIdle()
        onNodeWithContentDescription("去除首尾空白").assertIsDisplayed()
        onRoot().capturePageDesign("extensions-revealed")
        onNodeWithTag("extensions_filter_null").assertIsSelected()
        assertEquals("example.trim", store.read().last().manifest.id)
    }

    @Test fun staleGrantFailsVisiblyAndRefreshLoadsTheReplacement() = withVault { vault ->
        val store = ExtensionStore(temp.root)
        val original = entryTool("luau")
        store.update(null, original)
        openToolbox(vault)
        awaitText("Labels")
        onNodeWithText("Labels").performClick()
        onNodeWithTag("tool_permission").performClick()
        val newer = original.copy(manifest = original.manifest.copy(version = "2", name = "New labels"))
        store.update(original, newer)
        onNodeWithText("Save").performClick()
        awaitText("Could not save changes. Refresh and try again.")
        onNodeWithTag("tool_permission").assertIsOn()
        assertEquals(newer, store.read().single())
        onNodeWithText("Cancel").performClick()
        onNodeWithText("Refresh").performClick()
        awaitText("New labels")
        onNodeWithText("New labels").performClick()
        onNodeWithTag("tool_permission").assertIsOff()
    }

    @Test fun toolboxCanConfigureAnUnapprovedToolWithoutSharingAnEntry() = withVault { vault ->
        val store = ExtensionStore(temp.root)
        store.update(null, entryTool("luau"))
        openToolbox(vault)
        awaitText("Allow entry selection in settings to run this tool.")
        onNodeWithText("Labels").performClick()
        onNodeWithTag("tool_permission").assertIsOff().performClick()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 5000) { store.read().single().allowEntryPicker }
        waitForIdle()
        onNodeWithText("Labels").performClick()
        onNodeWithText("Share once and run").assertIsNotEnabled()
        onNodeWithText("Choose a local login").assertIsEnabled()
    }

    @Test fun failedReadCanBeRetriedAndMissingRuntimeDoesNotDisableTemplates() = withVault(width = 390) { vault ->
        val file = temp.root.resolve("extensions-v1.json")
        file.writeText("bad catalog")
        val host = DesktopExtensions(temp.root, UnavailableExchangeFileGateway, ScriptRunner(null))
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { VaultAppState(vault, scope, System::currentTimeMillis) }
            LaunchedEffect(state) { state.initialize(); state.unlock(master) }
            MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.DARK) {
                Surface(Modifier.fillMaxSize()) { host.Settings(state) }
            } }
        }
        awaitText("Could not read the extension list.")
        assertEquals("bad catalog", file.readText())
        file.writeText("[]")
        val store = ExtensionStore(temp.root)
        store.update(null, formTool("lua54"))
        store.update(null, parseExtension(student.encodeToByteArray()))
        onNodeWithText("Refresh").performClick()
        awaitText("Lua 5.4 is unavailable. Repair or reinstall Monica.")
        onNodeWithText("Run").assertIsNotEnabled()
        onNodeWithContentDescription("Student pass").assertIsEnabled()
        onRoot().capturePageDesign("extensions-compact-dark")
    }

    @Test fun managementFiltersByNameAndIdAndClearsSearch() = withVault(width = 780) { vault ->
        val store = ExtensionStore(temp.root)
        store.update(null, formTool("luau"))
        store.update(null, parseExtension(student.encodeToByteArray()))
        val host = DesktopExtensions(temp.root, UnavailableExchangeFileGateway, testRunner())
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { VaultAppState(vault, scope, System::currentTimeMillis) }
            LaunchedEffect(state) { state.initialize(); state.unlock(master) }
            MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                Surface(Modifier.fillMaxSize()) { host.Settings(state) }
            } }
        }
        awaitText("Student pass")
        val search = onNode(hasSetTextAction())
        search.performTextReplacement("  EXAMPLE.CONVERT  ")
        onNodeWithText("Format lines").assertIsDisplayed()
        onNodeWithText("Student pass").assertDoesNotExist()
        search.performTextReplacement("student")
        onNodeWithText("Student pass").assertIsDisplayed()
        onNodeWithText("Format lines").assertDoesNotExist()
        search.performTextReplacement("unmatched")
        onNodeWithText("Student pass").assertDoesNotExist()
        onNodeWithContentDescription("Clear search").performClick()
        onNodeWithText("Format lines").assertIsDisplayed()
        onNodeWithText("Student pass").assertIsDisplayed()
        onRoot().capturePageDesign("extensions-management")
    }

    @Test fun wheelThemePreviewAppliesOnlyOnConfirmationAndCanBeReset() = withVault { vault ->
        val files = object : ExchangeFileGateway by UnavailableExchangeFileGateway {
            override suspend fun openBounded(types: List<ExchangeFileType>, maxBytes: Int) =
                ExchangeFile("lagoon.json", lagoon.encodeToByteArray())
        }
        val host = DesktopExtensions(temp.root, files)
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { VaultAppState(vault, scope, System::currentTimeMillis) }
            LaunchedEffect(state) { state.initialize(); state.unlock(master) }
            MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                Surface(Modifier.fillMaxSize()) { host.Settings(state) }
            } }
        }
        awaitText("No extensions installed")
        onNodeWithText("Install extension").performClick()
        awaitText("Confirm")
        onNodeWithTag("wheel_theme_sample").assertExists()
        onNodeWithText("Confirm").performClick()
        awaitText("Preview wheel theme")
        onNodeWithText("Run").assertDoesNotExist()
        onNodeWithText("Preview wheel theme").performClick()
        onNode(isDialog()).capturePageDesign("pointer-preview")
        onNodeWithText("Cancel").performClick()
        assertEquals(WheelContent(), runBlocking { host.wheelContent() })
        onNodeWithText("Preview wheel theme").performClick()
        onNodeWithText("Apply").performClick()
        awaitText("Wheel theme in use")
        assertEquals("clover", runBlocking { host.wheelContent() }.theme.center)
        onNodeWithText("Wheel theme in use").performClick()
        onNodeWithText("Restore defaults").performClick()
        awaitText("Preview wheel theme")
        assertEquals(WheelContent(), runBlocking { host.wheelContent() })
    }

    @Test fun wheelToolRequiresConfirmationAndChecksTheInstalledVersionAgain() = withVault { vault ->
        val base = formTool("lua54")
        val tool = base.copy(manifest = base.manifest.copy(wheel = WheelStyle("Format", "list")))
        val store = ExtensionStore(temp.root)
        store.update(null, tool)
        val host = DesktopExtensions(temp.root, UnavailableExchangeFileGateway, testRunner())
        val shortcut = runBlocking { host.wheelContent().tools.single() }
        lateinit var app: VaultAppState
        setContent {
            val scope = rememberCoroutineScope()
            app = remember { VaultAppState(vault, scope, System::currentTimeMillis) }
            MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                host.WheelTool(app, shortcut) {}
            } }
        }
        onNodeWithTag("tool_field_lines").assertDoesNotExist()
        runOnIdle { app.unlock(master) }
        awaitText("Run")
        val run = onNodeWithText("Run").assertIsNotEnabled()
        onNodeWithTag("tool_field_lines").performTextInput("sample")
        onNodeWithText("Original:false:sample").assertDoesNotExist()
        run.performClick()
        awaitText("Original:false:sample")
        store.update(tool, tool.copy(enabled = false))
        run.performClick()
        awaitText("Script unavailable, failed or exceeded a limit.")
        runOnIdle { app.lock() }
        waitForIdle()
        onNodeWithTag("tool_field_lines").assertDoesNotExist()
    }

    @Test fun toolboxFiltersToolsRunsFormAndClearsSessionData() = withVault { vault ->
        val store = ExtensionStore(temp.root)
        val tool = formTool("luau")
        store.update(null, tool)
        store.update(null, parseExtension(student.encodeToByteArray()))
        store.update(null, parseExtension(scriptPackage("lua54", "return input")).copy(enabled = false))
        val app = openToolbox(vault)
        awaitText("Format lines")
        onNodeWithText("Upper case").assertDoesNotExist()
        onNodeWithText("Student pass").assertDoesNotExist()
        val search = onNode(hasSetTextAction() and hasAnyAncestor(isDialog()))
        search.performTextInput("nothing")
        awaitText("No results found")
        search.performTextReplacement("CONVERT")
        onNode(isDialog()).capturePageDesign("extension-toolbox")
        onNodeWithText("Format lines").performClick()
        val run = onNode(hasText("Run") and hasAnyAncestor(isDialog()))
        run.assertIsNotEnabled()
        val input = onNodeWithTag("tool_field_lines")
        input.performTextInput("kept")
        run.assertIsEnabled()
        input.performTextReplacement("x".repeat(TEXT_LIMIT + 1))
        input.assertTextContains("kept")
        run.assertIsNotEnabled()
        onNodeWithTag("tool_field_order").performClick()
        onNodeWithText("Sorted").performClick()
        input.assertTextContains("kept")
        run.assertIsNotEnabled()
        val toggle = onNodeWithTag("tool_field_unique")
        toggle.assertIsOff().performClick()
        run.assertIsNotEnabled()
        input.performTextReplacement("example")
        run.assertIsEnabled().performClick()
        awaitText("Sorted:true:example")
        onNode(isDialog()).capturePageDesign("extension-form")
        toggle.performClick()
        onNodeWithText("Sorted:true:example").assertDoesNotExist()
        onNode(hasText("Back") and hasAnyAncestor(isDialog())).performClick()
        search.assertTextContains("CONVERT")
        onNodeWithText("Format lines").performClick()
        run.assertIsNotEnabled()
        input.performTextInput("session-only")
        store.update(tool, tool.copy(enabled = false))
        run.performClick()
        awaitText("Script unavailable, failed or exceeded a limit.")
        runOnIdle { app.lock() }
        waitForIdle()
        onNodeWithTag("tool_field_lines").assertDoesNotExist()
        onNodeWithText("session-only").assertDoesNotExist()
        assertFalse(temp.root.resolve("extensions-v1.json").readText().contains("session-only"))
    }

    @Test fun entrySelectionRequiresPermissionAndEachRunConsumesThePreview() = withVault { vault ->
        runBlocking {
            vault.unlock(master)
            vault.saveEntry(VaultEntry("login", "Example", "name", "private", "https://example.org/path?q=secret"), 1L)
            vault.lock()
        }
        val store = ExtensionStore(temp.root)
        val tool = entryTool("luau")
        store.update(null, tool)
        val app = openToolbox(vault)
        awaitText("Allow entry selection in settings to run this tool.")
        onNodeWithText("No script tools enabled").assertDoesNotExist()
        onNodeWithText("Manage extensions").performClick()
        awaitText("Run")
        val options = onNodeWithTag("tool_options_example.labels")
        val run = onNodeWithText("Run")
        run.assertIsNotEnabled()
        options.performClick()
        val permission = onNodeWithTag("tool_permission")
        permission.assertIsOff().performClick()
        onNodeWithText("Host first").performClick()
        onNode(hasContentDescription("Add") and hasAnyAncestor(isDialog())).performClick()
        onNode(isDialog()).capturePageDesign("extension-permission")
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasText("Run") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("2", store.read().single().defaults["number"])
        run.performClick()
        val share = onNodeWithText("Share once and run")
        share.assertIsNotEnabled()
        onNodeWithText("Host first").assertIsSelected()
        onNodeWithText("Choose a local login").performClick()
        val search = onNode(hasSetTextAction() and hasAnyAncestor(isDialog()))
        search.performTextInput("secret")
        onNodeWithText("No results found").assertExists()
        search.performTextReplacement("example.org")
        onNode(isDialog()).capturePageDesign("extension-picker")
        onNode(hasText("Example") and hasText("example.org") and hasClickAction()).performClick()
        onNode(hasText("Example") and hasAnyAncestor(isDialog())).assertExists()
        onNodeWithText("secret", substring = true).assertDoesNotExist()
        onNode(isDialog()).capturePageDesign("extension-share")
        share.assertIsEnabled().performClick()
        awaitText("2. example.org / Example")
        share.assertIsNotEnabled()
        onNode(hasText("Close") and hasAnyAncestor(isDialog())).performClick()
        options.performClick()
        permission.assertIsOn().performClick()
        onNodeWithText("Restore defaults").performClick()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 10_000) { store.read().single() == tool }
        waitForIdle()
        run.assertIsNotEnabled()
        assertFalse(temp.root.resolve("extensions-v1.json").readText().contains("example.org"))
        runOnIdle { app.lock() }
    }

    @Test fun disablingRevokesAccessAndLockingDropsTheSelectedLogin() = withVault { vault ->
        runBlocking {
            vault.unlock(master)
            vault.saveEntry(VaultEntry("single", "Local example", "account", "secret", "https://monica.example"), 1L)
            vault.lock()
        }
        val store = ExtensionStore(temp.root)
        val tool = entryTool("lua54")
        store.update(null, tool)
        store.update(tool, tool.copy(allowEntryPicker = true))
        val app = openToolbox(vault)
        awaitText("Labels")
        onNodeWithText("Manage extensions").performClick()
        awaitText("Run")
        val enabled = onNodeWithContentDescription("Labels")
        enabled.assertIsOn().performClick()
        waitUntil(timeoutMillis = 10_000) { store.read().single() == tool.copy(enabled = false) }
        waitForIdle()
        enabled.assertIsOff().performClick()
        waitUntil(timeoutMillis = 10_000) { store.read().single() == tool }
        waitForIdle()
        onNodeWithText("Run").assertIsNotEnabled()
        onNodeWithTag("tool_options_example.labels").performClick()
        onNodeWithTag("tool_permission").assertIsOff().performClick()
        onNodeWithText("Save").performClick()
        waitUntil(timeoutMillis = 10_000) { store.read().single().canRun }
        waitForIdle()
        onNodeWithTag("dock_toolbox").performClick()
        awaitText("Manage extensions")
        onNode(hasText("Labels") and hasAnyAncestor(isDialog())).performClick()
        onNodeWithText("Choose a local login").performClick()
        onNode(hasText("Local example") and hasAnyAncestor(isDialog())).performClick()
        onNodeWithText("Share once and run").assertIsEnabled()
        runOnIdle { app.lock() }
        waitForIdle()
        onNodeWithText("monica.example").assertDoesNotExist()
        onNodeWithText("Local example").assertDoesNotExist()
        onNodeWithText("Share once and run").assertDoesNotExist()
    }

    @Test fun compactToolboxOpensExtensionManagementWhenEmpty() = withVault(width = 780) { vault ->
        openToolbox(vault, compact = true)
        awaitText("No script tools enabled")
        onNodeWithText("Manage extensions").performClick()
        awaitText("No extensions installed")
        onNodeWithText("Install extension").assertIsEnabled()
    }

    private fun ComposeUiTest.openToolbox(vault: SecureVaultService, compact: Boolean = false): VaultAppState {
        val files = UnavailableExchangeFileGateway
        val host = DesktopExtensions(temp.root, files, testRunner())
        var app: VaultAppState? = null
        setContent {
            CompositionLocalProvider(LocalExtensions provides host) {
                App(vault, files, UnavailableRemoteTransportFactory, System::currentTimeMillis,
                    desktopWorkspaceEnabled = true, onStateReady = { app = it })
            }
        }
        waitUntil(timeoutMillis = 20_000) { app?.isInitialized == true }
        runOnIdle { app!!.unlock(master) }
        waitUntil(timeoutMillis = 20_000) { app?.isUnlocked == true && app?.isBusy == false }
        if (compact) onNodeWithTag("compact-navigation-all").performClick()
        onNodeWithTag("dock_toolbox").performClick()
        awaitText("Manage extensions")
        return assertNotNull(app)
    }

    @Test fun walletTypeMenuCreatesAnEditableNativePass() = withVault { vault ->
        val host = DesktopExtensions(temp.root, UnavailableExchangeFileGateway)
        val preset = parseExtension(student.encodeToByteArray())
        val store = ExtensionStore(temp.root)
        store.update(null, preset)
        store.update(null, parseExtension(lagoon.encodeToByteArray()))
        store.update(null, preset.copy(enabled = false, manifest = preset.manifest.copy(id = "off", name = "Disabled pass")))
        val draft = VaultSecureItem("wallet", VaultSecureItemType.BANK_CARD, "")
        var confirmed: VaultSecureItem? = null
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { VaultAppState(vault, scope, System::currentTimeMillis) }
            LaunchedEffect(state) { state.initialize(); state.unlock(master) }
            CompositionLocalProvider(LocalExtensions provides host) {
                MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                    Surface(Modifier.fillMaxSize()) {
                        if (state.isUnlocked) MigratedWalletDraftEditor(draft, draft.id, state,
                            secureWalletAttachmentAccess(draft.id, state), onConfirm = { confirmed = it },
                            onCancel = {}, allowTypeChange = true, showItemMetadata = true)
                    }
                } }
            }
        }
        waitUntil(timeoutMillis = 20_000) { onAllNodes(hasText("Bank Card") and hasClickAction()).fetchSemanticsNodes().isNotEmpty() }
        onNode(hasText("Bank Card") and hasClickAction()).performClick()
        awaitText("Student pass")
        onNodeWithText("Disabled pass").assertDoesNotExist()
        onNodeWithText("Student pass").performScrollTo().performClick()
        awaitText("School")
        onAllNodes(hasContentDescription("Edit") and hasAnyAncestor(isDialog())).onFirst().performClick()
        onNode(hasText("Field value") and hasSetTextAction()).performTextReplacement("Example University")
        onNodeWithText("Save").performClick()
        onNode(hasContentDescription("Back") and hasAnyAncestor(isDialog())).performClick()
        onNodeWithContentDescription("Confirm").performClick()
        waitUntil(timeoutMillis = 10_000) { confirmed != null }
        runBlocking {
            vault.saveSecureItem(assertNotNull(confirmed), 1234L)
            vault.lock()
            store.update(preset, null)
            assertIs<VaultOpenResult.Success>(vault.unlock(master))
        }
        val pass = runBlocking { vault.getSecureItems().single() }
        assertEquals("Student pass", pass.title)
        assertEquals(VaultSecureItemType.DOCUMENT, pass.itemType)
        assertEquals("Library", pass.document?.cardFace?.template)
        assertEquals(3, pass.document?.customFields?.size)
        assertEquals("Example University", pass.document?.customFields?.first()?.value)
    }

    private fun ComposeUiTest.showSettings(vault: SecureVaultService, files: ExchangeFileGateway, language: VaultLanguage) {
        val host = DesktopExtensions(temp.root, files, testRunner())
        setContent {
            val scope = rememberCoroutineScope()
            val state = remember { VaultAppState(vault, scope, System::currentTimeMillis) }
            LaunchedEffect(state) { state.initialize(); state.unlock(master) }
            MonicaResourceProvider(language) { MonicaTheme(VaultThemeMode.LIGHT) {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.verticalScroll(rememberScrollState())) { host.Settings(state) }
                }
            } }
        }
    }

    private fun ComposeUiTest.awaitText(text: String) = waitUntil(timeoutMillis = 10_000) {
        onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }

    private fun withVault(width: Int = 1240, block: ComposeUiTest.(SecureVaultService) -> Unit) {
        val locale = Locale.getDefault()
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        try {
            Locale.setDefault(Locale.US)
            runBlocking {
                vault.create(master)
                vault.saveUiPreferences(VaultUiPreferences(defaultsVersion = 4, language = "en", quickSetupCompleted = true))
                vault.lock()
            }
            runDesktopComposeUiTest(width = width, height = 900) { block(vault) }
        } finally {
            vault.close()
            Locale.setDefault(locale)
        }
    }
}
