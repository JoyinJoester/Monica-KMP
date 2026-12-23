package com.monicapass.kmp.providers.webdav

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URI
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class WebDavClientTest {
    @Test fun createReadsBackExactBytesAndNeverOverwritesExistingFile() = runBlocking {
        LoopbackDav().use { dav ->
            val client = dav.client()
            val file = WebDavPath("synthetic.kdbx")
            val original = byteArrayOf(0, 1, -1, 20, 9)
            val written = assertIs<WebDavWriteResult.Written>(client.create(file, original))
            val found = client.read(file)
            assertContentEquals(original, found.bytes)
            assertEquals(written.revision, found.revision)
            assertTrue(written.revision.canReplace)
            assertIs<WebDavWriteResult.Conflict>(client.create(file, byteArrayOf(99)))
            assertContentEquals(original, dav.files.getValue("/dav/synthetic.kdbx").bytes)
            assertEquals(listOf("*", "*"), dav.requests.filter { it.method == "PUT" }.map { it.header("If-None-Match") })
        }
    }

    @Test fun replacementChecksOldHashThenUsesStrongIfMatch() = runBlocking {
        LoopbackDav().use { dav ->
            val file = WebDavPath("native.kdbx")
            val old = dav.seed("/dav/native.kdbx", "original")
            val client = dav.client()
            val expected = client.read(file).revision
            dav.requests.clear()
            assertIs<WebDavWriteResult.Written>(client.replace(file, "updated".encodeToByteArray(), expected))
            assertEquals(listOf("GET", "PUT", "GET"), dav.requests.map { it.method })
            assertEquals(old.etag, dav.requests[0].header("If-Match"))
            assertEquals(old.etag, dav.requests[1].header("If-Match"))
            assertEquals("updated", dav.files.getValue("/dav/native.kdbx").bytes.decodeToString())
        }
    }

    @Test fun staleRevisionAndSameEtagChangedBytesStopBeforePut() = runBlocking {
        LoopbackDav().use { dav ->
            val file = WebDavPath("native.kdbx")
            val original = dav.seed("/dav/native.kdbx", "original")
            val client = dav.client()
            val expected = client.read(file).revision
            dav.files["/dav/native.kdbx"] = original.copy(bytes = "external change".encodeToByteArray())
            assertIs<WebDavWriteResult.Conflict>(client.replace(file, "mine".encodeToByteArray(), expected))
            dav.seed("/dav/native.kdbx", "new revision")
            assertIs<WebDavWriteResult.Conflict>(client.replace(file, "mine".encodeToByteArray(), expected))
            assertEquals(0, dav.requests.count { it.method == "PUT" })
            assertEquals("new revision", dav.files.getValue("/dav/native.kdbx").bytes.decodeToString())
        }
    }

    @Test fun raceBetweenPreflightAndPutIsConditionalConflict() = runBlocking {
        LoopbackDav().use { dav ->
            dav.seed("/dav/native.kdbx", "original")
            val client = dav.client()
            val file = WebDavPath("native.kdbx")
            val expected = client.read(file).revision
            dav.responder = { request ->
                if (request.method == "PUT") dav.seed("/dav/native.kdbx", "concurrent client")
                null
            }
            assertIs<WebDavWriteResult.Conflict>(client.replace(file, "mine".encodeToByteArray(), expected))
            assertEquals("concurrent client", dav.files.getValue("/dav/native.kdbx").bytes.decodeToString())
            assertEquals(1, dav.requests.count { it.method == "PUT" })
        }
    }

    @Test fun missingWeakAndMalformedEtagAreReadOnlyWithoutMutation() = runBlocking {
        LoopbackDav().use { dav ->
            val client = dav.client()
            val file = WebDavPath("native.kdbx")
            listOf(null, "W/\"weak\"", "unquoted", "\"bad\"quote\"").forEach { etag ->
                dav.files["/dav/native.kdbx"] = DavNode(byteArrayOf(1), etag)
                val revision = client.read(file).revision
                assertFalse(revision.canReplace)
                assertEquals(WebDavErrorKind.UNSUPPORTED_REVISION,
                    assertFailsWith<WebDavException> { client.replace(file, byteArrayOf(2), revision) }.kind)
                assertFailsWith<WebDavException> { client.remove(file, revision) }
                assertFailsWith<WebDavException> { client.move(file, WebDavPath("other.kdbx"), revision) }
            }
            assertTrue(dav.requests.all { it.method == "GET" })
        }
    }

    @Test fun acknowledgedWrongBytesAndServerFailureAreUncertainAndNotReplayed() = runBlocking {
        LoopbackDav().use { dav ->
            val client = dav.client()
            dav.responder = { request ->
                if (request.method == "PUT") {
                    dav.seed(request.rawPath, "server changed payload")
                    DavReply(if (request.rawPath.endsWith("bad.kdbx")) 201 else 500)
                } else null
            }
            val wrong = assertIs<WebDavWriteResult.Uncertain>(client.create(WebDavPath("bad.kdbx"), byteArrayOf(1)))
            assertEquals(WebDavErrorKind.INVALID_RESPONSE, wrong.reason)
            val failed = assertIs<WebDavWriteResult.Uncertain>(client.create(WebDavPath("failed.kdbx"), byteArrayOf(2)))
            assertEquals(500, failed.httpStatus)
            assertEquals(2, dav.requests.count { it.method == "PUT" })
            assertEquals("server changed payload", dav.files.getValue("/dav/failed.kdbx").bytes.decodeToString())
        }
    }

    @Test fun removeUsesConditionalRevisionAndVerifiesAbsence() = runBlocking {
        LoopbackDav().use { dav ->
            val node = dav.seed("/dav/old.kdbx", "original")
            val client = dav.client()
            val file = WebDavPath("old.kdbx")
            val revision = client.read(file).revision
            dav.requests.clear()
            assertIs<WebDavWriteResult.Written>(client.remove(file, revision))
            assertFalse(dav.files.containsKey("/dav/old.kdbx"))
            assertEquals(listOf("GET", "DELETE", "GET"), dav.requests.map { it.method })
            assertEquals(node.etag, dav.requests[1].header("If-Match"))
        }
    }

    @Test fun acknowledgedDeleteThatLeavesFileIsUncertain() = runBlocking {
        LoopbackDav().use { dav ->
            dav.seed("/dav/old.kdbx", "original")
            val client = dav.client()
            val file = WebDavPath("old.kdbx")
            val revision = client.read(file).revision
            dav.responder = { if (it.method == "DELETE") DavReply(204) else null }
            assertIs<WebDavWriteResult.Uncertain>(client.remove(file, revision))
            assertEquals("original", dav.files.getValue("/dav/old.kdbx").bytes.decodeToString())
        }
    }

    @Test fun moveUsesSameOriginNonOverwriteAndVerifiesBothPaths() = runBlocking {
        LoopbackDav().use { dav ->
            val node = dav.seed("/dav/old.kdbx", "original")
            val client = dav.client()
            val source = WebDavPath("old.kdbx")
            val target = WebDavPath("new name.kdbx")
            val revision = client.read(source).revision
            assertIs<WebDavWriteResult.Written>(client.move(source, target, revision))
            val request = dav.requests.single { it.method == "MOVE" }
            assertEquals("F", request.header("Overwrite"))
            assertEquals(node.etag, request.header("If-Match"))
            assertEquals(dav.endpoint + "new%20name.kdbx", request.header("Destination"))
            assertFalse(dav.files.containsKey("/dav/old.kdbx"))
            assertContentEquals(node.bytes, dav.files.getValue("/dav/new%20name.kdbx").bytes)
        }
    }

    @Test fun movePreservesExistingDestination() = runBlocking {
        LoopbackDav().use { dav ->
            dav.seed("/dav/source.kdbx", "source")
            dav.seed("/dav/target.kdbx", "target")
            val client = dav.client()
            val source = WebDavPath("source.kdbx")
            assertIs<WebDavWriteResult.Conflict>(client.move(source, WebDavPath("target.kdbx"), client.read(source).revision))
            assertEquals("source", dav.files.getValue("/dav/source.kdbx").bytes.decodeToString())
            assertEquals("target", dav.files.getValue("/dav/target.kdbx").bytes.decodeToString())
        }
    }

    @Test fun namesAreEncodedAsSegmentsAndMethodsUseAccountScopedUtf8BasicAuth() = runBlocking {
        LoopbackDav().use { dav ->
            val client = dav.client(username = "测试", password = "p:#/秘密")
            val path = WebDavPath("文件 % # ?.kdbx")
            assertIs<WebDavWriteResult.Written>(client.create(path, byteArrayOf(1)))
            client.createDirectory(WebDavPath("子目录"))
            val encoded = "/dav/%E6%96%87%E4%BB%B6%20%25%20%23%20%3F.kdbx"
            assertEquals(encoded, dav.requests.first().rawPath)
            assertEquals("/dav/%E5%AD%90%E7%9B%AE%E5%BD%95/", dav.requests.last().rawPath)
            assertEquals("MKCOL", dav.requests.last().method)
            val expected = "Basic " + Base64.getEncoder().encodeToString("测试:p:#/秘密".toByteArray(Charsets.UTF_8))
            assertTrue(dav.requests.all { it.header("Authorization") == expected })
            assertTrue(dav.requests.all { it.rawQuery == null })
        }
    }

    @Test fun redirectsAreNotFollowedAndCredentialsDoNotReachSecondOrigin() = runBlocking {
        LoopbackDav().use { first -> LoopbackDav().use { second ->
            first.responder = { DavReply(302, headers = mapOf("Location" to second.endpoint + "capture")) }
            val client = first.client(username = "synthetic", password = "secret")
            assertEquals(WebDavErrorKind.UNSAFE_TARGET,
                assertFailsWith<WebDavException> { client.read(WebDavPath("redirect.kdbx")) }.kind)
            val result = assertIs<WebDavWriteResult.Uncertain>(client.create(WebDavPath("redirect.kdbx"), byteArrayOf(1)))
            assertEquals(WebDavErrorKind.UNSAFE_TARGET, result.reason)
            assertEquals(0, second.requests.size)
            assertEquals(2, first.requests.size)
        } }
    }

    @Test fun unauthorizedAndRateLimitRemainTypedWithoutAutomaticRetries() = runBlocking {
        LoopbackDav().use { dav ->
            dav.responder = { request ->
                if (request.rawPath.endsWith("auth")) DavReply(401)
                else DavReply(429, headers = mapOf("Retry-After" to "12"))
            }
            val client = dav.client()
            assertEquals(WebDavErrorKind.AUTH_REQUIRED,
                assertFailsWith<WebDavException> { client.read(WebDavPath("auth")) }.kind)
            val limited = assertFailsWith<WebDavException> { client.read(WebDavPath("limited")) }
            assertEquals(WebDavErrorKind.RATE_LIMITED, limited.kind)
            assertEquals(12_000L, limited.retryAfterMillis)
            assertEquals(2, dav.requests.size)
        }
    }

    @Test fun httpDateRetryAfterIsBoundedForReadsAndUncertainWrites() = runBlocking {
        LoopbackDav().use { dav ->
            val now = ZonedDateTime.now(ZoneOffset.UTC)
            fun date(seconds: Long) = now.plusSeconds(seconds).format(DateTimeFormatter.RFC_1123_DATE_TIME)
            val client = dav.client()
            try {
                fun throttle(value: String) {
                    dav.responder = { DavReply(503, headers = mapOf("Retry-After" to value)) }
                }
                val path = WebDavPath("limited.mdbx")
                throttle(date(120))
                val limited = assertFailsWith<WebDavException> { client.read(path) }
                assertTrue(requireNotNull(limited.retryAfterMillis) in 110_000L..120_000L)
                throttle(date(7200))
                val write = assertIs<WebDavWriteResult.Uncertain>(client.create(path, byteArrayOf(1)))
                assertEquals(3_600_000L, write.retryAfterMillis)
                throttle(date(-30))
                assertEquals(0L, assertFailsWith<WebDavException> { client.read(path) }.retryAfterMillis)
                throttle("invalid")
                assertEquals(null, assertFailsWith<WebDavException> { client.read(path) }.retryAfterMillis)
                assertEquals(listOf("GET", "PUT", "GET", "GET"), dav.requests.map { it.method })
            } finally { client.close() }
        }
    }

    @Test fun knownAndChunkedResponsesRespectCallerReadLimit() = runBlocking {
        LoopbackDav().use { dav ->
            dav.responder = { request -> DavReply(200, ByteArray(32), chunked = request.rawPath.endsWith("chunked")) }
            val client = dav.client()
            listOf("known", "chunked").forEach { name ->
                assertEquals(WebDavErrorKind.TOO_LARGE,
                    assertFailsWith<WebDavException> { client.read(WebDavPath(name), maxBytes = 8) }.kind)
            }
            assertFailsWith<IllegalArgumentException> { client.read(WebDavPath("invalid"), maxBytes = 0) }
            assertEquals(2, dav.requests.size)
        }
    }

    @Test fun cancellationReturnsWithoutReplayingHeldMutation() = runBlocking {
        LoopbackDav().use { dav ->
            val entered = CountDownLatch(1)
            val release = CountDownLatch(1)
            dav.responder = { request ->
                if (request.method == "PUT") {
                    dav.files[request.rawPath] = DavNode(request.body, "\"held\"")
                    entered.countDown()
                    check(release.await(10, TimeUnit.SECONDS))
                    DavReply(201)
                } else null
            }
            try {
                val pending = async(Dispatchers.IO) { dav.client().create(WebDavPath("held.kdbx"), byteArrayOf(1, 2)) }
                assertTrue(withContext(Dispatchers.IO) { entered.await(5, TimeUnit.SECONDS) })
                pending.cancelAndJoin()
                assertTrue(pending.isCancelled)
                assertEquals(1, dav.requests.count { it.method == "PUT" })
                assertContentEquals(byteArrayOf(1, 2), dav.files.getValue("/dav/held.kdbx").bytes)
            } finally { release.countDown() }
        }
    }

    @Test fun heldRequestTimesOutWithoutReplay() = runBlocking {
        LoopbackDav().use { dav ->
            val release = CountDownLatch(1)
            dav.responder = { request ->
                if (request.method == "PUT") {
                    check(release.await(10, TimeUnit.SECONDS))
                    DavReply(201)
                } else null
            }
            try {
                val result = assertIs<WebDavWriteResult.Uncertain>(dav.client(timeoutMillis = 1_000)
                    .create(WebDavPath("timeout.kdbx"), byteArrayOf(1)))
                assertEquals(WebDavErrorKind.NETWORK, result.reason)
                assertEquals(1, dav.requests.count { it.method == "PUT" })
            } finally { release.countDown() }
        }
    }

    @Test fun invalidEndpointAndTraversalAreRejectedBeforeNetwork() {
        val invalid = listOf("http://localhost/dav/", "https://user:secret@localhost/dav/", "https://localhost/dav/?token=secret",
            "https://localhost/dav/#fragment", "https://localhost/dav/%2e%2e/", "https://localhost/dav/%2Fescape/",
            "https://localhost/dav/%5cescape/", "https://localhost/dav/%00/", "https://localhost/dav//inner/")
        invalid.forEach { assertEquals(WebDavErrorKind.INVALID_CONFIGURATION,
            assertFailsWith<WebDavException> { JvmWebDavClient(WebDavAccount(it, "", "")) }.kind) }
        assertFailsWith<WebDavException> { JvmWebDavClient(WebDavAccount("https://localhost/dav/", "name:password", "")) }
        listOf("../escape", "/absolute", "a//b", "a/./b", "a\\b", "a\u0000b").forEach {
            assertFailsWith<IllegalArgumentException> { WebDavPath(it) }
        }
        val endpoint = WebDavEndpoint(WebDavAccount("https://localhost/dav/", "", ""))
        assertEquals("https://localhost/dav/%252e%252e", endpoint.url(WebDavPath("%2e%2e")).toString())
        val account = WebDavAccount("https://private.example/dav/", "private-user", "private-password")
        assertFalse(account.toString().contains("private"))
        assertFalse(WebDavRead("private bytes".encodeToByteArray(), WebDavRevision(null, "0".repeat(64), 13)).toString().contains("private"))
    }
}

