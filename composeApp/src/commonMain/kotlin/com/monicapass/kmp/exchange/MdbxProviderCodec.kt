package com.monicapass.kmp.exchange

import com.monicapass.kmp.domain.VaultAttachment
import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultBankCardData
import com.monicapass.kmp.domain.VaultBillingAddressData
import com.monicapass.kmp.domain.VaultCategory
import com.monicapass.kmp.domain.VaultCustomField
import com.monicapass.kmp.domain.VaultDocumentData
import com.monicapass.kmp.domain.VaultEntry
import com.monicapass.kmp.domain.VaultNoteData
import com.monicapass.kmp.domain.VaultPasskey
import com.monicapass.kmp.providers.mdbx.importMdbxKeyPair
import com.monicapass.kmp.providers.mdbx.portableMdbxKeyPair
import com.monicapass.kmp.domain.VaultPasswordHistoryEntry
import com.monicapass.kmp.domain.VaultPaymentAccountData
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

@Serializable
data class MdbxDecryptedFolderRecord(
    val folderId: String,
    val parentFolderId: String? = null,
    val name: String,
    val pathKey: String = "",
    val objectClock: Long = 0,
)

@Serializable
data class MdbxDecryptedEntryRecord(
    val entryId: String,
    val entryType: String,
    val title: String,
    val payloadJson: String,
    val deleted: Boolean = false,
    val headCommitId: String? = null,
    val objectClock: Long = 0,
    val updatedAt: String? = null,
)

@Serializable
data class MdbxDecryptedAttachmentRecord(
    val attachmentId: String,
    val projectId: String,
    val entryId: String? = null,
    val fileName: String,
    val mimeType: String = "application/octet-stream",
    val contentHash: String? = null,
    val originalSize: Long = 0,
    val wrappedCek: String? = null,
    val externalUri: String? = null,
    val createdAtEpochMillis: Long = 0,
    val updatedAtEpochMillis: Long = 0,
    val deleted: Boolean = false,
)

@Serializable
data class MdbxPendingMutation(
    val mutationId: String,
    val objectType: String,
    val objectId: String,
    val operation: String,
    val baseCommitId: String? = null,
    val payloadHash: String? = null,
)

@Serializable
data class MdbxTombstone(
    val objectType: String,
    val objectId: String,
    val commitId: String? = null,
)

@Serializable
data class MdbxConflictEvidence(
    val conflictId: String,
    val objectType: String,
    val objectId: String,
    val baseCommitId: String,
    val localCommitId: String,
    val incomingCommitId: String,
    val conflictingFields: List<String> = emptyList(),
    val localPayloadJson: String? = null,
    val incomingPayloadJson: String? = null,
)

@Serializable
data class MdbxDecryptedSnapshot(
    val formatVersion: String = FORMAT_VERSION,
    val databaseId: Long,
    val folders: List<MdbxDecryptedFolderRecord> = emptyList(),
    val entries: List<MdbxDecryptedEntryRecord> = emptyList(),
    val attachments: List<MdbxDecryptedAttachmentRecord> = emptyList(),
    val pendingMutations: List<MdbxPendingMutation> = emptyList(),
    val tombstones: List<MdbxTombstone> = emptyList(),
    val conflicts: List<MdbxConflictEvidence> = emptyList(),
) {
    companion object {
        const val FORMAT_VERSION = "MDBX-1"
        const val LEGACY_DRAFT_VERSION = "MDBX-1-DRAFT"
    }
}

data class MdbxRemoteState(
    val headCommitId: String?,
    val objectClock: Long,
    val updatedAt: String?,
)

data class MdbxPasskeyMaterial(
    val passkey: VaultPasskey,
    val privateKeyValue: String,
) {
    override fun toString() = "MdbxPasskeyMaterial(<redacted>)"
}

data class MdbxImportResult(
    val data: PortableVaultData,
    val remoteStates: Map<String, MdbxRemoteState>,
    val passkeyMaterials: List<MdbxPasskeyMaterial>,
    val pendingMutations: List<MdbxPendingMutation>,
    val tombstones: List<MdbxTombstone>,
    val conflicts: List<MdbxConflictEvidence>,
    val detachedAttachments: Map<String, List<VaultAttachment>>,
    val skippedEntryIds: List<String>,
)

object MdbxProviderCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun decode(snapshot: MdbxDecryptedSnapshot, importedAtEpochMillis: Long): MdbxImportResult {
        require(
            snapshot.formatVersion == MdbxDecryptedSnapshot.FORMAT_VERSION ||
                snapshot.formatVersion == MdbxDecryptedSnapshot.LEGACY_DRAFT_VERSION,
        ) { "Unsupported MDBX format version: ${snapshot.formatVersion}" }
        val folders = snapshot.folders.associateBy(MdbxDecryptedFolderRecord::folderId)
        val categories = snapshot.folders.map { folder ->
            VaultCategory(
                id = folder.categoryId(snapshot.databaseId),
                name = folder.name.ifBlank { "未分类" },
                mdbxDatabaseId = snapshot.databaseId,
            )
        }
        val attachmentsByEntry = snapshot.attachments.groupBy { it.entryId ?: it.projectId }
        val passwords = mutableListOf<VaultEntry>()
        val secureItems = mutableListOf<VaultSecureItem>()
        val passkeys = mutableListOf<VaultPasskey>()
        val materials = mutableListOf<MdbxPasskeyMaterial>()
        val skipped = mutableListOf<String>()
        val remoteStates = linkedMapOf<String, MdbxRemoteState>()
        val consumedAttachmentOwners = mutableSetOf<String>()

