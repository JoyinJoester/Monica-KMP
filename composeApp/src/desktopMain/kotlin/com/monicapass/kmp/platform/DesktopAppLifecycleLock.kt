package com.monicapass.kmp.platform

import java.awt.Frame
import java.awt.Window
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit

class DesktopAppLifecycleLock(
    private val window: Window,
    private val gracePeriodMillis: Long = 30_000L,
    private val scheduler: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor(DaemonThreadFactory),
) : AppLifecycleLock {
    private val controller = DesktopLifecycleLockController(gracePeriodMillis, scheduler)
    private val listener = object : WindowAdapter() {
        override fun windowLostFocus(event: WindowEvent) {
            controller.onBackground()
        }

        override fun windowGainedFocus(event: WindowEvent) {
            controller.onForeground()
        }

        override fun windowIconified(event: WindowEvent) {
            controller.onBackground()
        }
    }

    override fun attach(onBackground: () -> Unit) {
        controller.attach(onBackground)
        window.addWindowFocusListener(listener)
        if (window is Frame && window.state == Frame.ICONIFIED) controller.onBackground()
    }

    override fun detach() {
        window.removeWindowFocusListener(listener)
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
) : AutoCloseable {
    private val lock = Any()
    private var callback: (() -> Unit)? = null
    private var gracePeriodMillis = gracePeriodMillis.coerceAtLeast(1L)
    private var pendingLock: ScheduledFuture<*>? = null

    fun attach(onBackground: () -> Unit) = synchronized(lock) {
        callback = onBackground
    }

    fun onBackground() = synchronized(lock) {
        pendingLock?.cancel(false)
        pendingLock = scheduler.schedule(
            { synchronized(lock) { callback }?.invoke() },
            gracePeriodMillis.coerceAtLeast(1L),
            TimeUnit.MILLISECONDS,
        )
    }

    fun updateGracePeriodMillis(value: Long) = synchronized(lock) {
        gracePeriodMillis = value.coerceAtLeast(1L)
        pendingLock?.cancel(false)
        pendingLock = null
    }

    fun onForeground() = synchronized(lock) {
        pendingLock?.cancel(false)
        pendingLock = null
    }

    override fun close() {
        synchronized(lock) {
            pendingLock?.cancel(false)
            pendingLock = null
            callback = null
            scheduler.shutdownNow()
        }
    }
}
