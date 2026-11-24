package com.monicapass.kmp.presentation

import com.monicapass.kmp.exchange.UnavailableExchangeFileGateway
import com.monicapass.kmp.providers.*
import com.monicapass.kmp.providers.bitwarden.*
import com.monicapass.kmp.vault.*
import kotlinx.coroutines.*
import kotlin.test.*

internal fun SteamSessionWriteFixture.interruptUpload() {
    server.loseUpload = true
    app.confirmNativeSteamSession(review()); settleNativeSteam(app)
    check(state.writeFrozen && server.uploads == 1 && server.deletes == 0)
    server.loseUpload = false
    app.selectSteamNativeSource(null)
}

internal fun SteamSessionWriteFixture.openRecovery(): SteamReplacementRecoveryReview {
    state.openSteamReplacementRecovery(state.steamReplacementRecoveryKeys.single()); settle()
    return requireNotNull(state.steamReplacementRecoveryReview)
}

class BitwardenSteamRecoveryStateTest {
    @Test fun encryptedColdReceiptRequiresReadOnlyVerificationThenSeparateCurrentContinuation() = runBlocking {
        SteamSessionWriteFixture().use { f ->
            f.interruptUpload()
            f.state.lock(); f.vault.close()
            assertIs<VaultOpenResult.Success>(f.vault.unlock("local-master")); f.state.hydrate(); f.state.show()
            assertNull(f.app.steamNativeSource); assertNull(f.state.bitwardenView)
            val cold = f.openRecovery(); val before = f.server.requests.toList()
            assertFalse(cold.canContinue)
            f.state.recoverSteamReplacement(cold, removeOriginal = true); f.settle()
            assertEquals(before, f.server.requests)
            f.state.recoverSteamReplacement(cold); f.settle()
            assertNull(f.state.problem)
            val ready = assertNotNull(f.state.steamReplacementRecoveryReview)
            assertEquals(BitwardenSteamReplacementPhase.READY_TO_REMOVE, ready.phase); assertTrue(ready.canContinue)
            assertTrue(f.state.writeFrozen); assertEquals(0, f.server.deletes)
            assertTrue(f.server.requests.drop(before.size).all { it.startsWith("GET ") })
            f.state.recoverSteamReplacement(cold, true); f.settle(); assertEquals(0, f.server.deletes)
            f.state.recoverSteamReplacement(ready, true); f.settle()
            assertNull(f.state.problem); assertNull(f.state.steamReplacementRecoveryReview)
            assertFalse(f.state.writeFrozen); assertEquals(1, f.server.allocations); assertEquals(1, f.server.uploads); assertEquals(1, f.server.deletes)
            assertEquals(1, f.vault.getProviderConnections().bitwardenSteamReplacementHistory[f.state.activeKey]!!.size)
            f.state.recoverSteamReplacement(ready, true); f.settle(); assertEquals(1, f.server.deletes)
        }
    }

    @Test fun removedOnServerIsReconciledWithoutDeleteReplayButUnchangedOriginalStaysUnresolved() = runBlocking {
        for (deleted in listOf(true, false)) SteamSessionWriteFixture().use { f ->
            f.server.loseDelete = deleted; f.server.rejectDelete = !deleted
            f.app.confirmNativeSteamSession(f.review()); settleNativeSteam(f.app)
            f.app.selectSteamNativeSource(null)
            f.state.lock(); f.state.hydrate(); f.state.show()
            val pending = f.openRecovery()
            assertEquals(BitwardenSteamReplacementPhase.REMOVING, pending.phase)
            f.state.recoverSteamReplacement(pending); f.settle()
            assertEquals(1, f.server.deletes)
            if (deleted) {
                assertFalse(f.state.writeFrozen); assertNull(f.state.steamReplacementRecoveryReview)
                val receipt = f.state.connections.bitwardenSteamReplacementHistory[f.state.activeKey]!!.single()
                assertEquals(BitwardenSteamRemovalProof.VERIFIED_ABSENT, receipt.removalProof)
            } else {
                assertTrue(f.state.writeFrozen); assertEquals(ProviderProblem.CONFLICT, f.state.problem)
                val retry = assertNotNull(f.state.steamReplacementRecoveryReview)
                assertFalse(retry.canContinue)
                f.state.recoverSteamReplacement(retry); f.settle(); assertEquals(1, f.server.deletes)
            }
        }
    }

