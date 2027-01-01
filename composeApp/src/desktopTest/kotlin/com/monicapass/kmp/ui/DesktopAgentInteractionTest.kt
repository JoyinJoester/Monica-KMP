package com.monicapass.kmp.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import com.monicapass.kmp.ui.desktop.DesktopExpressive
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultNoteData
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.keepass.*
import com.monicapass.kmp.ui.settings.AgentWorkflows
import com.monicapass.kmp.ui.settings.AgentConnectionPanel
import com.monicapass.kmp.ui.settings.AgentPolicyControls
import com.monicapass.kmp.ui.settings.AgentRequestHost
import java.io.File
import java.util.UUID
import com.monicapass.kmp.ui.settings.McpClientFormat
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Test
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class DesktopAgentInteractionTest {
    @Test fun narrowConnectionPanelExpandsAndKeepsTheChosenFormatWithReducedMotion() =
        runDesktopComposeUiTest(width = 360, height = 650) {
            var enabled by mutableStateOf(false)
            var reduced by mutableStateOf(false)
            var copied: McpClientFormat? = null
            mainClock.autoAdvance = false
            setContent {
                MonicaResourceProvider(VaultLanguage.CHINESE) {
                    MonicaTheme(VaultThemeMode.DARK, reduceAnimations = reduced) {
                        Column {
                            AgentConnectionPanel(enabled, { enabled = it }, setup = null) { copied = it }
                        }
                    }
                }
            }
            fun height() = onNodeWithTag("agent-connection").getUnclippedBoundsInRoot().let { it.bottom - it.top }
            val collapsed = height()
            onNodeWithTag("agent-switch").performClick()
            mainClock.advanceTimeBy(64)
            val mid = height()
            mainClock.advanceTimeBy(700)
            val expanded = height()
            assertTrue(mid > collapsed && mid < expanded, "Expected smooth expansion: $collapsed -> $mid -> $expanded")
            mainClock.autoAdvance = true
            onNodeWithText("Codex").performClick().assertIsSelected()
            onNodeWithTag("agent-config").assertIsDisplayed().performClick()
            assertEquals(McpClientFormat.CODEX, copied)
            onNodeWithTag("agent-connection").capturePageDesign("agent-narrow-dark")
            runOnIdle { reduced = true }
            waitForIdle()
            mainClock.autoAdvance = false
            onNodeWithTag("agent-switch").performClick()
            mainClock.advanceTimeByFrame()
            assertEquals(collapsed, height())
            onNodeWithTag("agent-config").assertDoesNotExist()
            mainClock.autoAdvance = true
            onNodeWithTag("agent-switch").performClick()
            onNodeWithText("Codex").assertIsSelected()
        }

    @Test fun selectingAParentFolderAndExcludingOneLoginAppliesToManualReads() {
        MigrationInteractionFixture().use { f ->
            runBlocking {
                f.service.create("fixture-master")
                f.service.upsertCategory(VaultCategory("dev", "研发"))
                f.service.upsertCategory(VaultCategory("team", "研发/客户端"))
                f.service.upsert(VaultEntry("git", "代码托管", "", "fixture", categoryId = "team", category = "研发/客户端"))
                f.service.upsert(VaultEntry("prod", "生产环境", "", "fixture", categoryId = "dev", category = "研发"))
                f.service.upsert(VaultEntry("home", "个人邮箱", "", "fixture"))
                f.service.lock()
            }
            runDesktopComposeUiTest(width = 1040, height = 820) {
                lateinit var state: VaultAppState
                lateinit var bridge: DesktopLoginBridge
                setContent {
                    state = f.rememberState()
                    bridge = remember(state) { DesktopLoginBridge(File(f.directory, "sessions"), { state }, {}) }
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock("fixture-master") }
                    DisposableEffect(bridge) { onDispose { bridge.close() } }
                    MonicaResourceProvider(VaultLanguage.CHINESE) {
                        MonicaTheme(VaultThemeMode.LIGHT) { if (state.isUnlocked) AgentPolicyControls(bridge) }
                    }
                }
                waitUntil(timeoutMillis = 20_000) { state.isUnlocked && state.entries.size == 3 }
                onNodeWithTag("agent-rules").performClick()
                onNodeWithText("研发").performClick()
                onNodeWithText("可访问的登录条目：2").assertExists()
                onNodeWithTag("agent-deny-list").performClick()
                onNodeWithText("生产环境").performClick()
                onNodeWithText("可访问的登录条目：1").assertExists()
                onNodeWithTag("agent-rule-editor").capturePageDesign("agent-scope-zh")
                onNodeWithTag("agent-rule-save").performClick()
                waitUntil(timeoutMillis = 10_000) { state.agentReadPolicy.deny.isNotEmpty() && !bridge.updatingRules }
                runOnIdle {
                    bridge.enable(bridge.readChoices().single(), false)
                    val request = checkNotNull(bridge.grant).source.newSession(false, null) { true }
                    val response = runBlocking { request(buildJsonObject {
                        put("op", "catalogSearch"); put("query", ""); put("offset", 0)
                    }) }
                    assertEquals(JsonPrimitive("代码托管"), response.getValue("items").jsonArray.single().jsonObject["title"])
                }
            }
        }
    }

    @Test fun onlyDedicatedLocalNameListsQualify() {
        val env = AgentEnvironment.build(null, "Demo", "API_URL\nAPP_ID\nAPI_URL")
        assertEquals(listOf("API_URL", "APP_ID"), AgentEnvironment.from(env)?.keys)
        assertNull(AgentEnvironment.from(env.copy(id = "ordinary")))
        assertNull(AgentEnvironment.from(env.copy(note = VaultNoteData("OTHER"))))
        assertNull(AgentEnvironment.from(env.copy(note = env.note!!.copy(content = "API_URL=private"))))
        assertNull(AgentEnvironment.from(env.copy(isArchived = true)))
        assertNull(AgentEnvironment.from(env.copy(bitwardenVaultId = 7L)))
        assertFailsWith<IllegalArgumentException> { AgentEnvironment.requiredKeys(listOf("A", "A")) }
        assertFailsWith<IllegalArgumentException> { AgentEnvironment.requiredKeys(List(49) { "K$it" }) }
        assertNull(AgentEnvironment.parse("1_invalid"))
        assertNull(AgentEnvironment.parse("X\n" + "A".repeat(65)))
    }

    @Test fun suggestedOrganizationRequiresASeparateLocalSelectionAndOneNativeCommit() {
        MigrationInteractionFixture().use { f ->
            runBlocking { f.service.create("fixture-master"); f.service.lock() }
            val path = File(f.directory, "fixture.kdbx").absolutePath
            val gateway = object : LocalKeePassGateway {
                override val available = true
                override suspend fun choose(create: Boolean) = LocalKeePassSelection("fixture.kdbx", path, source(path))
                override fun source(location: String) = JvmLocalKeePassSource(location)
            }
            runDesktopComposeUiTest(width = 850, height = 890) {
                val binary = packagedProxyForTest()
                lateinit var state: VaultAppState
                lateinit var bridge: DesktopLoginBridge
                setContent {
                    val scope = rememberCoroutineScope()
                    state = remember { VaultAppState(f.service, scope, System::currentTimeMillis, localKeePassGateway = gateway) }
                    bridge = remember { DesktopLoginBridge(File(f.directory, "sessions"), { state }, {}) }
                    val access = remember { DesktopClientAccess(binary, bridge.directory, { state }, DesktopCommandOwner(bridge.directory) { state }) }
                    LaunchedEffect(Unit) { state.initialize() }
                    LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock("fixture-master") }
                    DisposableEffect(bridge) { onDispose { bridge.close(); access.close() } }
                    CompositionLocalProvider(LocalClientAccess provides access) {
                        MonicaResourceProvider(VaultLanguage.CHINESE) {
                            MonicaTheme(VaultThemeMode.LIGHT) {
                                if (state.isUnlocked) {
                                    Column(Modifier.background(MaterialTheme.colorScheme.surface).verticalScroll(rememberScrollState())
                                        .padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { AgentWorkflows(bridge, binary) }
                                    AgentRequestHost(bridge)
                                }
                            }
                        }
                    }
                }
                waitUntil(timeoutMillis = 20_000) { state.isUnlocked && !state.isBusy && !state.providers.busy }
                val provider = state.providers
                fun change(block: () -> Unit) {
                    runOnIdle(block)
                    waitUntil(timeoutMillis = 20_000) { !provider.busy }
                    assertNull(provider.problem)
                }
                change { provider.chooseKeePass(true, "Team", "native-master") }
                val root = checkNotNull(provider.keepassWorkspace).rootGroupId
                change { provider.mutateKeePass({ it.createGroup(root, "Engineering") }) }
                for (name in listOf("Alpha", "Beta", "Gamma")) change {
                    provider.saveKeePass(null, root, NativeKeePassEntryPatch(listOf(
                        NativeKeePassField("Title", name, false), NativeKeePassField("UserName", "account-$name", false),
                        NativeKeePassField("Password", "short", true), NativeKeePassField("Notes", "private-$name", true),
                        NativeKeePassField("URL", "https://example.org", false))))
                }
                val initial = checkNotNull(provider.keepassWorkspace)
                val group = initial.groups.single { it.name == "Engineering" }.id
                onRoot().capturePageDesign("agent-workflows")
                for ((scene, endpoint) in listOf("MODELS" to "https://api.openai.com/v1/", "GITHUB" to "https://api.github.com/")) {
                    onNodeWithTag("agent-flow-$scene").performClick()
                    onNodeWithText(endpoint).assertExists()
                    onNodeWithText("取消").performClick()
                }
                onNodeWithTag("agent-flow-ENVIRONMENT").performClick()
                onNodeWithTag("agent-flow-CONNECTED").performClick()
                onNodeWithTag("agent-flow-ASSISTANT").performClick()
                onNodeWithTag("agent-switch").performClick()
                val agents = bridge.agents
                Client(binary, agents.file).use { client ->
                    val health = client.call("monica_review_vault", buildJsonObject { put("reason", "Check this database") })
                    waitUntil(timeoutMillis = 10_000) { agents.pending != null }
                    onNode(hasText("fixture.kdbx", substring = true) and hasClickAction()).performClick()
                    waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("agent-metric-REUSED").fetchSemanticsNodes().isNotEmpty() }
                    onNodeWithTag("agent-approve").performClick()
                    waitUntil(timeoutMillis = 10_000) { health.isDone }
                    val counts = health.get().getValue("structuredContent").jsonObject
                    assertEquals(JsonPrimitive(3), counts["weak"])
                    assertEquals(JsonPrimitive(3), counts["reused"])
                    assertTrue(counts.values.all { it.jsonPrimitive.intOrNull != null })
                    val propose = "monica_suggest_organization"
                    val args = buildJsonObject {
                        put("site", "example.org"); put("group", "Engineering"); put("reason", "Group by service")
                    }
                    val invalid = client.call(propose, JsonObject(args + ("apply" to JsonPrimitive(true))))
                    waitUntil(timeoutMillis = 10_000) { invalid.isDone }
                    assertEquals(JsonPrimitive(true), invalid.get()["isError"])
                    fun preview(expected: NativeKeePassWorkspace = initial) {
                        val response = client.call(propose, args)
                        waitUntil(timeoutMillis = 10_000) { agents.pending != null }
                        waitUntil(timeoutMillis = 10_000) { onAllNodes(hasTestTag("agent-approve") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
                        onNodeWithTag("agent-approve").performClick()
                        waitUntil(timeoutMillis = 10_000) { response.isDone && agents.organization != null }
                        assertEquals(buildJsonObject { put("status", "opened") }, response.get()["structuredContent"])
                        assertSame(expected, provider.keepassWorkspace)
                        onNodeWithTag("agent-move").assertIsNotEnabled()
                    }
                    preview()
                    onNodeWithTag("agent-organize-0").performClick()
                    onNodeWithText("取消").performClick()
                    preview()
                    onNodeWithTag("agent-organize-0").performClick()
                    onNodeWithTag("agent-organize-1").performClick()
                    onNodeWithTag("agent-organization").capturePageDesign("agent-organization")
                    onNodeWithTag("agent-move").performClick()
                    waitUntil(timeoutMillis = 20_000) { onAllNodesWithTag("agent-moved").fetchSemanticsNodes().isNotEmpty() }
                    val updated = checkNotNull(provider.keepassWorkspace)
                    assertNotEquals(initial.revision, updated.revision)
                    assertEquals(2, updated.entries.count { it.groupId == group })
                    assertEquals(1, updated.entries.count { it.groupId == root })
                    assertEquals(initial.entries.map { it.id }.toSet(), updated.entries.map { it.id }.toSet())
                    onNodeWithText("确定").performClick()
                    preview(updated)
                    val stale = checkNotNull(agents.organization)
                    change { provider.mutateKeePass({ it.createGroup(root, "Later") }) }
                    assertFalse(stale.current())
                    assertFailsWith<IllegalStateException> {
                        runBlocking { agents.moveSelected(stale, stale.rows.mapTo(hashSetOf()) { it.id }, group) }
                    }
                    runOnIdle { agents.prune() }
                    assertNull(agents.organization)
                    assertEquals(2, provider.keepassWorkspace?.entries?.count { it.groupId == group })
                }
                runOnIdle { state.lock() }
            }
        }
    }

    @Test fun stableClientNeedsApprovalAgainAfterRevocationAndUnlock() {
        MigrationInteractionFixture().use { f ->
            runBlocking {
                f.service.create("fixture-master")
                f.service.upsert(VaultEntry("agent-id", "Team/Login", "fixture-private", "fixture-private", "https://login.example.org", notes = "private-needle"))
                f.service.upsert(VaultEntry("other-id", "Other/Login", "fixture-private", "fixture-private", "https://other.example.org"))
                f.service.lock()
            }
            DesktopWorkspacePreferences(File(f.directory, "preferences")).use { prefs ->
                runDesktopComposeUiTest(width = 780, height = 910) {
                    lateinit var state: VaultAppState
                    lateinit var bridge: DesktopLoginBridge
                    val binary = packagedProxyForTest()
                    setContent {
                        state = f.rememberState()
                        bridge = remember(state) { DesktopLoginBridge(File(f.directory, "sessions"), { state }, {}, prefs) }
                        LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock("fixture-master") }
                        DisposableEffect(bridge) {
                            state.desktopSessionInvalidation = bridge::close
                            onDispose { state.desktopSessionInvalidation = null; bridge.close() }
                        }
                        MonicaResourceProvider(VaultLanguage.ENGLISH) {
                            MonicaTheme(VaultThemeMode.LIGHT) {
                                if (state.isUnlocked) {
                                    Column(
                                        Modifier.widthIn(max = DesktopExpressive.maxDetailWidth)
                                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                            .verticalScroll(rememberScrollState())
                                            .padding(horizontal = 24.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                    ) { AgentWorkflows(bridge, binary) }
                                    AgentRequestHost(bridge)
                                }
                            }
                        }
                    }
                    waitUntil(timeoutMillis = 20_000) { state.isUnlocked && state.entries.size == 2 }
                    val agents = bridge.agents
                    assertFalse(agents.file.exists())
                    Client(binary, agents.file).use { client ->
                        val search = "monica_search_login_titles"
                        val names = "monica_environment_keys"
                        val open = "monica_open_login"
                        val review = "monica_request_login_review"
                        val request = buildJsonObject {
                            put("query", "Login")
                            put("reason", "Review the team account before deployment")
                        }
                        fun prompt() = waitUntil(timeoutMillis = 10_000) { agents.pending != null }
                        fun approveSearch() {
                            prompt()
                            onNodeWithTag("agent-approve").assertIsNotEnabled()
                            onNodeWithTag("agent-source-local").performScrollTo().performClick()
                            onNodeWithTag("agent-advanced").performScrollTo().performClick()
                            onNodeWithTag("agent-titles-only").assertIsSelected()
                            onNodeWithTag("agent-allow-open").performScrollTo().performClick()
                            onNodeWithTag("agent-limit").performScrollTo().performClick()
                            onNodeWithTag("agent-prefix").performScrollTo().performTextReplacement("Team/")
                            onNodeWithTag("agent-approve").performClick()
                        }
                        fun CompletableFuture<JsonObject>.result(): JsonObject {
                            waitUntil(timeoutMillis = 12_000) { isDone }
                            return get().also { assertFalse("fixture-private" in it.toString()) }
                        }
                        fun CompletableFuture<JsonObject>.denied() = assertEquals(JsonPrimitive(true), result()["isError"])
                        fun CompletableFuture<JsonObject>.data() = result().getValue("structuredContent").jsonObject
                        client.call(search).denied()
                        onNodeWithTag("agent-switch").performClick()
                        onNodeWithTag("agent-config").performScrollTo().assertIsDisplayed()
                        val tiles = listOf("agent-rules", "agent-policy", "agent-audit").map {
                            onNodeWithTag(it).getUnclippedBoundsInRoot()
                        }
                        assertEquals(1, tiles.map { it.top to it.bottom }.distinct().size)
                        assertTrue(tiles.zipWithNext().all { (left, right) -> left.right <= right.left })
                        onRoot().capturePageDesign("agent-overview")
                        assertTrue(prefs.agentRequestsEnabled())
                        assertTrue(agents.file.isFile)
                        client.call(review, buildJsonObject { put("query", "Login") }).denied()
                        client.call(review, buildJsonObject { put("query", " "); put("reason", "Review") }).denied()
                        client.call(review, buildJsonObject { put("query", "Login"); put("reason", "a\nb") }).denied()
                        client.call(search, buildJsonObject { put("reason", "x".repeat(161)) }).denied()
                        assertNull(agents.pending)
                        val report = "monica_review_vault"
                        val reason = buildJsonObject { put("reason", "Prioritize improvements") }
                        client.call(report).denied()
                        client.call(report, request).denied()
                        val summary = client.call(report, reason)
                        prompt()
                        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("agent-metric-WEAK").fetchSemanticsNodes().isNotEmpty() }
                        onNodeWithTag("agent-prompt").capturePageDesign("agent-report")
                        onNodeWithTag("agent-metric-REUSED").performScrollTo().performClick()
                        onAllNodesWithText("f•••e", substring = true).assertCountEquals(2)
                        onNodeWithTag("agent-approve").performClick()
                        val counts = summary.data()
                        assertEquals(setOf("total", "weak", "reused", "possibleDuplicateAccounts", "insecureHttp", "ungrouped"), counts.keys)
                        assertTrue(counts.values.all { !it.jsonPrimitive.isString && it.jsonPrimitive.int >= 0 })
                        assertEquals(JsonPrimitive(2), counts["reused"])
                        assertTrue(agents.active.isEmpty())
                        val once = client.call(search, request)
                        prompt()
                        onNodeWithTag("agent-minutes--1").assertDoesNotExist()
                        onNodeWithTag("agent-minutes-5").assertIsSelected()
                        onNodeWithTag("agent-minutes-0").assertIsDisplayed()
                        onNodeWithTag("agent-limit").assertDoesNotExist()
                        onNodeWithTag("agent-query").assertTextContains("Login", substring = true)
                        onNodeWithTag("agent-reason").assertTextEquals("Review the team account before deployment")
                        onNodeWithTag("agent-prompt").capturePageDesign("agent-initial-request")
                        onNodeWithTag("agent-advanced").performClick()
                        onNodeWithTag("agent-minutes--1").assertIsNotEnabled()
                        onNodeWithTag("agent-source-local").performScrollTo().performClick()
                        onNodeWithTag("agent-minutes-0").performScrollTo().performClick()
                        onNodeWithTag("agent-approve").performClick()
                        val page = once.data()
                        assertEquals(setOf("items"), page.keys)
                        assertEquals(2, page.getValue("items").jsonArray.size)
                        assertTrue(page.getValue("items").jsonArray.all { it.jsonObject.keys == setOf("title") })
                        assertTrue(agents.active.isEmpty())
                        assertEquals(DesktopAgentConnections.Action.ONCE, agents.recent[1].action)
                        val expiredPreview = client.call(report, reason)
                        prompt()
                        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("agent-metric-REUSED").fetchSemanticsNodes().isNotEmpty() }
                        runOnIdle { state.saveEntry("other-id", "Other/Login", "fixture-private", "different", "", "", "Work") }
                        waitUntil(timeoutMillis = 10_000) { state.entries.any { it.id == "other-id" && it.password == "different" } && !state.editorSaveBusy }
                        onNodeWithTag("agent-approve").performClick()
                        expiredPreview.denied()
                        val browserReview = client.call(review, request)
                        prompt()
                        onNodeWithTag("agent-private-USERNAME").performScrollTo().performClick()
                        onNodeWithTag("agent-private-query").performTextReplacement("fixture-private")
                        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("agent-match-1").fetchSemanticsNodes().isNotEmpty() }
                        onNodeWithTag("agent-match-0").performScrollTo().performClick()
                        onNodeWithTag("agent-private-NOTES").performScrollTo().performClick()
                        onNodeWithTag("agent-approve").assertIsNotEnabled()
                        onNodeWithTag("agent-private-query").performTextReplacement("private-needle")
                        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("agent-match-0").fetchSemanticsNodes().isNotEmpty() }
                        onNodeWithTag("agent-match-1").assertDoesNotExist()
                        onNodeWithTag("agent-match-0").performScrollTo().performClick()
                        onNodeWithTag("agent-browser").performScrollTo()
                        onNodeWithTag("agent-prompt").capturePageDesign("agent-private-search")
                        onNodeWithTag("agent-browser").performClick()
                        assertEquals(buildJsonObject { put("status", "opened") }, browserReview.data())
                        assertNotNull(runBlocking { agents.browser.take("https://login.example.org") })
                        val cancelled = client.call(review, request)
                        prompt()
                        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("agent-match-1").fetchSemanticsNodes().isNotEmpty() }
                        onNodeWithTag("agent-approve").assertIsNotEnabled()
                        onNodeWithTag("agent-match-0").performClick().assertIsSelected()
                        onNodeWithTag("agent-match-1").assertIsNotSelected().performClick().assertIsSelected()
                        onNodeWithTag("agent-match-0").assertIsNotSelected()
                        onNodeWithTag("agent-deny").performClick()
                        cancelled.denied()
                        assertTrue(agents.recent.first().declined)
                        assertTrue(agents.active.isEmpty())
                        val changed = client.call(review, request)
                        prompt()
                        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("agent-match-1").fetchSemanticsNodes().isNotEmpty() }
                        onNode(hasText("Other/Login") and hasClickAction()).performClick()
                        runOnIdle { state.saveEntry("other-id", "Other/Login", "fixture-private", "updated", "", "", "Work") }
                        waitUntil(timeoutMillis = 10_000) { state.entries.any { it.id == "other-id" && it.password == "updated" } && !state.editorSaveBusy }
                        onNodeWithTag("agent-approve").performClick()
                        changed.denied()
                        assertTrue(agents.active.isEmpty())
                        val denied = client.call(search)
                        prompt()
                        onNodeWithTag("agent-deny").performClick()
                        denied.denied()
                        assertTrue(agents.active.isEmpty())
                        val first = client.call(search)
                        approveSearch()
                        val item = first.data().getValue("items").jsonArray.single().jsonObject
                        assertEquals(JsonPrimitive("Team/Login"), item["title"])
                        assertEquals(setOf("title", "handle"), item.keys)
                        val args = buildJsonObject { put("handle", item.getValue("handle")) }
                        assertEquals(127, agents.active.single().remaining)
                        runOnIdle {
                            DesktopLoginBridge(bridge.directory, { state }, {}).use { other ->
                                other.agents.setEnabled(true)
                                assertTrue(other.agents.failed && !other.agents.enabled)
                            }
                            bridge.enable(bridge.choices().first(), manage = false)
                            bridge.revokeManual()
                            assertTrue(agents.enabled && agents.file.isFile)
                        }
                        Client(binary, agents.file).use { second ->
                            val separate = second.call(search)
                            prompt()
                            assertNotEquals(agents.active.single().client, agents.pending?.client)
                            onNodeWithTag("agent-deny").performClick()
                            separate.denied()
                            val restricted = second.call(search, request)
                            prompt()
                            onNodeWithTag("agent-source-local").performScrollTo().performClick()
                            onNodeWithTag("agent-advanced").performScrollTo().performClick()
                            onNodeWithTag("agent-allow-open").performScrollTo().performClick()
                            onNodeWithTag("agent-minutes-0").performScrollTo().performClick()
                            onNodeWithTag("agent-minutes-1").performScrollTo().performClick()
                            onNodeWithTag("agent-titles-only").assertIsSelected()
                            onNodeWithTag("agent-approve").performClick()
                            val titles = restricted.data()
                            assertEquals(setOf("items"), titles.keys)
                            assertTrue(titles.getValue("items").jsonArray.all { it.jsonObject.keys == setOf("title") })
                            assertEquals(titles, second.call(search, request).data())
                            second.call(open, args).denied()
                            assertEquals(2, agents.active.size)
                            onNodeWithTag("agent-revoke-all").performScrollTo()
                            onNodeWithTag("agent-config").assertDoesNotExist()
                            onAllNodesWithTag("agent-recent-entry").assertCountEquals(3)
                            onRoot().capturePageDesign("agent-multiple-grants")
                            onNodeWithTag("agent-all-activity").performScrollTo().performClick()
                            onNodeWithTag("agent-audit-dialog").assertIsDisplayed()
                            onNodeWithTag("audit-close").performClick()
                            onNodeWithTag("agent-revoke-all").performClick()
                            assertTrue(agents.active.isEmpty())
                            client.call(open, args).denied()
                            val another = second.call(search)
                            approveSearch()
                            val prior = another.data().getValue("items").jsonArray.single().jsonObject
                            val priorArgs = buildJsonObject { put("handle", prior.getValue("handle")) }
                            onNodeWithTag("agent-pause").performScrollTo().performClick()
                            assertEquals(1, agents.paused.size)
                            assertTrue(agents.active.isEmpty())
                            second.call(search).denied()
                            second.call(open, priorArgs).denied()
                            second.call(review, request).denied()
                            second.call(names).denied()
                            assertNull(agents.pending)
                            val independent = client.call(search)
                            approveSearch()
                            assertEquals(1, independent.data().getValue("items").jsonArray.size)
                            onNodeWithTag("agent-resume").performScrollTo().performClick()
                            assertTrue(agents.paused.isEmpty())
                            second.call(open, priorArgs).denied()
                            val retry = second.call(search)
                            prompt()
                            onNodeWithTag("agent-deny").performClick()
                            retry.denied()
                        }
                        assertEquals(1, client.call(search).data().getValue("items").jsonArray.size)
                        assertEquals(126, agents.active.single().remaining)
                        onNodeWithTag("agent-flow-ENVIRONMENT").performScrollTo().performClick()
                        onNodeWithTag("env-add").performScrollTo().performClick()
                        onNodeWithTag("env-name").performTextReplacement("Demo")
                        onNodeWithTag("env-keys").performTextReplacement("API_URL=private")
                        onNodeWithTag("env-save").assertIsNotEnabled()
                        onNodeWithTag("env-keys").performTextReplacement("API_URL")
                        onNodeWithTag("env-save").performScrollTo().performClick()
                        waitUntil(timeoutMillis = 10_000) { agents.environments().size == 1 }
                        onNodeWithTag("env-edit").performScrollTo().performClick()
                        onNodeWithTag("env-keys").performTextReplacement("API_URL\nAPP_ID")
                        onNodeWithTag("env-save").performScrollTo().performClick()
                        waitUntil(timeoutMillis = 10_000) { agents.environments().singleOrNull()?.keys?.size == 2 }
                        onNodeWithTag("agent-flow-ASSISTANT").performScrollTo().performClick()
                        val share = client.call(names)
                        prompt()
                        onNodeWithTag("agent-approve").assertIsNotEnabled()
                        onNode(hasText("Demo") and hasClickAction()).performClick()
                        onNodeWithTag("agent-approve").performClick()
                        assertEquals(Json.parseToJsonElement("""{"environment":"Demo","keys":["API_URL","APP_ID"]}"""), share.data())
                        val compare = "monica_check_environment"
                        val keys = buildJsonObject {
                            put("reason", "Check the project template")
                            putJsonArray("requiredKeys") { add("API_URL"); add("MISSING") }
                        }
                        client.call(compare, JsonObject(keys + ("value" to JsonPrimitive("private")))).denied()
                        client.call(compare, JsonObject(keys + ("requiredKeys" to JsonArray(listOf(JsonPrimitive("KEY=value")))))).denied()
                        assertNull(agents.pending)
                        val check = client.call(compare, keys)
                        prompt()
                        onNodeWithTag("agent-required-keys").assertTextEquals("API_URL, MISSING")
                        onNode(hasText("Demo") and hasClickAction()).performClick()
                        onNodeWithTag("agent-approve").performClick()
                        assertEquals(Json.parseToJsonElement("""{"listed":["API_URL"],"missing":["MISSING"]}"""), check.data())
                        val repeat = client.call(names)
                        prompt()
                        onNodeWithTag("agent-deny").performClick()
                        repeat.denied()
                        onNodeWithTag("agent-switch").performScrollTo()
                        onRoot().capturePageDesign("agent-center")
                        onNodeWithTag("agent-revoke").performScrollTo().performClick()
                        client.call(open, args).denied()
                        val renewed = client.call(search)
                        approveSearch()
                        val fresh = renewed.data().getValue("items").jsonArray.single().jsonObject
                        client.call(open, args).denied()
                        assertEquals(JsonPrimitive("opened"), client.call(open, buildJsonObject { put("handle", fresh.getValue("handle")) }).data()["status"])
                        val pending = client.call(names)
                        prompt()
                        val stale = assertNotNull(agents.pending)
                        runOnIdle { state.lock() }
                        pending.denied()
                        assertFalse(stale.answer.complete(DesktopAgentConnections.Decision.Login(stale.sources.first(), 5, null)))
                        assertTrue(agents.active.isEmpty() && agents.recent.isEmpty() && !agents.file.exists())
                        runOnIdle { state.unlock("fixture-master") }
                        waitUntil(timeoutMillis = 20_000) { state.isUnlocked && agents.environments().size == 1 }
                        runOnIdle { agents.restore() }
                        val again = client.call(search)
                        approveSearch()
                        assertEquals(1, again.data()["items"]!!.jsonArray.size)
                        // Restrict an already approved client without changing the vault selection.
                        runOnIdle { bridge.enable(bridge.choices().first(), false) }
                        onNodeWithTag("agent-rules").performScrollTo().performClick()
                        onNodeWithText("Team/Login").performClick()
                        onNodeWithText("Other/Login").performClick()
                        onNodeWithTag("agent-deny-list").performClick()
                        onNodeWithTag("agent-rule-search").performTextReplacement("Other")
                        onNodeWithText("Other/Login").performClick()
                        onNodeWithTag("agent-rule-clear").performClick()
                        onNodeWithText("Eligible logins: 1").assertExists()
                        onNodeWithTag("agent-rule-editor").capturePageDesign("agent-read-scope")
                        onNodeWithTag("agent-rule-save").performClick()
                        waitUntil(timeoutMillis = 10_000) { state.agentReadPolicy.deny.size == 1 && !bridge.updatingRules }
                        assertTrue(agents.active.isEmpty())
                        assertNull(bridge.grant)
                        assertTrue(state.agentReadPolicy.allowOnly)
                        val narrowed = client.call(search)
                        prompt()
                        onNodeWithTag("agent-source-local").performScrollTo().performClick()
                        onNodeWithTag("agent-approve").performClick()
                        assertEquals(JsonPrimitive("Team/Login"), narrowed.data().getValue("items").jsonArray.single().jsonObject["title"])
                        val scopedReport = client.call(report, reason)
                        prompt()
                        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("agent-metric-TOTAL").fetchSemanticsNodes().isNotEmpty() }
                        onNodeWithTag("agent-approve").performClick()
                        assertEquals(JsonPrimitive(1), scopedReport.data()["total"])
                        val deniedReport = client.call(report, reason)
                        prompt()
                        onNodeWithTag("agent-deny").performClick()
                        deniedReport.denied()
                        val privateReview = client.call(review, request)
                        prompt()
                        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("agent-match-0").fetchSemanticsNodes().isNotEmpty() }
                        onNodeWithTag("agent-match-1").assertDoesNotExist()
                        onNodeWithTag("agent-match-0").assertTextContains("Team/Login")
                            .assertTextContains("f•••e", substring = true).assertTextContains("login.example.org", substring = true).performClick()
                        onNodeWithTag("agent-prompt").capturePageDesign("agent-private-review")
                        onNodeWithTag("agent-approve").performClick()
                        val response = privateReview.result()
                        assertFalse("Team/Login" in response.toString() || "handle" in response.toString())
                        assertEquals(Json.parseToJsonElement("""{"status":"opened"}"""), response["structuredContent"])
                        assertEquals("agent-id", state.requestedPasswordDetailId)
                        assertEquals(DesktopAgentConnections.Action.REVIEW, agents.recent.first().action)
                        assertFalse(agents.recent.toString().contains("deployment"))
                        val lockedReview = client.call(review, request)
                        prompt()
                        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("agent-match-0").fetchSemanticsNodes().isNotEmpty() }
                        onNodeWithTag("agent-match-0").performClick()
                        val saved = state.agentReadPolicy
                        runOnIdle { state.lock() }
                        lockedReview.denied()
                        runOnIdle { state.unlock("fixture-master") }
                        waitUntil(timeoutMillis = 20_000) { state.isUnlocked && state.entries.size == 2 }
                        assertEquals(saved, state.agentReadPolicy)
                        runOnIdle { agents.restore() }
                        val priorSearch = client.call(search)
                        approveSearch()
                        val previous = priorSearch.data().getValue("items").jsonArray.single().jsonObject
                        onNodeWithTag("agent-policy").performScrollTo().performClick()
                        onNodeWithTag("agent-wait-120").performScrollTo().performClick()
                        onNodeWithTag("global-NAMES").performScrollTo().performClick()
                        onNodeWithTag("agent-restrict").performScrollTo().performClick()
                        onNodeWithTag("agent-host").performScrollTo().performTextReplacement("*.example.org")
                        onNodeWithTag("agent-host-add").assertIsNotEnabled()
                        onNodeWithTag("agent-host").performScrollTo().performTextReplacement("LOGIN.example.org")
                        onNodeWithTag("agent-host-add").performScrollTo().performClick()
                        onNodeWithTag("agent-host").performScrollTo().performTextReplacement("login.example.org")
                        onNodeWithTag("agent-host-add").assertIsNotEnabled()
                        onNodeWithTag("agent-policy-save").assertIsNotEnabled()
                        onNodeWithTag("agent-host").performTextClearance()
                        onNodeWithTag("site-OPEN").performScrollTo().performClick().assertIsOn()
                        onNodeWithTag("site-SEARCH").performClick().assertIsOff()
                        onNodeWithTag("site-OPEN").assertIsOff().assertIsNotEnabled()
                        onNodeWithTag("site-SEARCH").performClick().assertIsOn()
                        onNodeWithTag("site-OPEN").performClick().assertIsOn()
                        onNodeWithTag("agent-keep").performScrollTo().performClick()
                        onNodeWithTag("agent-policy-dialog").capturePageDesign("agent-site-policy")
                        onNodeWithTag("agent-policy-save").performClick()
                        waitUntil(timeoutMillis = 10_000) { state.agentReadPolicy.keepHistory && !bridge.updatingRules }
                        assertTrue(agents.active.isEmpty())
                        client.call(open, buildJsonObject { put("handle", previous.getValue("handle")) }).denied()
                        client.call(names).denied()
                        client.call(review, request).denied()
                        client.call(report, reason).denied()
                        assertNull(agents.pending)
                        val filtered = client.call(search)
                        prompt()
                        onNodeWithTag("agent-source-local").performScrollTo().performClick()
                        onNodeWithTag("agent-approve").performClick()
                        assertEquals(JsonPrimitive("Team/Login"), filtered.data().getValue("items").jsonArray.single().jsonObject["title"])
                        waitUntil(timeoutMillis = 10_000) { agents.audit.version > 0 || agents.audit.failed }
                        assertFalse(agents.audit.failed)
                        val rules = state.agentReadPolicy
                        assertEquals(JsonPrimitive(120), client.call("monica_access_status").data()["approvalSeconds"])
                        assertEquals(JsonPrimitive(true), client.call("monica_end_task").data()["released"])
                        assertTrue(agents.active.isEmpty())
                        val shortId = agents.recent.first().client
                        runOnIdle { state.lock() }
                        runOnIdle { state.unlock("fixture-master") }
                        waitUntil(timeoutMillis = 20_000) { state.isUnlocked && state.entries.size == 2 }
                        assertEquals(rules, state.agentReadPolicy)
                        assertTrue(agents.recent.isEmpty())
                        runOnIdle { agents.restore() }
                        onNodeWithTag("agent-audit").performScrollTo().performClick()
                        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("audit-NAMES").fetchSemanticsNodes().isNotEmpty() }
                        onNodeWithTag("audit-NAMES").performClick()
                        onNodeWithTag("audit-result-false").performClick()
                        onNodeWithTag("audit-client").performTextReplacement("missing")
                        onNodeWithTag("audit-entry").assertDoesNotExist()
                        onNodeWithTag("audit-client").performTextReplacement(shortId)
                        onNodeWithTag("audit-entry").assertExists()
                        onNodeWithTag("agent-audit-dialog").capturePageDesign("agent-audit")
                        onNodeWithTag("audit-clear").performClick()
                        onNodeWithTag("audit-confirm").performClick()
                        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("audit-NAMES").fetchSemanticsNodes().isEmpty() }
                        assertTrue(runBlocking { agents.audit.history() }.isEmpty())
                        onNodeWithTag("audit-close").performClick()
                        onNodeWithTag("agent-switch").performScrollTo().performClick()
                        assertFalse(prefs.agentRequestsEnabled())
                        assertFalse(agents.file.exists())
                    }
                }
            }
        }
    }

    private fun isolatedSetup(binary: File, root: File) = AgentClientSetup(binary, mapOf(
        "HOME" to root.absolutePath, "USERPROFILE" to root.absolutePath, "CODEX_HOME" to File(root, ".codex").absolutePath,
        "APPDATA" to root.absolutePath, "XDG_CONFIG_HOME" to root.absolutePath,
    ))

    @Test fun setupPreservesOtherServersAndRejectsStaleOrUnrecognizedFiles() = runBlocking {
        MigrationInteractionFixture().use { f ->
            val setup = isolatedSetup(packagedProxyForTest(), f.directory)
            val file = File(f.directory, "mcp-on-demand.json")
            for (client in AgentClient.entries) {
                val empty = setup.inspect(file, client)
                val path = empty.path
                assertTrue(path.toPath().startsWith(f.directory.absoluteFile.toPath()))
                path.parentFile.mkdirs()
                val original = if (client == AgentClient.CODEX) "[mcp_servers.other]\ncommand = \"other\"" else """{"other":{}}"""
                path.writeText(original)
                assertFails { setup.change(file, empty, true) }
                assertEquals(original, path.readText())
                val installed = setup.change(file, setup.inspect(file, client), true)
                assertNotNull(installed.profile)
                assertFalse(installed.repair)
                assertEquals(installed.revision, setup.change(file, installed, true).revision)
                path.writeText(path.readText().replace("monica-desktop-access", "old/monica-desktop-access"))
                val stale = setup.inspect(file, client)
                assertTrue(stale.repair)
                val repaired = setup.change(file, stale, true)
                assertEquals(installed.profile, repaired.profile)
                assertNull(setup.change(file, repaired, false).profile)
                assertTrue("other" in path.readText() && "monica-desktop" !in path.readText())
                path.writeText("invalid [")
                assertFails { setup.inspect(file, client) }
                assertEquals("invalid [", path.readText())
            }
        }
    }

    @Test fun persistentAccessFollowsOnlyTheApprovedConfiguration() {
        MigrationInteractionFixture().use { f ->
            runBlocking {
                f.service.create("fixture-master")
                f.service.upsert(VaultEntry("agent-id", "Team/Login", "fixture-private", "fixture-private", "https://login.example.org"))
                f.service.upsert(VaultEntry("other-id", "Other/Login", "fixture-private", "fixture-private", "https://other.example.org"))
                f.service.lock()
            }
            DesktopWorkspacePreferences(File(f.directory, "preferences")).use { prefs ->
                runDesktopComposeUiTest(width = 780, height = 910) {
                    lateinit var state: VaultAppState
                    lateinit var bridge: DesktopLoginBridge
                    val binary = packagedProxyForTest()
                    setContent {
                        state = f.rememberState()
                        bridge = remember(state) {
                            DesktopLoginBridge(File(f.directory, "sessions"), { state }, {}, prefs, isolatedSetup(binary, f.directory))
                        }
                        LaunchedEffect(state.isInitialized) { if (state.isInitialized) state.unlock("fixture-master") }
                        DisposableEffect(bridge) {
                            state.desktopSessionInvalidation = bridge::close
                            onDispose { state.desktopSessionInvalidation = null; bridge.close() }
                        }
                        MonicaResourceProvider(VaultLanguage.CHINESE) {
                            MonicaTheme(VaultThemeMode.LIGHT) {
                                if (state.isUnlocked) {
                                    Column(
                                        Modifier.widthIn(max = DesktopExpressive.maxDetailWidth)
                                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                            .verticalScroll(rememberScrollState())
                                            .padding(horizontal = 24.dp, vertical = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                    ) { AgentWorkflows(bridge, binary) }
                                    AgentRequestHost(bridge)
                                }
                            }
                        }
                    }
                    waitUntil(timeoutMillis = 20_000) { state.isUnlocked && state.entries.size == 2 }
                    val agents = bridge.agents
                    assertFalse(agents.file.exists())
                    onNodeWithTag("agent-switch").performClick()
                    fun awaitTag(tag: String) = waitUntil(timeoutMillis = 15_000) {
                        onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
                    }
                    awaitTag("agent-connect")
                    onNodeWithTag("agent-connect").performScrollTo().performClick()
                    awaitTag("agent-test")
                    onNodeWithTag("agent-test").performScrollTo().performClick()
                    awaitTag("agent-test-ok")
                    onRoot().capturePageDesign("agent-setup-zh")
                    assertNull(agents.pending)
                    val codex = File(f.directory, ".codex/config.toml")
                    val profile = UUID.fromString(codex.readText().substringAfter("MONICA_MCP_PROFILE").substringAfter('"').substringBefore('"'))
                    assertFalse(agents.received(profileFingerprint(profile)))
                    val search = "monica_search_login_titles"
                    val multi = buildJsonObject { put("query", "LOGIN team"); put("allWords", true) }
                    fun CompletableFuture<JsonObject>.data(): JsonObject {
                        waitUntil(timeoutMillis = 12_000) { isDone }
                        assertFalse("fixture-private" in get().toString())
                        return get().getValue("structuredContent").jsonObject
                    }
                    fun Client.access() = call("monica_access_status").data().getValue("access").jsonPrimitive.content
                    fun relock() {
                        runOnIdle { state.lock() }
                        assertTrue(agents.pairings.entries.isEmpty() && !agents.file.exists())
                        runOnIdle { state.unlock("fixture-master") }
                        waitUntil(timeoutMillis = 20_000) { state.isUnlocked && state.entries.size == 2 }
                        runOnIdle { agents.restore() }
                    }
                    val handle = Client(binary, agents.file, profile).use { client ->
                        assertEquals("approval_required", client.access())
                        assertTrue(agents.received(profileFingerprint(profile)))
                        val initial = client.call(search, multi)
                        waitUntil(timeoutMillis = 10_000) { agents.pending != null }
                        onNodeWithTag("agent-source-local").performScrollTo().performClick()
                        onNodeWithTag("agent-advanced").performScrollTo().performClick()
                        onNodeWithTag("agent-minutes--1").performScrollTo().performClick()
                        onNodeWithTag("agent-allow-open").performScrollTo().performClick()
                        onNodeWithTag("agent-limit").performScrollTo().performClick()
                        onNodeWithTag("agent-prefix").performScrollTo().performTextReplacement("Team/")
                        onNodeWithTag("agent-query").assertIsDisplayed()
                        onNodeWithTag("agent-approve").assertTextContains("直到手动撤销", substring = true)
                        onNodeWithText("本机 MCP 请求 · Codex", substring = true).assertExists()
                        onNodeWithTag("agent-prompt").capturePageDesign("agent-persistent-request")
                        onNodeWithTag("agent-approve").performClick()
                        val item = initial.data().getValue("items").jsonArray.single().jsonObject
                        assertEquals(JsonPrimitive("Team/Login"), item["title"])
                        assertEquals("until_revoked", client.access())
                        val auditRequest = client.call("monica_review_vault", buildJsonObject { put("reason", "Check vault health") })
                        awaitTag("agent-metric-TOTAL")
                        onNodeWithTag("agent-prompt").capturePageDesign("agent-report-zh")
                        onNodeWithTag("agent-deny").performClick()
                        assertEquals(JsonPrimitive("approval_denied"), auditRequest.data().getValue("error").jsonObject["code"])
                        assertEquals("until_revoked", client.access())
                        assertEquals(JsonPrimitive(false), client.call("monica_end_task").data()["released"])
                        onNodeWithTag("agent-pair").performScrollTo().capturePageDesign("agent-persistent-access")
                        val pair = onNodeWithTag("agent-pair").getUnclippedBoundsInRoot()
                        val policy = onNodeWithTag("agent-rules").getUnclippedBoundsInRoot()
                        assertTrue(pair.bottom <= policy.top)
                        onNodeWithTag("agent-config").assertDoesNotExist()
                        onRoot().capturePageDesign("agent-overview-zh")
                        onNodeWithTag("agent-setup-toggle").performClick()
                        onNodeWithTag("agent-config").assertIsDisplayed()
                        onNodeWithTag("agent-setup-toggle").performClick()
                        onNodeWithTag("agent-config").assertDoesNotExist()
                        buildJsonObject { put("handle", item.getValue("handle")) }
                    }
                    Client(binary, agents.file, UUID.randomUUID()).use { other ->
                        assertEquals("approval_required", other.access())
                        val separate = other.call(search)
                        waitUntil(timeoutMillis = 10_000) { agents.pending != null }
                        onNodeWithTag("agent-deny").performClick()
                        assertEquals(JsonPrimitive("approval_denied"), separate.data().getValue("error").jsonObject["code"])
                    }
                    relock()
                    Client(binary, agents.file, profile).use { client ->
                        assertEquals("until_revoked", client.access())
                        assertEquals(JsonPrimitive("desktop_approval_required"),
                            client.call("monica_open_login", handle).data().getValue("error").jsonObject["code"])
                        repeat(129) {
                            val row = client.call(search).data().getValue("items").jsonArray.single().jsonObject
                            assertEquals(JsonPrimitive("Team/Login"), row["title"])
                        }
                        onNodeWithTag("agent-pair-toggle").performScrollTo().performClick()
                        waitUntil(timeoutMillis = 10_000) { agents.pairings.entries.singleOrNull()?.paused == true }
                        onNodeWithTag("agent-pair").performScrollTo().capturePageDesign("agent-paused")
                    }
                    relock()
                    Client(binary, agents.file, profile).use { client ->
                        assertEquals("paused", client.access())
                        assertEquals(JsonPrimitive("desktop_paused"), client.call(search).data().getValue("error").jsonObject["code"])
                        assertNull(agents.pending)
                        onNodeWithTag("agent-pair-toggle").performScrollTo().performClick()
                        waitUntil(timeoutMillis = 10_000) { agents.pairings.entries.singleOrNull()?.paused == false }
                        assertEquals(1, client.call(search).data().getValue("items").jsonArray.size)
                        onNodeWithTag("agent-pair-revoke").performScrollTo().performClick()
                        waitUntil(timeoutMillis = 10_000) { agents.pairings.entries.isEmpty() }
                        relock()
                        assertEquals("approval_required", client.access())
                        val fresh = client.call(search)
                        waitUntil(timeoutMillis = 10_000) { agents.pending != null }
                        onNodeWithTag("agent-deny").performClick()
                        assertEquals(JsonPrimitive(false), fresh.data()["ok"])
                        val renewed = client.call(search)
                        waitUntil(timeoutMillis = 10_000) { agents.pending != null }
                        onNodeWithTag("agent-source-local").performScrollTo().performClick()
                        onNodeWithTag("agent-advanced").performScrollTo().performClick()
                        onNodeWithTag("agent-minutes--1").performScrollTo().performClick()
                        onNodeWithTag("agent-approve").performClick()
                        assertTrue(renewed.data().getValue("items").jsonArray.all { it.jsonObject.keys == setOf("title") })
                        onNodeWithTag("agent-policy").performScrollTo().performClick()
                        onNodeWithTag("global-OPEN").performScrollTo().performClick()
                        onNodeWithTag("agent-policy-save").performClick()
                        waitUntil(timeoutMillis = 10_000) { state.agentReadPolicy.pairingScope == null && !bridge.updatingRules }
                        relock()
                        assertEquals("approval_required", client.access())
                        awaitTag("agent-disconnect")
                        onNodeWithTag("agent-disconnect").performScrollTo().performClick()
                        onNodeWithTag("agent-confirm-disconnect").performClick()
                        awaitTag("agent-connect")
                        assertFalse("monica-desktop" in codex.readText())
                    }
                }
            }
        }
    }

    @Test fun onlyNewOnDemandConfigurationsCarryTheProfile() {
        val id = UUID.randomUUID()
        val program = File("monica").absoluteFile
        McpClientFormat.entries.forEach { format ->
            assertFalse("MONICA_MCP_PROFILE" in format.render("monica", program, listOf("mcp")))
            val config = format.render("monica", program, listOf("mcp"), id)
            if (format == McpClientFormat.CODEX) {
                assertTrue(config.endsWith("""env = { MONICA_MCP_PROFILE = "$id" }"""))
            } else {
                val server = Json.parseToJsonElement(config).jsonObject.values.single().jsonObject.getValue("monica").jsonObject
                assertEquals(JsonPrimitive(id.toString()), server.getValue("env").jsonObject["MONICA_MCP_PROFILE"])
            }
        }
    }

    private class Client(binary: File, file: File, profile: UUID? = null) : AutoCloseable {
        private val process = ProcessBuilder(binary.path, "desktop", "--client", file.path, "mcp").apply {
            if (profile == null) environment().remove("MONICA_MCP_PROFILE")
            else environment()["MONICA_MCP_PROFILE"] = profile.toString()
        }.start()
        private val writer = process.outputStream.bufferedWriter()
        private val reader = process.inputStream.bufferedReader()
        private var id = 2
        private fun send(line: String) { writer.write(line); writer.newLine(); writer.flush() }
        private fun read() = Json.parseToJsonElement(checkNotNull(reader.readLine())).jsonObject.getValue("result").jsonObject
        init {
            try {
                CompletableFuture.runAsync {
                    send("""{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25","capabilities":{},"clientInfo":{"name":"test","version":"1"}}}""")
                    read()
                    send("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")
                    send("""{"jsonrpc":"2.0","id":2,"method":"tools/list","params":{}}""")
                    assertEquals(setOf("monica_environment_keys", "monica_search_login_titles", "monica_open_login", "monica_request_login_review",
                        "monica_access_status", "monica_end_task", "monica_check_environment", "monica_review_vault", "monica_suggest_organization"),
                        read()["tools"]!!.jsonArray.map { it.jsonObject.getValue("name").jsonPrimitive.content }.toSet())
                }.get(10, TimeUnit.SECONDS)
            } catch (e: Exception) { close(); throw e }
        }
        fun call(tool: String, args: JsonObject = buildJsonObject {}) = CompletableFuture.supplyAsync {
            send("""{"jsonrpc":"2.0","id":${++id},"method":"tools/call","params":{"name":"$tool","arguments":$args}}""")
            read()
        }
        override fun close() {
            runCatching { writer.close() }
            if (!process.waitFor(2, TimeUnit.SECONDS)) process.destroyForcibly()
        }
    }
}
