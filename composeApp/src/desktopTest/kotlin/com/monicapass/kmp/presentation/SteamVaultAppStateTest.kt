package com.monicapass.kmp.presentation

import com.monicapass.kmp.domain.VaultAuthenticatorData
import com.monicapass.kmp.domain.VaultOtpType
import com.monicapass.kmp.domain.VaultSecureItem
import com.monicapass.kmp.domain.VaultSecureItemType
import com.monicapass.kmp.steam.SteamCommunityService
import com.monicapass.kmp.steam.SteamAuthenticationService
import com.monicapass.kmp.steam.SteamAuthenticatedSession
import com.monicapass.kmp.steam.SteamConfirmation
import com.monicapass.kmp.steam.SteamCredentialLoginResult
import com.monicapass.kmp.steam.SteamInventoryOverview
import com.monicapass.kmp.steam.SteamInventoryPage
import com.monicapass.kmp.steam.SteamMarketHistoryPoint
import com.monicapass.kmp.steam.SteamMarketListingsPage
import com.monicapass.kmp.steam.SteamMarketPrice
import com.monicapass.kmp.steam.SteamMarketSellResult
import com.monicapass.kmp.steam.SteamMarketListing
import com.monicapass.kmp.steam.SteamInventoryItem
import com.monicapass.kmp.steam.SteamLoginChallenge
import com.monicapass.kmp.steam.SteamSession
import com.monicapass.kmp.steam.SteamQrLoginResult
import com.monicapass.kmp.steam.UnavailableSteamAuthenticationService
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

    @Test
    fun authenticatedSessionPersistsEncryptedAcrossLockAndUnlock() = runTest {
        val storage = MemoryVaultStorage()
        val authService = ImmediateAuthenticationService(
            SteamAuthenticatedSession(
                steamId = STEAM_ID,
                accountName = "alice",
                accessToken = "new-access-token",
                refreshToken = "new-refresh-token",
            ),
        )
        val state = unlockedState(
            steamService = EmptySteamService(),
            steamAuthenticationService = authService,
            storage = storage,
        )

        state.beginSteamCredentialLogin(STEAM_ITEM_ID, "alice", "steam-password")
        advanceUntilIdle()

        val saved = state.secureItems.single().authenticator
        assertEquals("new-access-token", saved?.steamAccessToken)
        assertEquals("new-refresh-token", saved?.steamRefreshToken)
        assertEquals("$STEAM_ID||new-access-token", saved?.steamLoginSecure)
        assertTrue(state.steamSession(STEAM_ITEM_ID)?.hasCommunitySession == true)
        val encryptedBytes = storage.bytes ?: error("vault was not persisted")
        val persistedEnvelope = encryptedBytes.decodeToString()
        assertFalse(persistedEnvelope.contains("new-access-token"))
        assertFalse(persistedEnvelope.contains("new-refresh-token"))

        state.lock()
        state.unlock("master-password")
        advanceUntilIdle()

        assertEquals("new-access-token", state.secureItems.single().authenticator?.steamAccessToken)
        assertEquals("new-refresh-token", state.secureItems.single().authenticator?.steamRefreshToken)
    }

    @Test
    fun authenticationRejectsSessionForDifferentSteamAccount() = runTest {
        val state = unlockedState(
            steamService = EmptySteamService(),
            steamAuthenticationService = ImmediateAuthenticationService(
                SteamAuthenticatedSession(
                    steamId = "76561198000000001",
                    accountName = "mallory",
                    accessToken = "wrong-access",
                    refreshToken = "wrong-refresh",
                ),
            ),
        )

        state.beginSteamCredentialLogin(STEAM_ITEM_ID, "mallory", "steam-password")
        advanceUntilIdle()

        assertEquals(SteamAuthenticationIssue.ACCOUNT_MISMATCH, state.steamAuthIssue)
        assertEquals("token", state.secureItems.single().authenticator?.steamAccessToken)
        assertFalse(state.secureItems.single().authenticator?.steamLoginSecure.orEmpty().contains("wrong-access"))
    }

    @Test
    fun lockingVaultDiscardsLateAuthenticationResult() = runTest {
        val deferred = CompletableDeferred<SteamCredentialLoginResult>()
        val state = unlockedState(
            steamService = EmptySteamService(),
            steamAuthenticationService = object : EmptyAuthenticationService() {
                override suspend fun beginCredentialLogin(
                    accountName: String,
                    password: String,
                ): SteamCredentialLoginResult = deferred.await()
            },
        )

        state.beginSteamCredentialLogin(STEAM_ITEM_ID, "alice", "steam-password")
        runCurrent()
        assertTrue(state.steamAuthBusy)
        state.lock()
        deferred.complete(
            SteamCredentialLoginResult.Ready(
                SteamAuthenticatedSession(
                    steamId = STEAM_ID,
                    accountName = "alice",
                    accessToken = "late-access",
                    refreshToken = "late-refresh",
                ),
            ),
        )
        advanceUntilIdle()

        assertFalse(state.isUnlocked)
        assertFalse(state.steamAuthBusy)
        assertEquals(null, state.steamAuthTargetItemId)
        state.unlock("master-password")
        advanceUntilIdle()
        assertEquals("token", state.secureItems.single().authenticator?.steamAccessToken)
    }

    @Test
    fun lockingVaultCancelsPendingSteamChallenge() = runTest {
        val authenticationService = RecordingChallengeAuthenticationService()
        val state = unlockedState(
            steamService = EmptySteamService(),
            steamAuthenticationService = authenticationService,
        )

        state.beginSteamCredentialLogin(STEAM_ITEM_ID, "alice", "steam-password")
        advanceUntilIdle()
        assertEquals("pending-login", state.steamCredentialChallenge?.pendingSessionId)

        state.lock()
        advanceUntilIdle()

        assertEquals(listOf("pending-login"), authenticationService.cancelledSessionIds)
        assertEquals(null, state.steamCredentialChallenge)
    }

    private suspend fun kotlinx.coroutines.test.TestScope.unlockedState(
        steamService: SteamCommunityService,
        steamAuthenticationService: SteamAuthenticationService = UnavailableSteamAuthenticationService,
        storage: MemoryVaultStorage = MemoryVaultStorage(),
    ): VaultAppState {
        val vault = SecureVaultService(
            storage,
            JvmVaultCrypto(defaultKdfIterations = 10_000),
        )
        val state = VaultAppState(
            vault = vault,
            scope = this,
            nowEpochMillis = { 1_700_000_000_000L },
            steamCommunityService = steamService,
            steamAuthenticationService = steamAuthenticationService,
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

    private class ImmediateAuthenticationService(
        private val session: SteamAuthenticatedSession,
    ) : EmptyAuthenticationService() {
        override suspend fun beginCredentialLogin(
            accountName: String,
            password: String,
        ): SteamCredentialLoginResult = SteamCredentialLoginResult.Ready(session)
    }

    private class RecordingChallengeAuthenticationService : EmptyAuthenticationService() {
        val cancelledSessionIds = mutableListOf<String>()

        override suspend fun beginCredentialLogin(
            accountName: String,
            password: String,
        ): SteamCredentialLoginResult = SteamCredentialLoginResult.ChallengeRequired(
            pendingSessionId = "pending-login",
            steamId = STEAM_ID,
            challenges = listOf(SteamLoginChallenge(SteamLoginChallenge.DEVICE_CODE)),
        )

        override fun cancel(pendingSessionId: String) {
            cancelledSessionIds += pendingSessionId
        }
    }

    private open class EmptyAuthenticationService : SteamAuthenticationService {
        override suspend fun beginCredentialLogin(
            accountName: String,
            password: String,
        ): SteamCredentialLoginResult = error("unused")

        override suspend fun submitCredentialCode(
            pendingSessionId: String,
            code: String,
            confirmationType: Int,
        ): SteamCredentialLoginResult = error("unused")

        override suspend fun pollCredentialLogin(pendingSessionId: String): SteamCredentialLoginResult = error("unused")

        override suspend fun beginQrLogin(): SteamQrLoginResult = error("unused")

        override suspend fun pollQrLogin(pendingSessionId: String): SteamQrLoginResult = error("unused")

        override suspend fun refreshSession(steamId: String, refreshToken: String): SteamAuthenticatedSession? = null

        override fun cancel(pendingSessionId: String) = Unit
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
        const val STEAM_ID = "76561198000000000"
    }
}
