package com.monicapass.kmp.platform

data class UpdateRelease(
    val currentVersion: String,
    val latestVersion: String,
    val releaseName: String?,
    val releaseUrl: String,
    val assetName: String?,
    val downloadUrl: String?,
    val releaseNotes: String?,
    val channelAvailable: Boolean = true,
) {
    val isUpdateAvailable: Boolean
        get() = channelAvailable && downloadUrl != null && compareReleaseVersions(latestVersion, currentVersion) > 0
}

enum class UpdatePlatform { WINDOWS_X64, ANDROID, LINUX_X64, LINUX_ARM64, MACOS_X64, MACOS_ARM64 }

interface UpdateDelivery {
    val isAvailable: Boolean
    suspend fun checkLatestRelease(currentVersion: String): Result<UpdateRelease>
}

object UnavailableUpdateDelivery : UpdateDelivery {
    override val isAvailable: Boolean = false
    override suspend fun checkLatestRelease(currentVersion: String): Result<UpdateRelease> =
        Result.failure(IllegalStateException("Update delivery is unavailable"))
}

fun compareReleaseVersions(candidate: String, current: String): Int {
    val left = releaseVersion(candidate)
    val right = releaseVersion(current)
    fun numeric(a: String, b: String): Int = a.length.compareTo(b.length).takeIf { it != 0 } ?: a.compareTo(b)
    for (index in 0..2) {
        val result = numeric(left.first[index], right.first[index])
        if (result != 0) return result
    }
    val a = left.second; val b = right.second
    if (a.isEmpty() || b.isEmpty()) return (if (a.isEmpty()) 1 else 0).compareTo(if (b.isEmpty()) 1 else 0)
    for (index in 0 until minOf(a.size, b.size)) {
        val an = a[index].all(Char::isDigit); val bn = b[index].all(Char::isDigit)
        val result = when {
            an && bn -> numeric(a[index], b[index])
            an != bn -> if (an) -1 else 1
            else -> a[index].compareTo(b[index])
        }
        if (result != 0) return result
    }
    return a.size.compareTo(b.size)
}

internal fun isStableReleaseVersion(value: String): Boolean = releaseVersion(value).second.isEmpty()

private fun releaseVersion(value: String): Pair<List<String>, List<String>> {
    val match = Regex("^v?(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(?:\\.(0|[1-9][0-9]*))?(?:-([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?(?:\\+[0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*)?$")
        .matchEntire(value) ?: throw IllegalArgumentException("Invalid release version")
    val pre = match.groupValues[4].takeIf(String::isNotEmpty)?.split('.').orEmpty()
    require(pre.none { it.length > 1 && it[0] == '0' && it.all(Char::isDigit) }) { "Invalid prerelease version" }
    return listOf(match.groupValues[1], match.groupValues[2], match.groupValues[3].ifEmpty { "0" }) to pre
}
