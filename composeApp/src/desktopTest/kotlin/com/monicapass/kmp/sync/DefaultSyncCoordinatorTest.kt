package com.monicapass.kmp.sync

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class DefaultSyncCoordinatorTest {
    @Test
    fun stableKeysAreDeterministicAndCompatibilityTargetsShareOnlyDedupeKey() {
        val cards = SyncTarget.KeePassCompatibilityIndex(null, setOf(SyncItemKind.BANK_CARD))
        val documents = SyncTarget.KeePassCompatibilityIndex(7, setOf(SyncItemKind.DOCUMENT))

        assertEquals(SyncKey(KEEPASS_COMPATIBILITY_INDEX_DEDUPE_KEY), cards.defaultDedupeKey)
        assertEquals(cards.defaultDedupeKey, documents.defaultDedupeKey)
        assertEquals("keepass_compat:all:bank_card", cards.stableKey.value)
        assertEquals("keepass_compat:7:document", documents.stableKey.value)
        assertEquals(SyncPriority.MANUAL, SyncPriority.forTrigger(SyncTrigger.MANUAL))
        assertEquals(SyncPriority.LOCAL_MUTATION, SyncPriority.forTrigger(SyncTrigger.LOCAL_MUTATION))
    }

    @Test
    fun duplicateIsMergedAndHigherPriorityRequestRunsAfterCurrentExecution() = runTest {
        activeScope = this
        val release = CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        val executor = executor { request ->
            calls += request.requestId
            if (request.requestId == "visible") release.await()
            SyncExecutionResult.Success(testScheduler.currentTime)
        }
        val coordinator = coordinator(executor)

        assertIs<SyncEnqueueResult.Accepted>(coordinator.request(request("visible", SyncTrigger.PAGE_VISIBLE)))
        runCurrent()
        assertIs<SyncEnqueueResult.Merged>(coordinator.request(request("duplicate", SyncTrigger.PAGE_VISIBLE)))
        assertIs<SyncEnqueueResult.Accepted>(coordinator.request(request("manual", SyncTrigger.MANUAL)))

        release.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("visible", "manual"), calls)
        assertEquals(SyncPhase.SUCCESS, store(coordinator).snapshot()[target.defaultDedupeKey]?.phase)
    }

    @Test
    fun localMutationDebounceKeepsLatestRequestAndResetsDelay() = runTest {
        activeScope = this
        val calls = mutableListOf<String>()
        val coordinator = coordinator(executor { request ->
            calls += request.requestId
            SyncExecutionResult.Success(testScheduler.currentTime)
        })

        coordinator.request(request("first", SyncTrigger.LOCAL_MUTATION, debounceMs = 1_000))
        runCurrent()
        advanceTimeBy(500)
        val replacement = assertIs<SyncEnqueueResult.Accepted>(
            coordinator.request(request("second", SyncTrigger.LOCAL_MUTATION, debounceMs = 1_000)),
        )
        assertEquals("first", replacement.replacedRequestId)

        advanceTimeBy(999)
        runCurrent()
        assertTrue(calls.isEmpty())
        advanceTimeBy(1)
        runCurrent()

        assertEquals(listOf("second"), calls)
    }

    @Test
    fun retryUsesBoundedBackoffAndRecoveryScheduler() = runTest {
        activeScope = this
        val calls = mutableListOf<SyncTrigger>()
        val scheduled = mutableListOf<Pair<Int, Long>>()
        var canceled = false
        val scheduler = object : SyncWorkScheduler {
            override suspend fun scheduleRecovery(request: SyncRequest, attempt: Int, runAtMillis: Long) {
                scheduled += attempt to runAtMillis
            }

            override suspend fun cancelRecovery(key: SyncKey) {
                canceled = true
            }
        }
        val coordinator = coordinator(
            executor = executor { request ->
                calls += request.trigger
                if (calls.size < 3) {
                    SyncExecutionResult.Failed(
                        testScheduler.currentTime,
                        SyncError(SyncErrorKind.REMOTE_UNAVAILABLE, "temporary", retryable = true),
                    )
                } else {
                    SyncExecutionResult.Success(testScheduler.currentTime, "synced")
                }
            },
            scheduler = scheduler,
            retryDelay = { attempt -> attempt * 100L },
        )

        coordinator.request(request("retry", SyncTrigger.LOCAL_MUTATION, maxRetryCount = 2))
        advanceUntilIdle()

        assertEquals(listOf(SyncTrigger.LOCAL_MUTATION, SyncTrigger.RETRY, SyncTrigger.RETRY), calls)
        assertEquals(listOf(1 to 100L, 2 to 300L), scheduled)
        assertTrue(canceled)
        val status = store(coordinator).snapshot()[target.defaultDedupeKey]
        assertEquals(SyncPhase.SUCCESS, status?.phase)
        assertEquals("synced", status?.progressLabel)
    }

    @Test
    fun retryStopsAtConfiguredLimit() = runTest {
        activeScope = this
        var calls = 0
        val coordinator = coordinator(
            executor = executor {
                calls += 1
                SyncExecutionResult.Failed(
                    testScheduler.currentTime,
                    SyncError(SyncErrorKind.RATE_LIMITED, "limited", retryable = true),
                )
            },
            retryDelay = { 10 },
        )

        coordinator.request(request("limited", SyncTrigger.APP_START, maxRetryCount = 2))
        advanceUntilIdle()

        assertEquals(3, calls)
        assertEquals(SyncPhase.FAILED, store(coordinator).snapshot()[target.defaultDedupeKey]?.phase)
    }

    @Test
    fun throttleSkipsAutomaticRequestButManualRequestBypassesWindow() = runTest {
        activeScope = this
        val calls = mutableListOf<String>()
        val coordinator = coordinator(executor { request ->
            calls += request.requestId
            SyncExecutionResult.Success(testScheduler.currentTime)
        })

        coordinator.request(request("first", SyncTrigger.PAGE_VISIBLE, throttleMs = 30_000))
        runCurrent()
        advanceTimeBy(5_000)
        val skipped = coordinator.request(request("second", SyncTrigger.PAGE_VISIBLE, throttleMs = 30_000))
        val manual = coordinator.request(request("manual", SyncTrigger.MANUAL, throttleMs = 30_000))
        advanceUntilIdle()

        assertIs<SyncEnqueueResult.Skipped>(skipped)
        assertIs<SyncEnqueueResult.Accepted>(manual)
        assertEquals(listOf("first", "manual"), calls)
    }

    @Test
    fun cancellationDropsPendingRequestsAndPublishesCanceledState() = runTest {
        activeScope = this
        val never = CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        val coordinator = coordinator(executor { request ->
            calls += request.requestId
            never.await()
            SyncExecutionResult.Success(testScheduler.currentTime)
        })

        coordinator.request(request("running", SyncTrigger.PAGE_VISIBLE))
        runCurrent()
        coordinator.request(request("pending", SyncTrigger.MANUAL))
        coordinator.cancel(target.defaultDedupeKey, "test cancel")
        runCurrent()

        assertEquals(listOf("running"), calls)
        assertEquals(SyncPhase.CANCELED, store(coordinator).snapshot()[target.defaultDedupeKey]?.phase)
    }

    @Test
    fun conflictIsTerminalAndQueuedMutationRequiresAFeatureNewRequest() = runTest {
        activeScope = this
        val release = CompletableDeferred<Unit>()
        val calls = mutableListOf<String>()
        val coordinator = coordinator(executor { request ->
            calls += request.requestId
            if (request.requestId == "conflict") {
                release.await()
                SyncExecutionResult.Conflict(
                    testScheduler.currentTime,
                    SyncError(SyncErrorKind.CONFLICT, "conflict evidence retained"),
                )
            } else {
                SyncExecutionResult.Success(testScheduler.currentTime)
            }
        })

        coordinator.request(request("conflict", SyncTrigger.PAGE_VISIBLE))
        runCurrent()
        coordinator.request(request("queued", SyncTrigger.LOCAL_MUTATION))
        release.complete(Unit)
        runCurrent()

        assertEquals(listOf("conflict"), calls)
        assertEquals(SyncPhase.CONFLICT, store(coordinator).snapshot()[target.defaultDedupeKey]?.phase)

        coordinator.request(request("resolved", SyncTrigger.MANUAL))
        advanceUntilIdle()
        assertEquals(listOf("conflict", "resolved"), calls)
    }

    @Test
    fun networkAndTargetLockPreflightBlockBeforeExecutor() = runTest {
        activeScope = this
        var called = false
        val statusStore = DefaultSyncStatusStore()
        val coordinator = DefaultSyncCoordinator(
            scope = this,
            executors = listOf(executor {
                called = true
                SyncExecutionResult.Success(testScheduler.currentTime)
            }),
            statusStore = statusStore,
            networkGate = SyncNetworkGate { policy ->
                SyncError(SyncErrorKind.NETWORK_UNAVAILABLE, "offline").takeIf { policy == SyncNetworkPolicy.REQUIRED }
            },
            targetGate = SyncTargetGate {
                SyncError(SyncErrorKind.TARGET_LOCKED, "locked")
            },
            nowMillis = { testScheduler.currentTime },
        )

        val network = coordinator.request(
            request("network", SyncTrigger.MANUAL).copy(networkPolicy = SyncNetworkPolicy.REQUIRED),
        )
        val locked = coordinator.request(
            request("locked", SyncTrigger.MANUAL).copy(requiresUnlockedTarget = true),
        )

        assertEquals(SyncErrorKind.NETWORK_UNAVAILABLE, assertIs<SyncEnqueueResult.Blocked>(network).error.kind)
        assertEquals(SyncErrorKind.TARGET_LOCKED, assertIs<SyncEnqueueResult.Blocked>(locked).error.kind)
        assertFalse(called)
    }

    private val target = SyncTarget.KeePassDatabase(7)
    private lateinit var lastStore: DefaultSyncStatusStore

    private fun coordinator(
        executor: SyncExecutor,
        scheduler: SyncWorkScheduler = NoOpSyncWorkScheduler,
        retryDelay: (Int) -> Long = { 1_000 },
    ): DefaultSyncCoordinator {
        lastStore = DefaultSyncStatusStore()
        return DefaultSyncCoordinator(
            scope = currentTestScope(),
            executors = listOf(executor),
            statusStore = lastStore,
            workScheduler = scheduler,
            retryDelayMillis = retryDelay,
            nowMillis = { currentTestSchedulerTime() },
        )
    }

    private fun store(coordinator: DefaultSyncCoordinator): DefaultSyncStatusStore = lastStore

    private fun request(
        id: String,
        trigger: SyncTrigger,
        debounceMs: Long = 0,
        throttleMs: Long = 0,
        maxRetryCount: Int = 0,
    ) = SyncRequest(
        requestId = id,
        target = target,
        trigger = trigger,
        createdAtMillis = currentTestSchedulerTime(),
        debounceMs = debounceMs,
        throttleMs = throttleMs,
        maxRetryCount = maxRetryCount,
    )

    private fun executor(block: suspend (SyncRequest) -> SyncExecutionResult) = object : SyncExecutor {
        override fun canExecute(target: SyncTarget) = true
        override suspend fun execute(request: SyncRequest) = block(request)
    }

    private lateinit var activeScope: kotlinx.coroutines.test.TestScope

    private fun currentTestScope(): kotlinx.coroutines.test.TestScope = activeScope
    private fun currentTestSchedulerTime(): Long = activeScope.testScheduler.currentTime
}
