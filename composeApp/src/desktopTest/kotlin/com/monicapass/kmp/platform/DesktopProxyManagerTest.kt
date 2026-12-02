package com.monicapass.kmp.platform

import com.monicapass.kmp.exchange.DesktopExchangeFileGateway
import com.monicapass.kmp.providers.mdbx.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.*
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.file.Files
import javax.swing.JPanel
import kotlin.test.*

internal fun packagedProxyForTest(): File {
    val path = System.getenv("MONICA_DESKTOP_TEST_ACCESS")
    return File(requireNotNull(path)).also { check(it.isAbsolute && it.canExecute()) }
}

class DesktopProxyManagerTest {
    private val password = "Synthetic-Proxy-Fixture!"
    private val token = "synthetic-upstream-proxy-fixture-735198"
    private fun isolatedPort(file: File, port: Int) {
        val config = Json.parseToJsonElement(file.readText()).jsonObject.toMutableMap()
        config["listen"] = JsonPrimitive("127.0.0.1:$port")
        file.writeText(JsonObject(config).toString())
    }

    @Test fun repositoryScopePortCollisionAndLockAreEnforced() = runBlocking {
        val binary = packagedProxyForTest()
        val dir = Files.createTempDirectory("proxy-center-repo-").toFile()
        var unlocked = true
        val center = DesktopProxyManager(binary, dir) { unlocked }
        val t = center.ticket()
        val store = ProxyStore.ISSUES
        try {
            assertFails { center.addIssues(t, "reader", "github", "*", password, token) }
            assertFalse(center.status(t,store).initialized)
            center.addIssues(t, "reader", "github", "fixture/project", password, token)
            val summary = center.status(t,store)
            assertEquals("fixture/project", summary.grants.single().scope)
            assertEquals(listOf("reader"), summary.connections)
            val config = dir.resolve("issues/config.json")
            assertFalse(config.readText().contains(token))
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { reserved ->
                isolatedPort(config, reserved.localPort)
                assertFails { center.start(t,store,"reader",password) }
                assertFalse(center.anyRunning())
            }
            center.issue(t, store, "second", "reader", "fixture/project", password)
            val args = Json.parseToJsonElement(center.preview(t,"second")).jsonObject.getValue("mcpServers")
                .jsonObject.getValue("second").jsonObject.getValue("args").jsonArray.map { it.jsonPrimitive.content }
            assertEquals(listOf("mcp","--client",dir.resolve("issues/clients/second.client.json").absolutePath,"--repository-only"),args)
            center.start(t, store, "second", password)
            assertTrue(center.running(store) && center.status(t,store).running)
            center.stop(t, store)
            withTimeout(8000) { while (center.anyRunning()) delay(50) }
            center.start(t, store, "second", password)
            unlocked = false
            center.invalidate()
            unlocked = true
            assertFails { center.start(t,store,"second",password) }
            val fresh = center.ticket()
            withTimeout(8000) { while (center.status(fresh,store).running) delay(50) }
            center.revoke(fresh,store,"second")
            assertFails { center.preview(fresh,"second") }
            assertEquals(listOf("reader"),center.status(fresh,store).grants.map { it.name })
        } finally { center.invalidate(); dir.deleteRecursively() }
    }

    @Test fun nativeModelCopyScopesTheDistributedKeyAndRefusesOverwritesAndRevocation() = runBlocking {
        val binary = packagedProxyForTest()
        val dir = Files.createTempDirectory("proxy-center-model-").toFile()
        val center = DesktopProxyManager(binary, dir) { true }
        val t = center.ticket()
        val source = dir.resolve("source.mdbx")
        val session = testMdbxGateway(DesktopExchangeFileGateway(JPanel())).session(source.absolutePath)
        try {
            var revision = session.open(password,null,true,false)
            revision = session.write(revision, MdbxChange.Folder(title="Models")).revision
            val folder = session.folders(expected=revision).items.single().id
            val payload = buildJsonObject {
                put("schema","monica.api-token.v1"); put("provider","openai")
                put("api_base","https://synthetic.example.invalid/v1"); put("token",token)
            }
            session.write(revision,MdbxChange.Entry(folder=folder,type="api-token",title="Test model",payload=payload.toString(),
                tokenMetadata=MdbxTokenMetadata(MdbxApiTokenMetadata.empty(),false)))
            // The regular UI lock retires the handle asynchronously. Finish its WAL checkpoint before hashing.
            (session as com.monicapass.kmp.providers.NativeMdbxWorkspaceSession).closeAndWait()
            val original = source.readBytes()
            val entry = center.modelEntries(t,source,password).single()
            assertEquals("Test model",entry.title)
            center.bind(t,"model",entry,"openai",password)
            assertFails { center.modelEntries(t,source,password) }
            assertEquals(listOf("model"),center.status(t,ProxyStore.MODELS).connections)
            val config = dir.resolve("models/config.json")
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { isolatedPort(config,it.localPort) }
            center.issue(t,ProxyStore.MODELS,"assistant","model","",password)
            val grant = center.status(t,ProxyStore.MODELS).grants.single()
            assertEquals(100,grant.limit); assertEquals("model",grant.connection)
            val dest = dir.resolve("assistant.json")
            center.export(t,"assistant",dest)
            val text = dest.readText()
            val client = Json.parseToJsonElement(text).jsonObject
            assertEquals("openai",client["protocol"]?.jsonPrimitive?.content)
            assertTrue(client.getValue("base_url").jsonPrimitive.content.startsWith("http://127.0.0.1:"))
            assertTrue(client.getValue("api_key").jsonPrimitive.content.startsWith("monica-"))
            assertFalse(text.contains(token) || text.contains(password))
            assertFails { center.export(t,"assistant",dest) }
            assertTrue(text == dest.readText())
            center.start(t,ProxyStore.MODELS,"assistant",password)
            assertTrue(center.status(t,ProxyStore.MODELS).running)
            assertEquals("assistant",center.servingGrant(ProxyStore.MODELS))
            center.revoke(t,ProxyStore.MODELS,"assistant")
            withTimeout(8000) { while (center.anyRunning()) delay(50) }
            assertFails { center.export(t,"assistant",dir.resolve("revoked.json")) }
            assertFalse(dir.resolve("revoked.json").exists())
            center.stop(t,ProxyStore.MODELS)
            assertTrue(original.contentEquals(source.readBytes()), "The original closed MDBX changed")
        } finally { center.invalidate(); session.lock(); dir.deleteRecursively() }
    }
}
