package com.monicapass.kmp.steam

/**
 * Cross-platform boundary for the Steam community features used by the Android
 * implementation.  The UI only depends on this contract; the JVM transport is
 * supplied by the desktop/Android entry points and can be replaced by a fake in
 * tests.
 */
interface SteamCommunityService {
    /** Public item artwork, without session cookies. Implementations enforce host and size limits. */
    suspend fun fetchItemImage(url: String): ByteArray? = null

    suspend fun fetchConfirmations(
        session: SteamSession,
        nowSeconds: Long = currentEpochSeconds(),
    ): List<SteamConfirmation>

    suspend fun respondConfirmation(
        session: SteamSession,
        confirmation: SteamConfirmation,
        accept: Boolean,
        nowSeconds: Long = currentEpochSeconds(),
    ): Boolean

    suspend fun fetchInventoryOverview(session: SteamSession): SteamInventoryOverview

    suspend fun fetchInventory(
        session: SteamSession,
        appId: Int,
        contextId: String,
        language: String = session.language,
        startAssetId: String? = null,
        count: Int = 75,
    ): SteamInventoryPage

    suspend fun fetchMarketPrice(
        appId: Int,
        marketHashName: String,
        currency: Int = 1,
    ): SteamMarketPrice?

    suspend fun fetchMarketHistory(
        session: SteamSession,
        appId: Int,
        marketHashName: String,
        points: Int = 60,
    ): List<SteamMarketHistoryPoint>

    suspend fun fetchMyListings(
        session: SteamSession,
        start: Int = 0,
        count: Int = 100,
    ): SteamMarketListingsPage

    suspend fun sellInventoryItem(
        session: SteamSession,
        item: SteamInventoryItem,
        priceReceive: Int,
    ): SteamMarketSellResult

    suspend fun cancelMarketListing(
        session: SteamSession,
        listing: SteamMarketListing,
    ): Boolean
}

object UnavailableSteamCommunityService : SteamCommunityService {
    private fun unavailable(): Nothing = throw SteamServiceUnavailableException(
        "Steam 网络服务未配置；当前仅能使用本地 Steam Guard 验证码",
    )

    override suspend fun fetchConfirmations(session: SteamSession, nowSeconds: Long): List<SteamConfirmation> = unavailable()

    override suspend fun respondConfirmation(
        session: SteamSession,
        confirmation: SteamConfirmation,
        accept: Boolean,
        nowSeconds: Long,
    ): Boolean = unavailable()

    override suspend fun fetchInventoryOverview(session: SteamSession): SteamInventoryOverview = unavailable()

    override suspend fun fetchInventory(
        session: SteamSession,
        appId: Int,
        contextId: String,
        language: String,
        startAssetId: String?,
        count: Int,
    ): SteamInventoryPage = unavailable()

    override suspend fun fetchMarketPrice(
        appId: Int,
        marketHashName: String,
        currency: Int,
    ): SteamMarketPrice? = unavailable()

    override suspend fun fetchMarketHistory(
        session: SteamSession,
        appId: Int,
        marketHashName: String,
        points: Int,
    ): List<SteamMarketHistoryPoint> = unavailable()

    override suspend fun fetchMyListings(
        session: SteamSession,
        start: Int,
        count: Int,
    ): SteamMarketListingsPage = unavailable()

    override suspend fun sellInventoryItem(
        session: SteamSession,
        item: SteamInventoryItem,
        priceReceive: Int,
    ): SteamMarketSellResult = unavailable()

    override suspend fun cancelMarketListing(
        session: SteamSession,
        listing: SteamMarketListing,
    ): Boolean = unavailable()
}

class SteamServiceUnavailableException(message: String) : IllegalStateException(message)

internal expect fun currentEpochSeconds(): Long
