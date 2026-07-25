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
import kotlin.test.assertNull

class OneDriveRemoteObjectTransportTest {
    private lateinit var server: HttpServer
    private var content = "remote".encodeToByteArray()
    private var downloadAuthorization: String? = null

    @BeforeTest
    fun startServer() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/", ::handle)
        server.start()
    }

    @AfterTest
    fun stopServer() = server.stop(0)

    @Test
    fun metadataDownloadAndSimpleUploadUseGraphAppRoot() = runTest {
        val base = "http://127.0.0.1:${server.address.port}/v1.0/"
        val transport = OneDriveRemoteObjectTransport(
            accessToken = { "test-token" },
            graphBaseUrl = base,
            allowInsecureHttp = true,
        )
        val path = RemoteObjectPath("vaults/main.mkv")

        val found = assertIs<RemoteReadResult.Found>(transport.read(path))
        assertContentEquals("remote".encodeToByteArray(), found.value.bytes)
        assertEquals("\"etag-1\"", found.value.metadata.etag)
        assertNull(downloadAuthorization)

        val written = transport.write(path, "local".encodeToByteArray(), RemoteWriteCondition.EtagMatches("\"etag-1\""))
        assertIs<RemoteWriteResult.Written>(written)
        assertContentEquals("local".encodeToByteArray(), content)
    }

    private fun handle(exchange: HttpExchange) {
        exchange.use {
            val path = exchange.requestURI.path
            when {
                path == "/download" -> {
                    downloadAuthorization = exchange.requestHeaders.getFirst("Authorization")
                    exchange.sendResponseHeaders(200, content.size.toLong())
                    exchange.responseBody.write(content)
                }
                exchange.requestMethod == "GET" -> {
                    assertEquals("Bearer test-token", exchange.requestHeaders.getFirst("Authorization"))
                    val body = """
                        {"eTag":"\"etag-1\"","size":${content.size},
                         "lastModifiedDateTime":"2026-07-21T00:00:00Z",
                         "@microsoft.graph.downloadUrl":"http://127.0.0.1:${server.address.port}/download"}
                    """.trimIndent().encodeToByteArray()
                    exchange.sendResponseHeaders(200, body.size.toLong())
                    exchange.responseBody.write(body)
                }
                exchange.requestMethod == "PUT" -> {
                    assertEquals("Bearer test-token", exchange.requestHeaders.getFirst("Authorization"))
                    assertEquals("\"etag-1\"", exchange.requestHeaders.getFirst("If-Match"))
                    content = exchange.requestBody.readBytes()
                    val body = """{"eTag":"\"etag-2\"","size":${content.size}}""".encodeToByteArray()
                    exchange.sendResponseHeaders(201, body.size.toLong())
                    exchange.responseBody.write(body)
                }
                else -> exchange.sendResponseHeaders(404, -1)
            }
        }
    }
}
