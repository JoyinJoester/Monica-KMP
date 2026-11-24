package com.monicapass.kmp.platform.globalfill

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.File
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.test.*

/** Pipe/process fakes never inspect or manipulate the user's native foreground window. */
class WindowsAccessibilityBackendTest {
    @Test fun secretsUseOnlyStdinAndTheOwnedUtf8BufferIsClearedAfterAConfirmedWrite() = runBlocking {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val process = FakeProcess("{\"status\":\"ready\"}\n{\"status\":\"filled\",\"fieldsWritten\":1}\n", false)
        var command = ""
        val backend = PowerShellWindowsAccessibilityBackend({ encoded -> command = encoded; process })
        val secret = "{\"text\":\"Synthetic-Pipe-Only-Secret!\"}".encodeToByteArray()
        try {
            val response = backend.execute(buildJsonObject { put("mode", "focused") }, { secret }, { true })
            assertEquals("filled", response.code())
            val bootstrap = String(Base64.getDecoder().decode(command), Charsets.UTF_16LE)
            assertFalse(bootstrap.contains("Synthetic-Pipe-Only-Secret!"))
            assertTrue(command.length < 24_000)
            assertTrue(process.stdin.toString(Charsets.UTF_8).contains("Synthetic-Pipe-Only-Secret!"))
            assertTrue(secret.all { it == 0.toByte() })
        } finally { backend.close() }
    }

    @Test fun deadlineTerminatesAHungHelperAndDoesNotClaimSuccess() = runBlocking {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val process = FakeProcess("{\"status\":\"ready\"}\n", true)
        val backend = PowerShellWindowsAccessibilityBackend({ process }, 1_000_000_000L)
        try {
            val response = withTimeout(3_000) { backend.execute(buildJsonObject { put("mode", "focused") }, { "{}".encodeToByteArray() }, { true }) }
            assertEquals("partial", response.code())
            assertTrue(response.flag("uncertain"))
            assertEquals(0, response["fieldsWritten"]?.jsonPrimitive?.int)
            assertTrue(process.destroyed.get())
        } finally { backend.close() }
    }

    @Test fun sessionRevocationTerminatesAHungHelperAndRejectsLateResults() = runBlocking {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val entered = CompletableDeferred<Unit>()
        val current = AtomicBoolean(true)
        val process = FakeProcess("{\"status\":\"ready\"}\n", true)
        val backend = PowerShellWindowsAccessibilityBackend({ entered.complete(Unit); process })
        try {
            val pending = async { backend.execute(buildJsonObject { put("mode", "focused") }, { "{}".encodeToByteArray() }, current::get) }
            withTimeout(3_000) { entered.await(); process.secretWritten.await() }
            current.set(false)
            val response = withTimeout(3_000) { pending.await() }
            assertEquals("partial", response.code())
            assertTrue(response.flag("uncertain"))
            assertTrue(process.destroyed.get())
        } finally { backend.close() }
    }

    @Test fun coroutineCancellationKillsOnlyItsOwnedHelper() = runBlocking {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val entered = CompletableDeferred<Unit>()
        val process = FakeProcess("{\"status\":\"ready\"}\n", true)
        val backend = PowerShellWindowsAccessibilityBackend({ entered.complete(Unit); process })
        try {
            val pending = async { backend.execute(buildJsonObject { put("mode", "focused") }, { "{}".encodeToByteArray() }, { true }) }
            withTimeout(3_000) { entered.await() }
            pending.cancelAndJoin()
            withTimeout(3_000) { while (!process.destroyed.get()) kotlinx.coroutines.yield() }
        } finally { backend.close() }
    }

    @Test fun oversizedHelperOutputIsBoundedAndRejectedWithoutCredentialDelivery() = runBlocking {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val process = FakeProcess("x".repeat(17 * 1024) + "\n", false)
        val backend = PowerShellWindowsAccessibilityBackend({ process })
        var invoked = false
        try {
            assertEquals("failed", backend.execute(buildJsonObject { put("mode", "capture") }, { invoked = true; byteArrayOf(1) }, { true }).code())
            assertFalse(invoked)
        } finally { backend.close() }
    }

