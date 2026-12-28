package com.monicapass.kmp.providers.cloud

import kotlinx.serialization.Serializable

/** IDs, never display names or mutable email addresses, select remote objects. */
@Serializable
data class CloudFileKey(val accountIdentity: String, val driveId: String, val itemId: String) {
    init {
        require(accountIdentity.isNotBlank() && accountIdentity.length <= 2048)
        require(validCloudId(driveId) && validCloudId(itemId))
    }
    val identity: String get() = listOf(accountIdentity, driveId, itemId).joinToString("") { "${it.length}:$it" }
    override fun toString() = "CloudFileKey(<redacted>)"
}

internal fun validCloudId(value: String) = value.matches(Regex("[A-Za-z0-9_!.-]{1,512}")) && value != "." && value != ".."

enum class CloudFileKind { FOLDER, FILE, UNSUPPORTED }

data class CloudFileMetadata(
    val key: CloudFileKey,
    val name: String,
    val kind: CloudFileKind,
    val sizeBytes: Long?,
    val etag: String?,
    val version: String?,
    val modifiedAt: String?,
    val contentMd5: String? = null,
) {
    init {
        require(name.isNotBlank() && name.length <= 1024 && name.none { it < ' ' || it == '\u007f' })
        require(sizeBytes == null || sizeBytes >= 0)
    }
    override fun toString() = "CloudFileMetadata(<redacted>)"
}

class CloudFileRead(val metadata: CloudFileMetadata, val bytes: ByteArray, val sha256: String) {
    override fun toString() = "CloudFileRead(<redacted>)"
}

enum class CloudFileFailure { IDENTITY, LOCKED, BUSY, AUTHENTICATION, NOT_FOUND, UNSUPPORTED, RESOURCE_LIMIT, CONFLICT, PROTOCOL, NETWORK, WRITE_UNCERTAIN }

class CloudFileException(val failure: CloudFileFailure) : Exception("Cloud file: ${failure.name}")

interface CloudDrive {
    val accountIdentity: String
    suspend fun root(): CloudFileMetadata
    /** All pages are checked before any partial list is published. Shortcuts remain unsupported rows. */
    suspend fun list(folder: CloudFileKey): List<CloudFileMetadata>
    suspend fun stat(key: CloudFileKey): CloudFileMetadata
    suspend fun read(key: CloudFileKey): CloudFileRead
    /** The caller records a durable intent before invoking a mutation. Unknown outcomes must be reviewed. */
    suspend fun createFolder(parent: CloudFileKey, name: String): CloudFileMetadata

    suspend fun createImmutable(parent: CloudFileKey, name: String, bytes: ByteArray): CloudFileMetadata =
        throw CloudFileException(CloudFileFailure.UNSUPPORTED)

    companion object {
        const val MAX_FILE_BYTES = 128 * 1024 * 1024
        const val MAX_LIST_ITEMS = 10_000
        const val MAX_LIST_PAGES = 100
    }
}
