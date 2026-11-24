package com.monicapass.kmp.exchange

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.*
import org.junit.Test
import kotlin.test.*

class ExchangeByteWriterTest {
    @Test fun cancellingDuringWriteWaitsForCloseBeforeCallerErasesSource() = runBlocking {
        val source = "Synthetic attachment bytes".encodeToByteArray()
        val expected = source.copyOf()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val closed = AtomicBoolean(false)
        val erased = AtomicBoolean(false)
        val result = ByteArrayOutputStream()
        val job = launch(Dispatchers.Default) {
            try {
                writeExchangeBytes(source) { object : OutputStream() {
                    override fun write(b: Int) = result.write(b)
                    override fun write(bytes: ByteArray, offset: Int, length: Int) {
                        entered.countDown()
                        check(release.await(10, TimeUnit.SECONDS))
                        result.write(bytes, offset, length)
                    }
                    override fun close() { closed.set(true) }
                } }
            } finally {
                assertTrue(closed.get(), "Caller must not erase bytes while the stream owns them")
                source.fill(0)
                erased.set(true)
            }
        }
        try {
            assertTrue(entered.await(10, TimeUnit.SECONDS))
            job.cancel()
            assertFalse(erased.get())
            assertFalse(job.isCompleted)
        } finally { release.countDown() }
        withTimeout(10_000) { job.join() }
        assertContentEquals(expected, result.toByteArray())
        assertTrue(erased.get())
        assertTrue(source.all { it == 0.toByte() })
    }

    @Test fun cancelledCallerNeverOpensDestination() = runBlocking {
        var opened = false
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            currentCoroutineContext().cancel()
            writeExchangeBytes(byteArrayOf(1)) { opened = true; ByteArrayOutputStream() }
        }
        job.join()
        assertFalse(opened)
    }

    @Test fun writeFailureClosesStreamAndPreservesOriginalException() = runBlocking {
        val error = IOException("Synthetic output failure")
        var closed = false
        val caught = runCatching { writeExchangeBytes(byteArrayOf(1, 2)) { object : OutputStream() {
            override fun write(b: Int) { throw error }
            override fun close() { closed = true }
        } } }.exceptionOrNull()
        assertIs<IOException>(caught)
        assertEquals(error.message, caught.message)
        // Coroutine stack-trace recovery may copy exceptions and retain the original as cause.
        assertTrue(generateSequence<Throwable>(caught) { it.cause }.any { it === error })
        assertTrue(closed)
    }
}