    @Test fun acknowledgementFailureAfterSecretDeliveryIsReportedAsUncertain() = runBlocking {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val process = FakeProcess("{\"status\":\"ready\"}\n", false)
        val backend = PowerShellWindowsAccessibilityBackend({ process })
        try {
            val response = backend.execute(buildJsonObject { put("mode", "focused") }, { "{}".encodeToByteArray() }, { true })
            assertEquals("partial", response.code())
            assertTrue(response.flag("uncertain"))
            assertEquals(0, response["fieldsWritten"]?.jsonPrimitive?.int)
        } finally { backend.close() }
    }

    @Test fun cancelAfterAcknowledgementRetainsConfirmedFieldCountsAndMarksUncertainty() = runBlocking {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val process = FakeProcess("{\"status\":\"ready\"}\n{\"status\":\"filled\",\"fieldsWritten\":1,\"charactersWritten\":8,\"usedKeyboard\":true}\n", true)
        val backend = PowerShellWindowsAccessibilityBackend({ process })
        try {
            val pending = async { backend.execute(buildJsonObject { put("mode", "focused") }, { "{}".encodeToByteArray() }, { true }) }
            withTimeout(3_000) { process.waitingForExit.await() }
            backend.cancel()
            val response = withTimeout(3_000) { pending.await() }
            assertEquals("partial", response.code())
            assertEquals(1, response["fieldsWritten"]?.jsonPrimitive?.int)
            assertEquals(8, response["charactersWritten"]?.jsonPrimitive?.int)
            assertTrue(response.flag("usedKeyboard") && response.flag("uncertain"))
        } finally { backend.close() }
    }

    @Test fun standardProviderInitializationRetriesOnlyTheFirstNullReferenceAndFailsClosed() {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"))
        val resource = checkNotNull(javaClass.getResourceAsStream("/windows/globalfill-uia.ps1"))
            .use { it.bufferedReader().readText() }
        val initialization = resource.substringAfter("# STANDARD_PROVIDER_REGISTRATION_BEGIN\n", "")
            .ifEmpty { resource.substringAfter("# STANDARD_PROVIDER_REGISTRATION_BEGIN\r\n", "") }
            .substringBefore("# STANDARD_PROVIDER_REGISTRATION_END")
        assertTrue(initialization.startsWith("function InitializeStandardProviders"))
        // Execute only the packaged initialization function with synthetic actions.
        // UIA assemblies, native methods, target windows and credentials are absent.
        val script = initialization + "\n" + """
            ${'$'}ErrorActionPreference = 'Stop'
            ${'$'}ProgressPreference = 'SilentlyContinue'
            ${'$'}results = @()
            foreach (${'$'}mode in @('success','null-once','null-twice','other-once','null-then-other')) {
                ${'$'}script:attempts = 0
                ${'$'}continued = ${'$'}false
                ${'$'}typeName = ''
                try {
                    InitializeStandardProviders {
                        ${'$'}script:attempts++
                        if (${'$'}mode -eq 'null-twice' -or ((${'$'}mode -in @('null-once','null-then-other')) -and ${'$'}script:attempts -eq 1)) { throw [NullReferenceException]::new() }
                        if (${'$'}mode -eq 'other-once' -or (${'$'}mode -eq 'null-then-other' -and ${'$'}script:attempts -eq 2)) { throw [InvalidOperationException]::new() }
                    }
                    ${'$'}continued = ${'$'}true
                } catch { ${'$'}typeName = ${'$'}_.Exception.GetBaseException().GetType().FullName }
                ${'$'}results += @{mode=${'$'}mode;attempts=${'$'}script:attempts;continued=${'$'}continued;typeName=${'$'}typeName}
            }
            [Console]::WriteLine((${'$'}results | ConvertTo-Json -Compress))
        """.trimIndent()
        val helper = File(System.getenv("SystemRoot") ?: "C:\\Windows", "System32/WindowsPowerShell/v1.0/powershell.exe")
        val encoded = Base64.getEncoder().encodeToString(script.toByteArray(Charsets.UTF_16LE))
        val process = ProcessBuilder(helper.absolutePath, "-NoProfile", "-NonInteractive", "-NoLogo", "-WindowStyle", "Hidden", "-EncodedCommand", encoded)
            .start()
        try {
            assertTrue(process.waitFor(5, TimeUnit.SECONDS), "Synthetic initialization policy process did not finish")
            val output = process.inputStream.bufferedReader().readText()
            val errors = process.errorStream.bufferedReader().readText()
            assertEquals(0, process.exitValue())
            assertTrue(errors.isBlank(), "Synthetic initialization policy process reported stderr")
            val cases = Json.parseToJsonElement(output.trim()).jsonArray.associateBy { it.jsonObject["mode"]!!.jsonPrimitive.content }
            assertEquals(5, cases.size)
            for ((mode, attempts, continued, typeName) in listOf(
                listOf("success", "1", "true", ""),
                listOf("null-once", "2", "true", ""),
                listOf("null-twice", "2", "false", "System.NullReferenceException"),
                listOf("other-once", "1", "false", "System.InvalidOperationException"),
                listOf("null-then-other", "2", "false", "System.InvalidOperationException"),
            )) {
                val outcome = assertNotNull(cases[mode]).jsonObject
                assertEquals(attempts.toInt(), outcome["attempts"]!!.jsonPrimitive.int, mode)
                assertEquals(continued.toBoolean(), outcome["continued"]!!.jsonPrimitive.boolean, mode)
                assertEquals(typeName, outcome["typeName"]!!.jsonPrimitive.content, mode)
            }
        } finally { if (process.isAlive) process.destroyForcibly() }
    }

