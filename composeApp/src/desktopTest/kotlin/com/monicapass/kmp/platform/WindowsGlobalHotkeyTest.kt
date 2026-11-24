package com.monicapass.kmp.platform

import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Test
import kotlin.test.*

/** Injectable message queue: tests do not register shortcuts with Windows or open native windows. */
class WindowsGlobalHotkeyTest {
    @Test fun conflictingReplacementKeepsOldBindingAndSuccessfulReplacementRegistersBeforeUnregistering() {
        val backend = Backend()
        val hotkey = WindowsGlobalHotkey({}, backend)
        try {
            assertEquals(GlobalHotkeyUpdateStatus.SUCCESS, hotkey.update(GlobalFillShortcut.DEFAULT).await().status)
            val originalId = backend.registered.keys.single()
            val alternative = assertNotNull(GlobalFillShortcut.parse("Ctrl+Shift+F9"))
            backend.conflicts += alternative
            val conflict = hotkey.update(alternative).await()
            assertEquals(GlobalHotkeyUpdateStatus.CONFLICT, conflict.status)
            assertEquals(GlobalFillShortcut.DEFAULT, conflict.shortcut)
            assertEquals(mapOf(originalId to GlobalFillShortcut.DEFAULT), backend.registered.toMap())
            backend.conflicts.clear()
            val before = backend.events.size
            assertEquals(GlobalHotkeyUpdateStatus.SUCCESS, hotkey.update(alternative).await().status)
            val replacementEvents = backend.events.drop(before)
            assertTrue(replacementEvents[0].startsWith("REGISTER"))
            assertEquals("UNREGISTER $originalId", replacementEvents[1])
            assertEquals(alternative, hotkey.currentShortcut)
            assertEquals(1, backend.registered.size)
        } finally { hotkey.close(); hotkey.termination.await() }
        assertTrue(backend.registered.isEmpty())
        assertTrue(backend.nativeThreadNames.all { it == "Monica-global-fill-hotkey" })
    }

    @Test fun retiredAndReusedIdsCannotDispatchStaleKeyMessages() {
        val backend = Backend()
        val activations = AtomicInteger()
        val hotkey = WindowsGlobalHotkey({ activations.incrementAndGet() }, backend)
        try {
            hotkey.update(GlobalFillShortcut.DEFAULT).await()
            val oldId = backend.registered.keys.single()
            val second = assertNotNull(GlobalFillShortcut.parse("Ctrl+Shift+F9"))
            hotkey.update(second).await()
            val third = assertNotNull(GlobalFillShortcut.parse("Ctrl+Alt+F10"))
            hotkey.update(third).await()
            assertEquals(oldId, backend.registered.keys.single(), "Controller alternates its two owned IDs")
            backend.messages.add(WindowsGlobalHotkeyMessage.Activated(oldId, GlobalFillShortcut.DEFAULT.modifiers, GlobalFillShortcut.DEFAULT.virtualKey))
            backend.messages.add(WindowsGlobalHotkeyMessage.Activated(oldId, third.modifiers, third.virtualKey))
            backend.messages.add(WindowsGlobalHotkeyMessage.Activated(oldId, second.modifiers, second.virtualKey))
            backend.flush().await()
            assertEquals(1, activations.get())
        } finally { hotkey.close(); hotkey.termination.await() }
    }

    @Test fun disableUnregistersAndClosedCallbacksAndUpdatesStayRevoked() {
        val backend = Backend()
        val activations = AtomicInteger()
        val hotkey = WindowsGlobalHotkey({ activations.incrementAndGet() }, backend)
        hotkey.update(GlobalFillShortcut.DEFAULT).await()
        val id = backend.registered.keys.single()
        assertEquals(GlobalHotkeyUpdateStatus.SUCCESS, hotkey.update(null).await().status)
        assertNull(hotkey.currentShortcut)
        assertTrue(backend.registered.isEmpty())
        hotkey.close()
        hotkey.close()
        hotkey.termination.await()
        backend.messages.add(WindowsGlobalHotkeyMessage.Activated(id, GlobalFillShortcut.DEFAULT.modifiers, GlobalFillShortcut.DEFAULT.virtualKey))
        assertEquals(GlobalHotkeyUpdateStatus.CLOSED, hotkey.update(GlobalFillShortcut.DEFAULT).await().status)
        assertEquals(0, activations.get())
        assertTrue(backend.registered.isEmpty())
    }

