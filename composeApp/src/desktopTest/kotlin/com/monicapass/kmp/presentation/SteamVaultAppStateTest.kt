package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultOtpType
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.steam.SteamCommunityService
import com.monicapass.kmp.steam.SteamConfirmation
import com.monicapass.kmp.steam.SteamInventoryOverview
import com.monicapass.kmp.steam.SteamInventoryPage
import com.monicapass.kmp.steam.SteamMarketHistoryPoint
import com.monicapass.kmp.steam.SteamMarketListingsPage
import com.monicapass.kmp.steam.SteamMarketPrice
import com.monicapass.kmp.steam.SteamMarketSellResult
import com.monicapass.kmp.steam.SteamMarketListing
import com.monicapass.kmp.steam.SteamInventoryItem
import com.monicapass.kmp.steam.SteamSession
import com.monicapass.kmp.vault.JvmVaultCrypto
import com.monicapass.kmp.vault.MemoryVaultStorage
import com.monicapass.kmp.vault.SecureVaultService
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

@OptIn(ExperimentalCoroutinesApi::class)
class SteamVaultAppStateTest {
    @Test
    fun confirmationResultsReachUnlockedStateThroughInjectedService() = runTest {
        val expected = SteamConfirmation("1", "nonce", "2", "Market", "Sell item", "", 10)
        val state = unlockedState(ImmediateSteamService(listOf(expected)))

        state.refreshSteamConfirmations(STEAM_ITEM_ID)
        advanceUntilIdle()

        assertEquals(listOf(expected), state.steamConfirmations)
        assertEquals("已刷新 1 条确认请求", state.steamNetworkMessage)
        assertFalse(state.steamNetworkBusy)
    }

    @Test
    fun lockingVaultInvalidatesInFlightSteamResults() = runTest {
        val deferred = CompletableDeferred<List<SteamConfirmation>>()
        val state = unlockedState(object : EmptySteamService() {
            override suspend fun fetchConfirmations(session: SteamSession, nowSeconds: Long): List<SteamConfirmation> = deferred.await()
        })

        state.refreshSteamConfirmations(STEAM_ITEM_ID)
        runCurrent()
        assertTrue(state.steamNetworkBusy)
        state.lock()
        deferred.complete(listOf(SteamConfirmation("late", "nonce", "", "Late", "", "", 0)))
        advanceUntilIdle()

        assertFalse(state.isUnlocked)
        assertFalse(state.steamNetworkBusy)
        assertTrue(state.steamConfirmations.isEmpty())
        assertEquals(null, state.steamNetworkError)
    }

    private suspend fun kotlinx.coroutines.test.TestScope.unlockedState(
        steamService: SteamCommunityService,
    ): VaultAppState {
        val vault = SecureVaultService(
            MemoryVaultStorage(),
            JvmVaultCrypto(defaultKdfIterations = 10_000),
        )
        val state = VaultAppState(
            vault = vault,
            scope = this,
            nowEpochMillis = { 1_700_000_000_000L },
            steamCommunityService = steamService,
        )
        state.createVault("master-password", "master-password")
        advanceUntilIdle()
        state.saveSecureItem(steamItem())
        advanceUntilIdle()
        return state
    }

    private fun steamItem() = VaultSecureItem(
        id = STEAM_ITEM_ID,
        itemType = VaultSecureItemType.AUTHENTICATOR,
        title = "Steam",
        authenticator = VaultAuthenticatorData(
            secret = "steam://MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=",
            accountName = "alice",
            otpType = VaultOtpType.STEAM,
            steamId = "76561198000000000",
            steamDeviceId = "android:device",
            steamIdentitySecret = "aWRlbnRpdHk=",
            steamAccessToken = "token",
        ),
    )

    private class ImmediateSteamService(
        private val confirmations: List<SteamConfirmation>,
    ) : EmptySteamService() {
        override suspend fun fetchConfirmations(session: SteamSession, nowSeconds: Long): List<SteamConfirmation> = confirmations
    }

    private open class EmptySteamService : SteamCommunityService {
        override suspend fun fetchConfirmations(session: SteamSession, nowSeconds: Long): List<SteamConfirmation> = emptyList()

        override suspend fun respondConfirmation(
            session: SteamSession,
            confirmation: SteamConfirmation,
            accept: Boolean,
            nowSeconds: Long,
        ): Boolean = true

        override suspend fun fetchInventoryOverview(session: SteamSession): SteamInventoryOverview = error("unused")

        override suspend fun fetchInventory(
            session: SteamSession,
            appId: Int,
            contextId: String,
            language: String,
            startAssetId: String?,
            count: Int,
        ): SteamInventoryPage = error("unused")

        override suspend fun fetchMarketPrice(appId: Int, marketHashName: String, currency: Int): SteamMarketPrice? = null

        override suspend fun fetchMarketHistory(
            session: SteamSession,
            appId: Int,
            marketHashName: String,
            points: Int,
        ): List<SteamMarketHistoryPoint> = emptyList()

        override suspend fun fetchMyListings(session: SteamSession, start: Int, count: Int): SteamMarketListingsPage = error("unused")

        override suspend fun sellInventoryItem(
            session: SteamSession,
            item: SteamInventoryItem,
            priceReceive: Int,
        ): SteamMarketSellResult = error("unused")

        override suspend fun cancelMarketListing(session: SteamSession, listing: SteamMarketListing): Boolean = error("unused")
    }

    private companion object {
        const val STEAM_ITEM_ID = "steam-1"
    }
}
