package com.monicapass.kmp.browser

import com.monicapass.kmp.platform.SecureSecretStore
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.MigrationInteractionFixture
import java.awt.EventQueue
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.io.*
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.*
import kotlin.test.*

class BrowserNativeTransportTest {
    @Test fun nativeTrayHostHandlesOnlyKeepaliveAndCancellation() {
        val id = "abcdefghijklmnop"
        val frames = ByteArrayOutputStream()
        fun frame(value: String) = BrowserNativeFrames.write(frames, value.encodeToByteArray())
        frame("""{"type":"ping"}""")
        frame("""{"type":"request","context":{},"request":{"version":2,"id":"$id","operation":"fill_login","options":{}}}""")
        val output = ByteArrayOutputStream()
        assertEquals(0, runLockedBrowserHost(frames.toByteArray().inputStream(), output) { true })
        val replies = output.toByteArray().inputStream()
        fun reply() = BrowserNativeProtocol.objectFrom(assertNotNull(BrowserNativeFrames.read(replies)))
        assertEquals("ready", BrowserNativeProtocol.string(reply(), "type"))
        assertEquals("pong", BrowserNativeProtocol.string(reply(), "type"))
        assertEquals(browserResult(id), reply())
        assertNull(BrowserNativeFrames.read(replies))
    }

    private class Secrets : SecureSecretStore {
        @Volatile var value: ByteArray? = null
        override suspend fun put(alias: String, secret: ByteArray) { value = secret.copyOf() }
        override suspend fun get(alias: String) = value?.copyOf()
        override suspend fun contains(alias: String) = value != null
        override suspend fun delete(alias: String) { value = null }
    }
    @Test fun framingIsBoundedAndRejectsTruncationAndInvalidUtf8() {
        val output = ByteArrayOutputStream()
        BrowserNativeFrames.write(output, "{\"x\":1}".encodeToByteArray())
        assertContentEquals("{\"x\":1}".encodeToByteArray(), BrowserNativeFrames.read(ByteArrayInputStream(output.toByteArray())))
        assertNull(BrowserNativeFrames.read(ByteArrayInputStream(byteArrayOf())))
        for (value in listOf(byteArrayOf(0,0,0,0), byteArrayOf(-1,-1,-1,-1), byteArrayOf(0,0,5,0)))
            assertFailsWith<IllegalArgumentException> { BrowserNativeFrames.read(ByteArrayInputStream(value)) }
        assertFailsWith<EOFException> { BrowserNativeFrames.read(ByteArrayInputStream(byteArrayOf(2,0,0,0,1))) }
        assertFails { BrowserNativeProtocol.objectFrom(byteArrayOf(-1)) }
    }
    @Test fun authenticatedSocketForwardsOnlyFramedMessagesAndRevokesDisconnectedPeer() = runBlocking {
        val secrets = Secrets(); val observed = CountDownLatch(1); val closed = CountDownLatch(1)
        BrowserNativeChannel(KmpBrowserExtensionIdentity.allowedOrigins, { peer, message ->
            assertEquals("synthetic", BrowserNativeProtocol.string(message, "type"))
            peer.send(buildJsonObject { put("type", "result") }); observed.countDown()
        }, { closed.countDown() }, secrets).use { channel ->
            channel.start()
            val descriptor = BrowserNativeProtocol.json.decodeFromString<BrowserNativeDescriptor>(secrets.value!!.decodeToString())
            Socket("127.0.0.1", channel.port).use { socket ->
                socket.soTimeout = 4000
                BrowserNativeFrames.write(socket.getOutputStream(), buildJsonObject {
                    put("version", 2); put("origin", KmpBrowserExtensionIdentity.allowedOrigins.single()); put("token", descriptor.token)
                }.toString().encodeToByteArray())
                assertEquals("ready", BrowserNativeProtocol.objectFrom(BrowserNativeFrames.read(socket.getInputStream())!!)["type"]?.jsonPrimitive?.content)
                BrowserNativeFrames.write(socket.getOutputStream(), "{\"type\":\"synthetic\"}".encodeToByteArray())
                assertTrue(observed.await(4, TimeUnit.SECONDS))
                assertEquals("result", BrowserNativeProtocol.objectFrom(BrowserNativeFrames.read(socket.getInputStream())!!)["type"]?.jsonPrimitive?.content)
                channel.disconnectAll()
                assertEquals(-1, socket.getInputStream().read())
                assertTrue(closed.await(4, TimeUnit.SECONDS))
            }
        }
        assertNull(secrets.value)
    }
    @Test fun lockedVaultCancelsANewPasskeyRequestBeforeOpeningTheChooser() = runBlocking {
        org.junit.Assume.assumeFalse(GraphicsEnvironment.isHeadless())
        val secrets = Secrets()
        val window = Frame()
        try {
            MigrationInteractionFixture().use { fixture ->
                val app = VaultAppState(fixture.service, this, System::currentTimeMillis)
                DesktopBrowserCredentials(window, fixture.service, { app }, {}, secrets = secrets).use { browser ->
                    browser.start()
                    withTimeout(5_000) { while (secrets.value == null) delay(10) }
                    val descriptor = BrowserNativeProtocol.json.decodeFromString<BrowserNativeDescriptor>(secrets.value!!.decodeToString())
                    Socket("127.0.0.1", descriptor.port).use { socket ->
                        socket.soTimeout = 5_000
                        fun send(message: String) = BrowserNativeFrames.write(socket.getOutputStream(), message.encodeToByteArray())
                        fun receive() = BrowserNativeProtocol.objectFrom(assertNotNull(BrowserNativeFrames.read(socket.getInputStream())))
                        send(buildJsonObject {
                            put("version", 2)
                            put("origin", KmpBrowserExtensionIdentity.allowedOrigins.single())
                            put("token", descriptor.token)
                        }.toString())
                        assertEquals("ready", receive()["type"]?.jsonPrimitive?.content)
                        send("""{
                            "type":"request",
                            "context":{"tabId":3,"frameId":0,"documentId":"fixture-document",
                                "url":"https://login.example.com/form","origin":"https://login.example.com"},
                            "request":{"version":2,"id":"synthetic-request-001","operation":"passkey_get",
                                "options":{"rpId":"example.com","challenge":"AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8"}}
                        }""")
                        val result = receive()
                        assertEquals("cancelled", result["error"]?.jsonPrimitive?.content)
                        assertFalse(result.getValue("ok").jsonPrimitive.boolean)
                        EventQueue.invokeAndWait { assertTrue(window.ownedWindows.isEmpty()) }
                    }
                }
            }
        } finally {
            EventQueue.invokeAndWait { window.dispose() }
        }
    }