        snapshot.entries.forEach { record ->
            val payload = json.parseToJsonElement(record.payloadJson) as? JsonObject
                ?: throw IllegalArgumentException("Invalid MDBX payload for ${record.entryId}")
            val folderId = payload.stringOrNull("mdbx_folder_id")
            val categoryId = folderId?.let { "mdbx-folder:${snapshot.databaseId}:$it" }
            val categoryName = folderId?.let(folders::get)?.name.orEmpty().ifBlank { "未分类" }
            val remoteState = MdbxRemoteState(record.headCommitId, record.objectClock, record.updatedAt)
            when (payload.string("kind").ifBlank { record.entryType }.lowercase()) {
                "password", "login" -> {
                    val attachments = attachmentsByEntry[record.entryId].orEmpty().map { it.toVaultAttachment(importedAtEpochMillis) }
                    if (attachments.isNotEmpty()) consumedAttachmentOwners += record.entryId
                    val value = payload.decodePortable<VaultEntry>("monica_kmp_payload")?.copy(
                        mdbxDatabaseId = snapshot.databaseId,
                        mdbxFolderId = folderId,
                        categoryId = categoryId,
                        category = categoryName,
                        isDeleted = record.deleted,
                        deletedAtEpochMillis = importedAtEpochMillis.takeIf { record.deleted },
                        attachments = attachments,
                    ) ?: payload.toPassword(
                        record = record,
                        databaseId = snapshot.databaseId,
                        folderId = folderId,
                        categoryId = categoryId,
                        categoryName = categoryName,
                        importedAt = importedAtEpochMillis,
                        attachments = attachments,
                    )
                    passwords += value
                    remoteStates[value.id] = remoteState
                }
                "totp", "authenticator", "note", "bank_card", "card", "document", "document-ref",
                "billing_address", "payment_account" -> {
                    val value = payload.decodePortable<VaultSecureItem>("monica_kmp_payload")?.copy(
                        mdbxDatabaseId = snapshot.databaseId,
                        mdbxFolderId = folderId,
                        categoryId = categoryId,
                        isDeleted = record.deleted,
                        deletedAtEpochMillis = importedAtEpochMillis.takeIf { record.deleted },
                    ) ?: payload.toSecureItem(record, snapshot.databaseId, folderId, categoryId, importedAtEpochMillis)
                    secureItems += value
                    remoteStates[value.id] = remoteState
                }
                "passkey" -> {
                    val material = payload.toPasskey(record, snapshot.databaseId, folderId, categoryId, importedAtEpochMillis)
                    passkeys += material.passkey
                    materials += material
                    remoteStates[material.passkey.id] = remoteState
                }
                else -> skipped += record.entryId
            }
        }
        val detached = attachmentsByEntry
            .filterKeys { it !in consumedAttachmentOwners }
            .mapValues { (_, values) -> values.map { it.toVaultAttachment(importedAtEpochMillis) } }
        return MdbxImportResult(
            data = PortableVaultData(
                exportedAtEpochMillis = importedAtEpochMillis,
                entries = passwords,
                categories = categories,
                secureItems = secureItems,
                passkeys = passkeys,
            ),
            remoteStates = remoteStates,
            passkeyMaterials = materials,
            pendingMutations = snapshot.pendingMutations,
            tombstones = snapshot.tombstones,
            conflicts = snapshot.conflicts,
            detachedAttachments = detached,
            skippedEntryIds = skipped,
        )
    }

    fun encode(
        data: PortableVaultData,
        databaseId: Long,
        passkeyPrivateKeyValues: Map<String, String> = emptyMap(),
        remoteStates: Map<String, MdbxRemoteState> = emptyMap(),
        pendingMutations: List<MdbxPendingMutation> = emptyList(),
        tombstones: List<MdbxTombstone> = emptyList(),
        conflicts: List<MdbxConflictEvidence> = emptyList(),
    ): MdbxDecryptedSnapshot {
        data.validate()
        data.passkeys.forEach { passkey ->
            require(passkey.software && passkey.signCount == 0L && passkey.isBackupEligible) {
                "Private key material is required to export MDBX passkey ${passkey.id}"
            }
        }
        val categoryFolderIds = data.categories.associate { category ->
            category.id to (category.id.substringAfterLast(':').takeIf(String::isNotBlank) ?: category.id)
        }
        val folders = data.categories.map { category ->
            MdbxDecryptedFolderRecord(
                folderId = categoryFolderIds.getValue(category.id),
                name = category.name,
            )
        }
        val entries = buildList {
            data.entries.forEach { value -> add(value.toMdbxRecord(databaseId, categoryFolderIds, remoteStates[value.id])) }
            data.secureItems.forEach { value -> add(value.toMdbxRecord(databaseId, categoryFolderIds, remoteStates[value.id])) }
            data.passkeys.forEach { value ->
                add(value.toMdbxRecord(databaseId, categoryFolderIds, passkeyPrivateKeyValues[value.id], remoteStates[value.id]))
            }
        }
        val attachments = data.entries.flatMap { entry ->
            entry.attachments.map { attachment -> attachment.toMdbxRecord(entry.mdbxObjectId()) }
        }
        return MdbxDecryptedSnapshot(
            databaseId = databaseId,
            folders = folders,
            entries = entries,
            attachments = attachments,
            pendingMutations = pendingMutations,
            tombstones = tombstones,
            conflicts = conflicts,
        )
    }

    private inline fun <reified T> JsonObject.decodePortable(name: String): T? =
        stringOrNull(name)?.let { encoded -> runCatching { json.decodeFromString<T>(encoded) }.getOrNull() }

    private fun JsonObject.toPassword(
        record: MdbxDecryptedEntryRecord,
        databaseId: Long,
        folderId: String?,
        categoryId: String?,
        categoryName: String,
        importedAt: Long,
        attachments: List<VaultAttachment>,
    ): VaultEntry = VaultEntry(
        id = string("monica_id").ifBlank { record.entryId.removePrefix("password:") },
        title = record.title.ifBlank { "未命名" },
        username = string("username"),
        password = string("password_plain"),
        website = string("website"),
        notes = string("notes"),
        category = categoryName,
        categoryId = categoryId,
        appPackageName = string("app_package_name"),
        appName = string("app_name"),
        authenticatorKey = string("authenticator_key"),
        passkeyBindings = string("passkey_bindings"),
        loginType = string("login_type").ifBlank { VaultEntry.LOGIN_TYPE_PASSWORD },
        createdAtEpochMillis = importedAt,
        updatedAtEpochMillis = importedAt,
        mdbxDatabaseId = databaseId,
        mdbxFolderId = folderId,
        isDeleted = record.deleted,
        deletedAtEpochMillis = importedAt.takeIf { record.deleted },
        replicaGroupId = record.entryId,
        customFields = array("custom_fields").mapIndexedNotNull { index, element ->
            val field = element as? JsonObject ?: return@mapIndexedNotNull null
            field.string("title").takeIf(String::isNotBlank)?.let { title ->
                VaultCustomField(
                    id = "mdbx-field:${record.entryId}:$index",
                    title = title,
                    value = field.string("value"),
                    isProtected = field.bool("is_protected"),
                    sortOrder = field.int("sort_order", index),
                )
            }
        },
        passwordHistory = array("password_history").mapIndexedNotNull { index, element ->
            val history = element as? JsonObject ?: return@mapIndexedNotNull null
            history.string("password").takeIf(String::isNotBlank)?.let { password ->
                VaultPasswordHistoryEntry(
                    id = "mdbx-history:${record.entryId}:$index",
                    password = password,
                    lastUsedAtEpochMillis = history.long("last_used_at", importedAt),
                )
            }
        },
        attachments = attachments,
    )

    private fun JsonObject.toSecureItem(
        record: MdbxDecryptedEntryRecord,
        databaseId: Long,
        folderId: String?,
        categoryId: String?,
        importedAt: Long,
    ): VaultSecureItem {
        val kind = string("kind").ifBlank { record.entryType }.lowercase()
        val raw = string("item_data")
        val type = when (kind) {
            "totp", "authenticator" -> VaultSecureItemType.AUTHENTICATOR
            "note" -> VaultSecureItemType.NOTE
            "bank_card", "card" -> VaultSecureItemType.BANK_CARD
            "document", "document-ref" -> VaultSecureItemType.DOCUMENT
            "billing_address" -> VaultSecureItemType.BILLING_ADDRESS
            "payment_account" -> VaultSecureItemType.PAYMENT_ACCOUNT
            else -> throw IllegalArgumentException("Unsupported MDBX secure item type: $kind")
        }
        return VaultSecureItem(
            id = string("monica_id").ifBlank { record.entryId.substringAfter(':', record.entryId) },
            itemType = type,
            title = record.title.ifBlank { "未命名" },
            notes = string("notes"),
            createdAtEpochMillis = importedAt,
            updatedAtEpochMillis = importedAt,
            imageReferences = stringList("image_paths"),
            categoryId = categoryId,
            mdbxDatabaseId = databaseId,
            mdbxFolderId = folderId,
            isDeleted = record.deleted,
            deletedAtEpochMillis = importedAt.takeIf { record.deleted },
            replicaGroupId = record.entryId,
            authenticator = raw.decodePayloadOrNull<VaultAuthenticatorData>().takeIf { type == VaultSecureItemType.AUTHENTICATOR },
            note = raw.decodePayloadOrNull<VaultNoteData>().takeIf { type == VaultSecureItemType.NOTE },
            bankCard = raw.decodePayloadOrNull<VaultBankCardData>().takeIf { type == VaultSecureItemType.BANK_CARD },
            document = raw.decodePayloadOrNull<VaultDocumentData>().takeIf { type == VaultSecureItemType.DOCUMENT },
            billingAddress = raw.decodePayloadOrNull<VaultBillingAddressData>().takeIf { type == VaultSecureItemType.BILLING_ADDRESS },
            paymentAccount = raw.decodePayloadOrNull<VaultPaymentAccountData>().takeIf { type == VaultSecureItemType.PAYMENT_ACCOUNT },
        ).also { value ->
            require(raw.isNotBlank() && value.hasPayload()) { "Invalid MDBX $kind payload for ${record.entryId}" }
        }
    }

    private fun JsonObject.toPasskey(
        record: MdbxDecryptedEntryRecord,
        databaseId: Long,
        folderId: String?,
        categoryId: String?,
        importedAt: Long,
    ): MdbxPasskeyMaterial {
        val credentialId = string("credential_id").ifBlank { record.entryId.removePrefix("passkey:") }
        val passkey = VaultPasskey(
            id = string("monica_id").ifBlank { "mdbx:$databaseId:${record.entryId}" },
            credentialId = credentialId,
            rpId = string("rp_id"),
            rpName = string("rp_name"),
            userId = string("user_id"),
            userName = string("user_name"),
            userDisplayName = string("user_display_name"),
            publicKeyAlgorithm = getValue("public_key_algorithm").jsonPrimitive.also { require(!it.isString) }.intOrNull
                ?: error("Invalid MDBX Passkey algorithm"),
            publicKey = string("public_key").ifBlank { "mdbx-import-pending" },
            privateKeyReference = "mdbx-import-pending:$databaseId:${record.entryId}",
            createdAtEpochMillis = long("created_at", importedAt),
            lastUsedAtEpochMillis = long("last_used_at", importedAt),
            useCount = int("use_count", 0),
            transports = if (this["transports"] is JsonArray) stringList("transports")
                else string("transports").ifBlank { "internal" }.split(','),
            aaguid = string("aaguid"),
            signCount = getValue("sign_count").jsonPrimitive.also { require(!it.isString) }.longOrNull
                ?.takeIf { it in 0..0xffff_ffffL } ?: error("Invalid MDBX Passkey counter"),
            isBackupEligible = getValue("backup_eligible").jsonPrimitive.also { require(!it.isString) }.booleanOrNull ?: error("Invalid BE"),
            isBackedUp = getValue("backup_state").jsonPrimitive.also { require(!it.isString) }.booleanOrNull ?: error("Invalid BS"),
            isDiscoverable = this["is_discoverable"]?.jsonPrimitive?.booleanOrNull ?: true,
            isUserVerificationRequired = this["is_user_verification_required"]?.jsonPrimitive?.booleanOrNull ?: true,
            fido2Extensions = this["fido2_extensions"]?.takeUnless { it == JsonNull },
            boundPasswordId = stringOrNull("bound_password_entry_id")?.takeIf { it.isNotBlank() },
            mdbxMetadata = JsonObject(this - "private_key_alias"),
            mdbxEntryId = record.entryId,
            notes = string("notes"),
            categoryId = categoryId,
            mdbxDatabaseId = databaseId,
            mdbxFolderId = folderId,
            syncStatus = "MATERIAL_REQUIRED",
            passkeyMode = string("passkey_mode").ifBlank { VaultPasskey.MODE_LEGACY },
        )
        val material = string("private_key_alias")
        val portable = string("key_status") in setOf("", "portable") &&
            passkey.passkeyMode in setOf(VaultPasskey.MODE_LEGACY, VaultPasskey.MODE_SOFTWARE_ES256, VaultPasskey.MODE_SOFTWARE) &&
            material.startsWith("M") && passkey.publicKeyAlgorithm in VaultPasskey.SOFTWARE_ALGORITHMS
        return MdbxPasskeyMaterial(if (portable) importMdbxKeyPair(passkey, material) else passkey, material)
    }

    private inline fun <reified T> String.decodePayloadOrNull(): T? =
        takeIf(String::isNotBlank)?.let { runCatching { json.decodeFromString<T>(it) }.getOrNull() }
}

