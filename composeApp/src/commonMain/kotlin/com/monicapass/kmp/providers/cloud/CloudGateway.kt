package com.monicapass.kmp.providers.cloud

import kotlinx.serialization.Serializable

interface CloudGateway {
    val available: Boolean
    fun configured(provider: CloudProvider): Boolean
    suspend fun signIn(provider: CloudProvider, expected: SavedCloudAccount? = null): SavedCloudAccount
    fun drive(account: SavedCloudAccount): CloudDrive
}

object UnavailableCloudGateway : CloudGateway {
    override val available = false
    override fun configured(provider: CloudProvider) = false
    override suspend fun signIn(provider: CloudProvider, expected: SavedCloudAccount?): SavedCloudAccount = throw CloudAuthException(CloudAuthFailure.CONFIGURATION)
    override fun drive(account: SavedCloudAccount): CloudDrive = throw CloudAuthException(CloudAuthFailure.CONFIGURATION)
}

fun validCloudFolderName(name: String) = name.isNotBlank() && name == name.trim() && name.length <= 255 && name != "." && name != ".." &&
    name.none { it < ' ' || it == '\u007f' || it in "/\\:*?\"<>|" } && !name.endsWith('.')

@Serializable
data class PendingCloudFolder(val id: String, val parent: CloudFileKey, val name: String, val createdAtEpochMillis: Long) {
    init {
        require(id.matches(Regex("[a-fA-F0-9-]{32,36}")) && createdAtEpochMillis >= 0)
        require(name.isNotBlank() && name.length <= 255 && name.none { it < ' ' || it == '\u007f' })
    }
    override fun toString() = "PendingCloudFolder(<redacted>)"
}
