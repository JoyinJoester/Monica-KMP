package com.monicapass.kmp.steam

data class SteamPendingLogin(val clientId: String, val version: Int, val ip: String,
    val city: String, val country: String, val deviceName: String) {
    val description get() = listOf(deviceName, city, country, ip).filter(String::isNotBlank).joinToString(" · ")
}

data class SteamAuthorizedDeviceUsage(val timeSeconds: Long, val country: String, val state: String, val city: String) {
    val location get() = listOf(city, state, country).filter(String::isNotBlank).joinToString(", ")
}
data class SteamAuthorizedDevice(val tokenId: String, val description: String, val platformType: Int,
    val loggedIn: Boolean, val firstSeen: SteamAuthorizedDeviceUsage?, val lastSeen: SteamAuthorizedDeviceUsage?, val isCurrent: Boolean)

interface SteamAccountSecurityService {
    suspend fun pendingLogins(session: SteamSession): List<SteamPendingLogin>
    /** Resolve the strict Steam QR target and load authoritative device/location data. No approval. */
    suspend fun inspectQr(session: SteamSession, raw: String): SteamPendingLogin
    suspend fun respondLogin(session: SteamSession, login: SteamPendingLogin, approve: Boolean)
    suspend fun authorizedDevices(session: SteamSession): List<SteamAuthorizedDevice>
    suspend fun removeAuthenticator(session: SteamSession)
}

object UnavailableSteamAccountSecurityService : SteamAccountSecurityService {
    private fun unavailable(): Nothing = error("Steam account security is unavailable")
    override suspend fun pendingLogins(session: SteamSession): List<SteamPendingLogin> = unavailable()
    override suspend fun inspectQr(session: SteamSession, raw: String): SteamPendingLogin = unavailable()
    override suspend fun respondLogin(session: SteamSession, login: SteamPendingLogin, approve: Boolean): Unit = unavailable()
    override suspend fun authorizedDevices(session: SteamSession): List<SteamAuthorizedDevice> = unavailable()
    override suspend fun removeAuthenticator(session: SteamSession): Unit = unavailable()
}
