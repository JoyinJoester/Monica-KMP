package com.monicapass.kmp.platform

import java.util.concurrent.CountDownLatch
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.desktop.UserSessionEvent
import java.awt.desktop.SystemSleepEvent
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DesktopLifecycleLockControllerTest {
    @Test
    fun timerDeliversTheLockOnTheSwingEventThread() {
        val deliveredOnUiThread = AtomicBoolean()
        val triggered = CountDownLatch(1)
        val controller = DesktopLifecycleLockController(gracePeriodMillis = 1)
        try {
            controller.attach {
                deliveredOnUiThread.set(SwingUtilities.isEventDispatchThread())
                triggered.countDown()
            }
            controller.restartTimer()
            assertTrue(triggered.await(2, TimeUnit.SECONDS))
            assertTrue(deliveredOnUiThread.get())
        } finally {
            controller.close()
        }
    }

    @Test
    fun foregroundActivityRejectsAnOldCallbackAndRearmsIdleLock() {
        val queued = LinkedBlockingQueue<() -> Unit>()
        val locks = AtomicInteger()
        val controller = DesktopLifecycleLockController(1, dispatchCallback = { queued.add(it) })
        try {
            controller.attach { locks.incrementAndGet() }
            controller.restartTimer()
            val oldCallback = assertNotNull(queued.poll(2, TimeUnit.SECONDS))
            controller.restartTimer()
            SwingUtilities.invokeAndWait { oldCallback() }
            assertEquals(0, locks.get())

            val currentCallback = assertNotNull(queued.poll(2, TimeUnit.SECONDS))
            SwingUtilities.invokeAndWait { currentCallback() }
            assertEquals(1, locks.get())
        } finally {
            controller.close()
        }
    }

    @Test
    fun returningToTheWindowOrTypingAfterTheDeadlineCannotRenewTheExpiredSession() {
        var now = 0L
        var locks = 0
        DesktopLifecycleLockController(60_000, nanoTime = { now }).use { controller ->
            controller.attach { locks++ }
            controller.restartTimer()
            now = TimeUnit.SECONDS.toNanos(59)
            controller.lockIfExpired()
            assertEquals(0, locks)
            now = TimeUnit.SECONDS.toNanos(60)
            controller.lockIfExpired()
            assertEquals(1, locks)
            controller.recordActivity()
            now = TimeUnit.SECONDS.toNanos(115)
            controller.recordActivity()
            now = TimeUnit.SECONDS.toNanos(121)
            controller.lockIfExpired()
            assertEquals(1, locks)
            now = TimeUnit.SECONDS.toNanos(176)
            controller.recordActivity()
            assertEquals(2, locks)
            controller.lockIfExpired()
            assertEquals(2, locks)
            now = TimeUnit.SECONDS.toNanos(236)
            controller.lockIfExpired()
            assertEquals(3, locks)
        }
    }

    @Test
    fun closeRejectsATimerCallbackAlreadyQueuedForTheUiThread() {
        val queued = LinkedBlockingQueue<() -> Unit>()
        val locks = AtomicInteger()
        val controller = DesktopLifecycleLockController(1, dispatchCallback = { queued.add(it) })
        try {
            controller.attach { locks.incrementAndGet() }
            controller.restartTimer()
            val callback = assertNotNull(queued.poll(2, TimeUnit.SECONDS))
            controller.close()
            SwingUtilities.invokeAndWait { callback() }
            assertEquals(0, locks.get())
        } finally {
            controller.close()
        }
    }

    @Test
    fun systemLockRevokesImmediatelyAndInvalidatesAnAlreadyQueuedTimeout() {
        val queued = LinkedBlockingQueue<() -> Unit>()
        val locks = AtomicInteger()
        val controller = DesktopLifecycleLockController(1, dispatchCallback = { queued.add(it) })
        try {
            controller.attach { locks.incrementAndGet() }
            controller.restartTimer()
            val oldCallback = assertNotNull(queued.poll(2, TimeUnit.SECONDS))
            controller.lockImmediately()
            assertEquals(1, locks.get())
            oldCallback()
            assertEquals(1, locks.get())
        } finally {
            controller.close()
        }
    }

    @Test
    fun updatedGracePeriodReschedulesTheCurrentLock() {
        val triggered = CountDownLatch(1)
        val controller = DesktopLifecycleLockController(gracePeriodMillis = 5_000)
        try {
            controller.attach { triggered.countDown() }
            controller.restartTimer()
            controller.updateGracePeriodMillis(30)
            assertTrue(triggered.await(2, TimeUnit.SECONDS))
        } finally {
            controller.close()
        }
    }

    @Test fun sessionAndPowerNotificationsBypassGraceAndStopAfterDetach() {
        org.junit.Assume.assumeFalse(GraphicsEnvironment.isHeadless())
        SwingUtilities.invokeAndWait {
            val window = Frame()
            val lifecycle = DesktopAppLifecycleLock(window, 60_000)
            var calls = 0
            try {
                lifecycle.attach { calls++ }
                lifecycle.userSessionDeactivated(UserSessionEvent(UserSessionEvent.Reason.LOCK))
                lifecycle.userSessionDeactivated(UserSessionEvent(UserSessionEvent.Reason.CONSOLE))
                lifecycle.userSessionActivated(UserSessionEvent(UserSessionEvent.Reason.REMOTE))
                lifecycle.systemAboutToSleep(SystemSleepEvent())
                lifecycle.systemAwoke(SystemSleepEvent())
                assertEquals(5, calls)
            } finally {
                lifecycle.detach()
                window.dispose()
            }
            lifecycle.systemAwoke(SystemSleepEvent())
            assertEquals(5, calls)
        }
    }
}
