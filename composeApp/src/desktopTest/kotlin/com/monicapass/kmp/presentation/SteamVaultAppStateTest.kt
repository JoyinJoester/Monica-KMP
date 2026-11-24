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
    @Test fun refreshSessionClearsOldPreviewsPersistsTokensAndRejectsConcurrentEdit() = runTest {
        var deferred: CompletableDeferred<SteamAuthenticatedSession?>? = null
        val auth = object : EmptyAuthenticationService() {
            override suspend fun refreshSession(steamId: String, refreshToken: String) = deferred?.await()
                ?: SteamAuthenticatedSession(STEAM_ID, "alice", "refreshed-access", "")
        }
        val state = unlockedState(ImmediateSteamService(listOf(SteamConfirmation("1", "nonce", "2", "Trade", "", "", 10))), auth)
        val original = state.secureItems.single()
        state.saveSecureItem(original.copy(authenticator = original.authenticator!!.copy(steamRefreshToken = "refresh"))); advanceUntilIdle()
        state.refreshSteamConfirmations(STEAM_ITEM_ID); advanceUntilIdle()
        state.refreshSteamSession(STEAM_ITEM_ID); advanceUntilIdle()
        assertTrue(state.steamConfirmations.isEmpty())
        assertEquals("refreshed-access", state.secureItems.single().authenticator!!.steamAccessToken)
        assertEquals("refresh", state.secureItems.single().authenticator!!.steamRefreshToken)
        deferred = CompletableDeferred()
        state.refreshSteamSession(STEAM_ITEM_ID); runCurrent()
        state.saveSecureItem(state.secureItems.single().copy(title = "Edited during refresh")); runCurrent()
        deferred!!.complete(SteamAuthenticatedSession(STEAM_ID, "alice", "late-access", "late-refresh")); advanceUntilIdle()
        assertEquals("Edited during refresh", state.secureItems.single().title)
        assertEquals("refreshed-access", state.secureItems.single().authenticator!!.steamAccessToken)
        assertEquals("refresh", state.secureItems.single().authenticator!!.steamRefreshToken)
        assertTrue(state.steamAuthError != null)
    }

    @Test fun batchSaleRetainsExactFailedPriceAndLeavesThirdAssetUntouched() = runTest {
        val wallet = com.monicapass.kmp.steam.SteamWalletInfo.Fallback
        val rows = (1..3).map { SteamInventoryItem(730, "2", "$it", "$it", "0", 2, "Item $it", "Item $it", "", "", true, true, false, .10) }
        val writes = mutableListOf<Pair<String, Int>>()
        val state = unlockedState(object : EmptySteamService() {
            override suspend fun fetchInventoryOverview(session: SteamSession) = SteamInventoryOverview(emptyList(), wallet)
            override suspend fun fetchInventory(session: SteamSession, appId: Int, contextId: String, language: String, startAssetId: String?, count: Int) = SteamInventoryPage(rows, null, false, 6)
            override suspend fun sellInventoryItem(session: SteamSession, item: SteamInventoryItem, priceReceive: Int): SteamMarketSellResult {
                writes += item.assetId to priceReceive
                if (item.assetId == "2") error("Lost sale result")
                return SteamMarketSellResult(true, true, null)
            }
        })
        state.refreshSteamInventory(STEAM_ITEM_ID); advanceUntilIdle()
        state.loadSteamInventory(STEAM_ITEM_ID, 730, "2"); advanceUntilIdle()
        val entries = rows.mapIndexed { i, item -> com.monicapass.kmp.steam.SteamSaleEntry(item, (i + 1) * 100) }
        state.sellSteamInventoryItems(STEAM_ITEM_ID, entries, wallet, "master-password"); advanceUntilIdle()
        assertEquals(listOf("1" to 100, "2" to 200), writes)
        assertEquals(listOf(1, 2, 2), state.steamInventoryPage!!.items.map { it.amount })
        assertEquals("730/2/2", state.steamOperations.pending.single().targetId)
        assertEquals(200, state.steamOperations.pending.single().priceReceive)
    }
    @Test fun batchStopsAtUnknownSecondMemberAndNeverReplaysAfterUnlock() = runTest {
        val rows = (1..3).map { SteamConfirmation("$it", "nonce-$it", "2", "Trade $it", "Item $it", "", 10) }
        val writes = mutableListOf<String>()
        val service = object : EmptySteamService() {
            override suspend fun fetchConfirmations(session: SteamSession, nowSeconds: Long) = rows
            override suspend fun respondConfirmation(session: SteamSession, confirmation: SteamConfirmation, accept: Boolean, nowSeconds: Long): Boolean {
                writes += confirmation.id
                if (confirmation.id == "2") error("Response lost")
                return true
            }
        }
        val state = unlockedState(service)
        state.refreshSteamConfirmations(STEAM_ITEM_ID); advanceUntilIdle()
        state.respondSteamConfirmations(STEAM_ITEM_ID, rows, true, "master-password"); advanceUntilIdle()
        assertEquals(listOf("1", "2"), writes)
        assertEquals(listOf("2", "3"), state.steamConfirmations.map { it.id })
        assertEquals("2", state.steamOperations.pending.single().targetId)
        state.lock(); advanceUntilIdle(); state.unlock("master-password"); advanceUntilIdle()
        state.refreshSteamConfirmations(STEAM_ITEM_ID); advanceUntilIdle()
        state.respondSteamConfirmations(STEAM_ITEM_ID, rows, true, "master-password"); advanceUntilIdle()
        assertEquals(listOf("1", "2"), writes)
        assertEquals("2", state.steamOperations.pending.single().targetId)
    }

    @Test fun batchRejectsDuplicateStaleOversizedAndBadPasswordBeforeFirstWrite() = runTest {
        val rows = (1..101).map { SteamConfirmation("$it", "nonce-$it", "2", "Trade $it", "", "", 10) }
        var writes = 0
        val state = unlockedState(object : EmptySteamService() {
            override suspend fun fetchConfirmations(session: SteamSession, nowSeconds: Long) = rows
            override suspend fun respondConfirmation(session: SteamSession, confirmation: SteamConfirmation, accept: Boolean, nowSeconds: Long): Boolean {
                writes++; return true
            }
        })
        state.refreshSteamConfirmations(STEAM_ITEM_ID); advanceUntilIdle()
        for (review in listOf(emptyList(), rows, listOf(rows[0], rows[0]), listOf(rows[0], rows[1].copy(nonce = "changed")))) {
            state.respondSteamConfirmations(STEAM_ITEM_ID, review, false, "master-password"); advanceUntilIdle()
        }
        state.respondSteamConfirmations(STEAM_ITEM_ID, rows.take(3), false, "wrong-password"); advanceUntilIdle()
        assertEquals(0, writes); assertTrue(state.steamOperations.pending.isEmpty())
        state.respondSteamConfirmations(STEAM_ITEM_ID, rows.take(3), false, "master-password"); advanceUntilIdle()
        assertEquals(3, writes); assertTrue(state.steamOperations.pending.isEmpty())
        assertEquals(98, state.steamConfirmations.size)
    }

    @Test fun cancellingMarketBatchStopsOnFalseReplyAndPreservesEarlierSuccess() = runTest {
        val rows = (1..3).map { SteamMarketListing("$it", 730, "2", "$it", "Synthetic", "Item $it", "", 100, 15, 0, true) }
        val writes = mutableListOf<String>()
        val state = unlockedState(object : EmptySteamService() {
            override suspend fun fetchMyListings(session: SteamSession, start: Int, count: Int) = SteamMarketListingsPage(rows, 3, 3, false)
            override suspend fun cancelMarketListing(session: SteamSession, listing: SteamMarketListing): Boolean {
                writes += listing.listingId; return listing.listingId != "2"
            }
        })
        state.refreshSteamMarket(STEAM_ITEM_ID); advanceUntilIdle()
        state.cancelSteamMarketListings(STEAM_ITEM_ID, rows, "master-password"); advanceUntilIdle()
        assertEquals(listOf("1", "2"), writes)
        assertEquals(listOf("2", "3"), state.steamMarketListings!!.items.map { it.listingId })
        assertEquals(2, state.steamMarketListings!!.totalActive)
        assertEquals("cancel-listing", state.steamOperations.pending.single().action)
        assertEquals("2", state.steamOperations.pending.single().targetId)
    }
    @Test fun deviceRevocationBlocksCurrentDeviceAndKeepsUnknownResultWithoutPersistingPasswords() = runTest {
        val device = com.monicapass.kmp.steam.SteamAuthorizedDevice("99", "Synthetic laptop", 1, true, null, null, false)
        var writes = 0
        val security = object : com.monicapass.kmp.steam.SteamAccountSecurityService by com.monicapass.kmp.steam.UnavailableSteamAccountSecurityService {
            override suspend fun authorizedDevices(session: SteamSession) = listOf(device, device.copy(tokenId = "100", isCurrent = true))
        }
        val auth = object : EmptyAuthenticationService() {
            override suspend fun revokeDevice(session: SteamSession, tokenId: String, accountName: String, password: String) {
                assertEquals("99", tokenId); assertEquals("synthetic-steam-password", password); writes++; error("Lost response")
            }
        }
        val storage = MemoryVaultStorage()
        val state = unlockedState(EmptySteamService(), auth, storage, security)
        state.refreshSteamAuthorizedDevices(STEAM_ITEM_ID); advanceUntilIdle()
        state.revokeSteamDevice(STEAM_ITEM_ID, state.steamAuthorizedDevices.last(), "alice", "synthetic-steam-password", "master-password"); advanceUntilIdle()
        assertEquals(0, writes)
        state.revokeSteamDevice(STEAM_ITEM_ID, device, "alice", "synthetic-steam-password", "wrong"); advanceUntilIdle()
        assertEquals(0, writes)
        state.revokeSteamDevice(STEAM_ITEM_ID, device, "alice", "synthetic-steam-password", "master-password"); advanceUntilIdle()
        assertEquals(1, writes); assertEquals("revoke-device", state.steamOperations.pending.single().action)
        state.lock(); advanceUntilIdle(); state.unlock("master-password"); advanceUntilIdle()
        assertEquals(1, state.steamOperations.pending.size); assertTrue(state.steamAuthorizedDevices.isEmpty())
        assertFalse(storage.bytes!!.decodeToString().contains("synthetic-steam-password"))
        state.refreshSteamAuthorizedDevices(STEAM_ITEM_ID); advanceUntilIdle()
        state.acknowledgeSteamReview(STEAM_ITEM_ID); advanceUntilIdle()
        assertTrue(state.steamOperations.pending.isEmpty()); assertEquals(1, writes)
    }

    @Test fun loginApprovalRequiresReviewedTargetAndKeepsUnknownOutcomeAcrossReopen() = runTest {
        val login = com.monicapass.kmp.steam.SteamPendingLogin("123", 1, "192.0.2.1", "Test", "XX", "Synthetic PC")
        var writes = 0
        val security = object : com.monicapass.kmp.steam.SteamAccountSecurityService by com.monicapass.kmp.steam.UnavailableSteamAccountSecurityService {
            override suspend fun pendingLogins(session: SteamSession) = listOf(login)
            override suspend fun respondLogin(session: SteamSession, login: com.monicapass.kmp.steam.SteamPendingLogin, approve: Boolean) {
                writes++; error("Synthetic lost response")
            }
        }
        val state = unlockedState(EmptySteamService(), security = security)
        state.respondSteamLogin(STEAM_ITEM_ID, login, true, "master-password"); advanceUntilIdle()
        assertEquals(0, writes)
        state.refreshSteamPendingLogins(STEAM_ITEM_ID); advanceUntilIdle()
        state.respondSteamLogin(STEAM_ITEM_ID, login, true, "wrong"); advanceUntilIdle(); assertEquals(0, writes)
        state.respondSteamLogin(STEAM_ITEM_ID, login, true, "master-password"); advanceUntilIdle()
        assertEquals(1, writes); assertEquals("login-approve", state.steamOperations.pending.single().action)
        state.lock(); advanceUntilIdle(); state.unlock("master-password"); advanceUntilIdle()
        assertTrue(state.steamPendingLogins.isEmpty()); assertEquals(1, state.steamOperations.pending.size)
        state.acknowledgeSteamReview(STEAM_ITEM_ID); advanceUntilIdle(); assertEquals(1, state.steamOperations.pending.size)
        state.refreshSteamPendingLogins(STEAM_ITEM_ID); advanceUntilIdle()
        state.acknowledgeSteamReview(STEAM_ITEM_ID); advanceUntilIdle()
        assertTrue(state.steamOperations.pending.isEmpty()); assertEquals(1, writes)
    }

    @Test fun marketPaginationAppendsAndSaleRejectsDifferentReviewedWallet() = runTest {
        val wallet = com.monicapass.kmp.steam.SteamWalletInfo.Fallback
        val item = SteamInventoryItem(730, "2", "9", "1", "0", 1, "Test", "Synthetic item", "", "", true, true, false, null)
        var writes = 0
        val service = object : EmptySteamService() {
            override suspend fun fetchInventoryOverview(session: SteamSession) = SteamInventoryOverview(emptyList(), wallet)
            override suspend fun fetchInventory(session: SteamSession, appId: Int, contextId: String, language: String, startAssetId: String?, count: Int) =
                SteamInventoryPage(listOf(item), null, false, 1)
            override suspend fun fetchMyListings(session: SteamSession, start: Int, count: Int) = SteamMarketListingsPage(
                listOf(SteamMarketListing((start + 1).toString(), 730, "2", "9", "Test", "Synthetic", "", 100, 15, 0, true)), 2, start + 1, start == 0)
            override suspend fun sellInventoryItem(session: SteamSession, item: SteamInventoryItem, priceReceive: Int): SteamMarketSellResult {
                writes++; return SteamMarketSellResult(true, false, null)
            }
        }
        val state = unlockedState(service)
        state.refreshSteamMarket(STEAM_ITEM_ID); advanceUntilIdle()
        state.refreshSteamMarket(STEAM_ITEM_ID, 1); advanceUntilIdle()
        assertEquals(listOf("1", "2"), state.steamMarketListings!!.items.map { it.listingId })
        state.refreshSteamInventory(STEAM_ITEM_ID); advanceUntilIdle()
        state.loadSteamInventory(STEAM_ITEM_ID, 730, "2"); advanceUntilIdle()
        state.sellSteamInventoryItem(STEAM_ITEM_ID, item, 100, wallet.copy(currency = 23), "master-password"); advanceUntilIdle()
        assertEquals(0, writes); assertTrue(state.steamOperations.pending.isEmpty())
        state.sellSteamInventoryItem(STEAM_ITEM_ID, item, 100, wallet, "master-password"); advanceUntilIdle()
        assertEquals(1, writes); assertTrue(state.steamOperations.pending.isEmpty())
    }

    @Test fun mutationRequiresPasswordAndUnknownResultSurvivesLockWithoutReplay() = runTest {
        val confirmation = SteamConfirmation("42", "nonce", "2", "Synthetic trade", "Synthetic item", "", 10)
        var writes = 0
        val service = object : EmptySteamService() {
            override suspend fun fetchConfirmations(session: SteamSession, nowSeconds: Long) = listOf(confirmation)
            override suspend fun respondConfirmation(session: SteamSession, confirmation: SteamConfirmation, accept: Boolean, nowSeconds: Long): Boolean {
                writes++; error("synthetic lost response")
            }
        }
        val storage = MemoryVaultStorage()
        val state = unlockedState(service, storage = storage)
        state.refreshSteamConfirmations(STEAM_ITEM_ID); advanceUntilIdle()
        state.respondSteamConfirmation(STEAM_ITEM_ID, confirmation, true, "incorrect"); advanceUntilIdle()
        assertEquals(0, writes); assertTrue(state.steamOperations.pending.isEmpty())
        state.respondSteamConfirmation(STEAM_ITEM_ID, confirmation, true, "master-password"); advanceUntilIdle()
        assertEquals(1, writes); assertEquals("confirmation-allow", state.steamOperations.pending.single().action)
        assertFalse(storage.bytes!!.decodeToString().contains("Synthetic trade"))
        state.respondSteamConfirmation(STEAM_ITEM_ID, confirmation, true, "master-password"); advanceUntilIdle()
        assertEquals(1, writes)
        state.lock(); advanceUntilIdle(); state.unlock("master-password"); advanceUntilIdle()
        assertEquals(1, state.steamOperations.pending.size); assertTrue(state.steamReviewReady.isEmpty())
        state.acknowledgeSteamReview(STEAM_ITEM_ID); advanceUntilIdle()
        assertEquals(1, state.steamOperations.pending.size)
        state.refreshSteamConfirmations(STEAM_ITEM_ID); advanceUntilIdle()
        assertEquals(1, state.steamOperations.pending.size)
        state.acknowledgeSteamReview(STEAM_ITEM_ID); advanceUntilIdle()
        assertTrue(state.steamOperations.pending.isEmpty()); assertEquals(1, state.steamOperations.reviewed.size)
        assertEquals(1, writes)
    }

    @Test fun backgroundRevokesLateMutationResultAndPreservesIntent() = runTest {
        val confirmation = SteamConfirmation("42", "nonce", "2", "Synthetic", "", "", 10)
        val entered = CompletableDeferred<Unit>(); val reply = CompletableDeferred<Boolean>()
        val service = object : EmptySteamService() {
            override suspend fun fetchConfirmations(session: SteamSession, nowSeconds: Long) = listOf(confirmation)
            override suspend fun respondConfirmation(session: SteamSession, confirmation: SteamConfirmation, accept: Boolean, nowSeconds: Long) =
                kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { entered.complete(Unit); reply.await() }
        }
        val state = unlockedState(service)
        state.refreshSteamConfirmations(STEAM_ITEM_ID); advanceUntilIdle()
        state.respondSteamConfirmation(STEAM_ITEM_ID, confirmation, false, "master-password")
        runCurrent(); entered.await()
        state.updateSteamForeground(false); reply.complete(true); advanceUntilIdle()
        assertTrue(state.steamConfirmations.isEmpty()); assertEquals(null, state.steamNetworkMessage)
        assertEquals(1, state.steamOperations.pending.size); assertFalse(state.steamNetworkBusy)
        state.updateSteamForeground(true)
        assertEquals(1, state.steamOperations.pending.size)
    }

    @Test fun queuedAppearanceCannotEraseSteamIntent() = runTest {
        val vault = SecureVaultService(MemoryVaultStorage(), JvmVaultCrypto(defaultKdfIterations = 10_000))
        vault.create("master-password")
        val previous = vault.getUiPreferences()
        val journal = com.monicapass.kmp.steam.SteamOperationJournal(pending = listOf(
            com.monicapass.kmp.steam.SteamOperationIntent("intent", "item", STEAM_ID, "sell", "asset", "Synthetic", 100, 50, 1)))
        vault.saveSteamOperations(journal, previous.steamOperations, vault.sessionGeneration)
        vault.saveUiPreferences(previous.copy(language = "ja"))
        assertEquals(journal, vault.getUiPreferences().steamOperations)
        vault.close()
    }

    @Test
    fun confirmationResultsReachUnlockedStateThroughInjectedService() = runTest {
        val expected = SteamConfirmation("1", "nonce", "2", "Market", "Sell item", "", 10)
        val state = unlockedState(ImmediateSteamService(listOf(expected)))

        state.refreshSteamConfirmations(STEAM_ITEM_ID)
        advanceUntilIdle()

        assertEquals(listOf(expected), state.steamConfirmations)
        assertEquals("completed", state.steamNetworkMessage)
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
        security: com.monicapass.kmp.steam.SteamAccountSecurityService = com.monicapass.kmp.steam.UnavailableSteamAccountSecurityService,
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
            steamAccountSecurityService = security,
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
            steamSharedSecretBase64 = "MTIzNDU2Nzg5MDEyMzQ1Njc4OTA=",
            steamRevocationCode = "R12345",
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
