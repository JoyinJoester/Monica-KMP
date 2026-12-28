package com.monicapass.kmp.providers.cloud

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class CloudDriveEndpoints(val oneDrive: HttpUrl, val googleDrive: HttpUrl) {
    companion object {
        val official = CloudDriveEndpoints("https://graph.microsoft.com/v1.0/".toHttpUrl(), "https://www.googleapis.com/drive/v3/".toHttpUrl())
    }
}

/** Full-drive operations. App-root sync is deliberately a different transport. */
class DesktopCloudDrive internal constructor(
    private val provider: CloudProvider,
    override val accountIdentity: String,
    private val acquire: suspend () -> CloudAccessGrant,
    private val endpoints: CloudDriveEndpoints = CloudDriveEndpoints.official,
    private val downloadAllowed: (HttpUrl) -> Boolean = ::officialDownload,
    private val client: OkHttpClient = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).connectTimeout(15, TimeUnit.SECONDS).readTimeout(45, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS).build(),
) : CloudDrive {
    constructor(provider: CloudProvider, access: DesktopCloudTokenAccess) : this(provider, access.accountIdentity, access::acquire)

    private val json = Json { ignoreUnknownKeys = true }
    private val google get() = provider == CloudProvider.GOOGLE_DRIVE
    private val base get() = if (google) endpoints.googleDrive else endpoints.oneDrive

    override suspend fun root(): CloudFileMetadata = operation { grant ->
        val url = if (google) api("files", "root").newBuilder().addQueryParameter("fields", GOOGLE_FIELDS).build()
            else api("me", "drive", "root").newBuilder().addQueryParameter("\$select", ONEDRIVE_FIELDS).build()
        metadata(document(get(url, grant)), null)
    }

    override suspend fun stat(key: CloudFileKey): CloudFileMetadata = operation { grant -> stat(key, grant) }

    private suspend fun stat(key: CloudFileKey, grant: CloudAccessGrant): CloudFileMetadata {
        bound(key)
        val url = item(key).newBuilder().addQueryParameter(if (google) "fields" else "\$select", if (google) GOOGLE_FIELDS else ONEDRIVE_FIELDS).build()
        return metadata(document(get(url, grant)), key)
    }

    override suspend fun list(folder: CloudFileKey): List<CloudFileMetadata> = operation { grant ->
        if (stat(folder, grant).kind != CloudFileKind.FOLDER) throw CloudFileException(CloudFileFailure.UNSUPPORTED)
        val first = if (google) api("files").newBuilder()
            .addQueryParameter("q", "'${folder.itemId}' in parents and trashed = false")
            .addQueryParameter("fields", "nextPageToken,incompleteSearch,files($GOOGLE_FIELDS)")
            .addQueryParameter("pageSize", "200").build()
        else item(folder).newBuilder().addPathSegment("children").addQueryParameter("\$select", ONEDRIVE_FIELDS)
            .addQueryParameter("\$top", "200").build()
        var next: HttpUrl? = first
        val cursors = mutableSetOf<String>()
        val found = linkedMapOf<CloudFileKey, CloudFileMetadata>()
        var pages = 0
        while (next != null) {
            currentCoroutineContext().ensureActive(); grant.validate()
            if (++pages > CloudDrive.MAX_LIST_PAGES || !cursors.add(next.toString())) throw CloudFileException(CloudFileFailure.RESOURCE_LIMIT)
            val response = document(get(next, grant))
            if (google && response["incompleteSearch"]?.jsonPrimitive?.booleanOrNull == true) throw CloudFileException(CloudFileFailure.PROTOCOL)
            val entries = response[if (google) "files" else "value"]?.jsonArray ?: throw CloudFileException(CloudFileFailure.PROTOCOL)
            if (entries.size > 1000) throw CloudFileException(CloudFileFailure.RESOURCE_LIMIT)
            for (entry in entries) {
                val objectValue = entry.jsonObject
                val value = metadata(objectValue, null, folder.driveId)
                val parent = if (google) objectValue["parents"]?.jsonArray?.map { it.jsonPrimitive.content }
                    else objectValue["parentReference"]?.jsonObject?.text("id")?.let(::listOf)
                if (parent != null && folder.itemId !in parent) throw CloudFileException(CloudFileFailure.PROTOCOL)
                if (found.put(value.key, value) != null) throw CloudFileException(CloudFileFailure.CONFLICT)
                if (found.size > CloudDrive.MAX_LIST_ITEMS) throw CloudFileException(CloudFileFailure.RESOURCE_LIMIT)
            }
            next = if (google) response.text("nextPageToken")?.let { token ->
                if (token.isBlank() || token.length > 8192 || token.any { it < ' ' }) throw CloudFileException(CloudFileFailure.PROTOCOL)
                first.newBuilder().addQueryParameter("pageToken", token).build()
            } else response.text("@odata.nextLink")?.let { link ->
                if (link.length > 16384) throw CloudFileException(CloudFileFailure.RESOURCE_LIMIT)
                val url = link.toHttpUrl()
                if (!sameOrigin(url, first) || url.encodedPath != first.encodedPath || url.username.isNotEmpty() || url.password.isNotEmpty() || url.fragment != null)
                    throw CloudFileException(CloudFileFailure.PROTOCOL)
                url
            }
        }
        grant.validate()
        found.values.sortedWith(compareBy<CloudFileMetadata> { it.kind != CloudFileKind.FOLDER }.thenBy { it.name.lowercase() }.thenBy { it.key.itemId })
    }

    override suspend fun read(key: CloudFileKey): CloudFileRead = operation { grant ->
        val before = stat(key, grant)
        if (before.kind != CloudFileKind.FILE) throw CloudFileException(CloudFileFailure.UNSUPPORTED)
        if (before.sizeBytes == null || before.sizeBytes > CloudDrive.MAX_FILE_BYTES) throw CloudFileException(CloudFileFailure.RESOURCE_LIMIT)
        val url = if (google) item(key).newBuilder().addQueryParameter("alt", "media").build()
            else item(key).newBuilder().addPathSegment("content").build()
        val initial = get(url, grant, CloudDrive.MAX_FILE_BYTES, redirect = !google)
        val downloaded = if (initial.code == 302) {
            initial.bytes.fill(0)
            val location = initial.location?.takeIf { it.length <= 16384 }?.toHttpUrl() ?: throw CloudFileException(CloudFileFailure.PROTOCOL)
            if (!downloadAllowed(location) || location.username.isNotEmpty() || location.password.isNotEmpty() || location.fragment != null)
                throw CloudFileException(CloudFileFailure.PROTOCOL)
            // This URL is a provider-issued capability. Never send the OAuth bearer to it.
            get(location, grant, CloudDrive.MAX_FILE_BYTES, bearer = false)
        } else initial
        val bytes = downloaded.bytes
        try {
            val after = stat(key, grant)
            if (before != after || bytes.size.toLong() != before.sizeBytes) throw CloudFileException(CloudFileFailure.CONFLICT)
            if (before.etag == null && before.version == null) throw CloudFileException(CloudFileFailure.PROTOCOL)
            if (before.contentMd5 != null && digest("MD5", bytes) != before.contentMd5) throw CloudFileException(CloudFileFailure.CONFLICT)
            grant.validate(); currentCoroutineContext().ensureActive()
            CloudFileRead(after, bytes, digest("SHA-256", bytes))
        } catch (failure: Exception) { bytes.fill(0); throw failure }
    }

    override suspend fun createFolder(parent: CloudFileKey, name: String): CloudFileMetadata = operation { grant ->
        requireFolderName(name)
        if (stat(parent, grant).kind != CloudFileKind.FOLDER) throw CloudFileException(CloudFileFailure.UNSUPPORTED)
        // Google permits duplicate display names. Select by returned ID, never resolve by name.
        // OneDrive's fail policy explicitly refuses replacement of an existing item.
        val body = buildJsonObject {
            put("name", name)
            if (google) {
                put("mimeType", "application/vnd.google-apps.folder")
                putJsonArray("parents") { add(parent.itemId) }
            } else {
                putJsonObject("folder") {}
                put("@microsoft.graph.conflictBehavior", "fail")
            }
        }.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val url = if (google) api("files").newBuilder().addQueryParameter("fields", GOOGLE_FIELDS).build()
            else item(parent).newBuilder().addPathSegment("children").build()
        grant.validate(); currentCoroutineContext().ensureActive()
        val response = request(Request.Builder().url(url).header("Authorization", "Bearer ${grant.account.tokens.accessToken}").post(body).build(), grant, JSON_LIMIT, mutation = true)
        val value = try { metadata(document(response), null, parent.driveId) }
            catch (_: Exception) { throw CloudFileException(CloudFileFailure.WRITE_UNCERTAIN) }
        if (value.kind != CloudFileKind.FOLDER || value.name != name) throw CloudFileException(CloudFileFailure.WRITE_UNCERTAIN)
        value
    }

    override suspend fun createImmutable(parent: CloudFileKey, name: String, bytes: ByteArray) = operation { grant ->
        requireFolderName(name)
        require(bytes.size <= CloudDrive.MAX_FILE_BYTES)
        if (google || stat(parent, grant).kind != CloudFileKind.FOLDER) throw CloudFileException(CloudFileFailure.UNSUPPORTED)
        val url = item(parent).newBuilder().apply {
            setPathSegment(item(parent).pathSize - 1, parent.itemId + ":")
            addPathSegment(name + ":")
            addPathSegment("content")
            addQueryParameter("@microsoft.graph.conflictBehavior", "fail")
        }.build()
        val upload = Request.Builder().url(url).header("Authorization", "Bearer ${grant.account.tokens.accessToken}")
            .header("If-None-Match", "*").put(bytes.toRequestBody("application/octet-stream".toMediaType())).build()
        grant.validate()
        currentCoroutineContext().ensureActive()
        val result = request(upload, grant, JSON_LIMIT, mutation = true)
        val row = try { metadata(document(result), null, parent.driveId) }
            catch (_: Exception) { throw CloudFileException(CloudFileFailure.WRITE_UNCERTAIN) }
        if (result.code != 201 || row.kind != CloudFileKind.FILE || row.name != name || row.sizeBytes != bytes.size.toLong())
            throw CloudFileException(CloudFileFailure.WRITE_UNCERTAIN)
        row
    }

    private fun bound(key: CloudFileKey) {
        if (key.accountIdentity != accountIdentity || (google && key.driveId != GOOGLE_DRIVE_ID)) throw CloudFileException(CloudFileFailure.IDENTITY)
    }

    private fun api(vararg segments: String) = base.newBuilder().apply { segments.forEach(::addPathSegment) }.build()
    private fun item(key: CloudFileKey): HttpUrl {
        bound(key)
        return if (google) api("files", key.itemId) else api("drives", key.driveId, "items", key.itemId)
    }

    private fun metadata(response: JsonObject, expected: CloudFileKey?, driveId: String? = null): CloudFileMetadata {
        val id = response.text("id") ?: throw CloudFileException(CloudFileFailure.PROTOCOL)
        val drive = if (google) GOOGLE_DRIVE_ID else response["parentReference"]?.jsonObject?.text("driveId") ?: driveId
            ?: throw CloudFileException(CloudFileFailure.PROTOCOL)
        val key = CloudFileKey(accountIdentity, drive, id)
        if (expected != null && expected != key || driveId != null && driveId != drive) throw CloudFileException(CloudFileFailure.IDENTITY)
        val mime = response.text("mimeType")
        val kind = when {
            response["remoteItem"] != null || response["deleted"] != null || response["trashed"]?.jsonPrimitive?.booleanOrNull == true -> CloudFileKind.UNSUPPORTED
            google && mime == "application/vnd.google-apps.folder" || !google && response["folder"] != null -> CloudFileKind.FOLDER
            google && (mime == null || mime.startsWith("application/vnd.google-apps.")) -> CloudFileKind.UNSUPPORTED
            google || response["file"] != null -> CloudFileKind.FILE
            else -> CloudFileKind.UNSUPPORTED
        }
        val etag = response.text(if (google) "_httpEtag" else "eTag")?.also {
            if (it.length > 1024 || it.any { c -> c < ' ' || c == '\u007f' }) throw CloudFileException(CloudFileFailure.PROTOCOL)
        }
        val size = response["size"]?.jsonPrimitive?.longOrNull
        if (response["size"] != null && size == null) throw CloudFileException(CloudFileFailure.PROTOCOL)
        val version = response.text("version")?.also {
            if (!it.matches(Regex("[0-9]{1,30}"))) throw CloudFileException(CloudFileFailure.PROTOCOL)
        }
        val md5 = response.text("md5Checksum")?.lowercase()?.also {
            if (!it.matches(Regex("[a-f0-9]{32}"))) throw CloudFileException(CloudFileFailure.PROTOCOL)
        }
        return CloudFileMetadata(key, response.text("name") ?: throw CloudFileException(CloudFileFailure.PROTOCOL), kind, size, etag, version,
            response.text(if (google) "modifiedTime" else "lastModifiedDateTime"), md5)
    }

    private fun document(response: HttpResult): JsonObject = try {
        val value = json.parseToJsonElement(response.bytes.decodeToString(throwOnInvalidSequence = true)).jsonObject
        if (google) JsonObject((value - "_httpEtag") + (response.etag?.let { mapOf("_httpEtag" to JsonPrimitive(it)) } ?: emptyMap())) else value
    } finally { response.bytes.fill(0) }

    private suspend fun get(url: HttpUrl, grant: CloudAccessGrant, limit: Int = JSON_LIMIT, bearer: Boolean = true, redirect: Boolean = false): HttpResult =
        request(Request.Builder().url(url).apply { if (bearer) header("Authorization", "Bearer ${grant.account.tokens.accessToken}") }.get().build(), grant, limit, redirect = redirect)

    private class HttpResult(val code: Int, val bytes: ByteArray, val location: String?, val etag: String?)

    private suspend fun request(value: Request, grant: CloudAccessGrant, limit: Int, mutation: Boolean = false, redirect: Boolean = false): HttpResult {
        grant.validate(); currentCoroutineContext().ensureActive()
        val result = suspendCancellableCoroutine<HttpResult> { continuation ->
            val call = client.newCall(value)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(CloudFileException(if (mutation) CloudFileFailure.WRITE_UNCERTAIN else CloudFileFailure.NETWORK))
                }
                override fun onResponse(call: Call, response: Response) {
                    var bytes: ByteArray? = null
                    try {
                        val result = response.use {
                            if (!it.isSuccessful && !(redirect && it.code == 302)) throw CloudFileException(when (it.code) {
                                401, 403 -> CloudFileFailure.AUTHENTICATION
                                404 -> CloudFileFailure.NOT_FOUND
                                409, 412 -> CloudFileFailure.CONFLICT
                                else -> if (mutation) CloudFileFailure.WRITE_UNCERTAIN else CloudFileFailure.NETWORK
                            })
                            val body = it.body ?: throw CloudFileException(if (mutation) CloudFileFailure.WRITE_UNCERTAIN else CloudFileFailure.PROTOCOL)
                            val bound = if (it.code == 302) 4096 else limit
                            if (body.contentLength() > bound) throw CloudFileException(if (mutation) CloudFileFailure.WRITE_UNCERTAIN else CloudFileFailure.RESOURCE_LIMIT)
                            bytes = body.byteStream().readNBytes(bound + 1)
                            if (bytes!!.size > bound) throw CloudFileException(if (mutation) CloudFileFailure.WRITE_UNCERTAIN else CloudFileFailure.RESOURCE_LIMIT)
                            HttpResult(it.code, bytes!!, it.header("Location"), it.header("ETag"))
                        }
                        // If cancellation wins after resume, dispose the ciphertext buffer as well.
                        continuation.resume(result) { _, cancelled, _ -> cancelled.bytes.fill(0) }
                        bytes = null
                    } catch (error: Exception) {
                        bytes?.fill(0)
                        if (continuation.isActive) continuation.resumeWithException(if (error is CloudFileException) error else CloudFileException(if (mutation) CloudFileFailure.WRITE_UNCERTAIN else CloudFileFailure.PROTOCOL))
                    }
                }
            })
        }
        try { grant.validate(); currentCoroutineContext().ensureActive(); return result }
        catch (failure: Exception) { result.bytes.fill(0); throw failure }
    }

    private suspend fun <T> operation(action: suspend (CloudAccessGrant) -> T): T {
        try {
            currentCoroutineContext().ensureActive()
            val grant = acquire()
            if (grant.account.identity != accountIdentity || grant.account.provider != provider) throw CloudFileException(CloudFileFailure.IDENTITY)
            grant.validate()
            return action(grant)
        } catch (error: CancellationException) { throw error }
        catch (error: CloudFileException) { throw error }
        catch (error: CloudAuthException) { throw error }
        catch (_: Exception) { throw CloudFileException(CloudFileFailure.PROTOCOL) }
    }

    override fun toString() = "DesktopCloudDrive(<redacted>)"

    companion object {
        private const val JSON_LIMIT = 2 * 1024 * 1024
        private const val GOOGLE_DRIVE_ID = "google-my-drive"
        private const val GOOGLE_FIELDS = "id,name,mimeType,size,version,md5Checksum,modifiedTime,parents,trashed,shortcutDetails"
        private const val ONEDRIVE_FIELDS = "id,name,size,eTag,cTag,lastModifiedDateTime,folder,file,parentReference,remoteItem,deleted"
    }
}

private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull
private fun digest(algorithm: String, bytes: ByteArray) = MessageDigest.getInstance(algorithm).digest(bytes).joinToString("") { "%02x".format(it) }
private fun sameOrigin(a: HttpUrl, b: HttpUrl) = a.scheme == b.scheme && a.host == b.host && a.port == b.port
private fun officialDownload(url: HttpUrl): Boolean = url.scheme == "https" && url.port == 443 &&
    listOf("1drv.com", "onedrive.com", "sharepoint.com", "sharepoint.cn").any { url.host == it || url.host.endsWith(".$it") }
private fun requireFolderName(name: String) {
    require(name.isNotBlank() && name == name.trim() && name.length <= 255 && name != "." && name != ".." &&
        name.none { it < ' ' || it == '\u007f' || it in "/\\:*?\"<>|" } && !name.endsWith('.'))
}
