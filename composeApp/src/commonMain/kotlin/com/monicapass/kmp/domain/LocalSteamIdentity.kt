package com.monicapass.kmp.domain

internal data class LocalSteamIdentity(
    val steamId64: String,
    val steamId3: String,
    val steamId2: String,
    val accountId: String,
) {
    val communityProfileUrl: String get() = "https://steamcommunity.com/profiles/$steamId64/"
}

/** Individual public Steam IDs are converted locally; synthetic import IDs never become identities. */
internal fun localSteamIdentity(value: String): LocalSteamIdentity? {
    val normalized = value.trim()
    if (normalized.length != 17 || normalized.any { !it.isDigit() }) return null
    val steamId = normalized.toLongOrNull() ?: return null
    val accountId = steamId - 76_561_197_960_265_728L
    if (accountId !in 0L..4_294_967_295L) return null
    return LocalSteamIdentity(steamId.toString(), "[U:1:$accountId]", "STEAM_0:${accountId % 2}:${accountId / 2}", accountId.toString())
}

internal fun localSteamAccountLabel(item: VaultSecureItem): String {
    val data = item.authenticator ?: return "Steam"
    return data.accountName.ifBlank { localSteamIdentity(data.steamId)?.steamId64.orEmpty() }.ifBlank { "Steam" }
}

/** Display-only parity with Android: a fallback account title is not a user-written remark. */
internal fun localSteamRemark(item: VaultSecureItem): String {
    val remark = item.title.trim()
    val data = item.authenticator ?: return remark
    val account = data.accountName.ifBlank { localSteamIdentity(data.steamId)?.steamId64.orEmpty() }.trim()
    return remark.takeIf { it.isNotBlank() && it != account && it != data.steamId }.orEmpty()
}
