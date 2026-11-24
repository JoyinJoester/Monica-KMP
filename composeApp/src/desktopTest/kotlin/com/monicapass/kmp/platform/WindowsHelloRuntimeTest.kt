package com.monicapass.kmp.platform

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** All process pipes are in-memory fakes. No PowerShell, HWND, Hello UI or user data is opened. */
class WindowsHelloRuntimeTest {
    @Test
    fun matchingAvailabilityResponseUsesAnonymousRequestPipe() = runBlocking {
        val process = ReplyProcess { request -> reply(request, "Available") }
        var encodedHelper = ""
        val runtime = WindowsHelloRuntime(processFactory = { encoded -> encodedHelper = encoded; process })
        try {
            assertEquals("Available", withTimeout(3_000) { runtime.execute("check") })
            val request = process.request.await()
            assertEquals("check", request["operation"]!!.jsonPrimitive.content)
            assertEquals("", request["reason"]!!.jsonPrimitive.content)
            assertEquals(ProcessHandle.current().pid(), request["pid"]!!.jsonPrimitive.long)
            assertEquals(0L, request["hwnd"]!!.jsonPrimitive.long)
            assertTrue(request["id"]!!.jsonPrimitive.content.matches(Regex("[0-9a-f-]{36}")))
            val bootstrap = String(Base64.getDecoder().decode(encodedHelper), Charsets.UTF_16LE)
            assertFalse(bootstrap.contains(request["id"]!!.jsonPrimitive.content))
            assertTrue(encodedHelper.length < 24_000)
        } finally { process.releaseStdout(); runtime.close() }
    }

    @Test
    fun matchingVerificationResponsePreservesOwnerAndReasonWithoutPuttingThemInHelperCommand() = runBlocking {
        val process = ReplyProcess { request -> reply(request, "Verified") }
        var encodedHelper = ""
        val runtime = WindowsHelloRuntime(processFactory = { encoded -> encodedHelper = encoded; process })
        val syntheticReason = "Synthetic Hello consent 中文 73129"
        try {
            assertEquals("Verified", withTimeout(3_000) { runtime.execute("verify", syntheticReason, 73129) })
            val request = process.request.await()
            assertEquals("verify", request["operation"]!!.jsonPrimitive.content)
            assertEquals(syntheticReason, request["reason"]!!.jsonPrimitive.content)
            assertEquals(73129L, request["hwnd"]!!.jsonPrimitive.long)
            val bootstrap = String(Base64.getDecoder().decode(encodedHelper), Charsets.UTF_16LE)
            assertFalse(bootstrap.contains(syntheticReason))
            assertFalse(bootstrap.contains(request["id"]!!.jsonPrimitive.content))
        } finally { process.releaseStdout(); runtime.close() }
    }

    @Test
    fun multipleJsonDocumentsAndProgressPrefixesAreRejected() = runBlocking {
        for (response in listOf<(JsonObject) -> String>(
            { request -> reply(request, "Verified") + "\n" + reply(request, "Verified") },
            { request -> "diagnostic output\n" + reply(request, "Verified") },
            { request -> reply(request, "Verified") + "\nextra output" },
        )) {
            assertRejected(response)
        }
    }

    @Test
    fun mismatchedOrMissingNonceNeverAuthenticates() = runBlocking {
        assertRejected { buildJsonObject { put("id", "different-request"); put("status", "Verified") }.toString() }
        assertRejected { buildJsonObject { put("status", "Verified") }.toString() }
    }

    @Test
    fun statusMustBelongToTheRequestedOperationAndBeExact() = runBlocking {
        for (status in listOf("Available", "Unknown", "Verified ", "verified")) {
            assertRejected { request -> reply(request, status) }
        }
        val process = ReplyProcess { request -> reply(request, "Verified") }
        val runtime = WindowsHelloRuntime(processFactory = { process })
        try { assertEquals("Unavailable", withTimeout(3_000) { runtime.execute("check") }) }
        finally { process.releaseStdout(); runtime.close() }
    }

    @Test
    fun oversizedOutputIsRejectedAndItsStillRunningProcessIsDestroyed() = runBlocking {
        val process = ReplyProcess { request -> reply(request, "Verified") + " ".repeat(1025) }
        val runtime = WindowsHelloRuntime(processFactory = { process })
        try {
            assertEquals("Unavailable", withTimeout(3_000) { runtime.execute("verify", "synthetic", 12) })
            withTimeout(3_000) { process.destroySignal.await() }
            assertTrue(process.destroyed.get())
        } finally { process.releaseStdout(); runtime.close() }
    }

