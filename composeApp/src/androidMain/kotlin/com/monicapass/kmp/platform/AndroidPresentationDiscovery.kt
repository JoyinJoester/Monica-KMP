package com.monicapass.kmp.platform

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.IDN
import java.net.InetAddress
import java.net.URI
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AndroidPresentationDiscovery(context: Context) : PresentationDiscovery {
    private val appContext = context.applicationContext
    private val packageManager = appContext.packageManager
    private val labelCache = linkedMapOf<String, String>()

    override val isAppDiscoveryAvailable: Boolean = true
    override val isFaviconDiscoveryAvailable: Boolean = true

    override suspend fun findApps(query: String, limit: Int): List<DiscoveredApp> = withContext(Dispatchers.IO) {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val activities = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.queryIntentActivities(
                launcherIntent,
                PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            packageManager.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
        }
        val normalized = query.trim().lowercase()
        activities.asSequence()
            .mapNotNull { info ->
                val packageName = info.activityInfo?.packageName?.trim().orEmpty()
                if (packageName.isBlank()) return@mapNotNull null
                val label = labelCache.getOrPut(packageName) {
                    runCatching { info.loadLabel(packageManager).toString().trim() }
                        .getOrDefault(packageName)
                }
                DiscoveredApp(packageName, label)
            }
            .distinctBy(DiscoveredApp::packageName)
            .filter { normalized.isBlank() || it.label.lowercase().contains(normalized) || it.packageName.lowercase().contains(normalized) }
            .sortedWith(compareBy<DiscoveredApp> { it.label.lowercase() }.thenBy(DiscoveredApp::packageName))
            .take(limit.coerceIn(1, 100))
            .toList()
    }

    override suspend fun findFavicon(website: String): DiscoveredFavicon? = withContext(Dispatchers.IO) {
        val input = website.trim()
        if (input.isBlank()) return@withContext null
        val uri = runCatching { URI(if ("://" in input) input else "https://$input") }.getOrNull()
            ?: return@withContext null
        if (!uri.scheme.equals("https", ignoreCase = true)) return@withContext null
        val host = uri.host?.trimEnd('.')?.let { IDN.toASCII(it).lowercase() }
            ?.takeIf(String::isNotBlank) ?: return@withContext null
        if (!isPublicHost(host)) return@withContext null
        val iconUrl = URI("https", null, host, uri.port, "/favicon.ico", null, null).toString()
        val cacheDir = appContext.cacheDir.resolve("favicons").also { it.mkdirs() }
        val cacheFile = cacheDir.resolve(sha256Hex(host) + ".ico")
        if (!cacheFile.isFile || System.currentTimeMillis() - cacheFile.lastModified() > CACHE_TTL_MILLIS) {
            val connection = URI(iconUrl).toURL().openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 5_000
                connection.readTimeout = 8_000
                connection.setRequestProperty("Accept", "image/*")
                if (connection.responseCode != HttpURLConnection.HTTP_OK) return@withContext null
                val contentType = connection.contentType.orEmpty().substringBefore(';').lowercase()
                if (!contentType.startsWith("image/")) return@withContext null
                val declaredSize = connection.contentLengthLong
                if (declaredSize > MAX_ICON_BYTES) return@withContext null
                val bytes = connection.inputStream.use { it.readLimited(MAX_ICON_BYTES) }
                if (bytes.isEmpty()) return@withContext null
                cacheFile.outputStream().use { it.write(bytes) }
                cacheDir.listFiles().orEmpty()
                    .sortedByDescending { it.lastModified() }
                    .drop(MAX_CACHE_ENTRIES)
                    .forEach { it.delete() }
            } finally {
                connection.disconnect()
            }
        }
        DiscoveredFavicon(host, iconUrl)
    }

    private fun isPublicHost(host: String): Boolean {
        if (host == "localhost" || !host.contains('.')) return false
        return runCatching {
            val addresses = InetAddress.getAllByName(host)
            addresses.isNotEmpty() && addresses.all { address ->
                !address.isAnyLocalAddress && !address.isLoopbackAddress && !address.isLinkLocalAddress &&
                    !address.isSiteLocalAddress && !address.isMulticastAddress
            }
        }.getOrDefault(false)
    }

    private fun sha256Hex(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray())
        .joinToString("") { byte -> "%02x".format(byte) }

    private fun java.io.InputStream.readLimited(maxBytes: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0
        while (true) {
            val count = read(buffer)
            if (count < 0) break
            total += count
            if (total > maxBytes) return ByteArray(0)
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private companion object {
        const val MAX_ICON_BYTES = 256 * 1024
        const val MAX_CACHE_ENTRIES = 128
        const val CACHE_TTL_MILLIS = 7L * 24 * 60 * 60 * 1000
    }
}
