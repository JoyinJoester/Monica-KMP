package com.monicapass.kmp.platform

import java.awt.Desktop
import java.awt.Window
import java.awt.desktop.SystemSleepEvent
import java.awt.desktop.SystemSleepListener
import java.awt.desktop.UserSessionEvent
import java.awt.desktop.UserSessionListener
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities

class DesktopAppLifecycleLock(
    private val window: Window,
    private val gracePeriodMillis: Long = 30_000L,
    scheduler: ScheduledExecutorService = ScheduledThreadPoolExecutor(1, DaemonThreadFactory).apply {
        removeOnCancelPolicy = true
    },
) : AppLifecycleLock, UserSessionListener, SystemSleepListener {
    private val controller = DesktopLifecycleLockController(gracePeriodMillis, scheduler)
    private var desktop: Desktop? = null
    private val focusObserver = DesktopAppFocusObserver(window, onActivity = controller::recordActivity) {
        // Switching windows or restoring from the tray isn't user input in the vault.
        controller.lockIfExpired()
    }

    override fun attach(onBackground: () -> Unit) {
        controller.attach(onBackground)
        controller.restartTimer()
        focusObserver.attach()
        if (Desktop.isDesktopSupported()) {
            desktop = Desktop.getDesktop().takeIf {
                it.isSupported(Desktop.Action.APP_EVENT_USER_SESSION) || it.isSupported(Desktop.Action.APP_EVENT_SYSTEM_SLEEP)
            }
            desktop?.addAppEventListener(this)
        }
    }

    override fun userSessionDeactivated(event: UserSessionEvent) = controller.lockImmediately()
    override fun userSessionActivated(event: UserSessionEvent) = controller.lockImmediately()
    override fun systemAboutToSleep(event: SystemSleepEvent) = controller.lockImmediately()
    override fun systemAwoke(event: SystemSleepEvent) = controller.lockImmediately()

    override fun detach() {
        desktop?.removeAppEventListener(this)
        desktop = null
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
    private val nanoTime: () -> Long = System::nanoTime,
) : AutoCloseable {
    private val lock = Any()
    private var callback: (() -> Unit)? = null
    private var gracePeriodMillis = gracePeriodMillis.coerceAtLeast(1L)
    private var pendingLock: ScheduledFuture<*>? = null
    private var deadlineNanos = 0L
    private var generation = 0L
    private var closed = false

    fun attach(onBackground: () -> Unit) = synchronized(lock) {
        check(!closed) { "Lifecycle controller is closed" }
        cancelPendingLock()
        callback = onBackground
    }

    // A blocked EDT can receive focus or input before the queued timeout callback.
    // Once the deadline has passed, that input must not extend the old session.
    fun lockIfExpired() {
        val revoke = synchronized(lock) {
            if (pendingLock == null || nanoTime() - deadlineNanos < 0) return
            cancelPendingLock()
            callback
        }
        revoke?.invoke()
    }

    fun recordActivity() {
        lockIfExpired()
        restartTimer()
    }

    fun restartTimer() = synchronized(lock) {
        if (closed || callback == null) return@synchronized
        cancelPendingLock()
        deadlineNanos = nanoTime() + TimeUnit.MILLISECONDS.toNanos(gracePeriodMillis)
        val expectedGeneration = generation
        pendingLock = scheduler.schedule(
            {
                dispatchCallback {
                    synchronized(lock) {
                        // A settings change, earlier input or disposal may have superseded this timer.
                        if (!closed && generation == expectedGeneration) {
                            pendingLock = null
                            callback?.invoke()
                        }
                    }
                }
            },
            gracePeriodMillis,
            TimeUnit.MILLISECONDS,
        )
    }

    fun updateGracePeriodMillis(value: Long) = synchronized(lock) {
        gracePeriodMillis = value.coerceAtLeast(1L)
        restartTimer()
    }

    fun lockImmediately() {
        // Desktop events are delivered on the AWT event thread. Do not queue a
        // cancellable timeout here, even if focus returns during resume.
        val revoke = synchronized(lock) {
            cancelPendingLock()
            callback
        }
        revoke?.invoke()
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
