package com.monicapass.kmp.platform

import java.awt.Window
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities

class DesktopAppLifecycleLock(
    private val window: Window,
    private val gracePeriodMillis: Long = 30_000L,
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor(DaemonThreadFactory),
) : AppLifecycleLock {
    private val controller = DesktopLifecycleLockController(gracePeriodMillis, scheduler)
    private val focusObserver = DesktopAppFocusObserver(window) { focused ->
        if (focused) controller.onForeground() else controller.onBackground()
    }

    override fun attach(onBackground: () -> Unit) {
        controller.attach(onBackground)
        focusObserver.attach()
    }

    override fun detach() {
        focusObserver.close()
        controller.close()
    }

    override fun updateGracePeriodMillis(gracePeriodMillis: Long) {
        controller.updateGracePeriodMillis(gracePeriodMillis)
    }

    private object DaemonThreadFactory : ThreadFactory {
        override fun newThread(runnable: Runnable): Thread = Thread(runnable, "monica-lifecycle-lock").apply {
            isDaemon = true
        }
    }
}

class DesktopLifecycleLockController(
    gracePeriodMillis: Long,
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor {
        Thread(it, "monica-lifecycle-controller").apply { isDaemon = true }
    },
    private val dispatchCallback: (() -> Unit) -> Unit = { SwingUtilities.invokeLater(it) },
) : AutoCloseable {
    private val lock = Any()
    private var callback: (() -> Unit)? = null
    private var gracePeriodMillis = gracePeriodMillis.coerceAtLeast(1L)
    private var pendingLock: ScheduledFuture<*>? = null
    private var generation = 0L
    private var closed = false

    fun attach(onBackground: () -> Unit) = synchronized(lock) {
        check(!closed) { "Lifecycle controller is closed" }
        cancelPendingLock()
        callback = onBackground
    }

    fun onBackground() = synchronized(lock) {
        if (closed || callback == null) return@synchronized
        cancelPendingLock()
        val expectedGeneration = generation
        pendingLock = scheduler.schedule(
            {
                dispatchCallback {
                    synchronized(lock) {
                        // Recheck on the UI thread: the timer may already have queued this
                        // callback when focus returned, settings changed, or the app closed.
                        if (!closed && generation == expectedGeneration) {
                            pendingLock = null
                            callback?.invoke()
                        }
                    }
                }
            },
            gracePeriodMillis.coerceAtLeast(1L),
            TimeUnit.MILLISECONDS,
        )
    }

    fun updateGracePeriodMillis(value: Long) = synchronized(lock) {
        gracePeriodMillis = value.coerceAtLeast(1L)
        cancelPendingLock()
    }

    fun onForeground() = synchronized(lock) {
        cancelPendingLock()
    }

    private fun cancelPendingLock() {
        generation += 1L
        pendingLock?.cancel(false)
        pendingLock = null
    }

    override fun close() {
        synchronized(lock) {
            closed = true
            cancelPendingLock()
            callback = null
            scheduler.shutdownNow()
        }
    }
}
