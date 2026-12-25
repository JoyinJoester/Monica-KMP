package com.monicapass.kmp.providers

import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.providers.mdbx.*
import com.monicapass.kmp.steam.BitwardenSteamPayload
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class NativeItemPage { NOTES, WALLET, AUTHENTICATOR, PASSKEY, STEAM, VAULT_V2 }
internal data class NativeItemSummary(val id: String, val title: String, val page: NativeItemPage,
    val type: String? = null, val favorite: Boolean = false, val folderId: String? = null,
    val readOnly: Boolean = false, val previewTitle: String = title) {
    override fun toString() = "NativeItemSummary(<redacted>)"
}
/** The overview has one row per native object, including unknown types; child capabilities never duplicate it. */
internal fun BitwardenVaultCipher.overviewSummary() = NativeItemSummary(id, name, NativeItemPage.VAULT_V2,
    if (BitwardenSteamPayload.readable(this)) "steam-mafile" else when (type) {
        1 -> "login"; 2 -> "note"; 3 -> "card"; 4 -> "document-ref"; else -> "other"
    }, favorite)
/** A session-bound source; opening a row never materializes a local replica or routes by title. */
internal class NativeItemCatalog(val key: String, val name: String, val current: () -> Boolean,
    private val load: suspend (NativeItemPage) -> List<NativeItemSummary>,
    private val select: suspend (NativeItemSummary, Boolean, () -> Boolean) -> Unit) {
    suspend fun rows(page: NativeItemPage): List<NativeItemSummary> {
        check(current()); val rows = load(page); currentCoroutineContext().ensureActive(); check(current())
        check(rows.all { it.page == page } && rows.distinctBy { it.id }.size == rows.size)
        return rows
    }
    suspend fun open(row: NativeItemSummary, inMonica: Boolean = false, allowed: () -> Boolean = { true }) {
        check(current() && allowed())
        select(row, inMonica, allowed)
    }
    override fun toString() = "NativeItemCatalog(<redacted>)"
}
internal fun typedPage(type: String?): NativeItemPage? = when (type) {
    "NOTE","note" -> NativeItemPage.NOTES
    "totp","TOTP" -> NativeItemPage.AUTHENTICATOR
    "PASSKEY","passkey" -> NativeItemPage.PASSKEY
    "steam-mafile","STEAM_MAFILE" -> NativeItemPage.STEAM
    "BANK_CARD","DOCUMENT","BILLING_ADDRESS","PAYMENT_ACCOUNT","card","document-ref","billing-address","payment-account" -> NativeItemPage.WALLET
    else -> null
}
internal fun BitwardenVaultCipher.catalogPages(): Set<NativeItemPage> {
    if (!searchableBitwardenCipher(this)) return emptySet()
    return buildSet {
        if (BitwardenSteamPayload.readable(this@catalogPages)) add(NativeItemPage.STEAM)
        else if (type == 2) add(NativeItemPage.NOTES)
        if (type == 3 || type == 4) add(NativeItemPage.WALLET)
        if (type == 1 && values["totp"]?.isNotBlank() == true) add(NativeItemPage.AUTHENTICATOR)
        if (type == 1 && nativePasskeyCount > 0) add(NativeItemPage.PASSKEY)
    }
}
internal suspend fun mdbxCatalogRows(engine: MdbxWorkspaceSession, revision: MdbxRevision,
    page: NativeItemPage, current: () -> Boolean): List<NativeItemSummary> {
    suspend fun <T> pages(fetch: suspend (String?) -> MdbxPage<T>): List<T> {
        var cursor: String? = null; val result = mutableListOf<T>(); val seen = mutableSetOf<String>()
        do {
            currentCoroutineContext().ensureActive(); check(current())
            val part = fetch(cursor); result += part.items; cursor = part.cursor
            check(result.size <= 32_768 && (cursor == null || part.items.isNotEmpty() && seen.add(cursor)))
        } while (cursor != null)
        return result
    }
    val folders = pages { engine.folders(it, revision) }; val byId = folders.associateBy { it.id }
    check(byId.size == folders.size && folders.size <= 4096)
    val result = mutableListOf<NativeItemSummary>(); var scanned = 0
    for (folder in folders) {
        var next: String? = folder.id; val seen = mutableSetOf<String>(); var live = true
        while (next != null) {
            val f = byId[next]; if (f == null || f.deleted || !seen.add(next)) { live = false; break }
            next = f.parentId
        }
        if (!live) continue
        val entries = pages { engine.items(folder.id,revision,it) }; scanned += entries.size; check(scanned <= 100_000)
        for (item in entries) if (item.folderId == folder.id && item.schema == 1u && !item.deleted &&
            (page == NativeItemPage.VAULT_V2 || typedPage(item.type) == page))
            result += NativeItemSummary(item.id, item.title, page, item.type, item.favorite, folder.id,
                readOnly = !revision.writeAllowed || !folder.writeAllowed || !item.writeAllowed)
    }
    return result
}
