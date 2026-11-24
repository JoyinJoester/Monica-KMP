package com.monicapass.kmp.presentation

import com.monicapass.kmp.providers.SavedBitwardenConnection
import com.monicapass.kmp.providers.bitwarden.*

/** Process-only review. A cold receipt alone does not authorize removal. */
class SteamReplacementRecoveryReview internal constructor(
    val key: String,
    val title: String,
    val sourceName: String,
    val phase: BitwardenSteamReplacementPhase,
    val requiresPassword: Boolean,
    val canContinue: Boolean,
    internal val record: BitwardenSteamReplacementRecord,
    internal val connection: SavedBitwardenConnection,
    internal val view: BitwardenVaultView,
    internal val session: Long,
    internal val navigation: Long,
    internal val generation: Long,
) {
    override fun toString() = "SteamReplacementRecoveryReview(<redacted>)"
}
