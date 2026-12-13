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
            { listOf("1" to "Synthetic account", "2" to "Private Synthetic account") }, { _, _ -> error("No open") }, { _, _, _, _ -> error("No write") })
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
        val source = DesktopLoginLibrary("local", "fixture", { true }, { true }, { entries },
            { _, _ -> error("No open") }, { _, _, _, _ -> error("No write") })
        for (operation in listOf("search", "catalogSearch")) {
            suspend fun page(offset: Int, query: String = "") = source.request(buildJsonObject {
                put("op", operation); put("offset", offset); put("query", query)
            }, false, "Team/") { true }
            val first = page(0)
            assertEquals(25, first.getValue("nextOffset").jsonPrimitive.int)
            assertEquals((1..25).map { "Team/$it" }, first.getValue("items").jsonArray.map { it.jsonObject.getValue("title").jsonPrimitive.content })
            val end = page(25)
            assertFalse("nextOffset" in end)
            assertEquals("Team/26", end.getValue("items").jsonArray.single().jsonObject.getValue("title").jsonPrimitive.content)
            assertTrue(page(0, "Other").getValue("items").jsonArray.isEmpty())
        }
    }

    @Test fun unauthenticatedFramesCannotAccessTheSourceAndExpiryRemovesTheGrant() {
        val dir = Files.createTempDirectory("desktop-grant-test").toFile()
        val clock = AtomicLong(10_000)
        val reads = AtomicInteger()
        val source = DesktopLoginLibrary("local","fixture",{true},{true},
            { reads.incrementAndGet(); listOf("1" to "private fixture title") }, { _,_ -> "" }, { _,_,_,_ -> error("No write") })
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
