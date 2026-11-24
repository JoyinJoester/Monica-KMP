package com.monicapass.kmp.steam

import kotlinx.serialization.Serializable

/** Encrypted with the local vault. Contains the reviewed intent, never reusable session credentials. */
@Serializable
data class SteamOperationIntent(val id: String, val itemId: String, val steamId: String,
    val action: String, val targetId: String, val title: String, val createdAtEpochMillis: Long,
    val priceReceive: Int? = null, val currency: Int? = null, val sourceKey: String = "local") {
    override fun toString() = "SteamOperationIntent(<redacted>)"
}

@Serializable
data class SteamOperationJournal(val pending: List<SteamOperationIntent> = emptyList(),
    val reviewed: List<SteamOperationIntent> = emptyList())