internal data class DavNode(val bytes: ByteArray, val etag: String?)
internal data class DavRequest(val method: String, val rawPath: String, val rawQuery: String?,
    val headers: Map<String, List<String>>, val body: ByteArray) {
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value?.firstOrNull()
}
internal data class DavReply(val code: Int, val bytes: ByteArray = ByteArray(0), val headers: Map<String, String> = emptyMap(), val chunked: Boolean = false)

/** Loopback-only synthetic DAV server. All owned threads stop with the fixture. */
internal class LoopbackDav : AutoCloseable {
    private val executor = Executors.newCachedThreadPool { runnable -> Thread(runnable, "monica-webdav-test").apply { isDaemon = true } }
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        this.executor = this@LoopbackDav.executor
        createContext("/dav/", ::handle)
        start()
    }
    val endpoint = "http://127.0.0.1:${server.address.port}/dav/"
    val files = ConcurrentHashMap<String, DavNode>()
    val requests = CopyOnWriteArrayList<DavRequest>()
    private val revision = AtomicInteger()
    @Volatile var responder: ((DavRequest) -> DavReply?)? = null

    fun client(username: String = "", password: String = "", timeoutMillis: Long = 5_000): JvmWebDavClient =
        JvmWebDavClient(WebDavAccount(endpoint, username, password, allowInsecureHttp = true), timeoutMillis)
    fun seed(path: String, value: String): DavNode = DavNode(value.encodeToByteArray(), "\"r${revision.incrementAndGet()}\"").also { files[path] = it }

    private fun handle(exchange: HttpExchange) {
        exchange.use {
            val request = DavRequest(it.requestMethod, it.requestURI.rawPath, it.requestURI.rawQuery,
                it.requestHeaders.mapValues { header -> header.value.toList() }, it.requestBody.readBytes())
            requests += request
            val reply = responder?.invoke(request) ?: dispatch(request)
            reply.headers.forEach { (key, value) -> it.responseHeaders.set(key, value) }
            it.sendResponseHeaders(reply.code, if (reply.chunked) 0 else if (reply.bytes.isEmpty()) -1 else reply.bytes.size.toLong())
            if (reply.bytes.isNotEmpty()) it.responseBody.write(reply.bytes)
        }
    }

    private fun dispatch(request: DavRequest): DavReply {
        val node = files[request.rawPath]
        val match = request.header("If-Match")
        if (match != null && (node == null || node.etag != match)) return DavReply(412)
        return when (request.method) {
            "GET" -> node?.let { DavReply(200, it.bytes, it.etag?.let { tag -> mapOf("ETag" to tag) } ?: emptyMap()) } ?: DavReply(404)
            "PUT" -> {
                if (request.header("If-None-Match") == "*" && node != null) DavReply(412)
                else {
                    val created = DavNode(request.body.copyOf(), "\"r${revision.incrementAndGet()}\"")
                    files[request.rawPath] = created
                    DavReply(201, headers = mapOf("ETag" to created.etag!!))
                }
            }
            "DELETE" -> { files.remove(request.rawPath); DavReply(204) }
            "MOVE" -> {
                val destination = URI(checkNotNull(request.header("Destination"))).rawPath
                if (files.containsKey(destination)) DavReply(412)
                else { files[destination] = checkNotNull(files.remove(request.rawPath)); DavReply(201) }
            }
            "MKCOL" -> DavReply(201)
            "PROPFIND" -> DavReply(207, "<d:multistatus xmlns:d=\"DAV:\"/>".encodeToByteArray())
            else -> DavReply(405)
        }
    }

    override fun close() { server.stop(0); executor.shutdownNow(); executor.awaitTermination(5, TimeUnit.SECONDS) }
}
