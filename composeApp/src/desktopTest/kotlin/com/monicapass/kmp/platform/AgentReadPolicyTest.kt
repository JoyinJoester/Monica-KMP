package com.monicapass.kmp.platform

import com.monicapass.kmp.domain.AgentLocation
import com.monicapass.kmp.domain.AgentLocation.Kind
import com.monicapass.kmp.domain.AgentReadPolicy
import com.monicapass.kmp.domain.AgentOperation.*
import com.monicapass.kmp.presentation.ProviderWorkspaceState.DesktopLoginRow
import com.monicapass.kmp.providers.LoginFolder
import com.monicapass.kmp.providers.keepass.KeePassPasswordRisks
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.*
import kotlin.test.*

class AgentReadPolicyTest {
    private val opened = mutableListOf<String>()
    private val tree = namedFolders(mapOf("root" to "Team", "child" to "Team/Dev", "private" to "Team/Dev/HR"))
    private fun source(key: String, rows: () -> List<DesktopLoginRow>) = DesktopLoginLibrary(
        "local", "Demo", { true }, { true }, { error("Must use scoped metadata") },
        { _, _ -> "same" }, { id, _, _, _ -> opened += "$key:$id" },
        sourceId = key, catalog = { AgentCatalog(tree, rows()) },
    )
    private fun search(offset: Int = 0) = buildJsonObject { put("op", "catalogSearch"); put("query", ""); put("offset", offset) }
    private fun open(item: JsonElement) = buildJsonObject { put("op", "catalogOpen"); put("handle", item.jsonObject.getValue("handle")) }

    @Test fun reportCountsRespectSitesAndKeepPrivateMetadataOffTheWire() {
        val now = 1_800_000_000_000L
        val month = 30L * 86_400_000
        val login = DesktopLoginRow("secret-id", "private-title", "child", listOf("http://example.org"), "private-user", now)
        val rows = listOf(login, login.copy(id = "two", expiresAt = now + month, ungrouped = true),
            login.copy(id = "three", username = "", expiresAt = now + month + 1),
            login.copy(id = "four", websites = listOf("https://blocked.example.org")))
        val catalog = AgentCatalog(tree, rows)
        val policy = AgentReadPolicy(restrictSites = true, sites = mapOf("example.org" to setOf(REPORT)))
        assertFalse(policy.allows(SEARCH))
        val visible = rows.filter { catalog.matches(it, "vault", policy, REPORT) }
        val risks = KeePassPasswordRisks(setOf("secret-id", "four"), setOf("two", "three"))
        val counts = analyzeAgentReport(visible, null, true, now, risks).counts()
        assertEquals(Json.parseToJsonElement("""{"total":3,"weak":1,"reused":2,"expired":1,"expiresWithin30Days":1,"possibleDuplicateAccounts":2,"ungrouped":1,"insecureHttp":3}"""), counts)
        assertEquals("•••", maskedAccount("abc@domain.test"))
        assertEquals("p•••r", maskedAccount("private-user@domain.test"))
        assertNull(maskedAccount(""))
    }

    @Test fun oldPoliciesAndExactHostsRespectOperationBoundaries() {
        val legacy = Json.decodeFromString<AgentReadPolicy>("""{"allowOnly":true,"allow":[{"source":"a"}]}""")
        assertEquals(AgentReadPolicy(true, setOf(AgentLocation("a"))), legacy)
        val catalog = AgentCatalog(tree, emptyList())
        val policy = legacy.copy(restrictSites = true, sites = mapOf("login.example.org" to setOf(SEARCH),
            "xn--bcher-kva.example" to setOf(SEARCH)))
        fun visible(url: String) = catalog.matches(DesktopLoginRow("id", "Demo", null, listOf(url)), "a", policy)
        assertTrue(visible("https://LOGIN.Example.org.:443/path"))
        assertTrue(visible("bücher.example"))
        assertEquals("xn--bcher-kva.example", agentSite("Bücher.example"))
        for (url in listOf("", "*.login.example.org", "sub.login.example.org", "login.example.org.evil",
            "https://user@login.example.org", "https://login.example.org@evil.org", "ftp://login.example.org",
            "https://login.example.org:+1", "https://login.example.org:65536", "https://evil.org/login.example.org")) {
            assertFalse(visible(url), url)
        }
        val empty = legacy.copy(restrictSites = true)
        assertFalse(empty.allows(SEARCH))
        assertFalse(empty.allows(REVIEW))
        assertTrue(empty.allows(NAMES))
        assertFalse(legacy.copy(operations = setOf(OPEN)).allows(OPEN))
    }

