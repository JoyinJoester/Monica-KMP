package com.monicapass.kmp.platform

import java.util.concurrent.CountDownLatch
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
            controller.onBackground()
            assertTrue(triggered.await(2, TimeUnit.SECONDS))
            assertTrue(deliveredOnUiThread.get())
        } finally {
            controller.close()
        }
    }

    @Test
    fun foregroundRejectsATimerCallbackAlreadyQueuedForTheUiThread() {
        val queued = LinkedBlockingQueue<() -> Unit>()
        val locks = AtomicInteger()
        val controller = DesktopLifecycleLockController(1, dispatchCallback = { queued.add(it) })
        try {
            controller.attach { locks.incrementAndGet() }
            controller.onBackground()
            val oldCallback = assertNotNull(queued.poll(2, TimeUnit.SECONDS))
            controller.onForeground()
            SwingUtilities.invokeAndWait { oldCallback() }
            assertEquals(0, locks.get())

            controller.onBackground()
            val currentCallback = assertNotNull(queued.poll(2, TimeUnit.SECONDS))
            SwingUtilities.invokeAndWait { currentCallback() }
            assertEquals(1, locks.get())
        } finally {
            controller.close()
        }
    }

    @Test
    fun closeRejectsATimerCallbackAlreadyQueuedForTheUiThread() {
        val queued = LinkedBlockingQueue<() -> Unit>()
        val locks = AtomicInteger()
        val controller = DesktopLifecycleLockController(1, dispatchCallback = { queued.add(it) })
        try {
            controller.attach { locks.incrementAndGet() }
            controller.onBackground()
            val callback = assertNotNull(queued.poll(2, TimeUnit.SECONDS))
            controller.close()
            SwingUtilities.invokeAndWait { callback() }
            assertEquals(0, locks.get())
        } finally {
            controller.close()
        }
    }

    @Test
    fun foregroundCancelsPendingLockAndLaterBackgroundLocks() {
        val locks = AtomicInteger()
        val triggered = CountDownLatch(1)
        val controller = DesktopLifecycleLockController(gracePeriodMillis = 50)
        try {
            controller.attach {
                locks.incrementAndGet()
                triggered.countDown()
            }
            controller.onBackground()
            controller.onForeground()
            Thread.sleep(100)
            assertEquals(0, locks.get())

            controller.onBackground()
            assertTrue(triggered.await(2, TimeUnit.SECONDS))
            assertEquals(1, locks.get())
        } finally {
            controller.close()
        }
    }

    @Test
    fun updatedGracePeriodControlsTheNextBackgroundLock() {
        val triggered = CountDownLatch(1)
        val controller = DesktopLifecycleLockController(gracePeriodMillis = 5_000)
        try {
            controller.attach { triggered.countDown() }
            controller.updateGracePeriodMillis(30)
            controller.onBackground()
            assertTrue(triggered.await(2, TimeUnit.SECONDS))
        } finally {
            controller.close()
        }
    }
}
