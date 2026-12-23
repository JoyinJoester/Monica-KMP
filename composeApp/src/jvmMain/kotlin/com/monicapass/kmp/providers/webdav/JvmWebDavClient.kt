package com.monicapass.kmp.providers.webdav

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.w3c.dom.Element

actual fun createWebDavClient(account: WebDavAccount): WebDavClient = JvmWebDavClient(account)

class JvmWebDavClient internal constructor(
    private val account: WebDavAccount,
    timeoutMillis: Long = 60_000,
) : WebDavClient {
    private val endpoint = WebDavEndpoint(account)
    private val client = buildClient(account, endpoint.base.host, timeoutMillis)

    override fun close() {
        client.dispatcher.cancelAll()
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }

    override suspend fun list(directory: WebDavPath): List<WebDavEntry> {
        val request = request("PROPFIND", directory, collection = true,
            body = PROPFIND_BODY, contentType = "application/xml; charset=utf-8")
            .header("Depth", "1").build()
        val response = execute(request, MAX_LIST_BYTES)
        try {
            if (response.code != 207) throw response.failure()
            currentCoroutineContext().ensureActive()
            return parseWebDavListing(response.bytes, endpoint, directory)
        } finally { response.bytes.fill(0) }
    }

    override suspend fun read(file: WebDavPath, maxBytes: Int): WebDavRead {
        requireFile(file)
        require(maxBytes in 1..WebDavClient.DEFAULT_MAX_FILE_BYTES) { "Invalid WebDAV read limit" }
        val response = execute(request("GET", file).build(), maxBytes)
        if (response.code != 200) {
            response.bytes.fill(0)
            throw response.failure()
        }
        return WebDavRead(response.bytes, response.revision())
    }

    override suspend fun createDirectory(directory: WebDavPath) {
        requireFile(directory)
        val response = execute(request("MKCOL", directory, collection = true).build(), MAX_ERROR_BYTES)
        try {
            if (response.code !in setOf(200, 201, 204)) throw response.failure()
        } finally { response.bytes.fill(0) }
    }

    override suspend fun create(file: WebDavPath, bytes: ByteArray): WebDavWriteResult = write(file, bytes, null)

    override suspend fun replace(file: WebDavPath, bytes: ByteArray, expected: WebDavRevision): WebDavWriteResult {
        requireRevision(expected)
        if (!preflight(file, expected)) return WebDavWriteResult.Conflict
        currentCoroutineContext().ensureActive()
        return write(file, bytes, expected)
    }

    override suspend fun remove(file: WebDavPath, expected: WebDavRevision): WebDavWriteResult {
        requireRevision(expected)
        if (!preflight(file, expected)) return WebDavWriteResult.Conflict
        currentCoroutineContext().ensureActive()
        val response = executeMutation(request("DELETE", file).header("If-Match", expected.etag!!).build())
            ?: return WebDavWriteResult.Uncertain(WebDavErrorKind.NETWORK)
        try {
            if (response.code in setOf(409, 412)) return WebDavWriteResult.Conflict
            if (response.code in setOf(401, 403)) throw response.failure()
            if (response.code !in setOf(200, 204)) return WebDavWriteResult.Uncertain(response.errorKind(), response.code)
        } finally { response.bytes.fill(0) }
        return try {
            val check = execute(request("GET", file).build(), MAX_ERROR_BYTES)
            try {
                if (check.code == 404) WebDavWriteResult.Written(emptyRevision())
                else WebDavWriteResult.Uncertain(WebDavErrorKind.INVALID_RESPONSE, check.code)
            } finally { check.bytes.fill(0) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: WebDavException) { WebDavWriteResult.Uncertain(WebDavErrorKind.NETWORK) }
    }

    override suspend fun move(source: WebDavPath, destination: WebDavPath, expected: WebDavRevision): WebDavWriteResult {
        requireFile(destination)
        require(source != destination) { "WebDAV source and destination must differ" }
        requireRevision(expected)
        if (!preflight(source, expected)) return WebDavWriteResult.Conflict
        currentCoroutineContext().ensureActive()
        val response = executeMutation(request("MOVE", source).header("If-Match", expected.etag!!)
            .header("Destination", endpoint.url(destination).toString()).header("Overwrite", "F").build())
            ?: return WebDavWriteResult.Uncertain(WebDavErrorKind.NETWORK)
        try {
            if (response.code in setOf(409, 412)) return WebDavWriteResult.Conflict
            if (response.code in setOf(401, 403)) throw response.failure()
            if (response.code !in setOf(200, 201, 204)) return WebDavWriteResult.Uncertain(response.errorKind(), response.code)
        } finally { response.bytes.fill(0) }
        val verified = verify(destination, expected.sha256)
        if (verified !is WebDavWriteResult.Written) return verified
        return try {
            val check = execute(request("GET", source).build(), MAX_ERROR_BYTES)
            try {
                if (check.code == 404) verified else WebDavWriteResult.Uncertain(WebDavErrorKind.INVALID_RESPONSE, check.code)
            } finally { check.bytes.fill(0) }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (_: WebDavException) { WebDavWriteResult.Uncertain(WebDavErrorKind.NETWORK) }
    }

    private suspend fun write(file: WebDavPath, bytes: ByteArray, expected: WebDavRevision?): WebDavWriteResult {
        requireFile(file)
        require(bytes.size <= WebDavClient.DEFAULT_MAX_FILE_BYTES) { "WebDAV file exceeds size limit" }
        currentCoroutineContext().ensureActive()
        val outgoing = bytes.copyOf()
        val wanted = sha256(outgoing)
        val mutation = try {
            request("PUT", file, body = outgoing).apply {
                if (expected == null) header("If-None-Match", "*") else header("If-Match", expected.etag!!)
            }.build()
        } catch (failure: Exception) { outgoing.fill(0); throw failure }
        val response = executeMutation(mutation, outgoing)
            ?: return WebDavWriteResult.Uncertain(WebDavErrorKind.NETWORK)
        try {
            if (response.code in setOf(409, 412)) return WebDavWriteResult.Conflict
            if (response.code in setOf(401, 403)) throw response.failure()
            if (response.code !in setOf(200, 201, 204)) return response.uncertain()
        } finally { response.bytes.fill(0) }
        return verify(file, wanted)
    }

    private suspend fun verify(file: WebDavPath, expectedHash: String): WebDavWriteResult = try {
        val actual = read(file)
        try {
            if (actual.revision.sha256 == expectedHash) WebDavWriteResult.Written(actual.revision)
            else WebDavWriteResult.Uncertain(WebDavErrorKind.INVALID_RESPONSE)
        } finally { actual.bytes.fill(0) }
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (e: WebDavException) { WebDavWriteResult.Uncertain(e.kind, e.httpStatus, e.retryAfterMillis) }

    private suspend fun preflight(file: WebDavPath, expected: WebDavRevision): Boolean {
        requireFile(file)
        val response = execute(request("GET", file).header("If-Match", expected.etag!!).build(), WebDavClient.DEFAULT_MAX_FILE_BYTES)
        try {
            if (response.code in setOf(404, 409, 412)) return false
            if (response.code != 200) throw response.failure()
            val revision = response.revision()
            return revision.etag == expected.etag && revision.sha256 == expected.sha256 && revision.sizeBytes == expected.sizeBytes
        } finally { response.bytes.fill(0) }
    }

    private suspend fun executeMutation(request: Request, outgoing: ByteArray? = null): DavResponse? = try {
        execute(request, MAX_ERROR_BYTES, outgoing)
    } catch (cancelled: CancellationException) { throw cancelled }
    catch (failure: WebDavException) {
        if (failure.kind == WebDavErrorKind.CERTIFICATE_UNTRUSTED) throw failure
        null
    }

    private fun request(method: String, path: WebDavPath, collection: Boolean = false,
        body: ByteArray? = null, contentType: String = "application/octet-stream"): Request.Builder {
        val builder = Request.Builder().url(endpoint.url(path, collection)).header("User-Agent", "Monica-KMP")
            .header("Accept", "application/octet-stream, application/xml")
        if (account.username.isNotEmpty() || account.password.isNotEmpty()) {
            builder.header("Authorization", Credentials.basic(account.username, account.password, Charsets.UTF_8))
        }
        return builder.method(method, body?.toRequestBody(contentType.toMediaType()))
    }

    private suspend fun execute(request: Request, maxBytes: Int, outgoing: ByteArray? = null): DavResponse =
        suspendCancellableCoroutine { continuation ->
            if (!continuation.isActive) { outgoing?.fill(0); return@suspendCancellableCoroutine }
            try {
                val call = client.newCall(request)
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        outgoing?.fill(0)
                        if (continuation.isActive) continuation.resumeWithException(mapNetworkFailure(e))
                    }
                    override fun onResponse(call: Call, response: Response) {
                        var payload: ByteArray? = null
                        try {
                            val result = response.use {
                                val declared = it.body?.contentLength() ?: 0L
                                if (declared > maxBytes) throw WebDavException(WebDavErrorKind.TOO_LARGE, "WebDAV response exceeds size limit")
                                payload = it.body?.byteStream()?.use { input ->
                                    val output = WipingByteArrayOutputStream()
                                    val buffer = ByteArray(16 * 1024)
                                    try {
                                        while (true) {
                                            if (call.isCanceled()) throw IOException("WebDAV request cancelled")
                                            val count = input.read(buffer)
                                            if (count < 0) break
                                            if (output.size() > maxBytes - count) throw WebDavException(WebDavErrorKind.TOO_LARGE, "WebDAV response exceeds size limit")
                                            output.write(buffer, 0, count)
                                        }
                                        output.toByteArray()
                                    } finally { buffer.fill(0); output.close() }
                                } ?: ByteArray(0)
                                val bytes = payload!!
                                if (declared >= 0 && it.body != null && declared != bytes.size.toLong()) {
                                    throw WebDavException(WebDavErrorKind.INVALID_RESPONSE, "Incomplete WebDAV response")
                                }
                                DavResponse(it.code, it.header("ETag"), it.retryDelayMillis(), bytes)
                            }
                            outgoing?.fill(0)
                            if (continuation.isActive) continuation.resume(result) { _, value, _ -> value.bytes.fill(0) }
                            else result.bytes.fill(0)
                        } catch (failure: Exception) {
                            payload?.fill(0)
                            if (continuation.isActive) continuation.resumeWithException(
                                if (failure is WebDavException) failure else mapNetworkFailure(failure))
                        } finally { outgoing?.fill(0) }
                    }
                })
            } catch (failure: Exception) {
                outgoing?.fill(0)
                if (continuation.isActive) continuation.resumeWithException(mapNetworkFailure(failure))
            }
        }

    private fun mapNetworkFailure(failure: Throwable): WebDavException {
        val untrusted = generateSequence(failure) { it.cause }.filterIsInstance<UntrustedCertificateCause>().firstOrNull()
        return untrusted?.let { UntrustedWebDavCertificate(it.host, it.fingerprint) }
            ?: WebDavException(WebDavErrorKind.NETWORK, "WebDAV connection failed")
    }

    private fun Response.retryDelayMillis(): Long? {
        val value = header("Retry-After") ?: return null
        value.toLongOrNull()?.let { return it.coerceIn(0, 3600) * 1000 }
        val deadline = headers.getDate("Retry-After") ?: return null
        // Compute the interval on the server clock when possible, then wait on a monotonic clock.
        val reference = headers.getDate("Date")?.time ?: receivedResponseAtMillis
        return (deadline.time - reference).coerceIn(0L, 3_600_000L)
    }

    private data class DavResponse(val code: Int, val etag: String?, val retryMillis: Long?, val bytes: ByteArray) {
        fun revision() = WebDavRevision(etag, sha256(bytes), bytes.size.toLong())
        fun errorKind(): WebDavErrorKind = when {
            code in setOf(401, 403) -> WebDavErrorKind.AUTH_REQUIRED
            code == 404 -> WebDavErrorKind.NOT_FOUND
            code in setOf(409, 412) -> WebDavErrorKind.CONFLICT
            code == 429 -> WebDavErrorKind.RATE_LIMITED
            code in 300..399 -> WebDavErrorKind.UNSAFE_TARGET
            else -> WebDavErrorKind.NETWORK
        }
        fun failure() = WebDavException(errorKind(), "WebDAV request failed (HTTP $code)", code, retryMillis)
        fun uncertain() = WebDavWriteResult.Uncertain(errorKind(), code, retryMillis)
    }

    private fun requireFile(path: WebDavPath) { require(path.value.isNotEmpty()) { "A WebDAV file path is required" } }
    private fun requireRevision(revision: WebDavRevision) {
        if (!revision.canReplace) throw WebDavException(WebDavErrorKind.UNSUPPORTED_REVISION, "This server does not provide a strong file revision; reopen read-only")
    }
    private fun emptyRevision() = WebDavRevision(null, sha256(ByteArray(0)), 0)

    companion object {
        private const val MAX_LIST_BYTES = 4 * 1024 * 1024
        private const val MAX_ERROR_BYTES = 64 * 1024
        private val PROPFIND_BODY = """<?xml version="1.0" encoding="utf-8"?><d:propfind xmlns:d="DAV:"><d:prop><d:displayname/><d:resourcetype/><d:getcontentlength/><d:getetag/><d:getlastmodified/></d:prop></d:propfind>""".encodeToByteArray()
    }
}

