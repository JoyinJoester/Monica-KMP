package com.monicapass.kmp.domain

import kotlinx.serialization.Serializable

@Serializable
data class VaultEntry(
    val id: String,
    val title: String,
    val username: String,
    val password: String,
    val website: String = "",
    val notes: String = "",
    val isFavorite: Boolean = false,
    val category: String = "未分类",
    val hasAuthenticator: Boolean = false,
    val sourceLabel: String = "Monica",
    val isArchived: Boolean = false,
    val legacyAndroidId: Long? = null,
    val websites: List<String> = emptyList(),
    val createdAtEpochMillis: Long = 0,
    val updatedAtEpochMillis: Long = 0,
    val sortOrder: Int = 0,
    val isGroupCover: Boolean = false,
    val appPackageName: String = "",
    val appName: String = "",
    val linkedApps: List<VaultLinkedApp> = emptyList(),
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
    val categoryId: String? = null,
    val legacyCategoryId: Long? = null,
    val boundNoteId: String? = null,
    val legacyBoundNoteId: Long? = null,
    val keepassDatabaseId: Long? = null,
    val keepassGroupPath: String? = null,
    val keepassEntryUuid: String? = null,
    val keepassGroupUuid: String? = null,
    val mdbxDatabaseId: Long? = null,
    val mdbxFolderId: String? = null,
    val authenticatorKey: String = "",
    val passkeyBindings: String = "",
    val sshKeyData: String = "",
    val loginType: String = LOGIN_TYPE_PASSWORD,
    val ssoProvider: String = "",
    val ssoRefEntryId: String? = null,
    val legacySsoRefEntryId: Long? = null,
    val wifiMetadata: String = "",
    val barcodePayload: String = "",
    val customIconType: String = ICON_TYPE_NONE,
    val customIconValue: String? = null,
    val customIconUpdatedAt: Long = 0,
    val isDeleted: Boolean = false,
    val deletedAtEpochMillis: Long? = null,
    val archivedAtEpochMillis: Long? = null,
    val replicaGroupId: String? = null,
    val passwordGroupId: String? = null,
    val bitwardenVaultId: Long? = null,
    val bitwardenCipherId: String? = null,
    val bitwardenFolderId: String? = null,
    val bitwardenRevisionDate: String? = null,
    val bitwardenCipherType: Int = 1,
    val bitwardenLocalModified: Boolean = false,
    val customFields: List<VaultCustomField> = emptyList(),
    val passwordHistory: List<VaultPasswordHistoryEntry> = emptyList(),
    val attachments: List<VaultAttachment> = emptyList(),
    /** Original portable metadata, encrypted with the record; preserves fields a newer Android client understands. */
    val androidBackupMetadata: kotlinx.serialization.json.JsonObject? = null,
    // Only unprojected fields. Never shadow edited values or duplicate credential material.
    val bitwardenItemExtras: kotlinx.serialization.json.JsonObject? = null,
    val bitwardenLoginExtras: kotlinx.serialization.json.JsonObject? = null,
    val bitwardenUriExtras: List<kotlinx.serialization.json.JsonObject> = emptyList(),
) {
    val allWebsites: List<String>
        get() = (listOf(website) + websites).filter(String::isNotBlank).distinct()

    /** Host-only callers cannot evaluate path, prefix or regex constraints. */
    val hostMatchWebsites: List<String>
        get() = runCatching {
            PasswordUrlRules.read(customFields)?.filter { it.mode in setOf(PasswordUrlRules.Mode.DEFAULT,
                PasswordUrlRules.Mode.BASE_DOMAIN, PasswordUrlRules.Mode.HOST) }?.map { it.url } ?: allWebsites
        }.getOrDefault(emptyList())

    fun isSsoLogin(): Boolean = loginType.equals(LOGIN_TYPE_SSO, ignoreCase = true)

    fun isWifiEntry(): Boolean = loginType.equals(LOGIN_TYPE_WIFI, ignoreCase = true)

    fun isSshKeyEntry(): Boolean = loginType.equals(LOGIN_TYPE_SSH_KEY, ignoreCase = true)

    fun isBarcodeEntry(): Boolean = loginType.equals(LOGIN_TYPE_BARCODE, ignoreCase = true)

    fun resolveOwnership(): VaultPasswordOwnership {
        val hasKeePass = keepassDatabaseId != null
        val hasBitwarden = bitwardenVaultId != null
        val hasMdbx = mdbxDatabaseId != null
        val concreteKeePass = !keepassEntryUuid.isNullOrBlank() ||
            !keepassGroupUuid.isNullOrBlank() || !keepassGroupPath.isNullOrBlank()
        val concreteBitwarden = !bitwardenCipherId.isNullOrBlank() ||
            !bitwardenRevisionDate.isNullOrBlank() || !bitwardenFolderId.isNullOrBlank() ||
            bitwardenLocalModified

        if (hasMdbx && (hasKeePass || hasBitwarden)) {
            return VaultPasswordOwnership.Conflict(hasKeePass, hasBitwarden, hasMdbx = true)
        }
        return when {
            hasKeePass && hasBitwarden -> when {
                concreteKeePass && !concreteBitwarden -> VaultPasswordOwnership.KeePass(
                    checkNotNull(keepassDatabaseId),
                    keepassEntryUuid,
                )
                concreteBitwarden && !concreteKeePass -> VaultPasswordOwnership.Bitwarden(
                    checkNotNull(bitwardenVaultId),
                    bitwardenCipherId,
                )
                !concreteKeePass && !concreteBitwarden -> VaultPasswordOwnership.MonicaLocal
                else -> VaultPasswordOwnership.Conflict(hasKeePass = true, hasBitwarden = true)
            }
            hasMdbx -> VaultPasswordOwnership.Mdbx(checkNotNull(mdbxDatabaseId))
            hasKeePass -> VaultPasswordOwnership.KeePass(
                checkNotNull(keepassDatabaseId),
                keepassEntryUuid,
            )
            hasBitwarden && concreteBitwarden -> VaultPasswordOwnership.Bitwarden(
                checkNotNull(bitwardenVaultId),
                bitwardenCipherId,
            )
            else -> VaultPasswordOwnership.MonicaLocal
        }
    }

    companion object {
        const val LOGIN_TYPE_PASSWORD = "PASSWORD"
        const val LOGIN_TYPE_SSO = "SSO"
        const val LOGIN_TYPE_WIFI = "WIFI"
        const val LOGIN_TYPE_SSH_KEY = "SSH_KEY"
        const val LOGIN_TYPE_BARCODE = "BARCODE"
        const val ICON_TYPE_NONE = "NONE"
        const val ICON_TYPE_SIMPLE = "SIMPLE_ICON"
        const val ICON_TYPE_UPLOADED = "UPLOADED"
        const val ICON_TYPE_FAVICON = "FAVICON"
    }
}

sealed interface VaultPasswordOwnership {
    data object MonicaLocal : VaultPasswordOwnership
    data class KeePass(val databaseId: Long, val entryUuid: String?) : VaultPasswordOwnership
    data class Mdbx(val databaseId: Long) : VaultPasswordOwnership
    data class Bitwarden(val vaultId: Long, val cipherId: String?) : VaultPasswordOwnership
    data class Conflict(
        val hasKeePass: Boolean,
        val hasBitwarden: Boolean,
        val hasMdbx: Boolean = false,
    ) : VaultPasswordOwnership
}
