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

internal fun currentDesktopUpdatePlatform(os: String = System.getProperty("os.name"), architecture: String = System.getProperty("os.arch")): UpdatePlatform {
    require(architecture.lowercase() in setOf("amd64", "x86_64", "arm64", "aarch64")) { "Unsupported desktop architecture" }
    val arm = architecture.lowercase() in setOf("arm64", "aarch64")
    return when {
        os.startsWith("Windows") && !arm -> UpdatePlatform.WINDOWS_X64
        os == "Linux" -> if (arm) UpdatePlatform.LINUX_ARM64 else UpdatePlatform.LINUX_X64
        os == "Mac OS X" || os == "Darwin" -> if (arm) UpdatePlatform.MACOS_ARM64 else UpdatePlatform.MACOS_X64
        else -> error("Unsupported desktop update platform")
    }
}

private fun assetArchitecture(name: String): String? {
    val tokens = Regex("(?<![A-Za-z0-9])(x86_64|x64|amd64|arm64|aarch64|i386|i686|armv7|x86)(?![A-Za-z0-9])")
        .findAll(name.lowercase()).map { it.value }.toList()
    val x64 = tokens.any { it in setOf("x64", "x86_64", "amd64") }
    val arm = tokens.any { it in setOf("arm64", "aarch64") }
    val other = tokens.any { it in setOf("i386", "i686", "armv7", "x86") }
    return if (x64 && !arm && !other) "x64" else if (arm && !x64 && !other) "arm64" else null
}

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
    private val json: Json = Json { ignoreUnknownKeys = true },
    private val platform: UpdatePlatform = currentDesktopUpdatePlatform(),
) : UpdateDelivery {
    override val isAvailable: Boolean = true

    override suspend fun checkLatestRelease(currentVersion: String): Result<UpdateRelease> = try {
        Result.success(checkRelease(currentVersion))
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        Result.failure(failure)
    }

    private suspend fun checkRelease(currentVersion: String): UpdateRelease {
        compareReleaseVersions(currentVersion, currentVersion)
        val repository = com.monicapass.kmp.KmpBuildInfo.RELEASE_REPOSITORY
        val releaseBase = "https://github.com/$repository/releases"
        val request = UpdateHttpRequest(
            method = "GET",
            url = "https://api.github.com/repos/$repository/releases/latest",
            headers = mapOf(
                "Accept" to "application/vnd.github+json",
                "User-Agent" to "Monica-KMP",
            ),
        )
        val response = transport.execute(request)
        // GitHub also returns 404 for private/unavailable repositories: do not call this up-to-date.
        if (response.statusCode == 404) return UpdateRelease(currentVersion, currentVersion, null,
            releaseBase, null, null, null, channelAvailable = false)
        require(response.statusCode in 200..299) { "GitHub Releases request failed: HTTP ${response.statusCode}" }
        require(response.body.isNotEmpty()) { "GitHub Releases response is empty" }
        val release = json.decodeFromString(GitHubRelease.serializer(), response.body.decodeToString())
        val latestVersion = release.tagName
        require(!release.draft && !release.prerelease && isStableReleaseVersion(latestVersion)) { "A stable KMP release is required" }
        require(release.htmlUrl == "$releaseBase/tag/$latestVersion") { "Unexpected release repository or tag" }
        val asset = release.assets.filter { asset ->
            val name = asset.name.lowercase()
            val kmp = name.contains("monica") && name.contains("kmp")
            val matches = when (platform) {
                UpdatePlatform.WINDOWS_X64 -> kmp && name.endsWith(".msi") &&
                    !Regex("(?:^|[-_. ])(?:arm64|aarch64|x86|i386)(?:[-_. ]|$)").containsMatchIn(name)
                UpdatePlatform.ANDROID -> kmp && name.endsWith(".apk") &&
                    (name.contains("universal") || !Regex("(?:arm64|armeabi|x86|aarch64)").containsMatchIn(name))
                UpdatePlatform.LINUX_X64 -> kmp && name.endsWith(".deb") && assetArchitecture(name) == "x64"
                UpdatePlatform.LINUX_ARM64 -> kmp && name.endsWith(".deb") && assetArchitecture(name) == "arm64"
                UpdatePlatform.MACOS_X64 -> kmp && name.endsWith(".dmg") && assetArchitecture(name) == "x64"
                UpdatePlatform.MACOS_ARM64 -> kmp && name.endsWith(".dmg") && assetArchitecture(name) == "arm64"
            }
            matches && asset.size > 0 && trustedAssetUrl(asset.downloadUrl, "$releaseBase/download/$latestVersion/", asset.name)
        }.singleOrNull()
        return UpdateRelease(
            currentVersion = currentVersion,
            latestVersion = latestVersion,
            releaseName = release.name?.takeIf(String::isNotBlank),
            releaseUrl = release.htmlUrl,
            assetName = asset?.name,
            downloadUrl = asset?.downloadUrl,
            releaseNotes = release.body?.takeIf(String::isNotBlank),
        )
    }

    private fun trustedAssetUrl(value: String, prefix: String, name: String): Boolean = runCatching {
        val uri = URI(value)
        uri.scheme == "https" && uri.host == "github.com" && uri.port == -1 && uri.userInfo == null &&
            uri.rawQuery == null && uri.rawFragment == null && uri.path == URI(prefix).path + name &&
            name.isNotBlank() && name.none { it == '/' || it == '\\' || it.isISOControl() } && name !in setOf(".", "..")
    }.getOrDefault(false)

    companion object {
        fun forAndroid(): JvmUpdateDelivery = JvmUpdateDelivery(platform = UpdatePlatform.ANDROID)
    }
}

@Serializable
private data class GitHubRelease(
    @SerialName("tag_name") val tagName: String,
    @SerialName("html_url") val htmlUrl: String,
    val name: String? = null,
    val body: String? = null,
    val assets: List<GitHubReleaseAsset> = emptyList(),
    val draft: Boolean = false,
    val prerelease: Boolean = false,
)

@Serializable
private data class GitHubReleaseAsset(
    val name: String,
    @SerialName("browser_download_url") val downloadUrl: String,
    @SerialName("content_type") val contentType: String? = null,
    val size: Long = 0,
)