    @Test fun closedReopenedOrBackgroundReviewRevokesContinuationAndSyncCannotReleaseHold() = runBlocking {
        for (action in listOf("close", "reopen", "background", "home")) SteamSessionWriteFixture().use { f ->
            f.interruptUpload(); f.state.recoverSteamReplacement(f.openRecovery()); f.settle()
            val ready = assertNotNull(f.state.steamReplacementRecoveryReview); assertTrue(ready.canContinue)
            when (action) {
                "close" -> f.state.cancelSteamReplacementRecovery()
                "reopen" -> f.openRecovery()
                "background" -> f.state.suspendForBackground()
                else -> f.state.home()
            }
            f.state.recoverSteamReplacement(ready, true); f.settle(); assertEquals(0, f.server.deletes)
            f.state.resumeAfterBackground(); f.openRecovery()
            f.state.syncBitwarden(); f.settle(); assertTrue(f.state.writeFrozen)
            assertTrue(f.vault.getProviderConnections().pendingBitwardenSteamReplacements.isNotEmpty())
        }
    }

    @Test fun cancellingBlockedReadKeepsExactReceiptAndLateResultCannotPublishOrRemove() = runBlocking {
        for (background in listOf(false, true)) SteamSessionWriteFixture().use { f ->
            f.interruptUpload(); val pending = f.openRecovery(); val before = f.vault.getProviderConnections()
            f.blockedMethod = "GET"
            f.state.recoverSteamReplacement(pending)
            withTimeout(20_000) { f.started.await() }
            assertTrue(f.state.steamReplacementRecoveryBusy)
            if (background) f.state.suspendForBackground() else f.state.cancelSteamReplacementRecovery()
            f.release.complete(Unit)
            withTimeout(20_000) { while (f.state.steamReplacementRecoveryBusy) delay(5) }
            f.settle(); assertNull(f.state.steamReplacementRecoveryReview)
            assertEquals(before, f.vault.getProviderConnections())
            assertEquals(0, f.server.deletes); assertEquals(1, f.server.allocations); assertEquals(1, f.server.uploads)
        }
    }

    @Test fun protectedColdRecoveryAndContinuationEachRequireTheirOwnPasswordProof() = runBlocking {
        ReplacementFixture().use { f ->
            f.vault.create(ReplacementFixture.MASTER); f.server.protect(); f.service.restoreCached(f.account, f.server.snapshot())
            f.server.loseUpload = true
            val failure = assertFailsWith<BitwardenVaultException> { f.replaceProtected(f.server.password) }
            f.cold(failure.account!!)
            val record = f.journal.record(); val key = "bitwarden:${f.account.providerIdentity()}"
            f.vault.saveProviderConnections(ProviderConnections(bitwarden = listOf(SavedBitwardenConnection(failure.account!!, f.server.snapshot())),
                pendingWrites = setOf(key), pendingBitwardenSteamReplacements = mapOf(key to record)), f.vault.sessionGeneration, expected = f.vault.getProviderConnections())
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val state = ProviderWorkspaceState(f.vault, scope, UnavailableExchangeFileGateway, bitwarden = f.service,
                backupPayloads = JvmBackupPayloadStore(java.io.File(f.root, "payloads")))
            try {
                suspend fun settle() { withTimeout(20_000) { while (state.busy) delay(5) } }
                state.hydrate(); state.show(); state.openSteamReplacementRecovery(key); settle()
                val cold = assertNotNull(state.steamReplacementRecoveryReview); assertTrue(cold.requiresPassword)
                val before = f.server.requests.size
                state.recoverSteamReplacement(cold); settle(); assertEquals(before, f.server.requests.size)
                state.recoverSteamReplacement(cold, password = "wrong"); settle()
                assertEquals(ProviderProblem.AUTHENTICATION, state.problem); assertEquals(before, f.server.requests.size)
                state.recoverSteamReplacement(assertNotNull(state.steamReplacementRecoveryReview), password = f.server.password); settle()
                val ready = assertNotNull(state.steamReplacementRecoveryReview); assertTrue(ready.canContinue)
                state.recoverSteamReplacement(ready, true); settle(); assertEquals(0, f.server.deletes)
                state.recoverSteamReplacement(ready, true, "wrong"); settle(); assertEquals(0, f.server.deletes)
                val reproved = assertNotNull(state.steamReplacementRecoveryReview); assertFalse(reproved.canContinue)
                state.recoverSteamReplacement(reproved, password = f.server.password); settle()
                state.recoverSteamReplacement(assertNotNull(state.steamReplacementRecoveryReview), true, f.server.password); settle()
                assertNull(state.problem); assertFalse(state.writeFrozen); assertEquals(1, f.server.deletes)
                assertNull(state.protectedSteamGuard); assertNull(state.bitwardenDetail)
            } finally { state.lock(); scope.cancel() }
        }
    }
}
