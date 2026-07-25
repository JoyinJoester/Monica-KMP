package com.monicapass.kmp.sync

import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun interface RemoteAuthorizationProvider {
    suspend fun authorizationHeader(): String?
}

fun basicAuthorization(username: String, password: String): RemoteAuthorizationProvider {
    require(username.isNotBlank()) { "WebDAV username cannot be blank" }
    val token = Base64.getEncoder().encodeToString("$username:$password".toByteArray(StandardCharsets.UTF_8))
    return RemoteAuthorizationProvider { "Basic $token" }
}

fun bearerAuthorization(tokenProvider: suspend () -> String): RemoteAuthorizationProvider =
    RemoteAuthorizationProvider {
        tokenProvider().trim().takeIf(String::isNotBlank)?.let { "Bearer $it" }
            ?: error("Access token is empty")
    }

class RemoteTransportException(
    val statusCode: Int?,
    val retryable: Boolean,
    message: String,
) : Exception(message)

class WebDavRemoteObjectTransport(
    baseUrl: String,
    private val authorization: RemoteAuthorizationProvider = RemoteAuthorizationProvider { null },
    private val allowInsecureHttp: Boolean = false,
    private val connectTimeoutMillis: Int = 15_000,
    private val readTimeoutMillis: Int = 60_000,
    private val maxReadBytes: Int = 256 * 1024 * 1024,
    private val createParentCollections: Boolean = true,
) : RemoteObjectTransport {
    private val baseUri = URI(baseUrl.ensureTrailingSlash()).also { uri ->
        require(uri.scheme.equals("https", ignoreCase = true) || allowInsecureHttp && uri.scheme.equals("http", ignoreCase = true)) {
            "WebDAV endpoint must use HTTPS"
        }
        require(!uri.host.isNullOrBlank()) { "WebDAV endpoint host is missing" }
        require(uri.userInfo == null) { "Credentials must not be embedded in the WebDAV URL" }
    }

    override suspend fun read(path: RemoteObjectPath, ifNoneMatch: String?): RemoteReadResult = withContext(Dispatchers.IO) {
        request("GET", objectUri(path), ifNoneMatch = ifNoneMatch).use { response ->
            when (response.code) {
                HttpURLConnection.HTTP_OK -> {
                    val declaredSize = response.connection.contentLengthLong
                    if (declaredSize > maxReadBytes) throw RemoteTransportException(response.code, false, "Remote object is too large")
                    val bytes = response.connection.inputStream.use { input -> input.readBytesLimited(maxReadBytes) }
                    RemoteReadResult.Found(RemoteObject(bytes, response.metadata(bytes.size.toLong())))
                }
                HttpURLConnection.HTTP_NOT_MODIFIED -> RemoteReadResult.NotModified(response.metadata())
                HttpURLConnection.HTTP_NOT_FOUND -> RemoteReadResult.Missing
                else -> throw response.failure("WebDAV read failed")
            }
        }
    }

    override suspend fun write(
        path: RemoteObjectPath,
        bytes: ByteArray,
        condition: RemoteWriteCondition,
    ): RemoteWriteResult = withContext(Dispatchers.IO) {
        if (createParentCollections) ensureParents(path)
        request("PUT", objectUri(path), condition = condition, body = bytes).use { response ->
            when (response.code) {
                HttpURLConnection.HTTP_OK, HttpURLConnection.HTTP_CREATED, HttpURLConnection.HTTP_NO_CONTENT ->
                    RemoteWriteResult.Written(response.metadata(bytes.size.toLong()))
                HttpURLConnection.HTTP_CONFLICT, HttpURLConnection.HTTP_PRECON_FAILED ->
                    RemoteWriteResult.Conflict(response.metadataOrNull())
                else -> throw response.failure("WebDAV write failed")
            }
        }
    }

    override suspend fun delete(path: RemoteObjectPath, condition: RemoteWriteCondition): RemoteWriteResult = withContext(Dispatchers.IO) {
        request("DELETE", objectUri(path), condition = condition).use { response ->
            when (response.code) {
                HttpURLConnection.HTTP_OK, HttpURLConnection.HTTP_ACCEPTED, HttpURLConnection.HTTP_NO_CONTENT,
                HttpURLConnection.HTTP_NOT_FOUND -> RemoteWriteResult.Written(response.metadata())
                HttpURLConnection.HTTP_CONFLICT, HttpURLConnection.HTTP_PRECON_FAILED ->
                    RemoteWriteResult.Conflict(response.metadataOrNull())
                else -> throw response.failure("WebDAV delete failed")
            }
        }
    }

    private suspend fun ensureParents(path: RemoteObjectPath) {
        val segments = path.value.replace('\\', '/').split('/').filter(String::isNotBlank).dropLast(1)
        var current = ""
        for (segment in segments) {
            current += "${encodeSegment(segment)}/"
            request("MKCOL", baseUri.resolve(current)).use { response ->
                if (response.code !in setOf(HttpURLConnection.HTTP_CREATED, HttpURLConnection.HTTP_OK, HttpURLConnection.HTTP_NO_CONTENT, HttpURLConnection.HTTP_BAD_METHOD)) {
                    throw response.failure("WebDAV collection creation failed")
                }
            }
        }
    }

    private suspend fun request(
        method: String,
        uri: URI,
        ifNoneMatch: String? = null,
        condition: RemoteWriteCondition? = null,
        body: ByteArray? = null,
    ): HttpResponse {
        val authHeader = authorization.authorizationHeader()
        val connection = uri.toURL().openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.requestMethod = method
        connection.connectTimeout = connectTimeoutMillis
        connection.readTimeout = readTimeoutMillis
        connection.useCaches = false
        connection.setRequestProperty("Accept", "application/octet-stream")
        if (authHeader != null) connection.setRequestProperty("Authorization", authHeader)
        ifNoneMatch?.let { connection.setRequestProperty("If-None-Match", it) }
        when (condition) {
            RemoteWriteCondition.MustNotExist -> connection.setRequestProperty("If-None-Match", "*")
            is RemoteWriteCondition.EtagMatches -> connection.setRequestProperty("If-Match", condition.etag)
            RemoteWriteCondition.Unconditional, null -> Unit
        }
        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/octet-stream")
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
        }
        return HttpResponse(connection, connection.responseCode)
    }

    private fun objectUri(path: RemoteObjectPath): URI {
        val encoded = path.value.replace('\\', '/').split('/').filter(String::isNotBlank).joinToString("/") { encodeSegment(it) }
        return baseUri.resolve(encoded)
    }

    private class HttpResponse(val connection: HttpURLConnection, val code: Int) : AutoCloseable {
        fun metadata(fallbackSize: Long = 0): RemoteObjectMetadata = RemoteObjectMetadata(
            etag = connection.getHeaderField("ETag"),
            sizeBytes = connection.contentLengthLong.takeIf { it >= 0 } ?: fallbackSize,
            modifiedAtEpochMillis = connection.getHeaderField("Last-Modified")?.let(::parseHttpDate),
            contentHash = connection.getHeaderField("X-Content-SHA256") ?: connection.getHeaderField("Digest"),
        )

        fun metadataOrNull(): RemoteObjectMetadata? =
            if (connection.headerFields.isNullOrEmpty()) null else metadata()

        fun failure(prefix: String): RemoteTransportException {
            connection.errorStream?.close()
            val retryable = code == 408 || code == 425 || code == 429 || code in 500..599
            return RemoteTransportException(code, retryable, "$prefix with HTTP $code")
        }

        override fun close() {
            runCatching { connection.inputStream?.close() }
            runCatching { connection.errorStream?.close() }
            connection.disconnect()
        }
    }
}

private fun String.ensureTrailingSlash(): String = if (endsWith('/')) this else "$this/"
private fun encodeSegment(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20")
private fun parseHttpDate(value: String): Long? = runCatching {
    ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
}.getOrNull()

private fun java.io.InputStream.readBytesLimited(maxBytes: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    var total = 0
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        total += count
        if (total > maxBytes) throw RemoteTransportException(null, false, "Remote object is too large")
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}
