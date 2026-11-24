package com.monicapass.kmp.browser

import com.monicapass.kmp.platform.SecureSecretStore
import java.io.*
import java.net.Socket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

class BrowserNativeTransportTest {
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