    @Test fun sitePermissionsCannotBeCombinedAndAreRecheckedAtOpen() = runBlocking {
        var website = "both.example"
        val a = source("a") { listOf(
            DesktopLoginRow("one", "One", null, listOf("read.example", "open.example")),
            DesktopLoginRow("two", "Two", null, listOf(website)),
            DesktopLoginRow("three", "Three", null, listOf("review.example")),
        ) }
        val policy = AgentReadPolicy(restrictSites = true, sites = mapOf(
            "read.example" to setOf(SEARCH), "open.example" to setOf(OPEN),
            "both.example" to setOf(SEARCH, OPEN), "review.example" to setOf(REVIEW)))
        fun session(rules: AgentReadPolicy, review: Boolean = false) =
            DesktopLoginLibrary.scoped(listOf(a), rules, review) { true }.newSession(false, null) { true }
        val call = session(policy)
        val items = call(search()).getValue("items").jsonArray
        assertEquals(2, items.size)
        assertEquals(setOf("title"), items.first().jsonObject.keys)
        val stale = open(items.last())
        website = "read.example"
        assertFails { call(stale) }
        val restricted = session(policy.copy(operations = setOf(SEARCH)))
        val protocol = restricted(buildJsonObject { put("op", "catalog") }).getValue("protocol").jsonObject
        assertFalse(JsonPrimitive("catalogOpen") in protocol.getValue("operations").jsonArray)
        val reviewOnly = policy.copy(operations = setOf(REVIEW))
        assertFails { session(reviewOnly)(search()) }
        val review = session(reviewOnly, true)
        review(open(review(search()).getValue("items").jsonArray.single()))
        assertEquals(listOf("a:three"), opened)
    }