private val mdbxJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

private fun VaultEntry.toMdbxRecord(
    databaseId: Long,
    folderIds: Map<String, String>,
    remote: MdbxRemoteState?,
): MdbxDecryptedEntryRecord {
    val folderId = mdbxFolderId ?: categoryId?.let(folderIds::get)
    val payload = buildJsonObject {
        put("kind", "password")
        put("monica_id", id)
        put("room_id", legacyAndroidId ?: 0)
        put("website", website)
        put("username", username)
        put("app_package_name", appPackageName)
        put("app_name", appName)
        put("password_plain", password)
        put("notes", notes)
        putNullable("category_id", categoryId)
        putNullable("mdbx_folder_id", folderId)
        putNullable("bound_note_entry_id", boundNoteId)
        put("login_type", loginType)
        put("authenticator_key", authenticatorKey)
        put("passkey_bindings", passkeyBindings)
        put("custom_fields", buildJsonArray {
            customFields.forEach { field ->
                add(buildJsonObject {
                    put("title", field.title)
                    put("value", field.value)
                    put("is_protected", field.isProtected)
                    put("sort_order", field.sortOrder)
                })
            }
        })
        put("password_history", buildJsonArray {
            passwordHistory.forEach { history ->
                add(buildJsonObject {
                    put("password", history.password)
                    put("last_used_at", history.lastUsedAtEpochMillis)
                })
            }
        })
        put("monica_kmp_payload", mdbxJson.encodeToString(this@toMdbxRecord))
    }
    return MdbxDecryptedEntryRecord(
        entryId = mdbxObjectId(),
        entryType = "login",
        title = title,
        payloadJson = payload.toString(),
        deleted = isDeleted,
        headCommitId = remote?.headCommitId,
        objectClock = remote?.objectClock ?: 0,
        updatedAt = remote?.updatedAt,
    )
}

