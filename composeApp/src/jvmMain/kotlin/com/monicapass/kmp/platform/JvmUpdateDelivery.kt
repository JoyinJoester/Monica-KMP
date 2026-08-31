package com.monicapass.kmp.platform

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal data class UpdateHttpRequest(
    val method: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
)

internal data class UpdateHttpResponse(
    val statusCode: Int,
    val body: ByteArray = ByteArray(0),
)

internal fun interface UpdateHttpTransport {
    suspend fun execute(request: UpdateHttpRequest): UpdateHttpResponse
}

private class JvmUpdateHttpTransport(
    private val maxResponseBytes: Int = 2 * 1024 * 1024,
) : UpdateHttpTransport {
    override suspend fun execute(request: UpdateHttpRequest): UpdateHttpResponse = withContext(Dispatchers.IO) {
        val uri = URI(request.url)
        require(uri.scheme.equals("https", ignoreCase = true) && uri.host == "api.github.com") {
            "Update checks require api.github.com over HTTPS"
        }
        require(uri.userInfo == null) { "Update URL must not contain credentials" }
        val connection = URL(request.url).openConnection() as? HttpURLConnection
            ?: error("Current platform does not support update checks")
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.requestMethod = request.method
            request.headers.forEach(connection::setRequestProperty)
            val status = connection.responseCode
            val stream = if (status in 200..399) connection.inputStream else connection.errorStream
            val output = ByteArrayOutputStream()
            stream?.use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    require(total <= maxResponseBytes) { "Update response is too large" }
                    output.write(buffer, 0, read)
                }
            }
            UpdateHttpResponse(status, output.toByteArray())
        } catch (failure: CancellationException) {
            throw failure
        } finally {
            connection.disconnect()
        }
    }
}

class JvmUpdateDelivery internal constructor(
    private val transport: UpdateHttpTransport = JvmUpdateHttpTransport(),
    private val json: Json = Json { ignoreUnknownKeys = true; isLenient = true },
) : UpdateDelivery {
    override val isAvailable: Boolean = true

    override suspend fun checkLatestRelease(currentVersion: String): Result<UpdateRelease> = runCatching {
        val request = UpdateHttpRequest(
            method = "GET",
            url = RELEASE_API_URL,
            headers = mapOf(
                "Accept" to "application/vnd.github+json",
                "User-Agent" to "Monica-KMP",
            ),
        )
        val response = transport.execute(request)
        require(response.statusCode in 200..299) { "GitHub Releases request failed: HTTP ${response.statusCode}" }
        require(response.body.isNotEmpty()) { "GitHub Releases response is empty" }
        val release = json.decodeFromString(GitHubRelease.serializer(), response.body.decodeToString())
        val latestVersion = release.tagName.trim()
        require(latestVersion.isNotBlank() && release.htmlUrl.startsWith("https://github.com/")) {
            "GitHub release response is invalid"
        }
        val apk = release.assets.firstOrNull { asset ->
            asset.name.endsWith(".apk", ignoreCase = true) ||
                asset.contentType.equals("application/vnd.android.package-archive", ignoreCase = true)
        }
        UpdateRelease(
            currentVersion = currentVersion,
            latestVersion = latestVersion,
            releaseName = release.name?.takeIf(String::isNotBlank),
            releaseUrl = release.htmlUrl,
            apkAssetName = apk?.name,
            apkDownloadUrl = apk?.downloadUrl,
            releaseNotes = release.body?.takeIf(String::isNotBlank),
        )
    }

    private companion object {
        const val RELEASE_API_URL = "https://api.github.com/repos/Monica-Pass/Monica/releases/latest"
    }
}

@Serializable
private data class GitHubRelease(
    @SerialName("tag_name") val tagName: String,
    @SerialName("html_url") val htmlUrl: String,
    val name: String? = null,
    val body: String? = null,
    val assets: List<GitHubReleaseAsset> = emptyList(),
)

@Serializable
private data class GitHubReleaseAsset(
    val name: String,
    @SerialName("browser_download_url") val downloadUrl: String,
    @SerialName("content_type") val contentType: String? = null,
)
