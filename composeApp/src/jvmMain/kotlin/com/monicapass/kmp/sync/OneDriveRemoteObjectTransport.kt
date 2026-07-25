package com.monicapass.kmp.sync

import java.net.HttpURLConnection
import java.net.URI
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class OneDriveRemoteObjectTransport(
    private val accessToken: suspend () -> String,
    graphBaseUrl: String = "https://graph.microsoft.com/v1.0/",
    private val allowInsecureHttp: Boolean = false,
    private val connectTimeoutMillis: Int = 15_000,
    private val readTimeoutMillis: Int = 60_000,
    private val maxReadBytes: Int = 256 * 1024 * 1024,
) : RemoteObjectTransport {
    private val json = Json { ignoreUnknownKeys = true }
    private val graphBase = URI(if (graphBaseUrl.endsWith('/')) graphBaseUrl else "$graphBaseUrl/").also { uri ->
        require(uri.scheme == "https" || allowInsecureHttp && uri.scheme == "http") { "Microsoft Graph endpoint must use HTTPS" }
    }

    override suspend fun read(path: RemoteObjectPath, ifNoneMatch: String?): RemoteReadResult = withContext(Dispatchers.IO) {
        val metadataResponse = graphRequest("GET", metadataUri(path))
        if (metadataResponse.code == 404) return@withContext RemoteReadResult.Missing
        metadataResponse.requireSuccess("OneDrive metadata read failed")
        val metadataJson = metadataResponse.jsonObject(json)
        val metadata = metadataJson.toMetadata()
        if (ifNoneMatch != null && ifNoneMatch == metadata.etag) {
            return@withContext RemoteReadResult.NotModified(metadata)
        }
        val downloadUrl = metadataJson.string("@microsoft.graph.downloadUrl")
            .takeIf(String::isNotBlank) ?: throw RemoteTransportException(null, false, "OneDrive download URL is missing")
        val download = rawRequest("GET", URI(downloadUrl), authorization = null)
        download.requireSuccess("OneDrive content download failed")
        if (download.bytes.size > maxReadBytes) throw RemoteTransportException(download.code, false, "Remote object is too large")
        RemoteReadResult.Found(RemoteObject(download.bytes, metadata.copy(sizeBytes = download.bytes.size.toLong())))
    }

    override suspend fun write(
        path: RemoteObjectPath,
        bytes: ByteArray,
        condition: RemoteWriteCondition,
    ): RemoteWriteResult = withContext(Dispatchers.IO) {
        if (bytes.size <= SIMPLE_UPLOAD_LIMIT) {
            val response = graphRequest("PUT", contentUri(path), condition, bytes, "application/octet-stream")
            response.toWriteResult(bytes.size.toLong(), "OneDrive upload failed")
        } else {
            uploadLarge(path, bytes, condition)
        }
    }

    override suspend fun delete(path: RemoteObjectPath, condition: RemoteWriteCondition): RemoteWriteResult = withContext(Dispatchers.IO) {
        val response = graphRequest("DELETE", metadataUri(path), condition)
        when (response.code) {
            200, 202, 204, 404 -> RemoteWriteResult.Written(RemoteObjectMetadata(response.header("ETag"), 0))
            409, 412 -> RemoteWriteResult.Conflict(response.metadataOrNull())
            else -> throw response.failure("OneDrive delete failed")
        }
    }

    private suspend fun uploadLarge(
        path: RemoteObjectPath,
        bytes: ByteArray,
        condition: RemoteWriteCondition,
    ): RemoteWriteResult {
        val behavior = if (condition == RemoteWriteCondition.MustNotExist) "fail" else "replace"
        val body = """{"item":{"@microsoft.graph.conflictBehavior":"$behavior"}}""".encodeToByteArray()
        val session = graphRequest("POST", uploadSessionUri(path), condition, body, "application/json")
        if (session.code in setOf(409, 412)) return RemoteWriteResult.Conflict(session.metadataOrNull())
        session.requireSuccess("OneDrive upload session creation failed")
        val uploadUrl = session.jsonObject(json).string("uploadUrl")
        require(uploadUrl.isNotBlank()) { "OneDrive upload session URL is missing" }
        var offset = 0
        var finalResponse: HttpResult? = null
        while (offset < bytes.size) {
            val endExclusive = minOf(offset + UPLOAD_CHUNK_BYTES, bytes.size)
            val chunk = bytes.copyOfRange(offset, endExclusive)
            val headers = mapOf("Content-Range" to "bytes $offset-${endExclusive - 1}/${bytes.size}")
            val response = rawRequest("PUT", URI(uploadUrl), null, chunk, "application/octet-stream", headers)
            if (response.code !in setOf(200, 201, 202)) throw response.failure("OneDrive chunk upload failed")
            finalResponse = response
            offset = endExclusive
        }
        val result = checkNotNull(finalResponse)
        if (result.code == 202) throw RemoteTransportException(202, true, "OneDrive upload session did not finalize")
        return RemoteWriteResult.Written(result.jsonObject(json).toMetadata(bytes.size.toLong()))
    }

    private suspend fun graphRequest(
        method: String,
        uri: URI,
        condition: RemoteWriteCondition? = null,
        body: ByteArray? = null,
        contentType: String? = null,
    ): HttpResult {
        val token = accessToken().trim()
        require(token.isNotBlank()) { "OneDrive access token is empty" }
        return rawRequest(method, uri, "Bearer $token", body, contentType, condition.headers())
    }

    private fun rawRequest(
        method: String,
        uri: URI,
        authorization: String?,
        body: ByteArray? = null,
        contentType: String? = null,
        headers: Map<String, String> = emptyMap(),
    ): HttpResult {
        require(uri.scheme == "https" || allowInsecureHttp && uri.scheme == "http") { "OneDrive request must use HTTPS" }
        val connection = uri.toURL().openConnection() as HttpURLConnection
        connection.requestMethod = method
        connection.instanceFollowRedirects = false
        connection.connectTimeout = connectTimeoutMillis
        connection.readTimeout = readTimeoutMillis
        connection.useCaches = false
        connection.setRequestProperty("Accept", "application/json")
        authorization?.let { connection.setRequestProperty("Authorization", it) }
        headers.forEach(connection::setRequestProperty)
        if (body != null) {
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(body.size)
            contentType?.let { connection.setRequestProperty("Content-Type", it) }
            connection.outputStream.use { it.write(body) }
        }
        val code = connection.responseCode
        val stream = if (code in 200..299) connection.inputStream else connection.errorStream
        val responseBytes = stream?.use { it.readBytesLimitedOneDrive(maxReadBytes) } ?: ByteArray(0)
        val result = HttpResult(code, connection.headerFields.filterKeys { it != null }, responseBytes)
        connection.disconnect()
        return result
    }

    private fun metadataUri(path: RemoteObjectPath): URI = graphUri(path, "")
    private fun contentUri(path: RemoteObjectPath): URI = graphUri(path, ":/content")
    private fun uploadSessionUri(path: RemoteObjectPath): URI = graphUri(path, ":/createUploadSession")
    private fun graphUri(path: RemoteObjectPath, suffix: String): URI {
        val encoded = path.value.replace('\\', '/').split('/').filter(String::isNotBlank)
            .joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        return URI(graphBase.toString() + "me/drive/special/approot:/$encoded$suffix")
    }

    private data class HttpResult(
        val code: Int,
        val headers: Map<String?, List<String>>,
        val bytes: ByteArray,
    ) {
        fun header(name: String): String? = headers.entries.firstOrNull { it.key?.equals(name, true) == true }?.value?.firstOrNull()
        fun jsonObject(json: Json): JsonObject = if (bytes.isEmpty()) JsonObject(emptyMap()) else json.parseToJsonElement(bytes.decodeToString()).jsonObject
        fun requireSuccess(message: String) {
            if (code !in 200..299) throw failure(message)
        }
        fun failure(message: String) = RemoteTransportException(code, code == 408 || code == 429 || code in 500..599, "$message with HTTP $code")
        fun metadataOrNull(): RemoteObjectMetadata? = header("ETag")?.let { RemoteObjectMetadata(it, 0) }
        fun toWriteResult(size: Long, message: String): RemoteWriteResult = when (code) {
            200, 201, 202, 204 -> RemoteWriteResult.Written(jsonObject(Json { ignoreUnknownKeys = true }).toMetadata(size))
            409, 412 -> RemoteWriteResult.Conflict(metadataOrNull())
            else -> throw failure(message)
        }
    }

    private companion object {
        const val SIMPLE_UPLOAD_LIMIT = 4 * 1024 * 1024
        const val UPLOAD_CHUNK_BYTES = 10 * 320 * 1024
    }
}