private fun VaultSecureItem.toMdbxRecord(
    databaseId: Long,
    folderIds: Map<String, String>,
    remote: MdbxRemoteState?,
): MdbxDecryptedEntryRecord {
    val folderId = mdbxFolderId ?: categoryId?.let(folderIds::get)
    val kind = when (itemType) {
        VaultSecureItemType.AUTHENTICATOR -> "totp"
        VaultSecureItemType.NOTE -> "note"
        VaultSecureItemType.BANK_CARD -> "card"
        VaultSecureItemType.DOCUMENT -> "document-ref"
        VaultSecureItemType.BILLING_ADDRESS -> "billing_address"
        VaultSecureItemType.PAYMENT_ACCOUNT -> "payment_account"
    }
    val itemData = when (itemType) {
        VaultSecureItemType.AUTHENTICATOR -> mdbxJson.encodeToString(checkNotNull(authenticator))
        VaultSecureItemType.NOTE -> mdbxJson.encodeToString(checkNotNull(note))
        VaultSecureItemType.BANK_CARD -> mdbxJson.encodeToString(checkNotNull(bankCard))
        VaultSecureItemType.DOCUMENT -> mdbxJson.encodeToString(checkNotNull(document))
        VaultSecureItemType.BILLING_ADDRESS -> mdbxJson.encodeToString(checkNotNull(billingAddress))
        VaultSecureItemType.PAYMENT_ACCOUNT -> mdbxJson.encodeToString(checkNotNull(paymentAccount))
    }
    val entryId = replicaGroupId?.takeIf { it.startsWith("$kind:") } ?: "$kind:$id"
    val payload = buildJsonObject {
        put("kind", kind)
        put("monica_id", id)
        put("room_id", legacyAndroidId ?: 0)
        put("notes", notes)
        put("item_data", itemData)
        put("image_paths", buildJsonArray { imageReferences.forEach { add(JsonPrimitive(it)) } })
        putNullable("category_id", categoryId)
        putNullable("mdbx_folder_id", folderId)
        put("monica_kmp_payload", mdbxJson.encodeToString(this@toMdbxRecord))
    }
    return MdbxDecryptedEntryRecord(
        entryId = entryId,
        entryType = kind,
        title = title,
        payloadJson = payload.toString(),
        deleted = isDeleted,
        headCommitId = remote?.headCommitId,
        objectClock = remote?.objectClock ?: 0,
        updatedAt = remote?.updatedAt,
    )
}

