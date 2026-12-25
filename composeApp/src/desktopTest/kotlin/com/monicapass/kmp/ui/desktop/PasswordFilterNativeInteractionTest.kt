package com.monicapass.kmp.ui.desktop

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.domain.UiCustomizationPreferences
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.exchange.KdbxCredentials
import com.monicapass.kmp.presentation.*
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.ui.*
import com.monicapass.kmp.ui.password.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import java.nio.file.Files
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class PasswordFilterNativeInteractionTest {
    @Test fun websitePreviewOnlyShowsTheSite() {
        assertEquals("https://example.invalid:8443", passwordWebsitePreview("https://example.invalid:8443/a?token=secret#more"))
        assertEquals("example.invalid", passwordWebsitePreview("example.invalid/path"))
        for (input in listOf("https://alice:secret@example.invalid", "otpauth://totp/secret", "{PASSWORD}", "https://")) {
            assertEquals("", passwordWebsitePreview(input))
        }
    }

    @Test fun nativeLoginIsSearchableByIdentityAndNewEntrySavesToTheChosenFile() {
        val path = Files.createTempDirectory("search-create-kdbx-").resolve("synthetic.kdbx")
        val file = JvmLocalKeePassSource(path.toString())
        val reads = java.util.concurrent.atomic.AtomicInteger()
        val source = object : KeePassSource by file {
            override suspend fun read(): KeePassSourceSnapshot {
                reads.incrementAndGet()
                return file.read()
            }
        }
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        val app = VaultAppState(vault, scope, System::currentTimeMillis, localKeePassGateway = object : LocalKeePassGateway {
            override val available = true
            override fun source(location: String) = source
            override suspend fun choose(create: Boolean) = LocalKeePassSelection("External", path.toString(), source)
        })
        val providers = app.providers
        try {
            runBlocking {
                val native = JvmNativeKeePassSession(source)
                try {
                    val root = native.create("External", KdbxCredentials("test-native")).rootGroupId
                    native.createEntry(root, NativeKeePassEntryPatch(listOf(NativeKeePassField("Title", "Outside login", false),
                        NativeKeePassField("UserName", "hidden@example.invalid", false),
                        NativeKeePassField("URL", "https://external.invalid/private-path?token=private-query#private-fragment", false),
                        NativeKeePassField("Password", "secret-not-searchable", true)), tags = listOf("Favorite")))
                    native.createEntry(root, NativeKeePassEntryPatch(listOf(
                        NativeKeePassField("Title", "protected-title", true),
                        NativeKeePassField("UserName", "protected-username", true),
                        NativeKeePassField("URL", "https://protected-site.invalid", true),
                        NativeKeePassField("Password", "reference-secret", true))))
                    native.createEntry(root, NativeKeePassEntryPatch(listOf(
                        NativeKeePassField("Title", "{PASSWORD}", false),
                        NativeKeePassField("UserName", "{REF:P@T:protected-title}", false),
                        NativeKeePassField("URL", "https://{PASSWORD}.invalid", false),
                        NativeKeePassField("Password", "placeholder-secret", true),
                        NativeKeePassField("MonicaIsFavorite", "1", false))))
                } finally { native.lock() }
                vault.create("test-local")
                vault.upsert(VaultEntry("local", "Local login 4111 1111 1111 1111", "", "synthetic",
                    website = "https://local.invalid/private-local-path"))
                vault.lock()
                app.unlock("test-local")
                withTimeout(30_000) { while (app.isBusy) delay(5) }
                assertTrue(app.isUnlocked)
                providers.chooseKeePass(false, "External", "test-native")
                withTimeout(30_000) { while (providers.busy) delay(5) }
                assertNull(providers.problem)
            }
            runDesktopComposeUiTest(width = 1100, height = 850) {
                val workspace = androidx.compose.runtime.mutableStateOf(false)
                val passwordList = androidx.compose.runtime.mutableStateOf(true)
                val showRows = androidx.compose.runtime.mutableStateOf(false)
                val actions = PasswordListActions()
                reads.set(0)
                app.searchQuery = "hidden@example.invalid"
                setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                    if (workspace.value) com.monicapass.kmp.ui.providers.ProviderWorkspaceScreen(app)
                    else if (showRows.value) PasswordListPane(app, app::select, actions = actions, moreButton = {})
                    else if (passwordList.value) {
                        val index = rememberNativePasswordIndex(app)
                        if (!index.loading && index.failures.isEmpty()) {
                            androidx.compose.material3.Text(nativePasswordRows(app, index).joinToString { it.summary.title }.ifEmpty { "No matches" })
                        }
                    } else com.monicapass.kmp.ui.secondary.VaultV2Screen(app)
                } } }
                fun awaitResult(text: String) = waitUntil(timeoutMillis = 20_000) {
                    onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
                }
                awaitResult("Outside login")
                runOnIdle { app.searchQuery = "secret-not-searchable" }
                awaitResult("No matches")
                runOnIdle { app.searchQuery = "external.invalid" }
                awaitResult("Outside login")
                runOnIdle { app.searchQuery = "private-path" }
                awaitResult("Outside login")
                assertTrue(reads.get() <= 2, "Text search should only validate folders and list, reads=${reads.get()}")
                runOnIdle { app.notesOnly = true }
                awaitResult("No matches")
                runOnIdle {
                    app.notesOnly = false
                    app.passwordExtraFilters = setOf(com.monicapass.kmp.domain.UiCustomizationPreferences.QUICK_FILTER_UNCATEGORIZED)
                }
                awaitResult("Outside login")
                runOnIdle {
                    app.passwordExtraFilters = emptySet()
                    app.searchQuery = ""
                    showRows.value = true
                }
                val inList = hasAnyAncestor(hasTestTag("password_list"))
                waitUntil(timeoutMillis = 20_000) { onAllNodes(hasText("Outside login") and inList).fetchSemanticsNodes().isNotEmpty() }
                onNode(hasText("hidden@example.invalid") and inList).assertIsDisplayed()
                onNode(hasText("https://external.invalid") and inList).assertIsDisplayed()
                onAllNodes(hasText("Unnamed") and inList).assertCountEquals(2)
                onAllNodes(hasContentDescription("Favorited") and inList).assertCountEquals(2)
                for (secret in listOf("private-", "protected-", "reference-secret", "placeholder-secret", "secret-not-searchable", "{REF:", "{PASSWORD}")) {
                    onNode(hasText(secret, substring = true) and inList, useUnmergedTree = true).assertDoesNotExist()
                }
                runOnIdle {
                    app.updateUiCustomizationPreferences(app.uiCustomizationPreferences.copy(
                        passwordCardDisplayFields = listOf(UiCustomizationPreferences.PASSWORD_FIELD_WEBSITE)))
                }
                onNode(hasText("hidden@example.invalid") and inList).assertDoesNotExist()
                onNode(hasText("https://external.invalid") and inList).assertIsDisplayed()
                val external = onNode(hasText("Outside login") and inList)
                val local = onNode(hasText("Local login •••• 1111") and inList)
                local.performClick()
                external.performClick()
                waitUntil(timeoutMillis = 20_000) { app.currentNativeRecord != null && !providers.busy }
                external.assertIsSelected()
                local.assertIsNotSelected()
                val list = onNodeWithTag("password_list").requestFocus()
                list.performKeyInput { pressKey(Key.DirectionDown) }
                local.assertIsSelected()
                external.assertIsNotSelected()
                list.performKeyInput { pressKey(Key.Enter) }
                runOnIdle {
                    assertEquals("local", app.selectedEntryId)
                    assertNull(app.currentNativeRecord)
                }
                runOnIdle { showRows.value = false; passwordList.value = false }
                val inOverview = hasAnyAncestor(hasTestTag("unified-vault-list"))
                waitUntil(timeoutMillis = 20_000) { onAllNodes(hasText("Outside login") and inOverview).fetchSemanticsNodes().isNotEmpty() }
                onNode(hasText("Local login •••• 1111") and inOverview).assertIsDisplayed()
                onNode(hasText("https://local.invalid") and inOverview).assertIsDisplayed()
                onNode(hasText("Unnamed") and inOverview).assertIsDisplayed()
                for (secret in listOf("private-local-path", "4111 1111", "protected-title", "placeholder-secret")) {
                    onNode(hasText(secret, substring = true) and inOverview, useUnmergedTree = true).assertDoesNotExist()
                }
                for (query in listOf("hidden@example.invalid", "external.invalid")) {
                    runOnIdle { app.unifiedVaultQuery = query }
                    waitUntil(timeoutMillis = 20_000) { onAllNodesWithText("Outside login").fetchSemanticsNodes().isNotEmpty() }
                }
                runOnIdle { app.unifiedVaultQuery = "secret-not-searchable" }
                waitUntil(timeoutMillis = 20_000) { onAllNodesWithText("Outside login").fetchSemanticsNodes().isEmpty() }
                runOnIdle { providers.startLoginIn(providers.sourceTiles().single(), providers.keepassWorkspace!!.rootGroupId); workspace.value = true }
                waitUntil(timeoutMillis = 20_000) { onAllNodesWithTag("provider-entry-title").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("provider-entry-title").performTextInput("Created externally")
                onNodeWithTag("provider-save").performClick()
                waitUntil(timeoutMillis = 30_000) { !providers.busy && providers.keepassWorkspace!!.entries.any { it.title == "Created externally" } }
            }
            runBlocking {
                assertEquals(listOf("local"), vault.getAll().map { it.id })
                val cold = JvmNativeKeePassSession(source)
                try { assertTrue(cold.open(KdbxCredentials("test-native")).entries.any { it.title == "Created externally" }) }
                finally { cold.lock() }
            }
        } finally { providers.lock(); scope.cancel(); vault.close() }
    }

    @Test fun nativeMenuCreatesRenamesMovesAndTrashesRealKeePassFolder() {
        val path = Files.createTempDirectory("filter-menu-kdbx-").resolve("synthetic.kdbx")
        val source = JvmLocalKeePassSource(path.toString())
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(10_000))
        val gateway = object : LocalKeePassGateway {
            override val available = true
            override fun source(location: String): KeePassSource { check(location == path.toString()); return source }
            override suspend fun choose(create: Boolean) = LocalKeePassSelection("Synthetic", path.toString(), source)
        }
        val app = VaultAppState(vault, scope, System::currentTimeMillis, localKeePassGateway = gateway)
        val p = app.providers
        try {
            runBlocking {
                val native = JvmNativeKeePassSession(source)
                try {
                    val ws = native.create("Synthetic", KdbxCredentials("synthetic-native"))
                    native.createGroup(ws.rootGroupId, "Destination")
                } finally { native.lock() }
                vault.create("synthetic-master"); p.hydrate()
                p.chooseKeePass(false, "Synthetic", "synthetic-native")
                withTimeout(30_000) { while (p.busy) delay(5) }
                assertNull(p.problem)
                app.selectPasswordDatabase(p.loginSources().single().sourceKey, PasswordSourceFilter.KEEPASS)
            }
            runDesktopComposeUiTest(width = 1100, height = 850) {
                setContent { MonicaResourceProvider(VaultLanguage.ENGLISH) { MonicaTheme(VaultThemeMode.LIGHT) {
                    PasswordFilterMenu(app, rememberNativePasswordIndex(app), true, 420.dp) {}
                } } }
                onNodeWithTag("filter_section_folders").performClick()
                waitUntil(timeoutMillis = 20_000) { onAllNodesWithTag("filter_native_folder_${p.keepassWorkspace!!.rootGroupId}").fetchSemanticsNodes().isNotEmpty() }
                val destinationId = p.keepassWorkspace!!.groups.single { it.name == "Destination" }.id
                val search = onNodeWithTag("password_filter_menu-search")
                search.performTextInput("dEsTiNaTiOn")
                onNodeWithTag("filter_native_folder_$destinationId").assertIsDisplayed()
                onNodeWithTag("filter_native_folder_${p.keepassWorkspace!!.rootGroupId}").assertDoesNotExist()
                search.performTextReplacement("sYnThEtIc")
                onNodeWithTag("filter_native_folder_$destinationId").assertIsDisplayed()
                onNodeWithTag("filter_native_folder_${p.keepassWorkspace!!.rootGroupId}").assertIsDisplayed()
                onNodeWithTag("password_filter_menu-search-clear").performClick()
                onNodeWithTag("filter_new_category").assertIsDisplayed().performClick()
                onNodeWithTag("filter_native_name").performTextInput("Created")
                onNodeWithTag("filter_native_save").performClick()
                waitUntil(timeoutMillis = 30_000) { !p.busy && p.keepassWorkspace!!.groups.any { it.name == "Created" } }
                assertNull(p.problem)
                val id = p.keepassWorkspace!!.groups.single { it.name == "Created" }.id
                onNodeWithTag("filter_edit").assertIsDisplayed().performClick()
                waitUntil(timeoutMillis = 20_000) { onAllNodesWithTag("filter_native_folder_$id").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("filter_native_folder_$id").performScrollTo().performClick()
                onNodeWithTag("filter_native_name").performTextReplacement("Renamed")
                onNodeWithTag("filter_native_save").performClick()
                waitUntil(timeoutMillis = 30_000) { !p.busy && p.keepassWorkspace!!.groups.any { it.id == id && it.name == "Renamed" } }
                waitUntil(timeoutMillis = 20_000) { onAllNodesWithTag("filter_native_folder_$id").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("filter_native_folder_$id").performScrollTo().performClick()
                onNodeWithText("Move Folder").performScrollTo().performClick()
                onNode(hasText("Synthetic / Destination") and hasAnyAncestor(isDialog())).performScrollTo().performClick()
                onNodeWithTag("filter_native_save").performClick()
                val destination = p.keepassWorkspace!!.groups.single { it.name == "Destination" }.id
                waitUntil(timeoutMillis = 30_000) { !p.busy && p.keepassWorkspace!!.groups.any { it.id == id && it.parentId == destination } }
                waitUntil(timeoutMillis = 20_000) { onAllNodesWithTag("filter_native_folder_$id").fetchSemanticsNodes().isNotEmpty() }
                onNodeWithTag("filter_native_folder_$id").performScrollTo().performClick()
                onNodeWithTag("filter_native_delete").performClick()
                onNodeWithTag("filter_native_save").performClick()
                waitUntil(timeoutMillis = 30_000) { !p.busy && p.keepassWorkspace!!.groups.any { it.id == id && it.recycled } }
                assertNull(p.problem)
            }
            runBlocking {
                val native = JvmNativeKeePassSession(source)
                try {
                    val ws = native.open(KdbxCredentials("synthetic-native"))
                    assertTrue(ws.groups.any { it.name == "Renamed" && it.recycled })
                    assertTrue(ws.groups.any { it.name == "Destination" && !it.recycled })
                } finally { native.lock() }
            }
        } finally { p.lock(); scope.cancel(); vault.close() }
    }
}
