package com.monicapass.kmp.sync

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class DefaultSyncCoordinator(
    private val scope: CoroutineScope,
    private val executors: List<SyncExecutor>,
    private val statusStore: SyncStatusStore = DefaultSyncStatusStore(),
    private val networkGate: SyncNetworkGate = SyncNetworkGate { null },
    private val targetGate: SyncTargetGate = SyncTargetGate { null },
    private val workScheduler: SyncWorkScheduler = NoOpSyncWorkScheduler,
    private val retryDelayMillis: (attempt: Int) -> Long = { attempt ->
        (1_000L * (1L shl (attempt - 1).coerceIn(0, 6))).coerceAtMost(60_000L)
    },
    private val nowMillis: () -> Long,
) : SyncCoordinator {
    private data class Runtime(
        var runningRequest: SyncRequest? = null,
        var runningJob: Job? = null,
        var executionStarted: Boolean = false,
        val pendingRequests: MutableList<SyncRequest> = mutableListOf(),
        var startedAtMillis: Long? = null,
    )

    private val mutex = Mutex()
    private val runtimes = mutableMapOf<SyncKey, Runtime>()
    private val lastSuccessAtByThrottleKey = mutableMapOf<SyncKey, Long>()

    override val statuses: Flow<Map<SyncKey, SyncTaskStatus>> = statusStore.statuses
    override fun observe(target: SyncTarget): Flow<SyncTaskStatus?> = statusStore.observe(target.defaultDedupeKey)
    override fun observe(key: SyncKey): Flow<SyncTaskStatus?> = statusStore.observe(key)

    override suspend fun request(request: SyncRequest): SyncEnqueueResult {
        val executor = executors.firstOrNull { it.canExecute(request.target) }
            ?: return blockPreflight(request, validationError("No SyncExecutor for ${request.target.kind}"))
        preflightError(request)?.let { return blockPreflight(request, it) }

        return mutex.withLock {
            val key = request.dedupeKey
            val runtime = runtimes[key]
            val running = runtime?.runningRequest
            if (runtime != null && running != null) {
                if (!runtime.executionStarted && shouldReplaceDebounced(running, request)) {
                    runtime.runningJob?.cancel(CancellationException("Debounced request replaced"))
                    val replacedId = running.requestId
                    runtime.runningRequest = null
                    runtime.runningJob = null
                    startLocked(key, runtime, request, executor)
                    return@withLock SyncEnqueueResult.Accepted(request, currentStatus(key, runtime), replacedId)
                }
                val decision = queueBehindRunning(runtime, running, request)
                val status = currentStatus(key, runtime)
                publish(status)
                return@withLock if (decision.accepted) {
                    SyncEnqueueResult.Accepted(request, status, decision.replaced?.requestId)
                } else {
                    SyncEnqueueResult.Merged(request, status)
                }
            }
            throttleSkipReason(request)?.let { return@withLock SyncEnqueueResult.Skipped(request, it) }
            val resolvedRuntime = runtime ?: Runtime().also { runtimes[key] = it }
            startLocked(key, resolvedRuntime, request, executor)
            SyncEnqueueResult.Accepted(request, currentStatus(key, resolvedRuntime))
        }
    }

    override suspend fun cancel(key: SyncKey, reason: String?) {
        mutex.withLock {
            val runtime = runtimes[key] ?: return
            runtime.pendingRequests.clear()
            val target = runtime.runningRequest?.target ?: statusStore.snapshot()[key]?.target
            runtime.runningJob?.cancel(CancellationException(reason ?: "Sync canceled"))
            if (runtime.runningJob == null && target != null) {
                publish(
                    SyncTaskStatus(
                        key = key,
                        target = target,
                        phase = SyncPhase.CANCELED,
                        lastFinishedAtMillis = nowMillis(),
                        progressLabel = reason,
                    ),
                )
                runtimes.remove(key)
            }
            workScheduler.cancelRecovery(key)
        }
    }

    private suspend fun startLocked(key: SyncKey, runtime: Runtime, request: SyncRequest, executor: SyncExecutor) {
        runtime.runningRequest = request
        runtime.executionStarted = request.debounceMs == 0L
        runtime.startedAtMillis = if (runtime.executionStarted) nowMillis() else null
        val job = scope.launch(start = CoroutineStart.LAZY) { runRequest(key, request, executor) }
        runtime.runningJob = job
        publish(currentStatus(key, runtime))
        job.start()
    }

    private suspend fun runRequest(key: SyncKey, request: SyncRequest, executor: SyncExecutor) {
        val result = try {
            if (request.debounceMs > 0) {
                delay(request.debounceMs)
                mutex.withLock {
                    val runtime = runtimes[key]
                    if (runtime?.runningRequest?.requestId != request.requestId) return
                    runtime.executionStarted = true
                    runtime.startedAtMillis = nowMillis()
                    publish(currentStatus(key, runtime))
                }
            }
            executeWithRetry(key, request, executor)
        } catch (error: CancellationException) {
            SyncExecutionResult.Canceled(nowMillis(), error.message)
        } catch (error: Exception) {
            SyncExecutionResult.Failed(
                nowMillis(),
                SyncError(SyncErrorKind.UNEXPECTED, error.message, retryable = false),
            )
        }
        finishExecution(key, request, result)
    }

    private suspend fun executeWithRetry(
        key: SyncKey,
        original: SyncRequest,
        executor: SyncExecutor,
    ): SyncExecutionResult {
        var attempt = 0
        while (true) {
            val request = if (attempt == 0) original else original.copy(trigger = SyncTrigger.RETRY)
            val result = preflightError(request)?.let { SyncExecutionResult.Blocked(nowMillis(), it) }
                ?: executor.execute(request)
            val error = result.retryableError()
            if (error == null || attempt >= original.maxRetryCount) {
                workScheduler.cancelRecovery(key)
                return result
            }
            attempt += 1
            val retryDelay = retryDelayMillis(attempt).coerceAtLeast(0)
            val retryAt = nowMillis() + retryDelay
            workScheduler.scheduleRecovery(request, attempt, retryAt)
            mutex.withLock {
                val runtime = runtimes[key]
                if (runtime?.runningRequest?.requestId != original.requestId) {
                    return SyncExecutionResult.Canceled(nowMillis(), "Request replaced")
                }
                publish(
                    currentStatus(key, runtime).copy(
                        phase = SyncPhase.QUEUED,
                        lastError = error,
                        nextRetryAtMillis = retryAt,
                        retryAttempt = attempt,
                        progressLabel = "retry",
                    ),
                )
            }
            delay(retryDelay)
            mutex.withLock {
                val runtime = runtimes[key]
                if (runtime?.runningRequest?.requestId != original.requestId) {
                    return SyncExecutionResult.Canceled(nowMillis(), "Request replaced")
                }
                publish(
                    currentStatus(key, runtime).copy(
                        phase = SyncPhase.RUNNING,
                        lastError = null,
                        nextRetryAtMillis = null,
                        retryAttempt = attempt,
                        lastTrigger = SyncTrigger.RETRY,
                    ),
                )
            }
        }
    }

    private suspend fun finishExecution(key: SyncKey, request: SyncRequest, result: SyncExecutionResult) {
        mutex.withLock {
            val runtime = runtimes[key] ?: return
            if (runtime.runningRequest?.requestId != request.requestId) return
            runtime.runningRequest = null
            runtime.runningJob = null
            runtime.executionStarted = false
            runtime.startedAtMillis = null
            publish(resultStatus(key, request, result))
            if (result is SyncExecutionResult.Success) {
                lastSuccessAtByThrottleKey[request.throttleKey] = result.finishedAtMillis
            }
            if (result is SyncExecutionResult.Conflict) {
                runtime.pendingRequests.clear()
                runtimes.remove(key)
                return
            }
            val next = runtime.takeNextPendingRequest()
            if (next == null) {
                runtimes.remove(key)
                return
            }
            val executor = executors.firstOrNull { it.canExecute(next.target) }
            if (executor == null) {
                publish(resultStatus(key, next, SyncExecutionResult.Blocked(nowMillis(), validationError("No SyncExecutor for ${next.target.kind}"))))
                runtimes.remove(key)
                return
            }
            preflightError(next)?.let { error ->
                publish(resultStatus(key, next, SyncExecutionResult.Blocked(nowMillis(), error)))
                runtimes.remove(key)
                return
            }
            startLocked(key, runtime, next, executor)
        }
    }

    private fun currentStatus(key: SyncKey, runtime: Runtime): SyncTaskStatus {
        val request = checkNotNull(runtime.runningRequest ?: runtime.pendingRequests.firstOrNull())
        val previous = statusStore.snapshot()[key]
        return SyncTaskStatus(
            key = key,
            target = request.target,
            phase = if (runtime.executionStarted) SyncPhase.RUNNING else SyncPhase.QUEUED,
            queuedCount = runtime.pendingRequests.size,
            runningRequestId = runtime.runningRequest?.requestId,
            lastTrigger = request.trigger,
            lastStartedAtMillis = runtime.startedAtMillis,
            lastSuccessAtMillis = previous?.lastSuccessAtMillis,
        )
    }

    private fun resultStatus(key: SyncKey, request: SyncRequest, result: SyncExecutionResult): SyncTaskStatus {
        val previous = statusStore.snapshot()[key]
        val finishedAt = result.finishedAtMillis()
        return SyncTaskStatus(
            key = key,
            target = request.target,
            phase = when (result) {
                is SyncExecutionResult.Success -> SyncPhase.SUCCESS
                is SyncExecutionResult.Failed -> SyncPhase.FAILED
                is SyncExecutionResult.Blocked -> SyncPhase.BLOCKED
                is SyncExecutionResult.Conflict -> SyncPhase.CONFLICT
                is SyncExecutionResult.Canceled -> SyncPhase.CANCELED
            },
            lastTrigger = request.trigger,
            lastFinishedAtMillis = finishedAt,
            lastSuccessAtMillis = if (result is SyncExecutionResult.Success) finishedAt else previous?.lastSuccessAtMillis,
            lastError = when (result) {
                is SyncExecutionResult.Failed -> result.error
                is SyncExecutionResult.Blocked -> result.error
                is SyncExecutionResult.Conflict -> result.error
                else -> null
            },
            progressLabel = when (result) {
                is SyncExecutionResult.Success -> result.detail
                is SyncExecutionResult.Canceled -> result.reason
                else -> null
            },
        )
    }

    private suspend fun blockPreflight(request: SyncRequest, error: SyncError): SyncEnqueueResult.Blocked {
        publish(
            SyncTaskStatus(
                key = request.dedupeKey,
                target = request.target,
                phase = SyncPhase.BLOCKED,
                lastTrigger = request.trigger,
                lastFinishedAtMillis = nowMillis(),
                lastError = error,
            ),
        )
        return SyncEnqueueResult.Blocked(request, error)
    }

    private fun preflightError(request: SyncRequest): SyncError? =
        networkGate.evaluate(request.networkPolicy)
            ?: targetGate.evaluate(request.target)?.takeIf { request.requiresUnlockedTarget }

    private fun throttleSkipReason(request: SyncRequest): String? {
        if (request.throttleMs <= 0 || request.priority.rank >= SyncPriority.MANUAL.rank) return null
        val lastSuccess = lastSuccessAtByThrottleKey[request.throttleKey] ?: return null
        val elapsed = nowMillis() - lastSuccess
        return if (elapsed in 0 until request.throttleMs) "throttle:${request.throttleMs - elapsed}ms" else null
    }

    private data class PendingDecision(val accepted: Boolean, val replaced: SyncRequest? = null)

    private fun queueBehindRunning(runtime: Runtime, running: SyncRequest, incoming: SyncRequest): PendingDecision {
        val index = runtime.pendingRequests.indexOfFirst { it.target.stableKey == incoming.target.stableKey }
        val pending = runtime.pendingRequests.getOrNull(index)
        if (!shouldReplayAfterRunning(running, incoming) && pending == null) return PendingDecision(false)
        val winner = when {
            pending == null -> incoming
            incoming.priority.rank >= pending.priority.rank -> incoming
            else -> pending
        }
        if (index >= 0) runtime.pendingRequests[index] = winner else runtime.pendingRequests += winner
        return PendingDecision(winner.requestId == incoming.requestId, pending?.takeIf { winner === incoming })
    }

    private fun shouldReplayAfterRunning(running: SyncRequest, incoming: SyncRequest): Boolean =
        incoming.target.stableKey != running.target.stableKey ||
            incoming.priority.rank > running.priority.rank ||
            incoming.trigger in replayTriggers

    private fun shouldReplaceDebounced(running: SyncRequest, incoming: SyncRequest): Boolean =
        incoming.target.stableKey == running.target.stableKey &&
            (incoming.priority.rank > running.priority.rank ||
                incoming.priority.rank == running.priority.rank && incoming.trigger in debounceReplacementTriggers)

    private fun Runtime.takeNextPendingRequest(): SyncRequest? {
        val index = pendingRequests.withIndex().maxByOrNull { it.value.priority.rank }?.index ?: return null
        return pendingRequests.removeAt(index)
    }

    private suspend fun publish(status: SyncTaskStatus) = statusStore.update(status)

    private companion object {
        val replayTriggers = setOf(
            SyncTrigger.MANUAL, SyncTrigger.LOCAL_MUTATION, SyncTrigger.RESTORE, SyncTrigger.DELETE, SyncTrigger.AUTOFILL_SAVE,
        )
        val debounceReplacementTriggers = setOf(
            SyncTrigger.LOCAL_MUTATION, SyncTrigger.FILE_CHANGED, SyncTrigger.REMOTE_NOTIFICATION,
        )
        fun validationError(message: String) = SyncError(SyncErrorKind.VALIDATION_FAILED, message, false)
    }
}

private fun SyncExecutionResult.retryableError(): SyncError? = when (this) {
    is SyncExecutionResult.Failed -> error.takeIf(SyncError::retryable)
    is SyncExecutionResult.Blocked -> error.takeIf(SyncError::retryable)
    else -> null
}

private fun SyncExecutionResult.finishedAtMillis(): Long = when (this) {
    is SyncExecutionResult.Success -> finishedAtMillis
    is SyncExecutionResult.Failed -> finishedAtMillis
    is SyncExecutionResult.Blocked -> finishedAtMillis
    is SyncExecutionResult.Conflict -> finishedAtMillis
    is SyncExecutionResult.Canceled -> finishedAtMillis
}