private fun VaultPasskey.toMdbxRecord(
    databaseId: Long,
    folderIds: Map<String, String>,
    privateKeyValue: String?,
    remote: MdbxRemoteState?,
): MdbxDecryptedEntryRecord {
    val folderId = mdbxFolderId ?: categoryId?.let(folderIds::get)
    require(mdbxDatabaseId == null || databaseId == mdbxDatabaseId)
    val (standardPublic, standardPrivate) = portableMdbxKeyPair(this)
    require(privateKeyValue == null || privateKeyValue == standardPrivate)
    val entryId = mdbxEntryId ?: "passkey:$credentialId"
    val payload = JsonObject(mdbxMetadata.orEmpty() + buildJsonObject {
        put("kind", "passkey")
        put("monica_id", id)
        put("credential_id", credentialId)
        put("rp_id", rpId)
        put("rp_name", rpName)
        put("user_id", userId)
        put("user_name", userName)
        put("user_display_name", userDisplayName)
        put("public_key_algorithm", publicKeyAlgorithm)
        put("public_key", standardPublic)
        put("private_key_alias", standardPrivate)
        put("transports", transports.joinToString(","))
        put("created_at", createdAtEpochMillis); put("last_used_at", lastUsedAtEpochMillis); put("use_count", useCount)
        put("is_discoverable", isDiscoverable); put("is_user_verification_required", isUserVerificationRequired)
        put("backup_eligible", isBackupEligible); put("backup_state", isBackedUp)
        putNullable("bound_password_entry_id", boundPasswordId)
        fido2Extensions?.let { put("fido2_extensions", it) }
        put("aaguid", aaguid)
        put("sign_count", signCount)
        put("notes", notes)
        put("passkey_mode", "LEGACY"); put("key_status", "portable")
        putNullable("mdbx_folder_id", folderId)
    })
    return MdbxDecryptedEntryRecord(
        entryId = entryId,
        entryType = "passkey",
        title = displayTitle(),
        payloadJson = payload.toString(),
        headCommitId = remote?.headCommitId,
        objectClock = remote?.objectClock ?: 0,
        updatedAt = remote?.updatedAt,
    )
}

