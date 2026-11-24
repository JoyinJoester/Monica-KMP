package com.monicapass.kmp.presentation

import com.monicapass.kmp.providers.bitwarden.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import kotlin.test.*

internal fun SteamSessionWriteFixture.completedHistory(): BitwardenSteamReplacementRecord {
    val selected = if (app.canCompleteNativeSteamIdentity(id)) {
        app.beginNativeSteamIdentityLogin(id, "synthetic", "synthetic-password"); settleNativeSteam(app)
        requireNotNull(app.steamNativeSessionReview)
    } else review()
    app.confirmNativeSteamSession(selected); settleNativeSteam(app); app.selectSteamNativeSource(null)
    check(state.problem == null)
    return state.connections.bitwardenSteamReplacementHistory[state.activeKey]!!.last()
}
internal fun SteamSessionWriteFixture.historyReview(id: String): SteamReplacementHistoryReview {
    state.openSteamReplacementHistory(state.activeKey); settle(); state.reviewSteamReplacementHistory(id)
    return requireNotNull(state.steamReplacementHistoryReview)
}

class BitwardenSteamHistoryStateTest {
    @Test fun exactIdentitylessRestorationCreatesAnotherRecoveryPointAndConfirmationCannotBeReused() {
        SteamSessionWriteFixture(missingNativeSteamRaw).use { f ->
            val first = f.completedHistory(); val originallyUploaded = f.server.decryptPayload("new"); val review = f.historyReview(first.id)
            assertTrue(review.canRestore); assertFalse(review.requiresPassword)
            f.state.restoreSteamReplacementHistory(review); f.settle()
            assertNull(f.state.problem); assertFalse(f.state.writeFrozen); assertFalse(f.state.steamReplacementHistoryVisible)
            assertEquals(missingNativeSteamRaw, f.server.decryptPayload("new2"))
            assertEquals(listOf(first.id, f.state.connections.bitwardenSteamReplacementHistory[f.state.activeKey]!!.last().id),
                f.state.connections.bitwardenSteamReplacementHistory[f.state.activeKey]!!.map { it.id })
            assertEquals(first.id, f.state.connections.bitwardenSteamReplacementHistory[f.state.activeKey]!!.last().restoredFromId)
            f.state.restoreSteamReplacementHistory(review); f.settle(); assertEquals(2, f.server.allocations)
            val restored = f.state.connections.bitwardenSteamReplacementHistory[f.state.activeKey]!!.last()
            f.state.restoreSteamReplacementHistory(f.historyReview(restored.id)); f.settle()
            assertNull(f.state.problem); assertEquals(3, f.server.deletes)
            assertEquals(originallyUploaded, f.server.decryptPayload("new3"))
        }
    }

    @Test fun closeBackgroundHomeAndSourceSwitchRevokeSelectedHistoricalRestore() {
        for (action in listOf("close", "background", "home", "source", "new-review")) SteamSessionWriteFixture().use { f ->
            val first = f.completedHistory(); val review = f.historyReview(first.id)
            val before = f.server.requests.toList()
            when (action) {
                "close" -> f.state.cancelSteamReplacementHistory()
                "background" -> f.state.suspendForBackground()
                "home" -> f.state.home()
                "source" -> { f.state.openBitwarden(f.state.connections.bitwarden.single()); f.settle() }
                else -> f.state.reviewSteamReplacementHistory(first.id)
            }
            f.state.restoreSteamReplacementHistory(review); f.settle()
            assertEquals(before, f.server.requests); assertEquals(1, f.server.deletes)
        }
    }

    @Test fun laterNativeChangesRejectWithoutMutationsAndHistoryNeverReleasesAnUnrelatedHold() = runBlocking {
        SteamSessionWriteFixture().use { f ->
            val first = f.completedHistory(); val review = f.historyReview(first.id)
            f.server.remote = JsonObject(f.server.remote + ("vendor" to JsonPrimitive("later-change")))
            f.state.restoreSteamReplacementHistory(review); f.settle()
            assertEquals(ProviderProblem.CONFLICT, f.state.problem); assertEquals(1, f.server.allocations)
            assertFalse(f.state.writeFrozen); assertEquals(listOf(first), f.state.connections.bitwardenSteamReplacementHistory[f.state.activeKey])
            f.state.cancelSteamReplacementHistory()
            f.vault.saveProviderConnections(f.state.connections.copy(pendingWrites = setOf(f.state.activeKey)), f.vault.sessionGeneration, expected = f.vault.getProviderConnections())
            f.state.lock(); f.state.hydrate(); f.state.show()
            val key = f.state.steamReplacementHistoryKeys.single()
            f.state.openSteamReplacementHistory(key); f.settle(); f.state.reviewSteamReplacementHistory(first.id)
            val held = assertNotNull(f.state.steamReplacementHistoryReview); assertFalse(held.canRestore)
            val before = f.server.requests.toList(); f.state.restoreSteamReplacementHistory(held); f.settle()
            assertEquals(before, f.server.requests); assertTrue(f.state.writeFrozen)
        }
    }

    @Test fun cancellingAllocationKeepsBothHistoriesAndPendingReceiptAndLateResponseCannotPublish() = runBlocking {
        SteamSessionWriteFixture().use { f ->
            val first = f.completedHistory(); val review = f.historyReview(first.id)
            f.blockedMethod = "POST"; f.state.restoreSteamReplacementHistory(review)
            withTimeout(20_000) { f.started.await() }
            assertTrue(f.state.steamReplacementHistoryBusy)
            val pending = f.vault.getProviderConnections().pendingBitwardenSteamReplacements[f.state.activeKey]!!
            assertEquals(first.id, pending.restoredFromId)
            f.state.cancelSteamReplacementHistory(); f.release.complete(Unit)
            withTimeout(20_000) { while (f.state.steamReplacementHistoryBusy) delay(5) }; f.settle()
            assertFalse(f.state.steamReplacementHistoryVisible); assertNull(f.state.steamReplacementHistoryReview)
            assertEquals(listOf(first), f.vault.getProviderConnections().bitwardenSteamReplacementHistory[f.state.activeKey])
            assertTrue(f.state.writeFrozen); assertEquals(1, f.server.deletes)
            f.state.restoreSteamReplacementHistory(review); f.settle(); assertEquals(1, f.server.deletes)
        }
    }
}