    private class FakeProcess(prefix: String, private val hang: Boolean) : Process() {
        val secretWritten = CompletableDeferred<Unit>()
        val waitingForExit = CompletableDeferred<Unit>()
        val stdin = object : ByteArrayOutputStream() {
            private var lines = 0
            override fun write(value: Int) {
                super.write(value)
                if (value == 10 && ++lines == 2) secretWritten.complete(Unit)
            }
        }
        val destroyed = AtomicBoolean(false)
        private val alive = AtomicBoolean(true)
        private val gate = java.lang.Object()
        private val prefixStream = ByteArrayInputStream(prefix.encodeToByteArray())
        private val stdout = object : InputStream() {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                // A process pipe returns its available prefix without waiting to fill
                // BufferedReader's entire buffer; only the next empty read may block.
                val available = prefixStream.read(buffer, offset, length)
                if (available >= 0 || !hang) return available
                synchronized(gate) { while (alive.get()) gate.wait(); return -1 }
            }
            override fun read(): Int {
                val available = prefixStream.read()
                if (available >= 0 || !hang) return available
                synchronized(gate) { while (alive.get()) gate.wait(); return -1 }
            }
        }
        override fun getOutputStream(): OutputStream = stdin
        override fun getInputStream(): InputStream = stdout
        override fun getErrorStream(): InputStream = ByteArrayInputStream(byteArrayOf())
        override fun waitFor(): Int { synchronized(gate) { while (alive.get()) gate.wait() }; return 0 }
        override fun waitFor(timeout: Long, unit: TimeUnit): Boolean {
            if (!hang) { alive.set(false); return true }
            waitingForExit.complete(Unit)
            synchronized(gate) { if (alive.get()) gate.wait(unit.toMillis(timeout).coerceAtLeast(1)) }
            return !alive.get()
        }
        override fun exitValue(): Int { if (alive.get()) throw IllegalThreadStateException(); return 0 }
        override fun isAlive(): Boolean = alive.get()
        override fun destroy() { destroyed.set(true); alive.set(false); synchronized(gate) { gate.notifyAll() } }
        override fun destroyForcibly(): Process { destroy(); return this }
    }
}