private fun VaultEntry.mdbxObjectId(): String =
    replicaGroupId?.takeIf { it.startsWith("password:") } ?: "password:$id"

private fun VaultAttachment.toMdbxRecord(parentEntryId: String): MdbxDecryptedAttachmentRecord =
    MdbxDecryptedAttachmentRecord(
        attachmentId = id,
        projectId = parentEntryId,
        entryId = parentEntryId,
        fileName = fileName,
        mimeType = mimeType,
        contentHash = sha256Hex,
        originalSize = sizeBytes,
        wrappedCek = wrappedCek,
        externalUri = localPath,
        createdAtEpochMillis = createdAtEpochMillis,
        updatedAtEpochMillis = updatedAtEpochMillis,
        deleted = isDeleted,
    )

private fun MdbxDecryptedAttachmentRecord.toVaultAttachment(importedAt: Long): VaultAttachment = VaultAttachment(
    id = attachmentId,
    source = VaultAttachment.SOURCE_MDBX,
    fileName = fileName,
    mimeType = mimeType,
    sizeBytes = originalSize.coerceAtLeast(0),
    sha256Hex = contentHash,
    wrappedCek = wrappedCek,
    localPath = externalUri,
    downloadState = if (externalUri.isNullOrBlank()) VaultAttachment.DOWNLOAD_PENDING else VaultAttachment.DOWNLOAD_DOWNLOADED,
    createdAtEpochMillis = createdAtEpochMillis.takeIf { it > 0 } ?: importedAt,
    updatedAtEpochMillis = updatedAtEpochMillis.takeIf { it > 0 } ?: importedAt,
    isDeleted = deleted,
    deletedAtEpochMillis = importedAt.takeIf { deleted },
)

private fun MdbxDecryptedFolderRecord.categoryId(databaseId: Long): String = "mdbx-folder:$databaseId:$folderId"

private fun VaultSecureItem.hasPayload(): Boolean = when (itemType) {
    VaultSecureItemType.AUTHENTICATOR -> authenticator != null
    VaultSecureItemType.NOTE -> note != null
    VaultSecureItemType.BANK_CARD -> bankCard != null
    VaultSecureItemType.DOCUMENT -> document != null
    VaultSecureItemType.BILLING_ADDRESS -> billingAddress != null
    VaultSecureItemType.PAYMENT_ACCOUNT -> paymentAccount != null
}

private fun JsonObject.string(name: String): String = this[name]?.let { value ->
    if (value is JsonNull) null else value.jsonPrimitive.contentOrNull
}.orEmpty()
private fun JsonObject.stringOrNull(name: String): String? = string(name).takeIf(String::isNotBlank)
private fun JsonObject.array(name: String): JsonArray = this[name] as? JsonArray ?: JsonArray(emptyList())
private fun JsonObject.bool(name: String, default: Boolean = false): Boolean =
    this[name]?.jsonPrimitive?.booleanOrNull ?: string(name).toBooleanStrictOrNull() ?: default
private fun JsonObject.int(name: String, default: Int): Int = this[name]?.jsonPrimitive?.intOrNull ?: string(name).toIntOrNull() ?: default
private fun JsonObject.long(name: String, default: Long): Long = this[name]?.jsonPrimitive?.longOrNull ?: string(name).toLongOrNull() ?: default
private fun JsonObject.stringList(name: String): List<String> = when (val value = this[name]) {
    is JsonArray -> value.mapNotNull { it.jsonPrimitive.contentOrNull }.filter(String::isNotBlank)
    else -> string(name).takeIf(String::isNotBlank)?.let { encoded ->
        runCatching { mdbxJson.decodeFromString<List<String>>(encoded) }.getOrNull()
    }.orEmpty()
}
private fun kotlinx.serialization.json.JsonObjectBuilder.putNullable(name: String, value: String?) {
    if (value == null) put(name, JsonNull) else put(name, value)
}
