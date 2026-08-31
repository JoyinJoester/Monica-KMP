package com.monicapass.kmp.platform

data class UpdateRelease(
    val currentVersion: String,
    val latestVersion: String,
    val releaseName: String?,
    val releaseUrl: String,
    val apkAssetName: String?,
    val apkDownloadUrl: String?,
    val releaseNotes: String?,
) {
    val isUpdateAvailable: Boolean
        get() = compareReleaseVersions(latestVersion, currentVersion) > 0
}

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
    val candidateParts = candidate.semanticVersionParts()
    val currentParts = current.semanticVersionParts()
    if (candidateParts.isEmpty() || currentParts.isEmpty()) {
        return candidate.trim().compareTo(current.trim(), ignoreCase = true)
    }
    val maxSize = maxOf(candidateParts.size, currentParts.size)
    for (index in 0 until maxSize) {
        val candidatePart = candidateParts.getOrElse(index) { 0 }
        val currentPart = currentParts.getOrElse(index) { 0 }
        if (candidatePart != currentPart) return candidatePart.compareTo(currentPart)
    }
    return 0
}

private fun String.semanticVersionParts(): List<Int> {
    Regex("(?i)v?(\\d+)\\.(\\d+)(?:\\.(\\d+))?").find(this)?.let { match ->
        return match.groupValues.drop(1).mapNotNull(String::toIntOrNull)
    }
    return Regex("\\d+").findAll(this).take(3).mapNotNull { it.value.toIntOrNull() }.toList()
}