internal class WebDavEndpoint(account: WebDavAccount) {
    val base: HttpUrl
    private val rootSegments: List<String>
    init {
        val raw = account.endpoint.trim()
        val uri = runCatching { URI(raw) }.getOrNull()
            ?: throw WebDavException(WebDavErrorKind.INVALID_CONFIGURATION, "Invalid WebDAV endpoint")
        if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null || uri.rawPath?.contains('\\') == true ||
            uri.rawPath.orEmpty().split('/').any {
                val decoded = runCatching { URLDecoder.decode(it.replace("+", "%2B"), "UTF-8") }.getOrNull()
                decoded == null || decoded == "." || decoded == ".." || '/' in decoded || '\\' in decoded || decoded.any { c -> c.code < 32 || c.code == 127 }
            }) {
            throw WebDavException(WebDavErrorKind.INVALID_CONFIGURATION, "Invalid WebDAV endpoint")
        }
        val parsed = raw.toHttpUrlOrNull()
            ?: throw WebDavException(WebDavErrorKind.INVALID_CONFIGURATION, "Invalid WebDAV endpoint")
        if (parsed.scheme != "https" && !(account.allowInsecureHttp && parsed.scheme == "http")) {
            throw WebDavException(WebDavErrorKind.INVALID_CONFIGURATION, "WebDAV requires HTTPS unless HTTP is explicitly enabled")
        }
        if (':' in account.username) throw WebDavException(WebDavErrorKind.INVALID_CONFIGURATION, "Invalid WebDAV username")
        base = parsed.newBuilder().apply { if (!parsed.encodedPath.endsWith('/')) addPathSegment("") }.build()
        rootSegments = base.pathSegments.dropLast(1)
        if (rootSegments.any { it.isEmpty() || it == "." || it == ".." || '/' in it || '\\' in it || it.any { c -> c.code < 32 || c.code == 127 } }) {
            throw WebDavException(WebDavErrorKind.INVALID_CONFIGURATION, "Invalid WebDAV base path")
        }
    }
    fun url(path: WebDavPath, collection: Boolean = false): HttpUrl = base.newBuilder().apply {
        if (path.value.isNotEmpty()) path.value.split('/').forEach(::addPathSegment)
        if (collection && path.value.isNotEmpty()) addPathSegment("")
    }.build()

    fun listingPath(href: String, directory: WebDavPath): WebDavPath? {
        val resolved = url(directory, true).resolve(href) ?: return null
        if (resolved.scheme != base.scheme || resolved.host != base.host || resolved.port != base.port ||
            resolved.username.isNotEmpty() || resolved.password.isNotEmpty() || resolved.query != null || resolved.fragment != null) return null
        val segments = resolved.pathSegments.let { if (it.lastOrNull() == "") it.dropLast(1) else it }
        if (segments.take(rootSegments.size) != rootSegments) return null
        val relative = segments.drop(rootSegments.size)
        val wanted = directory.value.takeIf(String::isNotEmpty)?.split('/') ?: emptyList()
        if (relative.size != wanted.size + 1 || relative.take(wanted.size) != wanted) return null
        return runCatching { WebDavPath(relative.joinToString("/")) }.getOrNull()
            ?.takeIf { relative.none { '/' in it || '\\' in it } }
    }
}