    @Test fun revokingWhileTheCatalogLoadsDiscardsThePage() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        var active = true
        val source = DesktopLoginLibrary("local", "Demo", { true }, { true }, { emptyList() },
            { _, _ -> error("Revoked") }, { _, _, _, _ -> error("Revoked") }, catalog = {
                started.complete(Unit)
                resume.await()
                AgentCatalog(tree, listOf(DesktopLoginRow("id", "Demo", null)))
            })
        val call = DesktopLoginLibrary.scoped(listOf(source), AgentReadPolicy()) { active }
            .newSession(false, null) { true }
        withTimeout(5_000) {
            val response = async { runCatching { call(search()) } }
            started.await()
            active = false
            resume.complete(Unit)
            assertTrue(response.await().isFailure)
        }
    }

    @Test fun historyRetriesWithoutOverwritingUnreadableDataAndBoundsSameSecondEvents() = runBlocking(DesktopCliUiDispatcher) {
        val store = object : SecureSecretStore {
            var payload: ByteArray? = "unreadable".encodeToByteArray()
            override suspend fun put(alias: String, secret: ByteArray) { payload = secret.copyOf() }
            override suspend fun get(alias: String) = payload?.copyOf()
            override suspend fun contains(alias: String) = payload != null
            override suspend fun delete(alias: String) { payload = null }
        }
        val audit = AgentAudit(File("."), store)
        fun event() = DesktopAgentConnections.Event("2026-12-30T10:00:00", "abcd1234", DesktopAgentConnections.Action.SEARCH, true)
        val first = event()
        audit.append(first)
        withTimeout(5_000) { while (!audit.failed) delay(10) }
        assertEquals("unreadable", store.payload?.decodeToString())
        store.payload = null
        val second = event()
        audit.append(second)
        assertEquals(listOf(second, first), audit.history())
        assertFalse(audit.failed)
        val expected = List(258) { event() }
        expected.forEach(audit::append)
        assertEquals(expected.takeLast(256).reversed(), audit.history())
        audit.clear()
        assertTrue(audit.history().isEmpty())
    }

    @Test fun denialWinsAcrossNestedFoldersAndExactItems() {
        val policy = AgentReadPolicy(true, setOf(AgentLocation("a", Kind.FOLDER, "root"), AgentLocation("a", Kind.ITEM, "exact")),
            setOf(AgentLocation("a", Kind.FOLDER, "private"), AgentLocation("a", Kind.ITEM, "blocked")))
        val catalog = AgentCatalog(tree, emptyList())
        fun matches(id: String, folder: String?) = catalog.matches(DesktopLoginRow(id, "Login", folder), "a", policy)
        assertTrue(matches("normal", "child"))
        assertTrue(matches("exact", null))
        assertFalse(matches("exact", "private"))
        assertFalse(matches("blocked", "child"))
        assertFalse(matches("normal", null))
        assertFalse(matches("exact", "missing"))
        assertFalse(AgentReadPolicy(true).permitsSource("a"))
        assertFalse(policy.copy(deny = setOf(AgentLocation("a"))).permitsSource("a"))
        assertNull(AgentCatalog(listOf(LoginFolder("x", "X", "x")), emptyList()).path("x"))
    }

    @Test fun combinedPagesOmitBlockedRowsAndRouteIdenticalIdsToTheRightVault() = runBlocking {
        val a = source("a") { List(50) { DesktopLoginRow("$it", "Team/$it", if (it < 25) "private" else "child") } }
        val b = source("b") { listOf(DesktopLoginRow("25", "Team/25", null), DesktopLoginRow("26", "Team/26", null)) }
        val policy = AgentReadPolicy(true, setOf(AgentLocation("a"), AgentLocation("b", Kind.ITEM, "25")),
            setOf(AgentLocation("a", Kind.FOLDER, "private")))
        val call = DesktopLoginLibrary.scoped(listOf(a, b), policy) { true }.newSession(false, "Team/") { true }
        val first = call(search())
        val items = first.getValue("items").jsonArray
        assertEquals(25, items.size)
        assertEquals(JsonPrimitive("Team/25"), items.first().jsonObject["title"])
        val last = call(search(first.getValue("nextOffset").jsonPrimitive.int))
        assertNull(last["nextOffset"])
        val other = last.getValue("items").jsonArray.single()
        assertEquals(items.first().jsonObject["title"], other.jsonObject["title"])
        assertEquals(setOf("handle", "title"), other.jsonObject.keys)
        call(open(other))
        call(open(items.first()))
        assertEquals(listOf("b:25", "a:25"), opened)
    }

    @Test fun movingIntoBlockedFolderInvalidatesAnOldResultEvenWithUnchangedTitleAndRevision() = runBlocking {
        var folder = "child"
        val a = source("a") { listOf(DesktopLoginRow("id", "Demo", folder)) }
        val policy = AgentReadPolicy(deny = setOf(AgentLocation("a", Kind.FOLDER, "private")))
        val call = DesktopLoginLibrary.scoped(listOf(a), policy) { true }.newSession(false, null) { true }
        val result = call(search()).getValue("items").jsonArray.single()
        folder = "private"
        assertFails { call(open(result)) }
        assertTrue(call(search()).getValue("items").jsonArray.isEmpty())
        assertTrue(opened.isEmpty())
    }
}
