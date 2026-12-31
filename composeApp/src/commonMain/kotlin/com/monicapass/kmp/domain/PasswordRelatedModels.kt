package com.monicapass.kmp.domain

import kotlinx.serialization.Serializable

@Serializable
data class VaultLinkedApp(
    val packageName: String,
    val appName: String = "",
    val isPrimary: Boolean = false,
)

@Serializable
data class VaultCategory(
    val id: String,
    val name: String,
    val sortOrder: Int = 0,
    val legacyAndroidId: Long? = null,
    val bitwardenVaultId: Long? = null,
    val bitwardenFolderId: String? = null,
    val mdbxDatabaseId: Long? = null,
    val syncItemTypes: List<String> = emptyList(),
    val nearbyPath: List<VaultFolderNode> = emptyList(),
)

@Serializable
data class VaultFolderNode(val id: String, val title: String, val parent: String? = null)

@Serializable
data class VaultCustomField(
    val id: String,
    val title: String,
    val value: String,
    val isProtected: Boolean = false,
    val sortOrder: Int = 0,
    val legacyAndroidId: Long? = null,
    val presetId: String? = null,
    val fieldType: String = FIELD_TYPE_TEXT,
    val placeholder: String = "",
    val isRequired: Boolean = false,
    val androidBackupMetadata: kotlinx.serialization.json.JsonObject? = null,
    val bitwardenFieldMetadata: kotlinx.serialization.json.JsonObject? = null,
) {
    fun isValid(): Boolean = title.isNotBlank()

    fun shouldPersist(): Boolean = title.isNotBlank() && value.isNotBlank()

    fun isInternalMonicaField(): Boolean = title in INTERNAL_FIELD_TITLES

    companion object {
        const val USERNAME_ALIAS_FIELD_TITLE = "__monica_username_alias"
        const val USERNAME_ALIAS_META_FIELD_TITLE = "__monica_username_alias_meta"
        const val USERNAME_ALIAS_META_VALUE = "migrated_v1"
        const val MANUAL_STACK_GROUP_FIELD_TITLE = "__monica_manual_stack_group"
        const val NO_STACK_FIELD_TITLE = "__monica_no_stack"
        const val FIELD_TYPE_TEXT = "TEXT"
        const val FIELD_TYPE_PASSWORD = "PASSWORD"
        const val FIELD_TYPE_NUMBER = "NUMBER"
        const val FIELD_TYPE_DATE = "DATE"
        const val FIELD_TYPE_URL = "URL"
        const val FIELD_TYPE_EMAIL = "EMAIL"
        const val FIELD_TYPE_PHONE = "PHONE"

        val INTERNAL_FIELD_TITLES = setOf(
            USERNAME_ALIAS_FIELD_TITLE,
            USERNAME_ALIAS_META_FIELD_TITLE,
            MANUAL_STACK_GROUP_FIELD_TITLE,
            NO_STACK_FIELD_TITLE,
            PasswordUrlRules.FIELD,
        )
    }
}

@Serializable
data class VaultPasswordHistoryEntry(
    val id: String,
    val password: String,
    val lastUsedAtEpochMillis: Long,
    val legacyAndroidId: Long? = null,
    val bitwardenLastUsedDate: String? = null,
    val bitwardenHistoryExtras: kotlinx.serialization.json.JsonObject? = null,
)

@Serializable
data class VaultAttachment(
    val id: String,
    val source: String,
    val fileName: String,
    val mimeType: String = "application/octet-stream",
    val sizeBytes: Long,
    val sha256Hex: String? = null,
    val wrappedCek: String? = null,
    val localPath: String? = null,
    val bitwardenAttachmentId: String? = null,
    val bitwardenUrl: String? = null,
    val bitwardenFileKeyEnc: String? = null,
    val keepassBinaryRef: String? = null,
    val downloadState: String = DOWNLOAD_PENDING,
    val createdAtEpochMillis: Long,
    val updatedAtEpochMillis: Long,
    val isDeleted: Boolean = false,
    val deletedAtEpochMillis: Long? = null,
    val legacyAndroidId: Long? = null,
    val walletPhotoRole: String? = null,
) {
    companion object {
        const val PHOTO_FRONT = "FRONT"
        const val PHOTO_BACK = "BACK"
        const val SOURCE_LOCAL = "LOCAL"
        const val SOURCE_BITWARDEN = "BITWARDEN"
        const val SOURCE_KEEPASS = "KEEPASS"
        const val SOURCE_MDBX = "MDBX"
        const val DOWNLOAD_PENDING = "PENDING"
        const val DOWNLOAD_DOWNLOADING = "DOWNLOADING"
        const val DOWNLOAD_DOWNLOADED = "DOWNLOADED"
        const val DOWNLOAD_FAILED = "FAILED"
    }
}