private fun RemoteWriteCondition?.headers(): Map<String, String> = when (this) {
    RemoteWriteCondition.MustNotExist -> mapOf("If-None-Match" to "*")
    is RemoteWriteCondition.EtagMatches -> mapOf("If-Match" to etag)
    RemoteWriteCondition.Unconditional, null -> emptyMap()
}

private fun JsonObject.string(name: String): String = this[name]?.jsonPrimitive?.contentOrNull.orEmpty()
private fun JsonObject.toMetadata(fallbackSize: Long = 0): RemoteObjectMetadata = RemoteObjectMetadata(
    etag = string("eTag").takeIf(String::isNotBlank),
    sizeBytes = string("size").toLongOrNull() ?: fallbackSize,
    modifiedAtEpochMillis = string("lastModifiedDateTime").takeIf(String::isNotBlank)?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() },
    contentHash = (this["file"] as? JsonObject)?.get("hashes")?.jsonObject?.string("sha256Hash")?.takeIf(String::isNotBlank),
)

private fun java.io.InputStream.readBytesLimitedOneDrive(maxBytes: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    var total = 0
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        total += count
        if (total > maxBytes) throw RemoteTransportException(null, false, "OneDrive response is too large")
        output.write(buffer, 0, count)
    }
    return output.toByteArray()
}
