package com.monicapass.kmp.platform

import com.monicapass.kmp.domain.AgentLocation
import com.monicapass.kmp.domain.AgentLocation.Kind
import com.monicapass.kmp.domain.AgentReadPolicy
import com.monicapass.kmp.presentation.ProviderWorkspaceState.DesktopLoginRow
import com.monicapass.kmp.providers.LoginFolder
import kotlinx.coroutines.runBlocking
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
