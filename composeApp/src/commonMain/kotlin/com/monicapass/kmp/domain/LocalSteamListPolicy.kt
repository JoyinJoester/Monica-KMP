package com.monicapass.kmp.domain

/** Local ownership shared by the list, conditional writes and exchange policy. */
internal fun isLocalSteamItem(item: VaultSecureItem): Boolean = item.itemType == VaultSecureItemType.AUTHENTICATOR &&
    item.authenticator?.otpType == VaultOtpType.STEAM && item.keepassDatabaseId == null && item.keepassEntryUuid == null &&
    item.keepassGroupUuid == null && item.keepassGroupPath == null && item.mdbxDatabaseId == null && item.mdbxFolderId == null &&
    item.bitwardenVaultId == null && item.bitwardenCipherId == null && item.bitwardenFolderId == null &&
    item.bitwardenRevisionDate == null && !item.bitwardenLocalModified && item.replicaGroupId == null && item.syncStatus == "NONE"

/** The Steam local page searches the same three fields as Android, never credential material. */
internal fun localSteamAccounts(items: List<VaultSecureItem>, query: String = "", categoryId: String? = null): List<VaultSecureItem> {
    val text = query.trim()
    return items.filter { item ->
        val data = item.authenticator
        !item.isDeleted && isLocalSteamItem(item) &&
            (categoryId == null || item.categoryId == categoryId) &&
            (text.isEmpty() || item.title.contains(text, ignoreCase = true) ||
                data?.accountName?.contains(text, ignoreCase = true) == true ||
                data?.steamId?.contains(text, ignoreCase = true) == true)
    }.sortedWith(compareBy<VaultSecureItem>({ it.sortOrder }, { it.title.lowercase() }, { it.id }))
}

internal fun VaultCategory.isLocalSteamCategory(): Boolean =
    bitwardenVaultId == null && bitwardenFolderId == null && mdbxDatabaseId == null

internal fun localSteamCategories(categories: List<VaultCategory>): List<VaultCategory> =
    categories.filter { it.isLocalSteamCategory() }.sortedWith(compareBy({ it.sortOrder }, { it.name.lowercase() }, { it.id }))
