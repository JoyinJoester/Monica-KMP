package com.monicapass.kmp.platform

import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Socket
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlinx.serialization.json.*
import com.sun.jna.Platform
import com.sun.jna.platform.win32.Crypt32Util
import kotlin.test.*

class DesktopLoginChannelTest {
    @Test fun packagedTitleSearchConsumesTheReadOnlyBudget() {
        val dir = Files.createTempDirectory("desktop-read-budget").toFile()
        val source = DesktopLoginLibrary("local", "fixture", { true }, { true },
            { listOf(LoginTitle("1", "Synthetic account"), LoginTitle("2", "Private Synthetic account")) }, { _, _ -> error("No open") }, { _, _, _, _ -> error("No write") })
        try {
            DesktopLoginGrant(dir, source, false, titlePrefix = "Synthetic").use { grant ->
                grant.start()
                val client = ProcessBuilder(packagedProxyForTest().absolutePath, "--json", "desktop",
                    "--client", grant.file.path, "search", "Synthetic").start()
                try {
                    assertTrue(client.waitFor(10, TimeUnit.SECONDS))
                    assertEquals(0, client.exitValue())
                    val result = client.inputStream.bufferedReader().use { Json.parseToJsonElement(it.readText()).jsonObject }
                    val item = result.getValue("data").jsonObject.getValue("items").jsonArray.single().jsonObject
                    assertEquals(setOf("title"), item.keys)
                    assertEquals("Synthetic account", item.getValue("title").jsonPrimitive.content)
                    assertTrue(grant.remainingRequests() in 1..127)
                } finally { if (client.isAlive) client.destroy() }
            }
        } finally { dir.delete() }
    }

    @Test fun prefixIsEnforcedBeforePagingForBothSearchOperations() = kotlinx.coroutines.runBlocking {
        val entries = (1..40).map { "other$it" to "Other/Team/$it" } +
            (1..26).map { "team$it" to "Team/$it" } + ("lower" to "team/27")
        val source = DesktopLoginLibrary("local", "fixture", { true }, { true }, { entries.map { LoginTitle(it.first, it.second) } },
            { id, title -> entries.single { it.first == id && it.second == title }.second }, { _, _, _, _ -> error("No write") })
        val request = source.newSession(false, "Team/") { true }
        for (operation in listOf("search", "catalogSearch")) {
            suspend fun page(offset: Int, query: String = "") = request(buildJsonObject {
                put("op", operation); put("offset", offset); put("query", query)
            })
            val first = page(0)
            val fields = if (operation == "search") setOf("title") else setOf("title", "handle")
            first.getValue("items").jsonArray.forEach { assertEquals(fields, it.jsonObject.keys) }
            assertEquals(25, first.getValue("nextOffset").jsonPrimitive.int)
            assertEquals((1..25).map { "Team/$it" }, first.getValue("items").jsonArray.map { it.jsonObject.getValue("title").jsonPrimitive.content })
            val end = page(25)
            assertFalse("nextOffset" in end)
            assertEquals("Team/26", end.getValue("items").jsonArray.single().jsonObject.getValue("title").jsonPrimitive.content)
            assertTrue(page(0, "Other").getValue("items").jsonArray.isEmpty())
        }
    }

    @Test fun aiCanOpenOnlyAOneUseHandleFromItsScopedSearchWithoutReceivingFields() = kotlinx.coroutines.runBlocking {
        val opened = mutableListOf<String>()
        var title = "Team/Shared account"
        suspend fun rejected(block: suspend () -> Unit) {
            var didReject = false
            try { block() } catch (_: Exception) { didReject = true }
            assertTrue(didReject, "Expected the scoped MCP operation to be rejected")
        }
        val source = DesktopLoginLibrary("local", "fixture", { true }, { true },
            { listOf(LoginTitle("allowed", title), LoginTitle("outside", "Private account")) },
            { id, expected -> check(expected == title); "$id:$title" },
            { id, _, title, _ -> check(title == null); opened += id })

        val request = source.newSession(false, "Team/") { true }
        val page = request(buildJsonObject {
            put("op", "catalogSearch"); put("query", "account"); put("offset", 0)
        })
        val row = page.getValue("items").jsonArray.single().jsonObject
        assertEquals(setOf("title", "handle"), row.keys)
        assertEquals("Team/Shared account", row.getValue("title").jsonPrimitive.content)
        val handle = row.getValue("handle").jsonPrimitive.content
        assertEquals(36, handle.length)

        fun open(value: String) = buildJsonObject { put("op", "catalogOpen"); put("handle", value) }
        val renewed = source.newSession(false, "Team/") { true }
        val management = source.newSession(true, null) { true }
        rejected { renewed(open(handle)) }
        rejected { management(buildJsonObject { put("op", "open"); put("handle", handle) }) }
        rejected { management(open(handle)) }
        val openedResult = request(open(handle))
        assertEquals(setOf("status"), openedResult.keys)
        assertEquals("opened", openedResult.getValue("status").jsonPrimitive.content)
        assertEquals(listOf("allowed"), opened)
        rejected { request(open(handle)) }
        rejected { request(open("unknown")) }

        val staleHandle = request(buildJsonObject {
            put("op", "catalogSearch"); put("query", "account"); put("offset", 0)
        }).getValue("items").jsonArray.single().jsonObject.getValue("handle").jsonPrimitive.content
        title = "Team/Renamed account"
        rejected { request(open(staleHandle)) }
        assertEquals(listOf("allowed"), opened)
    }

    @Test fun unauthenticatedFramesCannotAccessTheSourceAndExpiryRemovesTheGrant() {
        val dir = Files.createTempDirectory("desktop-grant-test").toFile()
        val clock = AtomicLong(10_000)
        val reads = AtomicInteger()
        val source = DesktopLoginLibrary("local","fixture",{true},{true},
            { reads.incrementAndGet(); listOf(LoginTitle("1", "private fixture title")) }, { _,_ -> "" }, { _,_,_,_ -> error("No write") })
        val grant = DesktopLoginGrant(dir,source,false,clock::get)
        try {
            grant.start()
            val bytes=grant.file.readBytes()
            val descriptor=if (Platform.isWindows()) Crypt32Util.cryptUnprotectData(bytes) else bytes
            val port=try { Json.parseToJsonElement(descriptor.decodeToString()).jsonObject.getValue("port").jsonPrimitive.int }
                finally { bytes.fill(0); descriptor.fill(0) }
            Socket("127.0.0.1",port).use { socket ->
                socket.soTimeout=3000
                val output=DataOutputStream(socket.getOutputStream()); val input=DataInputStream(socket.getInputStream())
                output.write(ByteArray(32)); output.flush(); input.readFully(ByteArray(64))
                val req="""{"op":"catalogSearch","query":"","offset":0}""".encodeToByteArray()
                output.writeInt(req.size); output.write(req); output.write(ByteArray(32)); output.flush()
                assertEquals(-1,input.read())
            }
            assertEquals(0,reads.get())
            assertEquals(128, grant.remainingRequests())
            clock.addAndGet(601_000_000_000L)
            repeat(40) { if (grant.file.exists()) Thread.sleep(50) }
            assertFalse(grant.file.exists())
            assertEquals(0, grant.remainingRequests())
        } finally { grant.close(); dir.delete() }
    }
}
