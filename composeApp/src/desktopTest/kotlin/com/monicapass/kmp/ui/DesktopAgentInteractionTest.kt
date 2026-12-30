package com.monicapass.kmp.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultNoteData
import com.monicapass.kmp.platform.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.presentation.VaultLanguage
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.settings.AgentCenter
import com.monicapass.kmp.ui.settings.AgentRuleSettings
import com.monicapass.kmp.ui.settings.AgentRequestHost
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import org.junit.Test
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class DesktopAgentInteractionTest {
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
                        MonicaTheme(VaultThemeMode.LIGHT) { if (state.isUnlocked) AgentRuleSettings(bridge) }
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
        assertNull(AgentEnvironment.parse("1_invalid"))
        assertNull(AgentEnvironment.parse("X\n" + "A".repeat(65)))
    }

    @Test fun stableClientNeedsApprovalAgainAfterRevocationAndUnlock() {
        MigrationInteractionFixture().use { f ->
            runBlocking {
                f.service.create("fixture-master")
                f.service.upsert(VaultEntry("agent-id", "Team/Login", "fixture-private", "fixture-private", "https://login.example.org"))
                f.service.upsert(VaultEntry("other-id", "Other/Login", "fixture-private", "fixture-private", "https://other.example.org"))
                f.service.lock()
            }
            DesktopWorkspacePreferences(File(f.directory, "preferences")).use { prefs ->
                runDesktopComposeUiTest(width = 1000, height = 950) {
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
                                    Column(Modifier.verticalScroll(rememberScrollState())) { AgentCenter(bridge, binary) }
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
                            onNodeWithTag("agent-source-local").performClick()
                            onNodeWithTag("agent-titles-only").assertIsSelected()
                            onNodeWithTag("agent-allow-open").performClick()
                            onNodeWithTag("agent-limit").performClick()
                            onNodeWithTag("agent-prefix").performTextReplacement("Team/")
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
                        assertTrue(prefs.agentRequestsEnabled())
                        assertTrue(agents.file.isFile)
                        client.call(review, buildJsonObject { put("query", "Login") }).denied()
                        client.call(review, buildJsonObject { put("query", " "); put("reason", "Review") }).denied()
                        client.call(review, buildJsonObject { put("query", "Login"); put("reason", "a\nb") }).denied()
                        client.call(search, buildJsonObject { put("reason", "x".repeat(161)) }).denied()
                        assertNull(agents.pending)
                        val once = client.call(search, request)
                        prompt()
                        onNodeWithTag("agent-query").assertTextContains("Login", substring = true)
                        onNodeWithTag("agent-reason").assertTextEquals("Review the team account before deployment")
                        onNodeWithTag("agent-source-local").performClick()
                        onNodeWithTag("agent-minutes-0").performClick()
                        onNodeWithTag("agent-approve").performClick()
                        val page = once.data()
                        assertEquals(setOf("items"), page.keys)
                        assertEquals(2, page.getValue("items").jsonArray.size)
                        assertTrue(page.getValue("items").jsonArray.all { it.jsonObject.keys == setOf("title") })
                        assertTrue(agents.active.isEmpty())
                        assertEquals(DesktopAgentConnections.Action.ONCE, agents.recent[1].action)
                        val cancelled = client.call(review, request)
                        prompt()
                        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("agent-match-1").fetchSemanticsNodes().isNotEmpty() }
                        onNodeWithTag("agent-approve").assertIsNotEnabled()
                        onNodeWithTag("agent-match-0").performClick()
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
                            onNodeWithTag("agent-source-local").performClick()
                            onNodeWithTag("agent-allow-open").performClick()
                            onNodeWithTag("agent-minutes-0").performClick()
                            onNodeWithTag("agent-minutes-1").performClick()
                            onNodeWithTag("agent-titles-only").assertIsSelected()
                            onNodeWithTag("agent-approve").performClick()
                            val titles = restricted.data()
                            assertEquals(setOf("items"), titles.keys)
                            assertTrue(titles.getValue("items").jsonArray.all { it.jsonObject.keys == setOf("title") })
                            assertEquals(titles, second.call(search, request).data())
                            second.call(open, args).denied()
                            assertEquals(2, agents.active.size)
                            onNodeWithTag("agent-revoke-all").performScrollTo()
                            onRoot().capturePageDesign("agent-multiple-grants")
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
                        val share = client.call(names)
                        prompt()
                        onNodeWithTag("agent-approve").assertIsNotEnabled()
                        onNode(hasText("Demo") and hasClickAction()).performClick()
                        onNodeWithTag("agent-approve").performClick()
                        assertEquals(Json.parseToJsonElement("""{"environment":"Demo","keys":["API_URL","APP_ID"]}"""), share.data())
                        val repeat = client.call(names)
                        prompt()
                        onNodeWithTag("agent-deny").performClick()
                        repeat.denied()
                        onNodeWithTag("agent-switch").performScrollTo()
                        onRoot().capturePageDesign("agent-center")
                        onNodeWithTag("agent-revoke").performClick()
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
                        onNodeWithTag("agent-source-local").performClick()
                        onNodeWithTag("agent-approve").performClick()
                        assertEquals(JsonPrimitive("Team/Login"), narrowed.data().getValue("items").jsonArray.single().jsonObject["title"])
                        val privateReview = client.call(review, request)
                        prompt()
                        waitUntil(timeoutMillis = 10_000) { onAllNodesWithTag("agent-match-0").fetchSemanticsNodes().isNotEmpty() }
                        onNodeWithTag("agent-match-1").assertDoesNotExist()
                        onNodeWithTag("agent-match-0").assertTextContains("Team/Login").performClick()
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
                        onNodeWithTag("global-NAMES").performClick()
                        onNodeWithTag("agent-restrict").performClick()
                        onNodeWithTag("agent-host").performTextReplacement("*.example.org")
                        onNodeWithTag("agent-host-add").assertIsNotEnabled()
                        onNodeWithTag("agent-host").performTextReplacement("LOGIN.example.org")
                        onNodeWithTag("agent-host-add").performClick()
                        onNodeWithTag("site-OPEN").performScrollTo().performClick()
                        onNodeWithTag("agent-keep").performScrollTo().performClick()
                        onNodeWithTag("agent-policy-dialog").capturePageDesign("agent-site-policy")
                        onNodeWithTag("agent-policy-save").performClick()
                        waitUntil(timeoutMillis = 10_000) { state.agentReadPolicy.keepHistory && !bridge.updatingRules }
                        assertTrue(agents.active.isEmpty())
                        client.call(open, buildJsonObject { put("handle", previous.getValue("handle")) }).denied()
                        client.call(names).denied()
                        client.call(review, request).denied()
                        assertNull(agents.pending)
                        val filtered = client.call(search)
                        prompt()
                        onNodeWithTag("agent-source-local").performClick()
                        onNodeWithTag("agent-approve").performClick()
                        assertEquals(JsonPrimitive("Team/Login"), filtered.data().getValue("items").jsonArray.single().jsonObject["title"])
                        waitUntil(timeoutMillis = 10_000) { agents.audit.version > 0 || agents.audit.failed }
                        assertFalse(agents.audit.failed)
                        val rules = state.agentReadPolicy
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

    private class Client(binary: File, file: File) : AutoCloseable {
        private val process = ProcessBuilder(binary.path, "desktop", "--client", file.path, "mcp").start()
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
                    assertEquals(setOf("monica_environment_keys", "monica_search_login_titles", "monica_open_login", "monica_request_login_review"),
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
