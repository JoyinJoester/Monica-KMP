package com.monicapass.kmp.providers.bitwarden

data class BitwardenLoginRequest internal constructor(
    val id: String, val deviceId: String?, val device: String, val ip: String,
    val createdAt: Long, internal val publicKey: String, val phrase: String,
    internal val owner: String, internal val generation: Long,
) {
    val expiresAt get() = createdAt + 15 * 60_000L
    override fun toString() = "LoginRequest(redacted)"
}

class BitwardenLoginInbox(val account: BitwardenVaultAccount, val requests: List<BitwardenLoginRequest>) {
    override fun toString() = "BitwardenLoginInbox(redacted)"
}