    @Test fun closingDuringNativeRegistrationRollsBackTheCandidateAndCompletesTheFuture() {
        val backend = Backend().apply { registrationStarted = CountDownLatch(1); registrationRelease = CountDownLatch(1) }
        val activations = AtomicInteger()
        val hotkey = WindowsGlobalHotkey({ activations.incrementAndGet() }, backend)
        val update = hotkey.update(GlobalFillShortcut.DEFAULT)
        try {
            assertTrue(backend.registrationStarted!!.await(2, TimeUnit.SECONDS))
            hotkey.close()
            backend.registrationRelease!!.countDown()
            assertEquals(GlobalHotkeyUpdateStatus.CLOSED, update.await().status)
            hotkey.termination.await()
            assertTrue(backend.registered.isEmpty())
            assertEquals(0, activations.get())
        } finally { backend.registrationRelease!!.countDown(); hotkey.close(); hotkey.termination.await() }
    }

    @Test fun callbacksCannotTerminateTheMessageThreadAndNativeFailureStillCompletesUpdate() {
        val backend = Backend()
        val hotkey = WindowsGlobalHotkey({ error("Synthetic callback failure") }, backend)
        try {
            hotkey.update(GlobalFillShortcut.DEFAULT).await()
            val id = backend.registered.keys.single()
            backend.messages.add(WindowsGlobalHotkeyMessage.Activated(id, GlobalFillShortcut.DEFAULT.modifiers, GlobalFillShortcut.DEFAULT.virtualKey))
            backend.flush().await()
            assertEquals(GlobalHotkeyUpdateStatus.SUCCESS, hotkey.update(GlobalFillShortcut.DEFAULT).await().status)
            backend.registrationFailure = true
            val failed = hotkey.update(assertNotNull(GlobalFillShortcut.parse("Ctrl+Shift+F9"))).await()
            assertEquals(GlobalHotkeyUpdateStatus.UNAVAILABLE, failed.status)
            assertEquals(GlobalFillShortcut.DEFAULT, hotkey.currentShortcut)
        } finally { hotkey.close(); hotkey.termination.await() }
    }

    @Test fun unsupportedPlatformCompletesAvailabilityAndTerminatesWithoutRegistering() {
        val backend = Backend().apply { supported = false }
        val hotkey = WindowsGlobalHotkey({}, backend)
        try {
            assertEquals(GlobalHotkeyUpdateStatus.UNAVAILABLE, hotkey.update(GlobalFillShortcut.DEFAULT).await().status)
            hotkey.termination.await()
            assertTrue(backend.registered.isEmpty())
        } finally { hotkey.close() }
    }

    @Test fun cancelledCandidateAndFailedOldUnregistrationBothPreserveThePreviousBinding() {
        val backend = Backend()
        val hotkey = WindowsGlobalHotkey({}, backend)
        try {
            hotkey.update(GlobalFillShortcut.DEFAULT).await()
            val oldId = backend.registered.keys.single()
            val replacement = assertNotNull(GlobalFillShortcut.parse("Ctrl+Shift+F9"))
            backend.failedUnregistrations += oldId
            assertEquals(GlobalHotkeyUpdateStatus.UNAVAILABLE, hotkey.update(replacement).await().status)
            assertEquals(mapOf(oldId to GlobalFillShortcut.DEFAULT), backend.registered.toMap())
            assertEquals(GlobalFillShortcut.DEFAULT, hotkey.currentShortcut)
            backend.failedUnregistrations.clear()
            backend.registrationStarted = CountDownLatch(1)
            backend.registrationRelease = CountDownLatch(1)
            val cancelled = hotkey.update(replacement)
            assertTrue(backend.registrationStarted!!.await(2, TimeUnit.SECONDS))
            assertTrue(cancelled.cancel(false))
            backend.registrationRelease!!.countDown()
            backend.flush().await()
            assertEquals(mapOf(oldId to GlobalFillShortcut.DEFAULT), backend.registered.toMap())
            assertEquals(GlobalFillShortcut.DEFAULT, hotkey.currentShortcut)
        } finally { backend.registrationRelease?.countDown(); hotkey.close(); hotkey.termination.await() }
    }

