package com.monicapass.kmp.nearby

import com.monicapass.kmp.domain.*
import kotlinx.serialization.Serializable

@Serializable
internal data class NearbyTrash(val type: String, val title: String) {
    override fun toString() = "NearbyTrash(redacted)"
}

@Serializable
internal data class NearbyHistory(
    val journal: String = "",
    val journalKey: String = "",
    val received: Map<String, String> = emptyMap(),
    val remoteDigests: Map<String, String> = emptyMap(),
    val nativeSent: Set<String> = emptySet(),
    val clocks: Map<String, kotlinx.serialization.json.JsonObject> = emptyMap(),
    val deferredVersions: Map<String, String> = emptyMap(),
    val wireExtras: Map<String, kotlinx.serialization.json.JsonObject> = emptyMap(),
) {
    override fun toString() = "NearbyHistory(redacted)"
}

@Serializable
internal data class NearbyCheckpoint(val fingerprint: String, val revision: String, val key: String,
    val created: Long, val hashes: Map<String, String>, val requiredAssets: Set<String> = emptySet()) {
    override fun toString() = "NearbyCheckpoint(redacted)"
}

@Serializable
internal data class NearbyRecord(
    val login: VaultEntry? = null,
    val secure: VaultSecureItem? = null,
    val path: List<VaultFolderNode> = emptyList(),
    val folderId: String? = null,
    val folderDeleted: Boolean = false,
    val nativeId: String? = null,
    val trash: NearbyTrash? = null,
) {
    init {
        require(listOfNotNull(login, secure, folderId, trash).size == 1)
        require(folderId == null || path.isNotEmpty())
        require(trash == null || nativeId != null)
    }
    val type get() = trash?.type ?: secure?.let { nearbyTypes.getValue(it.itemType) }
        ?: if (login != null) "login" else "folder"
    val id get() = login?.id ?: secure?.id ?: folderId ?: checkNotNull(nativeId)
    val imported get() = id.startsWith("nearby-")
    val title get() = login?.title ?: secure?.title ?: trash?.title ?: path.last().title
    val isDeleted get() = login?.isDeleted ?: secure?.isDeleted ?: (trash != null || folderDeleted)
    val files get() = login?.attachments ?: secure?.attachments.orEmpty()
    val expanded get() = login == null || files.isNotEmpty() || login.customFields.isNotEmpty() || path.isNotEmpty()
    fun replaceFiles(replacements: Map<String, VaultAttachment>): NearbyRecord {
        if (files.isEmpty()) return this
        val updated = files.map { replacements.getValue(it.id) }
        return copy(login = login?.copy(attachments = updated), secure = secure?.copy(attachments = updated,
            imageReferences = secure.imageReferences.map { replacements.getValue(files.single { f -> f.id == it || f.localPath == it }.id).id }))
    }
    fun content() = copy(nativeId = null, login = login?.nearbyContent()?.let {
        if (path.isEmpty()) it else it.copy(category = path.last().title)
    }, folderId = folderId?.let { "" }, secure = secure?.copy(
        id = "", categoryId = null, createdAtEpochMillis = 0, updatedAtEpochMillis = 0, deletedAtEpochMillis = null,
        legacyAndroidId = null, legacyCategoryId = null, androidBackupMetadata = null, syncStatus = "NONE",
        imageReferences = secure.imageReferences.map { ref -> files.indexOfFirst { it.id == ref || it.localPath == ref }.toString() },
        attachments = files.portableContent()))
    override fun toString() = "NearbyRecord(redacted)"
}

internal fun List<VaultAttachment>.portableFiles() = size <= 128 && all {
    it.source == VaultAttachment.SOURCE_LOCAL && !it.isDeleted && it.fileName.isNotBlank() &&
        it.sizeBytes in 0..32L * 1024 * 1024 && it.sha256Hex?.length == 64
}

internal fun List<VaultAttachment>.portableContent() = map { file ->
    VaultAttachment("", VaultAttachment.SOURCE_LOCAL, file.fileName, file.mimeType, file.sizeBytes,
        file.sha256Hex?.lowercase(), createdAtEpochMillis = 0, updatedAtEpochMillis = 0, walletPhotoRole = file.walletPhotoRole)
}

internal fun VaultSecureItem.nearbyEligible() = !isArchived && title.isNotBlank() &&
    keepassDatabaseId == null && keepassEntryUuid == null && mdbxDatabaseId == null && replicaGroupId == null &&
    bitwardenVaultId == null && bitwardenCipherId == null && attachments.portableFiles() &&
    imageReferences.all { ref -> attachments.any { it.id == ref || it.localPath == ref } } &&
    (authenticator == null || (authenticator.customIconType != "UPLOADED" && authenticator.steamRevocationCode.isEmpty() &&
        authenticator.steamIdentitySecret.isEmpty() && authenticator.steamTokenGid.isEmpty() &&
        authenticator.secret.isNotBlank() && authenticator.boundPasswordId == null &&
        authenticator.legacyBoundPasswordId == null && authenticator.steamAccessToken.isEmpty() &&
        authenticator.steamRefreshToken.isEmpty() && authenticator.steamLoginSecure.isEmpty() &&
        authenticator.steamSessionId.isEmpty() && authenticator.steamRawJson.isEmpty() && authenticator.steamImportSourceJson.isEmpty()))

internal interface NearbyDatabase {
    val identity: String
    suspend fun records(): List<NearbyRecord>
    suspend fun readAsset(record: NearbyRecord, file: VaultAttachment): ByteArray
    suspend fun apply(
        local: Map<String, NearbyRecord>, accepted: List<NearbyRecord>, checkCurrent: suspend () -> Unit,
        read: suspend (NearbyRecord, VaultAttachment) -> ByteArray,
    )
    suspend fun refresh()
}

internal fun NearbyRecord.nativeCopy(id: String) = copy(nativeId = id, login = login?.copy(id = id),
    secure = secure?.copy(id = id), folderId = folderId?.let { id })
