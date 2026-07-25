package com.monicapass.kmp.platform

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesktopLifecycleLockControllerTest {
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
