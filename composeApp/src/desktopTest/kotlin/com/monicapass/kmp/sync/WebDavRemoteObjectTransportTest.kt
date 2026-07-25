package com.monicapass.kmp.sync

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertIs

class WebDavRemoteObjectTransportTest {
    private lateinit var server: HttpServer
    private var bytes: ByteArray? = null
    private var revision = 0

    @BeforeTest
    fun startServer() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/dav/", ::handle)
        server.start()
    }

    @AfterTest
    fun stopServer() {
        server.stop(0)
    }

    @Test
    fun putGetConditionalReadAndConflictUseWebDavSemantics() = runTest {
        val transport = WebDavRemoteObjectTransport(
            baseUrl = "http://127.0.0.1:${server.address.port}/dav/",
            allowInsecureHttp = true,
            createParentCollections = false,
        )
        val path = RemoteObjectPath("vault.mkv")

        val written = assertIs<RemoteWriteResult.Written>(
            transport.write(path, "first".encodeToByteArray(), RemoteWriteCondition.MustNotExist),
        )
        val found = assertIs<RemoteReadResult.Found>(transport.read(path))
        assertContentEquals("first".encodeToByteArray(), found.value.bytes)
        assertEquals(written.metadata.etag, found.value.metadata.etag)
        assertIs<RemoteReadResult.NotModified>(transport.read(path, found.value.metadata.etag))

    }

    private fun handle(exchange: HttpExchange) {
        exchange.use {
            val currentEtag = "\"r$revision\""
            when (exchange.requestMethod) {
                "GET" -> when {
                    bytes == null -> exchange.sendResponseHeaders(404, -1)
                    exchange.requestHeaders.getFirst("If-None-Match") == currentEtag -> {
                        exchange.responseHeaders.add("ETag", currentEtag)
                        exchange.sendResponseHeaders(304, -1)
                    }
                    else -> {
                        val value = checkNotNull(bytes)
                        exchange.responseHeaders.add("ETag", currentEtag)
                        exchange.sendResponseHeaders(200, value.size.toLong())
                        exchange.responseBody.write(value)
                    }
                }
                "PUT" -> {
                    val ifNoneMatch = exchange.requestHeaders.getFirst("If-None-Match")
                    val ifMatch = exchange.requestHeaders.getFirst("If-Match")
                    val requestBytes = exchange.requestBody.readBytes()
                    val conflict = ifNoneMatch == "*" && bytes != null || ifMatch != null && ifMatch != currentEtag
                    if (conflict) {
                        exchange.responseHeaders.add("ETag", currentEtag)
                        exchange.sendResponseHeaders(412, 0)
                    } else {
                        bytes = requestBytes
                        revision += 1
                        exchange.responseHeaders.add("ETag", "\"r$revision\"")
                        exchange.sendResponseHeaders(201, -1)
                    }
                }
                "DELETE" -> {
                    bytes = null
                    revision += 1
                    exchange.sendResponseHeaders(204, -1)
                }
                else -> exchange.sendResponseHeaders(405, -1)
            }
        }
    }
}