    @Test
    fun nonzeroExitCodeRejectsAnOtherwiseValidVerifiedResponse() = runBlocking {
        val process = ReplyProcess(exitCode = 7, response = { request -> reply(request, "Verified") })
        val runtime = WindowsHelloRuntime(processFactory = { process })
        try { assertEquals("Unavailable", withTimeout(3_000) { runtime.execute("verify", "synthetic", 12) }) }
        finally { process.releaseStdout(); runtime.close() }
    }

    @Test
    fun aProcessThatDoesNotExitCannotClaimSuccessFromItsOutput() = runBlocking {
        val process = ReplyProcess(exitWaitSucceeds = false, response = { request -> reply(request, "Verified") })
        val runtime = WindowsHelloRuntime(processFactory = { process })
        try {
            assertEquals("Unavailable", withTimeout(3_000) { runtime.execute("verify", "synthetic", 12) })
            withTimeout(3_000) { process.destroySignal.await() }
            assertTrue(process.destroyed.get())
        } finally { process.releaseStdout(); runtime.close() }
    }

    @Test
    fun independentDeadlineReturnsEvenWhenStdoutDoesNotUnblockOnDestroy() = runBlocking {
        val process = ReplyProcess(blockStdout = true, unblockOnDestroy = false,
            response = { request -> reply(request, "Verified") })
        val runtime = WindowsHelloRuntime(processFactory = { process }, verifyDeadlineMillis = 500)
        try {
            val pending = async { runtime.execute("verify", "synthetic", 12) }
            withTimeout(3_000) { process.readStarted.await() }
            assertEquals("Unavailable", withTimeout(3_000) { pending.await() })
            withTimeout(3_000) { process.destroySignal.await() }
            assertTrue(process.destroyed.get())
            assertFalse(process.stdoutReleased.get(), "Deadline must not wait for the read to reach EOF")
            // Let the fake deliver its late matching Verified reply only after the result
            // has already been rejected; this also releases the owned daemon reader.
            process.releaseStdout()
            assertEquals("Unavailable", pending.await())
        } finally { process.releaseStdout(); runtime.close() }
    }

    @Test
    fun availabilityUsesItsOwnIndependentDeadline() = runBlocking {
        val process = ReplyProcess(blockStdout = true, response = { request -> reply(request, "Available") })
        val runtime = WindowsHelloRuntime(processFactory = { process }, checkDeadlineMillis = 500,
            verifyDeadlineMillis = 30_000)
        try {
            val pending = async { runtime.execute("check") }
            withTimeout(3_000) { process.readStarted.await() }
            assertEquals("Unavailable", withTimeout(3_000) { pending.await() })
            withTimeout(3_000) { process.destroySignal.await() }
        } finally { process.releaseStdout(); runtime.close() }
    }

    @Test
    fun cancellingTheCallerDestroysOnlyItsOwnProcess() = runBlocking {
        val process = ReplyProcess(blockStdout = true, response = { request -> reply(request, "Verified") })
        val unrelated = ReplyProcess { request -> reply(request, "Verified") }
        val runtime = WindowsHelloRuntime(processFactory = { process })
        try {
            val pending = async { runtime.execute("verify", "synthetic", 12) }
            withTimeout(3_000) { process.readStarted.await() }
            pending.cancelAndJoin()
            withTimeout(3_000) { process.destroySignal.await() }
            assertTrue(process.destroyed.get())
            assertFalse(unrelated.destroyed.get())
            assertTrue(unrelated.isAlive)
        } finally { process.releaseStdout(); unrelated.releaseStdout(); runtime.close() }
    }

    @Test
    fun closeRevokesAPendingReadAndPreventsFurtherProcessCreation() = runBlocking {
        val process = ReplyProcess(blockStdout = true, response = { request -> reply(request, "Verified") })
        val creations = AtomicInteger()
        val runtime = WindowsHelloRuntime(processFactory = { creations.incrementAndGet(); process })
        try {
            val pending = async { runtime.execute("verify", "synthetic", 12) }
            withTimeout(3_000) { process.readStarted.await() }
            runtime.close()
            assertEquals("Unavailable", withTimeout(3_000) { pending.await() })
            withTimeout(3_000) { process.destroySignal.await() }
            assertEquals("Unavailable", runtime.execute("check"))
            assertEquals("Unavailable", runtime.execute("verify", "synthetic", 12))
            assertEquals(1, creations.get())
            runtime.close()
        } finally { process.releaseStdout(); runtime.close() }
    }