interface EncryptedAttachmentStore {
    suspend fun put(attachmentId: String, plaintext: ByteArray): VaultAttachmentBlob

    suspend fun read(attachmentId: String): ByteArray

    suspend fun delete(attachmentId: String)
}

data class VaultAttachmentBlob(
    val encryptedPath: String,
    val wrappedCek: String,
    val sha256Hex: String,
    val plaintextSize: Long,
)

data class PasswordEntryDraft(
    val title: String = "",
    val username: String = "",
    val password: String = "",
    val website: String = "",
    val websites: List<String> = emptyList(),
    val notes: String = "",
    val category: String = "未分类",
    val loginType: String = VaultEntry.LOGIN_TYPE_PASSWORD,
    val ssoProvider: String = "",
    val appPackageName: String = "",
    val appName: String = "",
    val email: String = "",
    val phone: String = "",
    val addressLine: String = "",
    val city: String = "",
    val state: String = "",
    val zipCode: String = "",
    val country: String = "",
    val creditCardNumber: String = "",
    val creditCardHolder: String = "",
    val creditCardExpiry: String = "",
    val creditCardCVV: String = "",
    val authenticatorKey: String = "",
    val wifiMetadata: String = "",
    val barcodePayload: String = "",
    val sshKeyData: String = "",
    val customIconType: String = VaultEntry.ICON_TYPE_NONE,
    val customIconValue: String? = null,
    val customFields: List<VaultCustomField> = emptyList(),
    val isFavorite: Boolean = false,
    val linkedApps: List<VaultLinkedApp> = emptyList(),
    val categoryId: String? = null,
    val boundNoteId: String? = null,
    val ssoRefEntryId: String? = null,
    val passwordGroupId: String? = null,
    val attachments: List<VaultAttachment> = emptyList(),
    val attachmentDraftOwnerId: String? = null,
    val urlEditor: PasswordUrlEditor? = null,
) {
    val canSave: Boolean
        get() = title.isNotBlank() && urlEditor?.valid != false

    companion object {
        fun fromEntry(entry: VaultEntry): PasswordEntryDraft = PasswordEntryDraft(
            title = entry.title,
            isFavorite = entry.isFavorite,
            linkedApps = entry.linkedApps,
            categoryId = entry.categoryId,
            boundNoteId = entry.boundNoteId,
            ssoRefEntryId = entry.ssoRefEntryId,
            passwordGroupId = entry.passwordGroupId,
            username = entry.username,
            password = entry.password,
            website = entry.website,
            websites = entry.websites,
            notes = entry.notes,
            category = entry.category,
            loginType = entry.loginType,
            ssoProvider = entry.ssoProvider,
            appPackageName = entry.appPackageName,
            appName = entry.appName,
            email = entry.email,
            phone = entry.phone,
            addressLine = entry.addressLine,
            city = entry.city,
            state = entry.state,
            zipCode = entry.zipCode,
            country = entry.country,
            creditCardNumber = entry.creditCardNumber,
            creditCardHolder = entry.creditCardHolder,
            creditCardExpiry = entry.creditCardExpiry,
            creditCardCVV = entry.creditCardCVV,
            authenticatorKey = entry.authenticatorKey,
            wifiMetadata = entry.wifiMetadata,
            barcodePayload = entry.barcodePayload.ifEmpty {
                if (entry.loginType.equals(VaultEntry.LOGIN_TYPE_BARCODE, ignoreCase = true)) entry.password else ""
            },
            sshKeyData = entry.sshKeyData,
            customIconType = entry.customIconType,
            customIconValue = entry.customIconValue,
            customFields = entry.customFields,
            attachments = entry.attachments,
        )
    }
}
