package com.monicapass.kmp.presentation

import com.monicapass.kmp.providers.SavedBitwardenConnection
import com.monicapass.kmp.providers.bitwarden.*

/** One selected retained version, bound to the current provider and navigation. */
class SteamReplacementHistoryReview internal constructor(
    val key: String,
    val title: String,
    val sourceName: String,
    val originalRevision: String,
    val requiresPassword: Boolean,
    val canRestore: Boolean,
    internal val record: BitwardenSteamReplacementRecord,
    internal val connection: SavedBitwardenConnection,
    internal val view: BitwardenVaultView,
    internal val session: Long,
    internal val navigation: Long,
    internal val generation: Long,
) {
    override fun toString() = "SteamReplacementHistoryReview(<redacted>)"
}
