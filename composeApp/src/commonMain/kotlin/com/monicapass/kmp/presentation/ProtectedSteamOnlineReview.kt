package com.monicapass.kmp.presentation

import com.monicapass.kmp.providers.bitwarden.*

class ProtectedSteamOnlineReview internal constructor(internal val view: BitwardenVaultView,
    internal val cipher: BitwardenVaultCipher, internal val session: Long, internal val navigation: Long,
    internal val key: String, internal val detailVersion: Long, val sourceName: String) {
    val title get() = cipher.name.ifBlank { cipher.id }
    override fun toString() = "ProtectedSteamOnlineReview(<redacted>)"
}