    @Test fun thrownNativeFailureTerminatesAndAllLaterUpdatesCompleteUnavailable() {
        val backend = Backend()
        val hotkey = WindowsGlobalHotkey({}, backend)
        try {
            hotkey.update(GlobalFillShortcut.DEFAULT).await()
            backend.throwOnRegister = true
            assertEquals(GlobalHotkeyUpdateStatus.UNAVAILABLE,
                hotkey.update(assertNotNull(GlobalFillShortcut.parse("Ctrl+Shift+F9"))).await().status)
            hotkey.termination.await()
            assertTrue(backend.registered.isEmpty())
            assertEquals(GlobalHotkeyUpdateStatus.UNAVAILABLE, hotkey.update(GlobalFillShortcut.DEFAULT).await().status)
        } finally { hotkey.close() }
    }

    private fun <T> CompletableFuture<T>.await(): T = get(3, TimeUnit.SECONDS)

    private class Backend : WindowsGlobalHotkeyBackend {
        private class Barrier(val completed: CompletableFuture<Unit>)
        val messages = LinkedBlockingQueue<Any>()
        val registered = ConcurrentHashMap<Int, GlobalFillShortcut>()
        val conflicts = ConcurrentHashMap.newKeySet<GlobalFillShortcut>()
        val failedUnregistrations = ConcurrentHashMap.newKeySet<Int>()
        val events = CopyOnWriteArrayList<String>()
        val nativeThreadNames = CopyOnWriteArrayList<String>()
        @Volatile var supported = true
        @Volatile var registrationFailure = false
        @Volatile var throwOnRegister = false
        @Volatile var registrationStarted: CountDownLatch? = null
        @Volatile var registrationRelease: CountDownLatch? = null
        override fun beginQueue(): Int = if (supported) 42 else 0
        override fun nextMessage(): WindowsGlobalHotkeyMessage {
            while (true) {
                when (val message = messages.take()) {
                    is WindowsGlobalHotkeyMessage -> return message
                    is Barrier -> message.completed.complete(Unit)
                }
            }
        }
        fun flush(): CompletableFuture<Unit> = CompletableFuture<Unit>().also { messages.add(Barrier(it)) }
        override fun wake(threadId: Int): Boolean { messages.add(WindowsGlobalHotkeyMessage.Wake); return true }
        override fun register(id: Int, shortcut: GlobalFillShortcut): WindowsHotkeyRegistration {
            nativeThreadNames += Thread.currentThread().name
            events += "REGISTER $id"
            registrationStarted?.countDown()
            registrationRelease?.await(2, TimeUnit.SECONDS)
            if (throwOnRegister) error("Synthetic native failure")
            if (registrationFailure) return WindowsHotkeyRegistration.FAILED
            if (shortcut in conflicts) return WindowsHotkeyRegistration.CONFLICT
            registered[id] = shortcut
            return WindowsHotkeyRegistration.REGISTERED
        }
        override fun unregister(id: Int): Boolean {
            nativeThreadNames += Thread.currentThread().name
            events += "UNREGISTER $id"
            if (id in failedUnregistrations) return false
            registered.remove(id)
            return true
        }
    }
}