    @Test
    fun activeVerificationRejectsConcurrentRequestsWithoutCreatingAnotherHelper() = runBlocking {
        val process = ReplyProcess(blockStdout = true, response = { request -> reply(request, "Verified") })
        val creations = AtomicInteger()
        val runtime = WindowsHelloRuntime(processFactory = { creations.incrementAndGet(); process })
        try {
            val pending = async { runtime.execute("verify", "synthetic", 12) }
            withTimeout(3_000) { process.readStarted.await() }
            assertEquals("Unavailable", runtime.execute("check"))
            assertEquals("Unavailable", runtime.execute("verify", "another synthetic reason", 13))
            assertEquals(1, creations.get())
            pending.cancelAndJoin()
            withTimeout(3_000) { process.destroySignal.await() }
        } finally { process.releaseStdout(); runtime.close() }
    }

    @Test
    fun invalidOperationOrPromptIsRejectedBeforeStartingAProcess() = runBlocking {
        val creations = AtomicInteger()
        val runtime = WindowsHelloRuntime(processFactory = { creations.incrementAndGet(); error("Must not create a helper") })
        try {
            for ((operation, reason) in listOf("other" to "", "verify" to "x".repeat(257),
                "verify" to "line\nbreak", "verify" to "zero\u0000byte")) {
                assertEquals("Unavailable", runtime.execute(operation, reason, 12))
            }
            assertEquals(0, creations.get())
        } finally { runtime.close() }
    }

    private suspend fun assertRejected(response: (JsonObject) -> String) {
        val process = ReplyProcess(response = response)
        val runtime = WindowsHelloRuntime(processFactory = { process })
        try { assertEquals("Unavailable", withTimeout(3_000) { runtime.execute("verify", "synthetic", 12) }) }
        finally { process.releaseStdout(); runtime.close() }
    }

    private class ReplyProcess(
        private val blockStdout: Boolean = false,
        private val unblockOnDestroy: Boolean = true,
        private val exitCode: Int = 0,
        private val exitWaitSucceeds: Boolean = true,
        private val response: (JsonObject) -> String,
    ) : Process() {
        val request = CompletableDeferred<JsonObject>()
        val readStarted = CompletableDeferred<Unit>()
        val destroySignal = CompletableDeferred<Unit>()
        val destroyed = AtomicBoolean(false)
        val stdoutReleased = AtomicBoolean(false)
        private val alive = AtomicBoolean(true)
        private val gate = java.lang.Object()
        private var responseStream: ByteArrayInputStream? = null
        private val stdin = object : ByteArrayOutputStream() {
            override fun close() {
                val received = Json.parseToJsonElement(toString(Charsets.UTF_8)).jsonObject
                synchronized(gate) {
                    responseStream = ByteArrayInputStream(response(received).encodeToByteArray())
                    gate.notifyAll()
                }
                request.complete(received)
                super.close()
            }
        }
        private val stdout = object : InputStream() {
            private fun stream(): ByteArrayInputStream? = synchronized(gate) {
                readStarted.complete(Unit)
                while (responseStream == null && alive.get()) gate.wait()
                while (blockStdout && !stdoutReleased.get() && (alive.get() || !unblockOnDestroy)) gate.wait()
                responseStream
            }
            override fun read(): Int = stream()?.read() ?: -1
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
                stream()?.read(buffer, offset, length) ?: -1
        }
        fun releaseStdout() { stdoutReleased.set(true); synchronized(gate) { gate.notifyAll() } }
        override fun getOutputStream(): OutputStream = stdin
        override fun getInputStream(): InputStream = stdout
        override fun getErrorStream(): InputStream = ByteArrayInputStream(byteArrayOf())
        override fun isAlive(): Boolean = alive.get()
        override fun waitFor(): Int {
            synchronized(gate) { while (alive.get()) gate.wait() }
            return exitCode
        }
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean {
            if (exitWaitSucceeds) { alive.set(false); return true }
            return !alive.get()
        }
        override fun exitValue(): Int {
            if (alive.get()) throw IllegalThreadStateException()
            return exitCode
        }
        override fun destroy() {
            destroyed.set(true); alive.set(false); destroySignal.complete(Unit)
            synchronized(gate) { gate.notifyAll() }
        }
        override fun destroyForcibly(): Process { destroy(); return this }
    }

    private companion object {
        fun reply(request: JsonObject, status: String): String = buildJsonObject {
            put("id", request["id"]!!.jsonPrimitive.content)
            put("status", status)
        }.toString()
    }
}
