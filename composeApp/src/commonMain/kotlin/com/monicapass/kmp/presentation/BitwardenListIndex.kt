package com.monicapass.kmp.presentation

import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.bitwarden.*

internal fun BitwardenVaultCipher.loginSummary() = LoginSummary(
    id, name, values["username"].orEmpty(), uris.map { it.uri }, folderId,
    passwordFilterFacts(values + customFields.associate { it.name to it.value } + ("notes" to notes),
        attachments.isNotEmpty(), folderId == null, favorite).let { it.copy(passkey = it.passkey || nativePasskeyCount > 0) },
)

// Keep only list projections alongside the existing saved connection, never a second decrypted view.
internal class BitwardenListIndex(val saved: SavedBitwardenConnection, view: BitwardenVaultView) {
    val id = saved.account.providerIdentity()
    val key = "bitwarden:$id"
    private val folders = view.folders.map { LoginFolder(it.id, it.name) }
    private val logins = mutableListOf<LoginSummary>()
    private val pages = mutableMapOf<NativeItemPage, MutableList<NativeItemSummary>>()

    init {
        for (cipher in view.ciphers) {
            if (!searchableBitwardenCipher(cipher)) continue
            if (cipher.type == 1) logins += cipher.loginSummary()
            pages.getOrPut(NativeItemPage.VAULT_V2) { mutableListOf() } += cipher.overviewSummary()
            for (page in cipher.catalogPages()) {
                pages.getOrPut(page) { mutableListOf() } += NativeItemSummary(cipher.id, cipher.name, page)
            }
        }
    }

    fun source(name: String, current: () -> Boolean) = NativeLoginSource(ProviderSearchKind.BITWARDEN, id,
        name, current, { logins }, { null }, folderList = { folders })

    fun rows(page: NativeItemPage): List<NativeItemSummary> = pages[page].orEmpty()
}

internal fun BitwardenVaultCipher.matchesRow(row: NativeItemSummary) = name == row.title && searchableBitwardenCipher(this) &&
    if (row.page == NativeItemPage.VAULT_V2) overviewSummary() == row else row.page in catalogPages()