internal fun parseWebDavListing(xml: ByteArray, endpoint: WebDavEndpoint, directory: WebDavPath): List<WebDavEntry> {
    val document = try {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
            isXIncludeAware = false
            isExpandEntityReferences = false
            // Android's XMLConstants omits these declarations; keep the same JAXP properties.
            setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "")
            setAttribute("http://javax.xml.XMLConstants/property/accessExternalSchema", "")
        }
        factory.newDocumentBuilder().apply {
            setErrorHandler(object : org.xml.sax.helpers.DefaultHandler() {
                override fun error(error: org.xml.sax.SAXParseException) { throw error }
                override fun fatalError(error: org.xml.sax.SAXParseException) { throw error }
            })
        }.parse(ByteArrayInputStream(xml))
    } catch (_: Exception) { throw WebDavException(WebDavErrorKind.INVALID_RESPONSE, "Invalid WebDAV directory response") }
    val root = document.documentElement
    if (root.namespaceURI != "DAV:" || root.localName != "multistatus") {
        throw WebDavException(WebDavErrorKind.INVALID_RESPONSE, "Invalid WebDAV directory response")
    }
    val responses = root.children("response")
    if (responses.size > 10_000) throw WebDavException(WebDavErrorKind.TOO_LARGE, "WebDAV directory has too many entries")
    val entries = linkedMapOf<WebDavPath, WebDavEntry>()
    for (response in responses) {
        val href = response.children("href").singleOrNull()?.textContent?.trim() ?: continue
        val path = endpoint.listingPath(href, directory) ?: continue
        val props = response.children("propstat").filter { stat ->
            stat.children("status").singleOrNull()?.textContent?.trim()?.matches(Regex("HTTP/\\d(?:\\.\\d)?\\s+2\\d\\d(?:\\s+.*)?")) == true
        }.flatMap { it.children("prop") }
        if (props.isEmpty()) continue
        fun property(name: String) = props.flatMap { it.children(name) }.firstOrNull()
        val isDirectory = property("resourcetype")?.children("collection")?.isNotEmpty() == true
        val size = property("getcontentlength")?.textContent?.trim()?.toLongOrNull()?.takeIf { it >= 0 }
        val etag = property("getetag")?.textContent?.trim()?.takeIf { it.length <= 512 && it.none { c -> c.code < 32 || c.code == 127 } }
        val modified = property("getlastmodified")?.textContent?.trim()?.let {
            runCatching { ZonedDateTime.parse(it, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()
        }
        val name = property("displayname")?.textContent?.trim()?.takeIf { it.isNotEmpty() && it.length <= 512 && it.none { c -> c.code < 32 || c.code == 127 } } ?: path.name
        val entry = WebDavEntry(path, name, isDirectory, size, etag, modified)
        if (entries[path]?.let { it != entry } == true) throw WebDavException(WebDavErrorKind.INVALID_RESPONSE, "Ambiguous WebDAV directory entry")
        entries[path] = entry
    }
    return entries.values.sortedWith(compareByDescending<WebDavEntry> { it.directory }.thenBy { it.name.lowercase() })
}

private fun Element.children(name: String): List<Element> = buildList {
    val nodes = childNodes
    for (index in 0 until nodes.length) (nodes.item(index) as? Element)?.let {
        if (it.namespaceURI == "DAV:" && it.localName == name) add(it)
    }
}

private class UntrustedCertificateCause(val host: String, val fingerprint: String) : CertificateException("WebDAV server certificate requires explicit trust")

private class WipingByteArrayOutputStream : ByteArrayOutputStream() {
    override fun close() { buf.fill(0); reset() }
}

private fun buildClient(account: WebDavAccount, host: String, timeoutMillis: Long): OkHttpClient {
    require(timeoutMillis > 0)
    val configuredPin = account.trustedCertificateSha256?.replace(":", "")?.lowercase()?.also {
        require(it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' }) { "Invalid certificate fingerprint" }
    }
    val defaults = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as KeyStore?) }
    val delegate = defaults.trustManagers.filterIsInstance<X509TrustManager>().single()
    val manager = object : X509TrustManager {
        override fun getAcceptedIssuers(): Array<X509Certificate> = delegate.acceptedIssuers
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = delegate.checkClientTrusted(chain, authType)
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
            val leaf = chain.firstOrNull() ?: throw CertificateException("Missing server certificate")
            val actual = sha256(leaf.encoded)
            if (configuredPin != null) {
                if (configuredPin != actual) throw UntrustedCertificateCause(host, actual)
                leaf.checkValidity()
            } else try { delegate.checkServerTrusted(chain, authType) }
            catch (_: CertificateException) { throw UntrustedCertificateCause(host, actual) }
        }
    }
    val ssl = SSLContext.getInstance("TLS").apply { init(null, arrayOf(manager), null) }
    val defaultHostnameVerifier = OkHttpClient().hostnameVerifier
    return OkHttpClient.Builder().connectTimeout(timeoutMillis.coerceAtMost(15_000), TimeUnit.MILLISECONDS)
        .readTimeout(timeoutMillis, TimeUnit.MILLISECONDS).writeTimeout(timeoutMillis, TimeUnit.MILLISECONDS)
        .callTimeout(timeoutMillis, TimeUnit.MILLISECONDS).followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).sslSocketFactory(ssl.socketFactory, manager)
        .hostnameVerifier { requestedHost, session ->
            if (requestedHost != host) false
            else if (defaultHostnameVerifier.verify(requestedHost, session)) true
            else {
                val leaf = session.peerCertificates.firstOrNull() as? X509Certificate
                val fingerprint = leaf?.encoded?.let(::sha256)
                if (fingerprint != null && configuredPin == fingerprint) true
                else throw SSLPeerUnverifiedException("WebDAV hostname requires explicit certificate trust").apply {
                    if (fingerprint != null) initCause(UntrustedCertificateCause(host, fingerprint))
                }
            }
        }.build()
}

private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