    @Test fun lockedTrayHostExitsCleanlyWhenBrowserClosesItsInput() = runBlocking {
        val secrets = Secrets()
        val origins = KmpBrowserExtensionIdentity.allowedOrigins
        val ready = CountDownLatch(1)
        val input = object : InputStream() {
            override fun read(): Int {
                check(ready.await(4, TimeUnit.SECONDS))
                return -1
            }
        }
        val output = object : ByteArrayOutputStream() {
            override fun flush() = ready.countDown()
        }
        BrowserNativeChannel(origins, { _, _ -> error("Unexpected request") }, {}, secrets).use { channel ->
            channel.start()
            assertEquals(0, BrowserNativeHost(origins, secrets).run(input, output, origins.single()))
            val frame = assertNotNull(BrowserNativeFrames.read(output.toByteArray().inputStream()))
            assertEquals("ready", BrowserNativeProtocol.string(BrowserNativeProtocol.objectFrom(frame), "type"))
        }
    }

    @Test fun wrongTokenOrExtensionNeverGetsReadyAndHostRejectsBeforeReadingStdin() = runBlocking {
        val secrets = Secrets()
        BrowserNativeChannel(KmpBrowserExtensionIdentity.allowedOrigins, { _, _ -> error("Untrusted message") }, {}, secrets).use { channel ->
            channel.start()
            for (origin in listOf(KmpBrowserExtensionIdentity.allowedOrigins.single(), "chrome-extension://aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa/")) {
                Socket("127.0.0.1", channel.port).use { socket ->
                    socket.soTimeout = 4000
                    BrowserNativeFrames.write(socket.getOutputStream(), buildJsonObject { put("version", 2); put("origin", origin); put("token", "wrong") }.toString().encodeToByteArray())
                    assertEquals(-1, socket.getInputStream().read())
                }
            }
            val input = object : InputStream() { override fun read(): Int = error("Must not read") }
            assertEquals(2, BrowserNativeHost(KmpBrowserExtensionIdentity.allowedOrigins, secrets).run(input, ByteArrayOutputStream(), "invalid"))
        }
    }
    @Test fun queuedDeliveryRechecksRevocationBeforeWriting() {
        val server = java.net.ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        server.use {
            Socket("127.0.0.1", server.localPort).use { client ->
                val socket = server.accept(); val done = CountDownLatch(1)
                val peer = BrowserNativePeer("synthetic", KmpBrowserExtensionIdentity.allowedOrigins.single(), socket) {}
                assertTrue(peer.send(buildJsonObject { put("password", "synthetic-secret") }, { false }, { done.countDown() }))
                val writer = Thread(peer::writeLoop).apply { start() }
                assertTrue(done.await(4, TimeUnit.SECONDS))
                peer.close(); writer.join(4000); assertFalse(writer.isAlive)
                assertEquals(-1, client.getInputStream().read())
            }
        }
    }
}
